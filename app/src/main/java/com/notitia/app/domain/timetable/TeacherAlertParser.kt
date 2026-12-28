package com.notitia.app.domain.timetable

import com.notitia.app.domain.classifier.DueDateParser
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class TeacherMeetAlert(
    val title: String,
    val subjectLabel: String?,
    val facultyLabel: String?,
    val room: String?,
    val targetDate: LocalDate,
    val meetingTime: LocalTime?,
    val expiresAtMillis: Long
)

object TeacherAlertParser {

    private val callInVerbRegex = Regex(
        """\b(?:meet\s+(?:me|sir|ma'?am|mam|madam|miss|dr\.?|mr\.?|ms\.?|mrs\.?|[a-z]{2,16}\s+(?:sir|ma'?am|mam|madam|miss))|come\s+(?:and\s+)?(?:see|meet)\s+me|come\s+to\s+(?:my\s+cabin|cabin|staff\s*room|lab|[ASN]-?\d{3}[A-Da-d]?|\d+(?:st|nd|rd|th)?\s+floor\s+lab)|see\s+me|visit\s+me|approach\s+(?:me|us)|to\s+meet\s+me)\b""",
        RegexOption.IGNORE_CASE
    )

    private val optionalDoubtOrCollectRegex = Regex(
        """\b(?:if\s+you(?:'d)?\s+like\s+to|if\s+you\s+have\s+any\s+doubts|feel\s+free\s+to|you\s+(?:may|can)\s+(?:come|clarify|collect)|have\s+the\s+right\s+to)\b""",
        RegexOption.IGNORE_CASE
    )

    private val clockTimeRegex = Regex(
        """\b(\d{1,2}(?:[:.]\d{2})?\s*(?:am|pm))\b|\b(?:at|@|by|during)\s+(\d{1,2}[:.]\d{2})\b|\b(\d{1,2}[:.]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val namedFacultyRegex = Regex(
        """\b((?:Dr|Mr|Ms|Mrs|Prof)\.?\s+[A-Z][a-z]{2,16}(?:\s+[A-Z][a-z]{1,16})?)\b"""
    )

    private val floorLabRegex = Regex(
        """\b((?:1st|2nd|3rd|4th|ground|first|second|third)\s+floor\s+lab)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        text: String,
        groupName: String,
        sender: String,
        mappedSubjectCode: String?,
        selectedElective: ElectiveOption?,
        referenceTimestampMillis: Long,
        activeBatchId: String,
        userRollNumber: Int?,
        zoneId: ZoneId = ZoneId.systemDefault(),
        userRollCode: String? = null,
        userName: String? = null,
        forceMentionedYou: Boolean = false
    ): TeacherMeetAlert? {
        if (text.isBlank()) return null
        if (SemesterFilter.isOldSemesterOnly(text, groupName, mappedSubjectCode, selectedElective)) return null
        val nameOrTagMatched = RollNumberMatcher.matchesUserNameOrMention(text, userName) || forceMentionedYou
        if (!callInVerbRegex.containsMatchIn(text) && !nameOrTagMatched) return null

        val rollEval = RollNumberMatcher.evaluate(text, activeBatchId, userRollNumber, userRollCode)
        if (rollEval.isAttendanceChatter) return null
        if (optionalDoubtOrCollectRegex.containsMatchIn(text) && !rollEval.hasRollTargeting && !nameOrTagMatched) {
            return null
        }
        // Only treat as a personal teacher callout if it matches the user's roll, batch+roll, @name/name,
        // or WhatsApp explicitly flagged "Mentioned you" for this targeted message.
        val matchesPersonalTarget = (rollEval.matchesUser && (rollEval.hasRollTargeting || rollEval.hasBatchTargeting)) ||
            forceMentionedYou ||
            (nameOrTagMatched && !(rollEval.hasRollTargeting && !rollEval.matchesUser))
        if (!matchesPersonalTarget) return null
        if (!rollEval.hasRollTargeting && !nameOrTagMatched) {
            // Without roll targeting or name tag, require an explicit personal room/cabin call (not generic class notice)
            val isWholeClassRoomMove = RoomExtractor.extractRooms(text).isNotEmpty() &&
                !Regex("""\b(?:meet\s+me|my\s+cabin|cabin|asap)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            if (isWholeClassRoomMove || !rollEval.hasBatchTargeting) return null
        }

        val analysis = SubjectMatcher.analyze(text, mappedSubjectCode, selectedElective)
        val subjectCode = analysis.subjectCodes.firstOrNull()
        val subjectFromGroup = inferSubjectFromGroupName(groupName)
        val subjectLabel = when {
            subjectCode != null -> SubjectMatcher.shortSubjectNames[subjectCode] ?: subjectCode
            subjectFromGroup != null -> subjectFromGroup
            else -> mappedSubjectCode
        }

        val facultyLabel = namedFacultyRegex.find(text)?.groupValues?.get(1)?.trim()
            ?: sender.takeIf { it.isNotBlank() && !it.startsWith("+") && !it.equals(groupName, true) }

        val room = RoomExtractor.extractFirstRoom(text)
            ?: floorLabRegex.find(text)?.groupValues?.get(1)
            ?: if (Regex("""\bcabin\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) "Faculty Cabin" else null

        val dueDateParsed = DueDateParser.parse(text, referenceTimestampMillis, zoneId)
        val msgZdt = Instant.ofEpochMilli(referenceTimestampMillis).atZone(zoneId)
        val targetDate = dueDateParsed?.let {
            Instant.ofEpochMilli(it.dueAtMillis).atZone(zoneId).toLocalDate()
        } ?: msgZdt.toLocalDate()

        val meetingTime = extractClockTime(text)
        val expiresAtMillis = if (meetingTime != null) {
            targetDate.atTime(meetingTime).atZone(zoneId).plusHours(1).toInstant().toEpochMilli()
        } else {
            maxOf(
                referenceTimestampMillis + 4L * 3_600_000L,
                targetDate.atTime(18, 0).atZone(zoneId).toInstant().toEpochMilli()
            )
        }

        val who = listOfNotNull(facultyLabel, subjectLabel).distinct().joinToString(" · ")
            .ifBlank { groupName }
        val wherePart = room?.let { " in $it" } ?: ""
        val timePart = meetingTime?.let {
            " at ${it.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))}"
        } ?: if (Regex("""\basap\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) " ASAP" else ""

        val title = "Visit $who$wherePart$timePart"
        return TeacherMeetAlert(
            title = title,
            subjectLabel = subjectLabel,
            facultyLabel = facultyLabel,
            room = room,
            targetDate = targetDate,
            meetingTime = meetingTime,
            expiresAtMillis = expiresAtMillis
        )
    }

    private fun extractClockTime(text: String): LocalTime? {
        val m = clockTimeRegex.find(text) ?: return null
        val token = m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }
        return TimetableClockHelper.parseFlexibleClockTime(token)
    }

    private fun inferSubjectFromGroupName(groupName: String): String? {
        val cleaned = groupName
            .replace(Regex("""\b\d{2}[A-Za-z]{2,4}\d{3}\b"""), "")
            .replace(Regex("""\b(?:S[1-8]|CSE|B\.?Tech|[ABCD]|20\d{2}(?:-\d{2,4})?)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[-_|·:]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.takeIf { it.length >= 2 }
    }
}
