package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.domain.classifier.HybridMessageClassifier
import com.notitia.app.domain.classifier.LightweightMlIntentClassifier
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class HybridClassifierEvaluationTest {

    private data class HoldoutRow(
        val text: String,
        val label: MessageCategory,
        val source: String
    )

    @Test
    fun evaluateRuleVsMlVsHybridOnUntouchedHoldout() {
        val zone = ZoneId.of("Asia/Kolkata")
        val refTs = ZonedDateTime.of(2026, 12, 24, 14, 0, 0, 0, zone).toInstant().toEpochMilli()

        val modelFile = resolveProjectFile("app/src/main/assets/ml_intent_model.json")
        val holdoutFile = resolveProjectFile("app/src/test/resources/ml_holdout.jsonl")
        assertTrue("Missing trained model asset at ${modelFile.absolutePath}", modelFile.exists())
        assertTrue("Missing holdout JSONL at ${holdoutFile.absolutePath}", holdoutFile.exists())

        val mlModel = LightweightMlIntentClassifier.loadFromJson(modelFile.readText(Charsets.UTF_8))
        val ruleEngine = RuleBasedMessageClassifier(zone)
        val hybridEngine = HybridMessageClassifier(ruleEngine = ruleEngine, mlModel = mlModel, zoneId = zone)

        val rows = holdoutFile.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() }
            .map { line ->
                val obj = Json.parseToJsonElement(line).jsonObject
                HoldoutRow(
                    text = obj.getValue("text").jsonPrimitive.content,
                    label = MessageCategory.valueOf(obj.getValue("label").jsonPrimitive.content),
                    source = obj.getValue("source").jsonPrimitive.content
                )
            }

        var ruleCorrect = 0
        var mlCorrect = 0
        var hybridCorrect = 0
        var hybridFixed = 0
        var hybridBroke = 0

        val bySourceTotal = linkedMapOf<String, Int>()
        val bySourceRule = linkedMapOf<String, Int>()
        val bySourceMl = linkedMapOf<String, Int>()
        val bySourceHybrid = linkedMapOf<String, Int>()

        val fixedExamples = mutableListOf<String>()
        val brokeExamples = mutableListOf<String>()

        for (row in rows) {
            val rPred = ruleEngine.classify(row.text, refTs).category
            val mPred = mlModel.predict(row.text).category
            val hPred = hybridEngine.classify(row.text, refTs).category

            val rOk = rPred == row.label
            val mOk = mPred == row.label
            val hOk = hPred == row.label

            if (rOk) ruleCorrect++
            if (mOk) mlCorrect++
            if (hOk) hybridCorrect++

            if (!rOk && hOk) {
                hybridFixed++
                if (fixedExamples.size < 8) {
                    fixedExamples.add("[${row.source}] true=${row.label} rule=$rPred -> hybrid=$hPred | ${row.text.take(90)}")
                }
            } else if (rOk && !hOk) {
                hybridBroke++
                if (brokeExamples.size < 8) {
                    brokeExamples.add("[${row.source}] true=${row.label} rule=$rPred -> hybrid=$hPred | ${row.text.take(90)}")
                }
            }

            bySourceTotal[row.source] = (bySourceTotal[row.source] ?: 0) + 1
            if (rOk) bySourceRule[row.source] = (bySourceRule[row.source] ?: 0) + 1
            if (mOk) bySourceMl[row.source] = (bySourceMl[row.source] ?: 0) + 1
            if (hOk) bySourceHybrid[row.source] = (bySourceHybrid[row.source] ?: 0) + 1
        }

        val n = rows.size
        val ruleAcc = 100.0 * ruleCorrect / n
        val mlAcc = 100.0 * mlCorrect / n
        val hybridAcc = 100.0 * hybridCorrect / n

        println("=== UNTOUCHED HOLDOUT BENCHMARK (n=$n) ===")
        println("Rule-Only Accuracy : ${"%.2f".format(ruleAcc)}% ($ruleCorrect/$n)")
        println("ML-Only Accuracy   : ${"%.2f".format(mlAcc)}% ($mlCorrect/$n)")
        println("2-Stage Hybrid Acc : ${"%.2f".format(hybridAcc)}% ($hybridCorrect/$n)")
        println("Hybrid fixed Rule  : +$hybridFixed | Hybrid broke Rule: -$hybridBroke | Net: ${hybridFixed - hybridBroke}")
        println("--- By Source ---")
        for ((src, total) in bySourceTotal) {
            val r = 100.0 * (bySourceRule[src] ?: 0) / total
            val m = 100.0 * (bySourceMl[src] ?: 0) / total
            val h = 100.0 * (bySourceHybrid[src] ?: 0) / total
            println("  $src (n=$total): rule=${"%.2f".format(r)}% | ml=${"%.2f".format(m)}% | hybrid=${"%.2f".format(h)}%")
        }
        if (fixedExamples.isNotEmpty()) {
            println("--- Sample Messages Fixed by Hybrid ---")
            fixedExamples.forEach { println("  + $it") }
        }
        if (brokeExamples.isNotEmpty()) {
            println("--- Sample Messages Regressed by Hybrid ---")
            brokeExamples.forEach { println("  - $it") }
        }

        assertTrue("Holdout set should have > 1000 rows", n > 1000)
        assertTrue("ML-only accuracy should exceed 80% (was ${"%.2f".format(mlAcc)}%)", mlAcc > 80.0)
        assertTrue("Hybrid accuracy should exceed 80% (was ${"%.2f".format(hybridAcc)}%)", hybridAcc > 80.0)
    }

    @Test
    fun verifyMultiTaskHeadDetectsCompoundMessages() {
        val modelFile = resolveProjectFile("app/src/main/assets/ml_intent_model.json")
        val mlModel = LightweightMlIntentClassifier.loadFromJson(modelFile.readText(Charsets.UTF_8))

        val hallAndMeet = mlModel.predictMultiTask("come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20")
            .map { it.first }.toSet()
        println("Multi-task [hall+meet]: $hallAndMeet")
        assertTrue("Expected HALL_OVERLAY in $hallAndMeet", "HALL_OVERLAY" in hallAndMeet)
        assertTrue("Expected TEACHER_ALERT in $hallAndMeet", "TEACHER_ALERT" in hallAndMeet)

        val freeAndAssign = mlModel.predictMultiTask("OS lab is free everyone do labsheet 3 by 5pm")
            .map { it.first }.toSet()
        println("Multi-task [free+assign]: $freeAndAssign")
        assertTrue("Expected ASSIGNMENT in $freeAndAssign", "ASSIGNMENT" in freeAndAssign)
        assertTrue("Expected CLASS_CANCELLED in $freeAndAssign", "CLASS_CANCELLED" in freeAndAssign)

        val leaveBareHw = mlModel.predictMultiTask("AI miss is on leave, do homework")
            .map { it.first }.toSet()
        println("Multi-task [leave+bareHw]: $leaveBareHw")
        assertTrue("Expected CLASS_CANCELLED in $leaveBareHw", "CLASS_CANCELLED" in leaveBareHw)
    }

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative")
        )
        return candidates.firstOrNull { it.exists() } ?: File(relative)
    }
}
