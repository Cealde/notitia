package com.notitia.app.domain.timetable

/**
 * Filters out old-semester subjects and teachers that are NOT in the current S4 CSE curriculum
 * or timetables (A/B/C/D).
 */
object SemesterFilter {

    private val oldSubjectRegex = Regex(
        """\b(?:23mat116|mat116|discrete\s+math(?:ematics|s)?|23mat206|mat206|optimization\s+techniques|23cse203|cse203|23cse212|cse212|principles\s+of\s+functional\s+languages|functional\s+languages|maom|mastery\s+over\s+mind|reflective\s+journals?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val oldTeacherRegex = Regex(
        """\b(?:sreedeep|bintu(?:\s+syam)?|agaja|parvathy\s+jayaram|bindhya|siji\s+rani|navajyoth(?:\s+prasad)?)\b""",
        RegexOption.IGNORE_CASE
    )

    fun hasOldSemesterReference(text: String, groupName: String = ""): Boolean {
        val combined = "$groupName\n$text"
        return oldSubjectRegex.containsMatchIn(combined) || oldTeacherRegex.containsMatchIn(combined)
    }

    /**
     * Returns true when a message or group explicitly belongs to a past-semester subject or
     * old faculty member AND does not reference any current S4 CSE subject/faculty/general class event.
     */
    fun isOldSemesterOnly(
        text: String,
        groupName: String = "",
        mappedSubjectCode: String? = null,
        selectedElective: ElectiveOption? = null
    ): Boolean {
        if (!mappedSubjectCode.isNullOrBlank()) {
            // User explicitly mapped this watched group to an S4 subject -> allow it
            return false
        }
        val groupHasOld = oldSubjectRegex.containsMatchIn(groupName) || oldTeacherRegex.containsMatchIn(groupName)
        val textHasOld = oldSubjectRegex.containsMatchIn(text) || oldTeacherRegex.containsMatchIn(text)
        if (!groupHasOld && !textHasOld) return false

        // If the group name itself is unambiguously an old subject group (and doesn't mention any S4 subject),
        // ignore messages inside that stale group.
        val groupHasCurrent = SubjectMatcher.analyze(groupName, null, selectedElective).subjectCodes.isNotEmpty()
        if (groupHasOld && !groupHasCurrent) return true

        val textHasCurrent = SubjectMatcher.analyze(text, null, selectedElective).subjectCodes.isNotEmpty()
        // Note: "DSA" appears in both old 23CSE203 and current 23CSE211, so if old code 23CSE203 or old teacher appears
        // without another S4 indicator, treat as old semester.
        if (Regex("""\b23cse203\b""", RegexOption.IGNORE_CASE).containsMatchIn("$groupName $text")) {
            return true
        }
        return !textHasCurrent
    }
}
