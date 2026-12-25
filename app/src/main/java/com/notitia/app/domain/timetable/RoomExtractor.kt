package com.notitia.app.domain.timetable

object RoomExtractor {

    // Matches building-prefixed room codes such as S304, S304B, A207A, A207B, A201C, N101, S-102, A307 A&C, S309 A
    private val campusRoomRegex = Regex(
        """(?<![A-Za-z0-9])([ASN]-?\d{3}(?:-[A-Da-d]|\s+[A-Da-d]\s*&\s*[A-Da-d]|\s+[A-Da-d](?![A-Za-z])|[A-Da-d](?![A-Za-z0-9]))?)(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    // Matches campus auditorium/hall names such as "Amriteswari Hall", "Acharya Hall", "Amba Seminar Hall"
    private val knownHallRegex = Regex(
        """\b((?:amrit(?:h)?esh?war[iy]|ach(?:a)?rya|amba(?:\s+seminar)?|sudhamani|vyasa|main|ground\s+floor|first\s+floor)\s+(?:hall|auditorium|seminar\s+hall|lab)|amrit(?:h)?esh?war[iy]|auditorium)\b""",
        RegexOption.IGNORE_CASE
    )

    private val genericCapitalizedHallRegex = Regex(
        """\b(?:at|in|to|into|hall\s*[:=-]?)\s+([A-Z][a-z]{2,18}(?:\s+[A-Z][a-z]{2,15})?\s+(?:[Hh]all|[Aa]uditorium))\b"""
    )

    // Matches contextual numeric or named room declarations such as "Classroom: 304", "Room no 201", "Tejus Lab"
    private val contextualRoomRegex = Regex(
        """\b(?:class\s*room|room(?:\s*no\.?)?|hall)\s*[:#=-]?\s*([A-Za-z]?-?\d{3}(?:[A-Za-z])?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val namedLabRoomRegex = Regex(
        """\b(?:A202\s+)?Tejus\s+Lab\b""",
        RegexOption.IGNORE_CASE
    )

    private val courseCodeTokenRegex = Regex(
        """\b\d{2}[A-Za-z]{2,4}\d{3}\b"""
    )

    private val threeDigitsRegex = Regex("""(\d{3})""")

    fun extractHallName(text: String): String? {
        if (text.isBlank()) return null
        knownHallRegex.find(text)?.let { m ->
            return normalizeHallTitle(m.groupValues[1])
        }
        genericCapitalizedHallRegex.find(text)?.let { m ->
            val candidate = m.groupValues[1].trim()
            if (!candidate.equals("Exam Hall", ignoreCase = true) &&
                !candidate.equals("The Hall", ignoreCase = true)
            ) {
                return normalizeHallTitle(candidate)
            }
        }
        return null
    }

    fun normalizeHallTitle(raw: String): String {
        val compact = raw.trim().replace(Regex("""\s+"""), " ")
        val lower = compact.lowercase()
        return when {
            lower.startsWith("achrya") || lower.startsWith("acharya") -> "Acharya Hall"
            lower.startsWith("amriteswar") || lower.startsWith("amritheswar") || lower.startsWith("amriteshwar") ->
                "Amriteswari Hall"
            lower.startsWith("amba") -> if (lower.contains("seminar")) "Amba Seminar Hall" else "Amba Hall"
            else -> compact.split(' ').joinToString(" ") { w ->
                w.replaceFirstChar { ch -> ch.uppercaseChar() }
            }
        }
    }

    fun extractRooms(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val courseRanges = courseCodeTokenRegex.findAll(text).map { it.range }.toList()
        val found = linkedSetOf<String>()

        namedLabRoomRegex.findAll(text).forEach {
            found.add("A202 Tejus Lab")
        }

        campusRoomRegex.findAll(text).forEach { m ->
            val overlapsCourse = courseRanges.any { cr ->
                m.range.first <= cr.last && m.range.last >= cr.first
            }
            if (!overlapsCourse) {
                val normalized = normalizeRoomToken(m.groupValues[1])
                if (normalized.isNotBlank() && found.none { it.startsWith(normalized, ignoreCase = true) }) {
                    found.add(normalized)
                }
            }
        }

        if (found.isEmpty()) {
            contextualRoomRegex.findAll(text).forEach { m ->
                val raw = m.groupValues[1].trim()
                if (raw.isNotBlank()) {
                    found.add(normalizeRoomToken(raw))
                }
            }
        }

        extractHallName(text)?.let { hall ->
            if (found.none { it.equals(hall, ignoreCase = true) }) {
                found.add(hall)
            }
        }

        return found.toList()
    }

    fun extractFirstRoom(text: String): String? = extractRooms(text).firstOrNull()

    fun normalizeRoomToken(raw: String): String {
        val compact = raw.trim().replace(Regex("""\s+"""), " ")
        if (compact.isBlank()) return ""
        val firstChar = compact.first().uppercaseChar()
        val rest = compact.substring(1)
        return firstChar + rest.uppercase()
    }

    fun floorNumber(room: String): Int? {
        val match = threeDigitsRegex.find(room) ?: return null
        return match.groupValues[1].firstOrNull()?.digitToIntOrNull()
    }

    fun formatFloorLabel(floor: Int): String = when (floor) {
        0 -> "Ground floor"
        1 -> "1st floor"
        2 -> "2nd floor"
        3 -> "3rd floor"
        else -> "${floor}th floor"
    }

    fun formatGuidanceText(room: String): String? {
        val trimmed = room.trim()
        if (trimmed.isBlank()) return null
        val floor = floorNumber(trimmed)
        return if (floor != null) {
            "Head to $trimmed, on the ${formatFloorLabel(floor)}"
        } else {
            "Head to $trimmed"
        }
    }
}
