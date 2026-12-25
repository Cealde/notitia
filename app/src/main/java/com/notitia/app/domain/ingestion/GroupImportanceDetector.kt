package com.notitia.app.domain.ingestion

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.domain.classifier.MessageClassifierEngine
import com.notitia.app.domain.timetable.SemesterFilter
import com.notitia.app.service.ParsedWhatsAppMessage

/**
 * Gates unwatched-group pop-ups so the app only suggests watching a group when:
 * 1. Its group name includes a recognized subject name/code/slang, AND
 * 2. Its notification content contains keywords indicating academic/class importance.
 */
object GroupImportanceDetector {

    private val subjectNamePatterns: List<Regex> = listOf(
        // Course codes
        """\b(?:23)?mat\s*216\b""",
        """\b(?:23)?cse\s*(?:211|213|214|401)\b""",
        """\b(?:23)?lse\s*211\b""",
        """\b(?:22)?adm\s*211\b""",
        """\b(?:23)?hum\s*242\b""",
        """\b(?:23)?san\s*230\b""",
        """\b(?:23)?mal\s*230\b""",
        """\b(?:23|24)?eng\s*(?:230|232|242)\b""",
        // Core subjects & accepted academic aliases
        """\bprobability(?:\s+and\s+random\s+processes)?\b""",
        """\brandom\s+processes\b""",
        """\b(?:prp|prob|math|maths|statistics|stats)\b""",
        """\boperating\s+systems?\b""",
        """\b(?:os\s+lab|os\s+theory|os)\b""",
        """\bdesign\s+and\s+analysis\s+of\s+algorithms\b""",
        """\bdata\s+structures\b""",
        """\balgorithms?\b""",
        """\b(?:daa|dsa|algo|algos)\b""",
        """\b(?:fundamentals\s+of\s+(?:artificial\s+intelligence|ai)|artificial\s+intelligence|fai|ai)\b""",
        """\b(?:computer\s+organization(?:\s+and\s+architecture)?|comp\s+org|coa)\b""",
        """\b(?:life\s+skills(?:\s+for\s+engineers)?|soft\s+skills|verbal\s+skills|verbal|aptitude\s+skills|aptitude|code\s*(?:hr|hour)|coding\s*(?:hr|hour)|lse)\b""",
        """\b(?:adm|iam|leadership\s+lessons(?:\s+from\s+ramayana)?|ramayana|advisory\s+hour)\b""",
        // Electives
        """\b(?:bhagavad\s+gita|gita|geeta|sanskrit|malayalam|english\s+literature|literature|insights\s+into\s+life|regional\s+short\s+stories|business\s+communication)\b"""
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    private val importanceKeywordRegex = Regex(
        """\b(class(?:es)?|lec(?:ture)?s?|lab(?:sheet)?s?|tutorial|assignment|homework|hw|submission|submit|deadline|due|exten(?:d|ded|sion)|exam(?:s)?|cia|quiz|viva|test|practical|evaluation|assessment|attendance|timetable|schedule|period|hrs?|hours?|holiday(?:s)?|working\s+day|cancel(?:l)?ed|postponed|pre-?poned|rescheduled|moved|shifted|sir|ma'?am|mam|madam|prof(?:essor)?|faculty|important|urgent|notice|circular|announcement|syllabus|portions?|notes|slides|marks|grade(?:s)?|room|venue)\b""",
        RegexOption.IGNORE_CASE
    )

    fun groupNameContainsSubject(groupName: String): Boolean {
        val clean = groupName.trim()
        if (clean.isEmpty()) return false
        return subjectNamePatterns.any { it.containsMatchIn(clean) }
    }

    fun containsImportanceKeywords(
        text: String,
        timestampMillis: Long,
        classifier: MessageClassifierEngine
    ): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        if (classifier.classify(clean, timestampMillis).category != MessageCategory.OTHER) {
            return true
        }
        return importanceKeywordRegex.containsMatchIn(clean)
    }

    fun shouldPromptGroupWatch(
        groupName: String,
        messages: List<ParsedWhatsAppMessage>,
        classifier: MessageClassifierEngine
    ): Boolean {
        if (!groupNameContainsSubject(groupName)) return false
        if (messages.all { SemesterFilter.isOldSemesterOnly(it.text, groupName) }) return false
        return messages.any { msg ->
            !SemesterFilter.isOldSemesterOnly(msg.text, groupName) &&
                containsImportanceKeywords(msg.text, msg.timestamp, classifier)
        }
    }
}
