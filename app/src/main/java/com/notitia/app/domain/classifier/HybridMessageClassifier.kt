package com.notitia.app.domain.classifier

import com.notitia.app.data.local.MessageCategory
import java.time.ZoneId

/**
 * 2-Stage Hybrid Message Classification Pipeline:
 *
 * - **Stage 1 (Deterministic Rule Engine):** Runs [RuleBasedMessageClassifier]
 *   for exact keyword/structure guards, question detection, due-date parsing,
 *   extension/reminder flags, and high-precision timetable triggers.
 * - **Stage 2 (Lightweight On-Device ML Arbiter):** Runs [LightweightMlIntentClassifier]
 *   (word + char TF-IDF Logistic Regression) to:
 *     1. Rescue unseen/slangy phrasing that Stage 1 missed (`OTHER` -> `mlCategory`)
 *        when ML confidence is high.
 *     2. Suppress ambiguous low-confidence false positives when ML strongly
 *        disagrees without overriding hard deterministic guards.
 *
 * If the ML model asset is unavailable, gracefully falls back to Stage 1 only.
 */
class HybridMessageClassifier(
    private val ruleEngine: RuleBasedMessageClassifier = RuleBasedMessageClassifier(),
    private val mlModel: LightweightMlIntentClassifier? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val rescueThreshold: Float = 0.68f,
    private val rescueMargin: Float = 0.25f,
    private val overrideOtherThreshold: Float = 0.88f,
    private val overrideClassThreshold: Float = 0.90f
) : MessageClassifierEngine {

    private val hardDeterministicGuardRegex = Regex(
        """(?:\?$|\b(?:holiday|no\s+holiday|working\s+day|missed\s+(?:the\s+)?(?:interim|test|quiz|exam)|re-?test|replaced\s+(?:with|by)|instead\s+of|in\s+place\s+of|taken\s+by|handled\s+by|conducted\s+by|covered\s+by|is\s+now|is\s+free\b(?!\s+elective)|pre-?poned|post-?poned|shifted|moved|cancel(?:l)?ed|called\s+off|extended\s+(?:till|until|to|by)|hall|auditorium|bring\s+[^.\n]{0,35}\b(?:laptops?|cop(?:y|ies)|manuals?|notebooks?|records?|calculators?))\b)""",
        RegexOption.IGNORE_CASE
    )

    override fun classify(text: String, referenceTimestampMillis: Long): ClassificationResult {
        val stage1 = ruleEngine.classify(text, referenceTimestampMillis)
        val model = mlModel ?: return stage1

        val trimmed = text.trim()
        if (trimmed.isEmpty()) return stage1

        val ml = model.predict(trimmed)

        // Agreement: keep Stage 1 with full extracted metadata
        if (ml.category == stage1.category) {
            return stage1
        }

        // Preserve hard deterministic rules (questions, explicit swaps, holidays, missed tests, etc.)
        val isHardRule = stage1.category == MessageCategory.QUESTION ||
            stage1.category == MessageCategory.HOLIDAY ||
            stage1.category == MessageCategory.NO_HOLIDAY ||
            stage1.category == MessageCategory.MISSED_TEST ||
            stage1.category == MessageCategory.TEACHER_ALERT ||
            (stage1.category == MessageCategory.CLASS_REPLACED && com.notitia.app.domain.timetable.RoomExtractor.extractRooms(trimmed).isNotEmpty()) ||
            hardDeterministicGuardRegex.containsMatchIn(trimmed)

        // Stage 2 Case A: Rescue unseen phrasing / slang missed as OTHER
        if (stage1.category == MessageCategory.OTHER &&
            ml.category != MessageCategory.OTHER &&
            ml.confidence >= rescueThreshold &&
            ml.margin >= rescueMargin
        ) {
            val parsedDue = if (
                ml.category == MessageCategory.ASSIGNMENT ||
                ml.category == MessageCategory.TEST_EXAM ||
                ml.category == MessageCategory.MISSED_TEST
            ) {
                DueDateParser.parse(trimmed, referenceTimestampMillis, zoneId)
            } else {
                null
            }
            return stage1.copy(
                category = ml.category,
                dueDateText = parsedDue?.displayText ?: stage1.dueDateText,
                dueAtMillis = parsedDue?.dueAtMillis ?: stage1.dueAtMillis,
                cancellationScore = if (ml.category == MessageCategory.CLASS_CANCELLED) maxOf(stage1.cancellationScore, 3) else stage1.cancellationScore,
                assignmentScore = if (ml.category == MessageCategory.ASSIGNMENT) maxOf(stage1.assignmentScore, 3) else stage1.assignmentScore
            )
        }

        // Stage 2 Case B: Suppress weak/ambiguous false positives when no hard deterministic guard matches
        if (!isHardRule) {
            if (ml.category == MessageCategory.OTHER && ml.confidence >= overrideOtherThreshold) {
                return stage1.copy(
                    category = MessageCategory.OTHER,
                    isReminder = false,
                    isExtension = false,
                    dueDateText = null,
                    dueAtMillis = null
                )
            }
            if (ml.category != MessageCategory.OTHER && ml.confidence >= overrideClassThreshold && ml.margin >= 0.35f) {
                val parsedDue = if (
                    ml.category == MessageCategory.ASSIGNMENT ||
                    ml.category == MessageCategory.TEST_EXAM ||
                    ml.category == MessageCategory.MISSED_TEST
                ) {
                    DueDateParser.parse(trimmed, referenceTimestampMillis, zoneId)
                } else {
                    null
                }
                return stage1.copy(
                    category = ml.category,
                    dueDateText = parsedDue?.displayText ?: stage1.dueDateText,
                    dueAtMillis = parsedDue?.dueAtMillis ?: stage1.dueAtMillis
                )
            }
        }

        return stage1
    }
}
