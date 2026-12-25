package com.notitia.app.domain.classifier

import android.content.Context
import com.notitia.app.data.local.MessageCategory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonObject
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

data class MlPrediction(
    val category: MessageCategory,
    val confidence: Float,
    val margin: Float,
    val probabilities: FloatArray
)

/**
 * Pure-Kotlin on-device TF-IDF (word 1-2 grams + char_wb 3-5 grams) +
 * Multinomial Logistic Regression inference engine.
 *
 * Matches scikit-learn's TfidfVectorizer (sublinear_tf=True, separate L2 norm
 * for word and char_wb blocks before hstack) with zero native dependencies.
 */
class LightweightMlIntentClassifier(
    private val classes: List<MessageCategory>,
    private val bias: FloatArray,
    private val wordNgramMax: Int,
    private val charNgramMin: Int,
    private val charNgramMax: Int,
    private val wordFeatures: Map<String, FeatureEntry>,
    private val charFeatures: Map<String, FeatureEntry>,
    private val multiTasks: List<String> = emptyList(),
    private val multiBias: FloatArray = FloatArray(0),
    private val multiWordWeights: Map<String, Pair<IntArray, FloatArray>> = emptyMap(),
    private val multiCharWeights: Map<String, Pair<IntArray, FloatArray>> = emptyMap()
) {
    class FeatureEntry(
        val idf: Float,
        val classIndices: IntArray,
        val weights: FloatArray
    )

    private val wordTokenRegex = Regex("""[\p{L}\p{N}_]+|\?""")
    private val whitespaceRegex = Regex("""\s+""")

    fun predict(text: String): MlPrediction {
        val lower = text.lowercase()
        val nClasses = classes.size
        val logits = FloatArray(nClasses) { bias[it] }

        // Block 1: word 1..wordNgramMax n-grams (L2-normalized independently)
        val wordCounts = HashMap<String, Int>(32)
        val tokens = wordTokenRegex.findAll(lower).map { it.value }.toList()
        for (i in tokens.indices) {
            val t1 = tokens[i]
            wordCounts[t1] = (wordCounts[t1] ?: 0) + 1
            if (wordNgramMax >= 2 && i + 1 < tokens.size) {
                val bg = "$t1 ${tokens[i + 1]}"
                wordCounts[bg] = (wordCounts[bg] ?: 0) + 1
            }
        }
        accumulateNormalizedBlock(wordCounts, wordFeatures, logits)

        // Block 2: char_wb charNgramMin..charNgramMax n-grams (L2-normalized independently)
        val charCounts = HashMap<String, Int>(64)
        for (rawTok in lower.trim().split(whitespaceRegex)) {
            if (rawTok.isEmpty()) continue
            val padded = " $rawTok "
            val len = padded.length
            for (n in charNgramMin..charNgramMax) {
                if (len < n) break
                val maxStart = len - n
                for (s in 0..maxStart) {
                    val ng = padded.substring(s, s + n)
                    if (charFeatures.containsKey(ng)) {
                        charCounts[ng] = (charCounts[ng] ?: 0) + 1
                    }
                }
            }
        }
        accumulateNormalizedBlock(charCounts, charFeatures, logits)

        // Numerically stable softmax
        var maxLogit = Float.NEGATIVE_INFINITY
        for (l in logits) if (l > maxLogit) maxLogit = l
        val probs = FloatArray(nClasses)
        var sumExp = 0.0
        for (i in 0 until nClasses) {
            val e = exp((logits[i] - maxLogit).toDouble())
            probs[i] = e.toFloat()
            sumExp += e
        }
        val invSum = if (sumExp > 0.0) (1.0 / sumExp).toFloat() else 0f
        var bestIdx = 0
        var bestProb = -1f
        var secondProb = -1f
        for (i in 0 until nClasses) {
            val p = probs[i] * invSum
            probs[i] = p
            if (p > bestProb) {
                secondProb = bestProb
                bestProb = p
                bestIdx = i
            } else if (p > secondProb) {
                secondProb = p
            }
        }

        return MlPrediction(
            category = classes[bestIdx],
            confidence = bestProb.coerceIn(0f, 1f),
            margin = (bestProb - secondProb.coerceAtLeast(0f)).coerceIn(0f, 1f),
            probabilities = probs
        )
    }

    /**
     * Predicts multiple simultaneous task labels for compound messages
     * (e.g. "come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20"
     *  -> [HALL_OVERLAY, TEACHER_ALERT, CLASS_CANCELLED]).
     */
    fun predictMultiTask(text: String, threshold: Float = 0.5f): List<Pair<String, Float>> {
        if (multiTasks.isEmpty() || multiBias.size != multiTasks.size) return emptyList()
        val lower = text.lowercase()
        val logits = FloatArray(multiTasks.size) { multiBias[it] }

        val wordCounts = HashMap<String, Int>(32)
        val tokens = wordTokenRegex.findAll(lower).map { it.value }.toList()
        for (i in tokens.indices) {
            val t1 = tokens[i]
            wordCounts[t1] = (wordCounts[t1] ?: 0) + 1
            if (wordNgramMax >= 2 && i + 1 < tokens.size) {
                val bg = "$t1 ${tokens[i + 1]}"
                wordCounts[bg] = (wordCounts[bg] ?: 0) + 1
            }
        }
        accumulateMultiBlock(wordCounts, wordFeatures, multiWordWeights, logits)

        val charCounts = HashMap<String, Int>(64)
        for (rawTok in lower.trim().split(whitespaceRegex)) {
            if (rawTok.isEmpty()) continue
            val padded = " $rawTok "
            val len = padded.length
            for (n in charNgramMin..charNgramMax) {
                if (len < n) break
                val maxStart = len - n
                for (s in 0..maxStart) {
                    val ng = padded.substring(s, s + n)
                    if (charFeatures.containsKey(ng)) {
                        charCounts[ng] = (charCounts[ng] ?: 0) + 1
                    }
                }
            }
        }
        accumulateMultiBlock(charCounts, charFeatures, multiCharWeights, logits)

        val out = mutableListOf<Pair<String, Float>>()
        for (i in multiTasks.indices) {
            val prob = (1.0 / (1.0 + exp(-logits[i].toDouble()))).toFloat()
            if (prob >= threshold) {
                out.add(multiTasks[i] to prob)
            }
        }
        return out.sortedByDescending { it.second }
    }

    private fun accumulateMultiBlock(
        counts: Map<String, Int>,
        features: Map<String, FeatureEntry>,
        extraWeights: Map<String, Pair<IntArray, FloatArray>>,
        logits: FloatArray
    ) {
        if (counts.isEmpty()) return
        val matched = ArrayList<Triple<String, Float, Float>>(counts.size)
        var sqNorm = 0.0
        for ((token, count) in counts) {
            val entry = features[token] ?: continue
            val tfidf = (1.0 + ln(count.toDouble())) * entry.idf.toDouble()
            sqNorm += tfidf * tfidf
            matched.add(Triple(token, tfidf.toFloat(), entry.idf))
        }
        if (sqNorm <= 0.0) return
        val invNorm = (1.0 / sqrt(sqNorm)).toFloat()
        for ((token, rawVal, _) in matched) {
            val wPair = extraWeights[token] ?: continue
            val x = rawVal * invNorm
            val idxs = wPair.first
            val ws = wPair.second
            for (k in idxs.indices) {
                logits[idxs[k]] += x * ws[k]
            }
        }
    }

    private fun accumulateNormalizedBlock(
        counts: Map<String, Int>,
        features: Map<String, FeatureEntry>,
        logits: FloatArray
    ) {
        if (counts.isEmpty()) return
        val matched = ArrayList<Pair<FeatureEntry, Float>>(counts.size)
        var sqNorm = 0.0
        for ((token, count) in counts) {
            val entry = features[token] ?: continue
            val tfidf = (1.0 + ln(count.toDouble())) * entry.idf.toDouble()
            sqNorm += tfidf * tfidf
            matched.add(entry to tfidf.toFloat())
        }
        if (sqNorm <= 0.0) return
        val invNorm = (1.0 / sqrt(sqNorm)).toFloat()
        for ((entry, rawVal) in matched) {
            val x = rawVal * invNorm
            val idxs = entry.classIndices
            val ws = entry.weights
            for (k in idxs.indices) {
                logits[idxs[k]] += x * ws[k]
            }
        }
    }

    companion object {
        const val DEFAULT_ASSET_NAME = "ml_intent_model.json"

        fun loadFromAssets(context: Context, assetName: String = DEFAULT_ASSET_NAME): LightweightMlIntentClassifier? {
            return runCatching {
                context.assets.open(assetName).use { loadFromStream(it) }
            }.getOrNull()
        }

        fun loadFromStream(inputStream: InputStream): LightweightMlIntentClassifier {
            val raw = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return loadFromJson(raw)
        }

        fun loadFromJson(jsonString: String): LightweightMlIntentClassifier {
            val root = Json.parseToJsonElement(jsonString).jsonObject
            val classArr = root.getValue("classes").jsonArray
            val classes = classArr.map { MessageCategory.valueOf(it.jsonPrimitive.content) }
            val biasArr = root.getValue("bias").jsonArray
            val bias = FloatArray(biasArr.size) { i ->
                biasArr[i].jsonPrimitive.double.toFloat()
            }
            val wordNgramMax = root["wordNgramMax"]?.jsonPrimitive?.int ?: 2
            val charNgramMin = root["charNgramMin"]?.jsonPrimitive?.int ?: 3
            val charNgramMax = root["charNgramMax"]?.jsonPrimitive?.int ?: 5

            val wordFeatures = parseFeatureMap(root.getValue("wordFeatures").jsonObject)
            val charFeatures = parseFeatureMap(root.getValue("charFeatures").jsonObject)

            val mlObj = root["multiLabel"]?.jsonObject
            val multiTasks = mlObj?.get("tasks")?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
            val multiBias = mlObj?.get("bias")?.jsonArray?.let { arr ->
                FloatArray(arr.size) { i -> arr[i].jsonPrimitive.double.toFloat() }
            } ?: FloatArray(0)
            val multiWordWeights = mlObj?.get("wordWeights")?.jsonObject?.let { parseWeightPairs(it) } ?: emptyMap()
            val multiCharWeights = mlObj?.get("charWeights")?.jsonObject?.let { parseWeightPairs(it) } ?: emptyMap()

            return LightweightMlIntentClassifier(
                classes = classes,
                bias = bias,
                wordNgramMax = wordNgramMax,
                charNgramMin = charNgramMin,
                charNgramMax = charNgramMax,
                wordFeatures = wordFeatures,
                charFeatures = charFeatures,
                multiTasks = multiTasks,
                multiBias = multiBias,
                multiWordWeights = multiWordWeights,
                multiCharWeights = multiCharWeights
            )
        }

        private fun parseWeightPairs(obj: JsonObject): Map<String, Pair<IntArray, FloatArray>> {
            val out = HashMap<String, Pair<IntArray, FloatArray>>(obj.size * 4 / 3 + 1)
            for ((token, value) in obj) {
                val pairs = value.jsonArray
                val count = pairs.size / 2
                val idxs = IntArray(count)
                val ws = FloatArray(count)
                for (i in 0 until count) {
                    idxs[i] = pairs[i * 2].jsonPrimitive.int
                    ws[i] = pairs[i * 2 + 1].jsonPrimitive.double.toFloat()
                }
                out[token] = idxs to ws
            }
            return out
        }

        private fun parseFeatureMap(obj: JsonObject): Map<String, FeatureEntry> {
            val out = HashMap<String, FeatureEntry>(obj.size * 4 / 3 + 1)
            for ((token, value) in obj) {
                val arr = value.jsonArray
                val idf = arr[0].jsonPrimitive.double.toFloat()
                val pairs = arr[1].jsonArray
                val count = pairs.size / 2
                val idxs = IntArray(count)
                val ws = FloatArray(count)
                for (i in 0 until count) {
                    idxs[i] = pairs[i * 2].jsonPrimitive.int
                    ws[i] = pairs[i * 2 + 1].jsonPrimitive.double.toFloat()
                }
                out[token] = FeatureEntry(idf, idxs, ws)
            }
            return out
        }
    }
}
