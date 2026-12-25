package com.notitia.app.domain.classifier

import com.notitia.app.domain.timetable.RollNumberMatcher

/**
 * Detects makeup / retest announcements meant for students who missed an earlier test/quiz/interim/viva.
 * These are NOT auto-added to Calendar/Tasks; instead they pin to top of Feed with Dismiss / Add actions.
 */
object MissedTestDetector {

    private val testNounRegex = Regex(
        """\b(?:quiz(?:zes)?|interim(?:\s+(?:test|exam))?|re-?test|re-?exam(?:ination)?|makeup\s+(?:test|quiz|exam|viva)|make-up\s+(?:test|quiz|exam|viva)|retake|second\s+attempt|improvement\s+(?:test|quiz|exam)|supplementary\s+(?:test|quiz|exam)|class\s+test|internal(?:\s+test)?|viva(?:\s+voce)?|test(?:\s+paper)?(?:\s*\d)?|lab\s+exam(?:ination)?|assessment)\b""",
        RegexOption.IGNORE_CASE
    )

    private val missedCueRegex = Regex(
        """\b(?:missed|whoever\s+missed|those\s+who\s+missed|for\s+those\s+who\s+(?:missed|were\s+absent|didn'?t\s+(?:attend|write|attempt)|could\s+not\s+(?:attend|write))|students?\s+who\s+(?:missed|were\s+absent|didn'?t\s+attend)|absent\s+students?|absentees?\s+(?:of|for)|didn'?t\s+(?:write|attend|take)\s+(?:the\s+)?(?:quiz|test|interim|viva|exam)|couldn'?t\s+attend\s+(?:the\s+)?(?:quiz|test|interim|viva|exam)|re-?test|re-?exam(?:ination)?|makeup\s+(?:test|quiz|exam|viva)|make-up\s+(?:test|quiz|exam|viva)|retake\s+(?:quiz|test|exam|viva))\b""",
        RegexOption.IGNORE_CASE
    )

    private val negativeMissedTestRegex = Regex(
        """\b(?:no\s+(?:re-?test|re-?exam(?:ination)?|makeup\s+(?:test|quiz|exam)|make-up\s+(?:test|quiz|exam)|retake|second\s+attempt)|not\s+(?:conducting|having|giving|any)\s+(?:a\s+)?(?:re-?test|re-?exam|makeup\s+(?:test|quiz|exam))|re-?test\s+(?:will\s+)?not\s+be\s+(?:conducted|held|given)|won'?t\s+be\s+(?:any\s+)?(?:re-?test|makeup\s+test|re-?exam))\b""",
        RegexOption.IGNORE_CASE
    )

    private val nonAcademicMissedRegex = Regex(
        """\b(?:missed\s+(?:the\s+)?(?:bus|train|shuttle|attendance|morning\s+class|yesterday'?s?\s+class|today'?s?\s+class|lecture|notes)|if\s+you\s+missed\s+(?:today'?s?\s+)?(?:class|lecture))\b""",
        RegexOption.IGNORE_CASE
    )

    private val questionStartRegex = Regex(
        """^(?:is|are|will|did|does|do|can|could|anyone|what|when|where|how|why)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isMissedTestMessage(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (clean.endsWith("?") || questionStartRegex.containsMatchIn(clean)) return false
        if (RollNumberMatcher.evaluate(clean, activeBatchId = "B", userRollNumber = null).isAttendanceChatter) {
            return false
        }
        if (negativeMissedTestRegex.containsMatchIn(clean)) return false
        if (!testNounRegex.containsMatchIn(clean)) return false
        if (!missedCueRegex.containsMatchIn(clean)) return false
        if (nonAcademicMissedRegex.containsMatchIn(clean) &&
            !Regex("""\b(?:re-?test|re-?exam|makeup|make-up|absentees?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(clean)
        ) {
            return false
        }
        return true
    }
}
