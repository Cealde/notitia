package com.notitia.app.domain.ingestion

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.domain.classifier.ClassificationResult
import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.classifier.MessageClassifierEngine
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TimetableCancellationEngine

data class CorrelatedQaResult(
    val answeredQuestion: MessageEntity,
    val synthesizedText: String,
    val classification: ClassificationResult
)

/**
 * Inspects non-junk replies in a group right after a QUESTION message and resolves
 * actionable outcomes (class cancelled, holiday, working day, test/assignment date) when answered.
 */
object QuestionAnswerCorrelator {

    private val junkReplyRegex = Regex(
        """^(?:happy\s+birthday(?:\s+[a-z]+)?|hbd|many\s+more\s+happy\s+returns|congrats|congratulations|welcome|thank\s*you|thanks|thx|ty|gm|gn|good\s+(?:morning|night|evening|afternoon)|ok+|okay|kk|lol+|lmao|haha+|hehe+|nice|cool|great|wow|same\s+(?:doubt|here)|cfbr|bump|\+1|👍+|❤️+|🙏+|😂+|🎉+|🎂+)[!.\s]*$""",
        RegexOption.IGNORE_CASE
    )

    private val questionFormRegex = Regex(
        """^(?:is|are|will|did|does|do|can|could|anyone|what|when|where|how|why)\b""",
        RegexOption.IGNORE_CASE
    )

    private val affirmativeRegex = Regex(
        """\b(?:yes+|yeah|yep|yup|yas|haan|ha|true|correct|right|confirmed|sure|affirmative|indeed|of\s+course)\b""",
        RegexOption.IGNORE_CASE
    )

    private val negativeRegex = Regex(
        """\b(?:no+|nope|nah|illai?|not\s+cancelled|still\s+on)\b""",
        RegexOption.IGNORE_CASE
    )

    private val standaloneTimeOrDateCue = Regex(
        """\b(?:\d{1,2}(?:st|nd|rd|th)?\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\s+\d{1,2}|\d{1,2}[/-]\d{1,2}|today|tomorrow|tomm|tmrw|tmw|monday|tuesday|wednesday|thursday|friday|saturday|by\s+\d{1,2}|\d{1,2}[:.]\d{2}\s*(?:am|pm)?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val cancelTopicRegex = Regex(
        """\b(?:cancel(?:l)?ed|called\s+off|no\s+class|free\s+period|holiday|classes?\s+off)\b""",
        RegexOption.IGNORE_CASE
    )

    private val holidayTopicRegex = Regex("""\bholiday\b""", RegexOption.IGNORE_CASE)
    private val workingDayTopicRegex = Regex(
        """\b(?:working\s+day|have\s+class(?:es)?|class(?:es)?\s+on|friday\s+timetable|monday\s+timetable|tuesday\s+timetable|wednesday\s+timetable|thursday\s+timetable)\b""",
        RegexOption.IGNORE_CASE
    )
    private val testTopicRegex = Regex(
        """\b(?:quiz|interim|viva|test|exam|retest)\b""",
        RegexOption.IGNORE_CASE
    )
    private val assignmentTopicRegex = Regex(
        """\b(?:assignment|submission|submit|deadline|due|homework|hw|labsheet|record|tutorial)\b""",
        RegexOption.IGNORE_CASE
    )
    private val dayTimeInQuestionRegex = Regex(
        """\b(?:today|tomorrow|tomm|tmrw|tmw|monday|tuesday|wednesday|thursday|friday|saturday|sunday|[1-9](?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|p))\b""",
        RegexOption.IGNORE_CASE
    )

    fun isCasualJunk(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return true
        if (junkReplyRegex.containsMatchIn(clean)) return true
        if (clean.length <= 2 && !clean.any { it.isLetterOrDigit() }) return true
        return false
    }

    fun correlate(
        recentGroupMessagesDesc: List<MessageEntity>,
        incomingText: String,
        incomingTimestamp: Long,
        classifier: MessageClassifierEngine
    ): CorrelatedQaResult? {
        val cleanReply = incomingText.trim()
        if (cleanReply.isEmpty() || isCasualJunk(cleanReply)) return null
        if (cleanReply.endsWith("?") || questionFormRegex.containsMatchIn(cleanReply)) return null

        // Look at recent unanswered questions in the same group (max 6 hours lookback)
        val maxWindowMillis = 6L * 60L * 60L * 1000L
        val candidateQuestions = recentGroupMessagesDesc
            .filter { msg ->
                msg.category == MessageCategory.QUESTION &&
                    (incomingTimestamp - msg.timestamp) in 0L..maxWindowMillis
            }
            .take(5)
        if (candidateQuestions.isEmpty()) return null

        val isYes = affirmativeRegex.containsMatchIn(cleanReply)
        val isNo = negativeRegex.containsMatchIn(cleanReply)
        val replyHasTimeOrDate = DueDateParser.parse(cleanReply, incomingTimestamp) != null ||
            standaloneTimeOrDateCue.containsMatchIn(cleanReply)
        val replyHasSubstantiveTopic = isYes || isNo || replyHasTimeOrDate ||
            cancelTopicRegex.containsMatchIn(cleanReply) ||
            workingDayTopicRegex.containsMatchIn(cleanReply)

        if (!replyHasSubstantiveTopic) return null

        for (question in candidateQuestions) {
            val synthesized = buildSynthesizedAssertion(question.text, cleanReply, isYes, isNo, replyHasTimeOrDate)
                ?: continue
            val classified = classifier.classify(synthesized, question.timestamp)
            if (classified.category != MessageCategory.OTHER &&
                classified.category != MessageCategory.QUESTION
            ) {
                return CorrelatedQaResult(
                    answeredQuestion = question,
                    synthesizedText = synthesized,
                    classification = classified
                )
            }
        }
        return null
    }

    private fun buildSynthesizedAssertion(
        questionText: String,
        replyText: String,
        isYes: Boolean,
        isNo: Boolean,
        replyHasTimeOrDate: Boolean
    ): String? {
        val qClean = questionText.trim().trimEnd('?', ' ')
        val qSubjects = SubjectMatcher.analyze(qClean).subjectCodes
            .mapNotNull { SubjectMatcher.shortSubjectNames[it] ?: it }
        val qDayTime = dayTimeInQuestionRegex.findAll(qClean).joinToString(" ") { it.value }.trim()
        val subjectPrefix = qSubjects.firstOrNull()?.let { "$it " }.orEmpty()
        val contextSuffix = listOfNotNull(
            qDayTime.takeIf { it.isNotBlank() }
        ).joinToString(" ")

        // 1. Question asks if class is cancelled/free
        if (cancelTopicRegex.containsMatchIn(qClean) && !holidayTopicRegex.containsMatchIn(qClean)) {
            if (isYes || cancelTopicRegex.containsMatchIn(replyText)) {
                return "${subjectPrefix}class ${contextSuffix.ifBlank { "today" }} is cancelled · $replyText".trim()
            }
            if (isNo) return null // "No, not cancelled" -> keep normal timetable
        }

        // 2. Question asks about holiday ("Is tomorrow a holiday?", "Holiday on Saturday?")
        if (holidayTopicRegex.containsMatchIn(qClean)) {
            val dayPart = qDayTime.ifBlank { "tomorrow" }
            if (isYes || holidayTopicRegex.containsMatchIn(replyText)) {
                return "$dayPart is a holiday · $replyText"
            }
            if (isNo || workingDayTopicRegex.containsMatchIn(replyText)) {
                return "No holiday $dayPart, classes as usual · $replyText"
            }
        }

        // 3. Question asks if classes exist on Saturday / day ("Do we have classes on Saturday?")
        if (workingDayTopicRegex.containsMatchIn(qClean)) {
            val dayPart = qDayTime.ifBlank { "tomorrow" }
            if (isYes || workingDayTopicRegex.containsMatchIn(replyText)) {
                return "Classes are on $dayPart · $replyText"
            }
            if (isNo) {
                return "No classes $dayPart, holiday · $replyText"
            }
        }

        // 4. Question asks when / syllabus / date of test or assignment ("When is OS quiz?", "DAA deadline?")
        if (testTopicRegex.containsMatchIn(qClean) && replyHasTimeOrDate) {
            return "$subjectPrefix$qClean on $replyText"
        }
        if (assignmentTopicRegex.containsMatchIn(qClean) && replyHasTimeOrDate) {
            return "$subjectPrefix$qClean due $replyText"
        }

        // 5. General affirmative reply when question already contained a date + clear class/test/assignment noun
        if (isYes && (testTopicRegex.containsMatchIn(qClean) || assignmentTopicRegex.containsMatchIn(qClean))) {
            return "$qClean — confirmed: $replyText"
        }

        return null
    }
}
