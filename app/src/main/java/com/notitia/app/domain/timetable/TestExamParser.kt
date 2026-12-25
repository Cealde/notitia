package com.notitia.app.domain.timetable

import com.notitia.app.domain.classifier.DueDateParser
import com.notitia.app.domain.classifier.ParsedDueDate
import java.time.ZoneId

data class ParsedTestExamInfo(
    val calendarTitle: String,
    val dueDateText: String?,
    val dueAtMillis: Long?
)

object TestExamParser {

    private val interimKeywordRegex = Regex("""\binterim(?:\s+(?:test|exam))?\b""", RegexOption.IGNORE_CASE)
    private val labExamKeywordRegex = Regex("""\b(?:final\s+)?lab\s+exam(?:ination)?\b""", RegexOption.IGNORE_CASE)
    private val midtermKeywordRegex = Regex("""\bmid-?(?:term|sem)(?:\s+exam)?\b""", RegexOption.IGNORE_CASE)
    private val endSemKeywordRegex = Regex("""\bend-?\s*sem(?:\s+exam)?\b""", RegexOption.IGNORE_CASE)
    private val vivaKeywordRegex = Regex("""\bviva\b""", RegexOption.IGNORE_CASE)
    private val classTestKeywordRegex = Regex("""\bclass\s+test(?:\s*[123])?\b|\btest(?:\s+paper)?\b""", RegexOption.IGNORE_CASE)

    fun parse(
        text: String,
        groupName: String,
        mappedSubjectCode: String?,
        selectedElective: ElectiveOption?,
        activeBatchId: String,
        referenceTimestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedTestExamInfo {
        val batchSpecificDue = parseBatchSpecificDate(text, activeBatchId, referenceTimestampMillis, zoneId)
            ?: DueDateParser.parse(text, referenceTimestampMillis, zoneId)

        val subjectLabel = resolveSubjectLabel(text, groupName, mappedSubjectCode, selectedElective)
        val kindLabel = when {
            interimKeywordRegex.containsMatchIn(text) -> "Interim"
            labExamKeywordRegex.containsMatchIn(text) -> "Lab Exam"
            midtermKeywordRegex.containsMatchIn(text) -> "Midterm Exam"
            endSemKeywordRegex.containsMatchIn(text) -> "End Sem Exam"
            vivaKeywordRegex.containsMatchIn(text) -> "Viva"
            classTestKeywordRegex.containsMatchIn(text) -> "Test"
            else -> "Test"
        }

        val calendarTitle = if (!subjectLabel.isNullOrBlank()) {
            "$subjectLabel $kindLabel"
        } else {
            kindLabel
        }

        return ParsedTestExamInfo(
            calendarTitle = calendarTitle,
            dueDateText = batchSpecificDue?.displayText,
            dueAtMillis = batchSpecificDue?.dueAtMillis
        )
    }

    private fun parseBatchSpecificDate(
        text: String,
        activeBatchId: String,
        referenceTimestampMillis: Long,
        zoneId: ZoneId
    ): ParsedDueDate? {
        val normalizedBatch = activeBatchId.uppercase()
        val segments = text.split(Regex("""[\r\n]+|(?<=\b[ABCD])\s+and\s+(?=[a-z0-9]+\s+\d)""", RegexOption.IGNORE_CASE))
        // Check line-by-line or " ... for CSE B and D" segments containing explicit batches
        val batchTaggedLines = text.split(Regex("""[\r\n]+""")).map { it.trim() }.filter { it.isNotBlank() }
        for (line in batchTaggedLines) {
            val batches = RollNumberMatcher.extractExplicitBatches(line)
            if (batches.isNotEmpty() && normalizedBatch in batches) {
                DueDateParser.parse(line, referenceTimestampMillis, zoneId)?.let { return it }
            }
        }
        // Check inline "October 13th for CSE A and CSE C and October 16th for CSE B and CSE D"
        val inlineChunks = text.split(Regex("""\band\s+(?=(?:[a-z]+\s+\d{1,2}|\d{1,2}[/-]\d{1,2}))""", RegexOption.IGNORE_CASE))
        for (chunk in inlineChunks) {
            val batches = RollNumberMatcher.extractExplicitBatches(chunk)
            if (batches.isNotEmpty() && normalizedBatch in batches) {
                DueDateParser.parse(chunk, referenceTimestampMillis, zoneId)?.let { return it }
            }
        }
        return null
    }

    private fun resolveSubjectLabel(
        text: String,
        groupName: String,
        mappedSubjectCode: String?,
        selectedElective: ElectiveOption?
    ): String? {
        val analysis = SubjectMatcher.analyze(text, mappedSubjectCode, selectedElective)
        val matchedCode = analysis.subjectCodes.firstOrNull()
        val groupAnalysis = if (matchedCode == null) {
            SubjectMatcher.analyze(groupName, mappedSubjectCode, selectedElective)
        } else {
            null
        }
        val code = matchedCode ?: groupAnalysis?.subjectCodes?.firstOrNull()
        val matchedElective = analysis.matchedElectiveOptions.firstOrNull()
            ?: groupAnalysis?.matchedElectiveOptions?.firstOrNull()
            ?: if (code == "FREE_ELECTIVE") selectedElective else null

        if (matchedElective != null) return matchedElective.shortTitle

        return when (code) {
            "23CSE214" -> "Operating Systems"
            "23CSE401" -> "Fundamentals of AI"
            "23MAT216" -> "Probability"
            "23CSE211" -> if (Regex("""\bdsa\b""", RegexOption.IGNORE_CASE).containsMatchIn("$groupName $text")) "DSA" else "DAA"
            "23CSE213" -> "COA"
            "23LSE211" -> "Life Skills"
            "ADM" -> "Ramayana"
            "IAM" -> "IAM"
            else -> null
        }
    }
}
