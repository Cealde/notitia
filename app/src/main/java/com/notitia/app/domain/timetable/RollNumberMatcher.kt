package com.notitia.app.domain.timetable

data class RollTarget(
    val batchId: String?,
    val rollNumber: Int
)

data class RollEvaluation(
    val targets: List<RollTarget>,
    val explicitBatches: Set<String>,
    val hasRollTargeting: Boolean,
    val hasBatchTargeting: Boolean,
    val isAttendanceChatter: Boolean,
    val matchesUser: Boolean
)

object RollNumberMatcher {

    private val batchDigitToId = mapOf(
        '0' to "A",
        '1' to "B",
        '2' to "C",
        '3' to "D"
    )

    private val idToBatchDigit = mapOf(
        "A" to '0',
        "B" to '1',
        "C" to '2',
        "D" to '3'
    )

    private val attendanceChatterRegex = Regex(
        """(?:\babsentees?\b\s*[:=-]|\bI\s+was\s+present\b|\bmarked\s+as\s+absent\b|\broll\s*(?:no\.?|nos?\.?|number)?\s*\d{1,3}\s+(?:is|was)?\s*present\b|\b\d{1,3}(?:\s*,\s*\d{1,3})+\s+(?:are\s+)?present\b|\b\d{1,3}\s+duty\s+leave\b|\b(?:duty|medical)\s+leave\b[^.\n]{0,20}\b\d{1,3}\b)""",
        RegexOption.IGNORE_CASE
    )

    private val amritaCse25IdRegex = Regex(
        """(?:am\.(?:sc|en)\.[ua]\d)?\s*cse\s*25([0-3]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val plain25IdRegex = Regex(
        """(?<![a-z0-9.])25([0-3]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    // Matches full Amrita IDs from OTHER courses (AIE, ECE, AID...) or OTHER admission years (24, 26, ...)
    private val amritaAnyStudentIdMaskRegex = Regex(
        """\b(?:am\.(?:sc|en)\.[ua]\d\s*)?([a-z]{2,5})\s*(\d{2})([0-3]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val foreignFiveDigitIdRegex = Regex(
        """\b(2[0-46-9])([0-3]\d{2})\b"""
    )

    private val explicitRollRangeRegex = Regex(
        """\b(?:roll\s*(?:no\.?|nos\.?|number|numbers)?|r\.?\s*no\.?|rollnumber|rollno|students?|those)\s*(?:[:#=-]\s*)?(?:from\s+)?([0-3]?\d{1,2})\s*(?:to|-|–)\s*([0-3]?\d{1,2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val bareRangeWithRollWordRegex = Regex(
        """\b([0-3]?\d{1,2})\s*(?:to|-|–)\s*([0-3]?\d{1,2})\b"""
    )

    private val explicitRollHeaderRegex = Regex(
        """\b(?:roll\s*(?:no\.?|nos\.?|number|numbers)?|r\.?\s*no\.?|rollnumber|rollno)\s*[:#=-]?\s*([0-3]?\d{1,2}(?:\s*\([^)\n]{1,24}\))?(?:\s*(?:,|&|\band\b|\s)\s*[0-3]?\d{1,2}(?:\s*\([^)\n]{1,24}\))?)*)""",
        RegexOption.IGNORE_CASE
    )

    private val commaRollListRegex = Regex(
        """(?<![:./-])\b([0-3]?\d{1,2}(?:\s*\([^)\n]{1,24}\))?(?:\s*,\s*[0-3]?\d{1,2}(?:\s*\([^)\n]{1,24}\))?)+)\b(?![:./-])"""
    )

    private val threeDigitActionRegex = Regex(
        """(?<!#)\b([0-3]\d{2})\b(?=\s*(?:\([^)\n]{1,24}\)\s*)?(?:to\s+)?(?:meet|come|report|head|submit|upload|absent|present|pls|please|asap))|\b(?:meet\s+me|come\s+to|asap)\b[^.#\n]{0,20}(?<!#)\b([0-3]\d{2})\b""",
        RegexOption.IGNORE_CASE
    )

    private val batchAfterRegex = Regex(
        """\b([ABCD])\s+batch(?:es)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val batchBeforeRegex = Regex(
        """\b(?:batch(?:es)?|cse)\s*[:=-]?\s*([ABCD](?:\s*(?:,|&|\band\b|/)\s*[ABCD])*)\b""",
        RegexOption.IGNORE_CASE
    )
    private val batchForRegex = Regex(
        """\b(?:for|only)\s+(?:cse\s*)?([ABCD](?:\s*(?:,|&|\band\b|/)\s*[ABCD])*)(?=\s*(?:batch(?:es)?|students|student|at\b|from\b|on\b|$|[.,\n]))""",
        RegexOption.IGNORE_CASE
    )
    private val batchBothAndRegex = Regex(
        """\bboth\s+([ABCD])\s+and\s+([ABCD])\s+batch(?:es)?\b|\b([ABCD])\s+and\s+([ABCD])\s+batch(?:es)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val allBatchesRegex = Regex(
        """\b(?:all\s+(?:cse\s+)?(?:batches|students)|everyone|every\s+student|entire\s+class)\b""",
        RegexOption.IGNORE_CASE
    )

    private val safeNonDateMaskPatterns = listOf(
        Regex("""\b\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\b""", RegexOption.IGNORE_CASE),
        Regex("""\b[ASN]-?\d{3}(?:[A-Da-d]|\s+[A-Da-d])?\b""", RegexOption.IGNORE_CASE),
        Regex("""\b\d{2}[A-Za-z]{2,4}\d{3}\b"""),
        Regex("""\+?\d[\d\s-]{7,}\d"""),
        Regex("""\b\d{1,4}\s*(?:words?|marks?|mins?|minutes?|hours?|hrs?|pm|am|mb|kb|gb)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:1st|2nd|3rd|4th|first|second|third|fourth)\s+floor\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:19|20)\d{2}\b""")
    )

    private val dateMaskRegex = Regex("""\b\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?\b""")

    fun formatThreeDigitCode(batchId: String, rollNumber: Int): String {
        val digit = idToBatchDigit[batchId.uppercase()] ?: '1'
        return "$digit${rollNumber.coerceIn(1, 99).toString().padStart(2, '0')}"
    }

    /**
     * Parses a user-entered roll string ("40", "140", "212", "am.sc.u4cse25140")
     * returning (optionalDetectedBatchId, twoDigitRollNumberInBatch).
     */
    fun normalizeUserRollInput(raw: String): Pair<String?, Int?> {
        val clean = raw.trim()
        if (clean.isEmpty()) return null to null
        amritaCse25IdRegex.find(clean)?.let { m ->
            parseTokenToBatchAndRoll(m.groupValues[1])?.let { return it }
        }
        plain25IdRegex.find(clean)?.let { m ->
            parseTokenToBatchAndRoll(m.groupValues[1])?.let { return it }
        }
        val digitsOnly = clean.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return null to null
        if (digitsOnly.length == 5 && digitsOnly.startsWith("25")) {
            parseTokenToBatchAndRoll(digitsOnly.substring(2))?.let { return it }
        }
        if (digitsOnly.length == 3 && digitsOnly[0] in batchDigitToId) {
            parseTokenToBatchAndRoll(digitsOnly)?.let { return it }
        }
        val simple = digitsOnly.toIntOrNull()?.takeIf { it in 1..99 }
        return null to simple
    }

    /**
     * Resolves personal batch letter ("A".."D") strictly from the user's entered 3-digit roll code
     * (e.g. "123" -> "B", 23; "212" -> "C", 12), completely independent of which timetable batch is open.
     */
    fun resolvePersonalBatchAndRoll(userRollCode: String?, fallbackRollNumber: Int?): Pair<String?, Int?> {
        val cleanCode = userRollCode?.trim().orEmpty()
        if (cleanCode.isNotBlank()) {
            val (parsedBatch, parsedRoll) = normalizeUserRollInput(cleanCode)
            return parsedBatch to (parsedRoll ?: fallbackRollNumber)
        }
        return null to fallbackRollNumber
    }

    fun matchesUserNameOrMention(text: String, userName: String?): Boolean {
        val cleanName = userName?.trim().orEmpty()
        if (cleanName.length < 3 || text.isBlank()) return false
        val firstToken = cleanName.split(Regex("""\s+""")).firstOrNull()?.trim().orEmpty()
        val fullEscaped = Regex.escape(cleanName)
        if (Regex("""(?<!\w)@$fullEscaped\b|\b$fullEscaped\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            return true
        }
        if (firstToken.length >= 3) {
            val firstEscaped = Regex.escape(firstToken)
            if (Regex("""(?<!\w)@$firstEscaped\b|\b$firstEscaped\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                return true
            }
        }
        return false
    }

    fun parseTokenToBatchAndRoll(token: String): Pair<String, Int>? {
        val clean = token.trim()
        if (clean.length == 3 && clean[0] in batchDigitToId && clean.all { it.isDigit() }) {
            val batch = batchDigitToId[clean[0]] ?: return null
            val roll = clean.substring(1).toIntOrNull() ?: return null
            if (roll in 1..99) return batch to roll
        }
        return null
    }

    fun extractExplicitBatches(text: String): Set<String> {
        if (text.isBlank()) return emptySet()
        val found = linkedSetOf<String>()
        batchBothAndRegex.findAll(text).forEach { m ->
            for (g in 1..4) {
                val v = m.groupValues[g].trim().uppercase()
                if (v in listOf("A", "B", "C", "D")) found.add(v)
            }
        }
        batchAfterRegex.findAll(text).forEach { m ->
            val v = m.groupValues[1].uppercase()
            if (v in listOf("A", "B", "C", "D")) found.add(v)
        }
        listOf(batchBeforeRegex, batchForRegex).forEach { rx ->
            rx.findAll(text).forEach { m ->
                Regex("""\b([ABCD])\b""", RegexOption.IGNORE_CASE).findAll(m.groupValues[1]).forEach { letter ->
                    found.add(letter.groupValues[1].uppercase())
                }
            }
        }
        return found
    }

    fun evaluate(
        text: String,
        activeBatchId: String,
        userRollNumber: Int?,
        userRollCode: String? = null
    ): RollEvaluation {
        if (text.isBlank()) {
            return RollEvaluation(emptyList(), emptySet(), false, false, false, true)
        }

        val isAttendance = attendanceChatterRegex.containsMatchIn(text)
        val explicitBatches = extractExplicitBatches(text)
        val hasAllBatchesOverride = allBatchesRegex.containsMatchIn(text)

        val targets = linkedSetOf<RollTarget>()
        var hasForeignFullIdTargets = false

        // 1a. Full Amrita IDs with branch + year validation (strictly CSE + year 25; ignore AIE25xxx / CSE26xxx)
        amritaAnyStudentIdMaskRegex.findAll(text).forEach { m ->
            val branch = m.groupValues[1].uppercase()
            val year = m.groupValues[2]
            val threeDigits = m.groupValues[3]
            if (branch == "CSE" && year == "25") {
                parseTokenToBatchAndRoll(threeDigits)?.let { (b, r) ->
                    targets.add(RollTarget(b, r))
                }
            } else {
                hasForeignFullIdTargets = true
            }
        }
        // 1b. Standalone 5-digit Amrita roll codes (e.g. 25132 matches; 26132/24132 marks foreign year)
        plain25IdRegex.findAll(text).forEach { m ->
            parseTokenToBatchAndRoll(m.groupValues[1])?.let { (b, r) ->
                targets.add(RollTarget(b, r))
            }
        }
        foreignFiveDigitIdRegex.findAll(text).forEach { m ->
            // Ignore obvious timestamps/years/pin fragments; treat 20-29 excl 25 + [0-3]xx as foreign year roll if roll context present
            hasForeignFullIdTargets = true
        }

        // Strip full/year student IDs and non-date noise BEFORE scanning roll ranges (so "roll no 1-5" isn't eaten as a date)
        var sanitized = amritaAnyStudentIdMaskRegex.replace(text) { " ".repeat(it.value.length) }
        sanitized = foreignFiveDigitIdRegex.replace(sanitized) { " ".repeat(it.value.length) }
        sanitized = plain25IdRegex.replace(sanitized) { " ".repeat(it.value.length) }
        for (rx in safeNonDateMaskPatterns) {
            sanitized = rx.replace(sanitized) { " ".repeat(it.value.length) }
        }

        // 2. Explicit roll ranges ("roll no 1-5", "roll no 2 to 10", "from roll 5-12", "102 to 110")
        val hasRollKeyword = Regex("""\b(?:roll|r\.?\s*no|rollnumber|rollno)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(sanitized)
        val rangeRegexes = if (hasRollKeyword) {
            listOf(explicitRollRangeRegex, bareRangeWithRollWordRegex)
        } else {
            listOf(explicitRollRangeRegex)
        }
        for (rx in rangeRegexes) {
            rx.findAll(sanitized).forEach { m ->
                val startStr = m.groupValues[1]
                val endStr = m.groupValues[2]
                expandRange(startStr, endStr, targets)
            }
        }
        // Blank consumed explicit ranges and remaining calendar dates before bare lists
        sanitized = explicitRollRangeRegex.replace(sanitized) { " ".repeat(it.value.length) }
        sanitized = dateMaskRegex.replace(sanitized) { " ".repeat(it.value.length) }

        // 3. Explicit "roll no: ..." lists
        explicitRollHeaderRegex.findAll(sanitized).forEach { m ->
            val segment = m.groupValues[1]
            parseRollListSegment(segment, targets)
        }

        // 4. Bare comma-separated roll lists when roll/action context exists (e.g. "1,7,8,10,18\nSubmit...")
        val hasActionOrRollCue = hasRollKeyword || Regex(
            """\b(?:submit|submission|meet|come|report|head|assign|marks|handle|missing|pending|record|journal|journal|absent|present|leetcode)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(text)
        if (hasActionOrRollCue) {
            commaRollListRegex.findAll(sanitized).forEach { m ->
                parseRollListSegment(m.groupValues[1], targets)
            }
        }

        // 5. Standalone 3-digit roll codes next to call-in / action cues (e.g. "110 to meet me ASAP", "132 meet me")
        threeDigitActionRegex.findAll(sanitized).forEach { m ->
            val tok = m.groupValues[1].ifBlank { m.groupValues[2] }
            parseTokenToBatchAndRoll(tok)?.let { (b, r) ->
                targets.add(RollTarget(b, r))
            }
        }

        if (isAttendance) {
            return RollEvaluation(
                targets = targets.toList(),
                explicitBatches = explicitBatches,
                hasRollTargeting = targets.isNotEmpty(),
                hasBatchTargeting = explicitBatches.isNotEmpty() && !hasAllBatchesOverride,
                isAttendanceChatter = true,
                matchesUser = false
            )
        }

        val targetList = targets.toList()
        val hasRollTargeting = targetList.isNotEmpty() || hasForeignFullIdTargets
        val hasBatchTargeting = explicitBatches.isNotEmpty() && !hasAllBatchesOverride

        val (codeBatch, effectiveRoll) = resolvePersonalBatchAndRoll(userRollCode, userRollNumber)
        val personalBatchId = codeBatch ?: if (userRollCode == null) activeBatchId.uppercase() else null
        val normalizedBatch = (personalBatchId ?: activeBatchId).uppercase()
        val matchesUser = when {
            hasRollTargeting -> {
                if (effectiveRoll == null || effectiveRoll !in 1..99 || targetList.isEmpty()) {
                    false
                } else {
                    targetList.any { t ->
                        val rollMatches = t.rollNumber == effectiveRoll
                        val batchMatches = when {
                            t.batchId != null -> personalBatchId != null && t.batchId.equals(personalBatchId, ignoreCase = true)
                            hasBatchTargeting -> normalizedBatch in explicitBatches
                            else -> true // Batch not mentioned -> assumes user's batch
                        }
                        rollMatches && batchMatches
                    }
                }
            }
            hasBatchTargeting -> activeBatchId.uppercase() in explicitBatches
            else -> true
        }

        return RollEvaluation(
            targets = targetList,
            explicitBatches = explicitBatches,
            hasRollTargeting = hasRollTargeting,
            hasBatchTargeting = hasBatchTargeting,
            isAttendanceChatter = false,
            matchesUser = matchesUser
        )
    }

    private fun expandRange(
        startStr: String,
        endStr: String,
        out: MutableSet<RollTarget>
    ) {
        val threeStart = parseTokenToBatchAndRoll(startStr)
        val threeEnd = parseTokenToBatchAndRoll(endStr)
        if (threeStart != null && threeEnd != null && threeStart.first == threeEnd.first) {
            val s = threeStart.second
            val e = threeEnd.second
            if (e >= s && (e - s) <= 99) {
                for (r in s..e) out.add(RollTarget(threeStart.first, r))
            }
            return
        }
        val s = startStr.toIntOrNull()
        val e = endStr.toIntOrNull()
        if (s != null && e != null && s in 1..99 && e in 1..99 && e >= s && (e - s) <= 99) {
            for (r in s..e) out.add(RollTarget(null, r))
        }
    }

    private fun parseRollListSegment(
        segment: String,
        out: MutableSet<RollTarget>
    ) {
        // Strip parenthetical names like "354(Shreeram)" before extracting digits
        val cleaned = segment.replace(Regex("""\([^)\n]{1,25}\)"""), " ")
        Regex("""\b([0-3]?\d{1,2})\b""").findAll(cleaned).forEach { m ->
            val raw = m.groupValues[1]
            val three = parseTokenToBatchAndRoll(raw)
            if (three != null) {
                out.add(RollTarget(three.first, three.second))
            } else {
                val n = raw.toIntOrNull()
                if (n != null && n in 1..99) {
                    out.add(RollTarget(null, n))
                }
            }
        }
    }
}
