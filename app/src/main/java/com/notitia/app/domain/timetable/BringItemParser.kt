package com.notitia.app.domain.timetable

import com.notitia.app.data.local.BringReminderEntity
import com.notitia.app.domain.classifier.DueDateParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class ParsedBringItems(
    val targetDate: LocalDate,
    val subjectName: String?,
    val items: List<String>
)

object BringItemParser {

    private val bringVerbRegex = Regex(
        """\b(?:bring|carry|come\s+with|don'?t\s+forget\s+to\s+bring|no\s+laptop\s*,\s*no\s+lab)\b""",
        RegexOption.IGNORE_CASE
    )

    private val disallowedContextRegex = Regex(
        """\b(?:no\s+other\s+paper|will\s+(?:not|never)\s+be\s+allowed|not\s+allowed|do\s+not\s+bring)\b""",
        RegexOption.IGNORE_CASE
    )

    private val labManualRegex = Regex(
        """\b(?:([a-z]{2,14})\s+)?lab\s*manual\b""",
        RegexOption.IGNORE_CASE
    )
    private val laptopRegex = Regex("""\blaptops?\b""", RegexOption.IGNORE_CASE)
    private val tutorialNotebookRegex = Regex(
        """\btutorial\s*(?:note\s*books?|books?|cop(?:y|ies))\b""",
        RegexOption.IGNORE_CASE
    )
    private val labRecordRegex = Regex(
        """\b(?:spiral\s*bind(?:ed)?\s*)?(?:lab\s*record|record)\b""",
        RegexOption.IGNORE_CASE
    )
    private val observationRegex = Regex(
        """\bobservation\s*(?:note\s*books?|books?|cop(?:y|ies))\b""",
        RegexOption.IGNORE_CASE
    )
    private val labCopyRegex = Regex(
        """\b(?:lab|homework|hw|assignment|rough|fair)\s*(?:cop(?:y|ies)|note\s*books?|books?)\b|\bcopies\b""",
        RegexOption.IGNORE_CASE
    )
    private val calculatorRegex = Regex(
        """\b(?:scientific\s+)?calculators?\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        text: String,
        groupName: String,
        mappedSubjectCode: String?,
        selectedElective: ElectiveOption?,
        referenceTimestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedBringItems? {
        if (text.isBlank()) return null
        if (SemesterFilter.isOldSemesterOnly(text, groupName, mappedSubjectCode, selectedElective)) return null
        if (!bringVerbRegex.containsMatchIn(text)) return null

        val cleanedClauses = text.split(Regex("""[\r\n.]+""")).filter { line ->
            bringVerbRegex.containsMatchIn(line) && !disallowedContextRegex.containsMatchIn(line)
        }
        val activeText = if (cleanedClauses.isNotEmpty()) cleanedClauses.joinToString(". ") else return null

        val analysis = SubjectMatcher.analyze(text, mappedSubjectCode, selectedElective)
        val subjectCode = analysis.subjectCodes.firstOrNull()
        val subjectName = when {
            subjectCode != null -> SubjectMatcher.shortSubjectNames[subjectCode] ?: subjectCode
            else -> inferSubjectFromGroup(groupName)
        }

        val items = linkedSetOf<String>()

        labManualRegex.find(activeText)?.let { m ->
            val prefix = m.groupValues[1].trim()
            val formatted = if (prefix.isNotBlank() && !prefix.equals("your", true) && !prefix.equals("the", true) && !prefix.equals("a", true)) {
                val pLabel = if (prefix.length <= 3) prefix.uppercase() else prefix.replaceFirstChar { it.uppercaseChar() }
                "$pLabel Lab Manual"
            } else {
                val shortSub = subjectPrefixForItem(subjectCode, subjectName)
                if (shortSub != null) "$shortSub Lab Manual" else "Lab Manual"
            }
            items.add(formatted)
        }
        if (laptopRegex.containsMatchIn(activeText)) {
            items.add("Laptop")
        }
        if (tutorialNotebookRegex.containsMatchIn(activeText)) {
            items.add("Tutorial Notebook")
        }
        if (labRecordRegex.containsMatchIn(activeText)) {
            val label = if (activeText.contains("spiral", ignoreCase = true)) "Spiral-Bound Lab Record" else "Lab Record"
            items.add(label)
        }
        if (observationRegex.containsMatchIn(activeText)) {
            items.add("Observation Notebook")
        }
        if (labCopyRegex.containsMatchIn(activeText) && items.none { it.contains("Tutorial") || it.contains("Observation") }) {
            val lower = activeText.lowercase()
            when {
                lower.contains("homework") || lower.contains("hw") -> items.add("Homework Copy")
                lower.contains("lab") -> items.add("Lab Copy")
                else -> items.add("Notebook / Copy")
            }
        }
        if (calculatorRegex.containsMatchIn(activeText)) {
            items.add("Calculator")
        }

        if (items.isEmpty()) return null

        val msgZdt = Instant.ofEpochMilli(referenceTimestampMillis).atZone(zoneId)
        val msgDate = msgZdt.toLocalDate()
        val parsedDue = DueDateParser.parse(text, referenceTimestampMillis, zoneId)
        val targetDate = when {
            parsedDue != null -> Instant.ofEpochMilli(parsedDue.dueAtMillis).atZone(zoneId).toLocalDate()
            // If teacher sends "bring laptops" late in the afternoon/evening without a date, aim for tomorrow morning
            msgZdt.toLocalTime().isAfter(LocalTime.of(16, 0)) -> msgDate.plusDays(1)
            else -> msgDate
        }

        return ParsedBringItems(
            targetDate = targetDate,
            subjectName = subjectName,
            items = items.toList()
        )
    }

    fun formatConsolidatedText(
        entries: List<BringReminderEntity>,
        isToday: Boolean = true
    ): String {
        if (entries.isEmpty()) return ""
        val phrases = entries
            .distinctBy { "${it.itemText.lowercase()}|${it.subjectName.orEmpty().lowercase()}" }
            .map { e ->
                val subj = e.subjectName?.trim().orEmpty()
                val alreadyNamedSubject = subj.isNotEmpty() && (
                    e.itemText.contains(subj, ignoreCase = true) ||
                        (subj.contains("Operating Systems", true) && e.itemText.startsWith("OS ", true)) ||
                        (subj.contains("Probability", true) && e.itemText.startsWith("Prob", true))
                    )
                if (subj.isNotEmpty() && !alreadyNamedSubject) {
                    val shortSub = if (subj == "Probability and Random Processes" || subj == "Probability & RP") "Probability" else subj
                    "${e.itemText} for $shortSub"
                } else {
                    e.itemText
                }
            }
        val joined = when (phrases.size) {
            1 -> phrases[0]
            2 -> "${phrases[0]} and ${phrases[1]}"
            else -> phrases.dropLast(1).joinToString(", ") + " and " + phrases.last()
        }
        val dayWord = if (isToday) "Today" else "Tomorrow"
        return "Bring $joined $dayWord"
    }

    private fun subjectPrefixForItem(subjectCode: String?, subjectName: String?): String? {
        return when (subjectCode) {
            "23CSE214" -> "OS"
            "23CSE211" -> "DSA"
            "23MAT216" -> "Probability"
            "23CSE401" -> "AI"
            "23CSE213" -> "COA"
            else -> subjectName?.takeIf { it.length <= 16 }
        }
    }

    private fun inferSubjectFromGroup(groupName: String): String? {
        val cleaned = groupName
            .replace(Regex("""\b\d{2}[A-Za-z]{2,4}\d{3}\b"""), "")
            .replace(Regex("""\b(?:S[1-8]|CSE|B\.?Tech|[ABCD]|20\d{2}(?:-\d{2,4})?)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[-_|·:]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.takeIf { it.length >= 2 }
    }
}
