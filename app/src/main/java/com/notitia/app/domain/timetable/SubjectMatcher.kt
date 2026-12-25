package com.notitia.app.domain.timetable

import kotlin.math.abs
import kotlin.math.min

data class SubjectAnalysis(
    val subjectCodes: List<String>,
    val matchedElectiveOptions: List<ElectiveOption>,
    val isOnlyUnselectedElective: Boolean
)

object SubjectMatcher {

    val subjectDisplayNames: Map<String, String> = linkedMapOf(
        "23MAT216" to "Probability and Random Processes",
        "23CSE211" to "Design and Analysis of Algorithms",
        "23CSE401" to "Fundamentals of Artificial Intelligence",
        "23CSE213" to "Computer Organization and Architecture",
        "23CSE214" to "Operating Systems (Theory & Lab)",
        "ADM" to "22ADM211 · Leadership Lessons from Ramayana",
        "23LSE211" to "Life Skills for Engineers II",
        "IAM" to "IAM",
        "ADVISORY" to "Advisory Hour",
        "FREE_ELECTIVE" to "Free Elective I"
    )

    val shortSubjectNames: Map<String, String> = mapOf(
        "23MAT216" to "Probability & RP",
        "23CSE211" to "DAA",
        "23CSE401" to "Fundamentals of AI",
        "23CSE213" to "COA",
        "23CSE214" to "Operating Systems",
        "23LSE211" to "Life Skills",
        "ADM" to "ADM Combined",
        "IAM" to "IAM",
        "TUTORIAL" to "Tutorial Hour",
        "ADVISORY" to "Advisory Hour",
        "FREE_ELECTIVE" to "Free Elective",
        "SELF_LEARNING" to "Self Learning",
        "HALL" to "Hall Session"
    )

    val subjectDefaultColors: Map<String, String> = mapOf(
        "23MAT216" to "#7ED932",
        "23CSE214" to "#F4A4E8",
        "23CSE211" to "#C7F0C7",
        "23CSE401" to "#F5B88C",
        "23CSE213" to "#EDE600",
        "23LSE211" to "#A3E4FA",
        "ADM" to "#2DF5F5",
        "IAM" to "#F56E6E",
        "TUTORIAL" to "#EBE87D",
        "ADVISORY" to "#EBE87D",
        "FREE_ELECTIVE" to "#667199",
        "SELF_LEARNING" to "#FAD8A0",
        "HALL" to "#7DD3C8"
    )

    fun isSlotLab(slot: com.notitia.app.data.local.TimetableSlotEntity): Boolean {
        if (slot.isBreak || slot.subjectCode == "SELF_LEARNING" || slot.subjectCode == "HALL") return false
        val titleLower = slot.title.lowercase()
        val roomLower = slot.room.lowercase()
        return titleLower.contains("lab") ||
            roomLower.contains("lab") ||
            roomLower.startsWith("s304") ||
            slot.span >= 2
    }

    fun isRegularTheorySubject(slot: com.notitia.app.data.local.TimetableSlotEntity): Boolean {
        if (slot.isBreak) return false
        if (slot.subjectCode in setOf("SELF_LEARNING", "TUTORIAL", "ADVISORY", "LB", "FREE", "HALL")) return false
        return !isSlotLab(slot)
    }

    fun detectTheoryOrLabHint(text: String): Boolean? {
        val swapMatch = Regex(
            """\b(?:lab(?:\s+sessions?)?|theory)\b[^.\n]{0,20}\b(?:is|are|will\s+be(?:\s+utilized\s+for)?|converted\s+to|changed\s+to)\s+(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (swapMatch != null) {
            val rhs = swapMatch.groupValues[1]
            val rhsHasTheory = Regex("""\btheory\b""", RegexOption.IGNORE_CASE).containsMatchIn(rhs)
            val rhsHasLab = Regex("""\blab\b""", RegexOption.IGNORE_CASE).containsMatchIn(rhs)
            if (rhsHasTheory && !rhsHasLab) return false
            if (rhsHasLab && !rhsHasTheory) return true
        }
        val hasTheory = Regex("""\btheory\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        val hasLab = Regex("""\blab\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
        return when {
            hasTheory && !hasLab -> false // isLab = false (Theory)
            hasLab && !hasTheory -> true  // isLab = true (Lab)
            else -> null
        }
    }

    val subjectAliases: Map<String, List<String>> = linkedMapOf(
        "23MAT216" to listOf(
            "23mat216", "mat216", "probability and random processes", "probability",
            "random processes", "prp", "prob", "stats", "statistics", "math", "maths", "sreeja", "anju", "asokan"
        ),
        "23CSE214" to listOf(
            "23cse214", "cse214", "operating systems", "operating system", "os lab",
            "os theory", "ost", "os", "deepthi", "vinitha", "panicker", "lekha"
        ),
        "23CSE211" to listOf(
            "23cse211", "cse211", "design and analysis of algorithms", "data structures",
            "algorithms", "algorithm", "algo", "algos", "daa", "dsa", "remya", "indulekha", "vidya", "vijayan"
        ),
        "23CSE401" to listOf(
            "23cse401", "cse401", "fundamentals of artificial intelligence",
            "fundamentals of ai", "artificial intelligence", "fai", "ai", "geethu", "akshara", "byju"
        ),
        "23CSE213" to listOf(
            "23cse213", "cse213", "computer organization and architecture",
            "computer organization", "comp org", "architecture", "arch", "coa", "co", "ca", "sethulekshmi", "akhila", "sreenivas"
        ),
        "23LSE211" to listOf(
            "23lse211", "lse211", "life skills for engineers", "life skills", "lse", "cir",
            "soft skills", "soft skill", "soft", "verbal skills", "verbal", "verb",
            "aptitude skills", "aptitude", "apti", "apt", "code hr", "code hour",
            "coding hr", "coding hour", "coding", "sreelekshmy", "gayathri", "anjana", "divya"
        ),
        "IAM" to listOf("iam"),
        "ADM" to listOf(
            "22adm211", "adm211", "adm", "leadership lessons from ramayana",
            "leadership", "ramayana", "combined"
        ),
        "TUTORIAL" to listOf("tutorial hour", "tutorial", "tut"),
        "ADVISORY" to listOf("advisory hour", "advisory", "adv"),
        "FREE_ELECTIVE" to listOf("free elective", "elective", "fe"),
        "SELF_LEARNING" to listOf("self learning", "self study", "sl")
    )

    // Canonical keywords >= 4 chars used for half-word prefix & nearest-subject matching
    private val coreSubjectKeywords: Map<String, List<String>> = mapOf(
        "23MAT216" to listOf("probability", "random", "processes", "statistics", "sreeja", "asokan"),
        "23CSE214" to listOf("operating", "systems", "deepthi", "vinitha", "panicker", "lekha"),
        "23CSE211" to listOf("algorithms", "algorithm", "design", "analysis", "structures", "remya", "indulekha", "vidya", "vijayan"),
        "23CSE401" to listOf("artificial", "intelligence", "fundamentals", "geethu", "akshara", "byju"),
        "23CSE213" to listOf("computer", "organization", "architecture", "sethulekshmi", "akhila", "sreenivas"),
        "23LSE211" to listOf("aptitude", "verbal", "skills", "coding", "sreelekshmy", "gayathri", "anjana", "divya"),
        "ADM" to listOf("leadership", "ramayana"),
        "ADVISORY" to listOf("advisory")
    )

    private val electiveKeywords: Map<String, List<String>> = mapOf(
        "23HUM242" to listOf("bhagavad", "gita", "geeta", "ruphiny"),
        "23SAN230" to listOf("sanskrit", "midhun"),
        "23MAL230" to listOf("malayalam", "madhavan", "raju"),
        "23ENG232_S103" to listOf("literature", "english", "insights", "shilpa"),
        "23ENG232_N311D" to listOf("literature", "english", "insights", "gopika"),
        "24ENG242" to listOf("regional", "stories", "translation", "indu"),
        "23ENG230" to listOf("business", "communication", "aswathy")
    )

    private val ignoredCommonWords = setOf(
        "this", "that", "with", "from", "have", "will", "been", "were", "what", "when", "where",
        "class", "classes", "hour", "hours", "period", "periods", "today", "tomorrow", "tmrw",
        "cancel", "canceled", "cancelled", "postponed", "rescheduled", "holiday", "holidays",
        "submit", "submission", "assignment", "assignments", "homework", "labsheet", "tutorial",
        "report", "record", "please", "kindly", "lecture", "lectures", "there", "next", "coming",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "timetable", "schedule", "extension", "extended", "deadline", "reminder", "gentle",
        "friendly", "upload", "canvas", "classroom", "moodle", "teams", "absent", "leave", "sick",
        "taking", "held", "still", "working", "about", "everyone", "students", "group"
    )

    private val compiledCoreAliases: List<Pair<String, Regex>> = subjectAliases.flatMap { (code, aliases) ->
        aliases.sortedByDescending { it.length }.map { alias ->
            code to Regex("""\b${Regex.escape(alias)}\b""", RegexOption.IGNORE_CASE)
        }
    }

    private val compiledElectiveAliases: List<Pair<ElectiveOption, Regex>> = ElectiveCatalog.options.flatMap { opt ->
        opt.slangAliases.sortedByDescending { it.length }.map { alias ->
            opt to Regex("""\b${Regex.escape(alias)}\b""", RegexOption.IGNORE_CASE)
        }
    }

    fun analyze(
        text: String,
        mappedSubjectCode: String? = null,
        selectedElective: ElectiveOption? = null
    ): SubjectAnalysis {
        val normalized = normalizeSlangText(text)
        val matchedCore = linkedSetOf<String>()
        val matchedElectives = linkedSetOf<ElectiveOption>()

        // 1. Exact alias matching for core subjects & electives
        for ((subjectCode, regex) in compiledCoreAliases) {
            if (regex.containsMatchIn(normalized)) {
                matchedCore.add(subjectCode)
            }
        }
        for ((opt, regex) in compiledElectiveAliases) {
            if (regex.containsMatchIn(normalized)) {
                matchedElectives.add(opt)
            }
        }

        // 2. Half-word / prefix / typo nearest-subject matching (also catches additional electives in multi-elective texts)
        val genericSlotCodes = setOf("TUTORIAL", "FREE_ELECTIVE", "SELF_LEARNING")
        val hasPrimaryAcademicMatch = matchedCore.any { it !in genericSlotCodes } || matchedElectives.isNotEmpty()
        if (!hasPrimaryAcademicMatch || matchedElectives.isNotEmpty()) {
            val tokens = normalized.lowercase()
                .replace(Regex("""[^a-z0-9\s]"""), " ")
                .split(Regex("""\s+"""))
                .filter { it.length >= 4 && it !in ignoredCommonWords }

            var bestCore: Pair<String, Double>? = null
            val matchedPrefixElectives = linkedSetOf<ElectiveOption>()

            for (token in tokens) {
                if (!hasPrimaryAcademicMatch) {
                    for ((code, keywords) in coreSubjectKeywords) {
                        val s = scoreTokenAgainstKeywords(token, keywords)
                        if (s > 0.0 && (bestCore == null || s > bestCore.second)) {
                            bestCore = code to s
                        }
                    }
                }
                var bestTokenElective: Pair<ElectiveOption, Double>? = null
                for ((optId, keywords) in electiveKeywords) {
                    val s = scoreTokenAgainstKeywords(token, keywords)
                    val opt = ElectiveCatalog.findById(optId)
                    if (s > 0.0 && opt != null && (bestTokenElective == null || s > bestTokenElective.second)) {
                        bestTokenElective = opt to s
                    }
                }
                bestTokenElective?.let { matchedPrefixElectives.add(it.first) }
            }

            if (!hasPrimaryAcademicMatch && bestCore != null && (matchedPrefixElectives.isEmpty() || bestCore.second >= 6.5)) {
                matchedCore.add(bestCore.first)
            } else if (matchedPrefixElectives.isNotEmpty()) {
                matchedElectives.addAll(matchedPrefixElectives)
            }
        }

        val hasNonElectiveCore = matchedCore.any { it != "FREE_ELECTIVE" }
        val isOnlyUnselectedElective = if (selectedElective != null && matchedElectives.isNotEmpty() && !hasNonElectiveCore) {
            matchedElectives.none {
                it.id == selectedElective.id || it.code.equals(selectedElective.code, ignoreCase = true)
            }
        } else {
            false
        }

        val finalSubjects = linkedSetOf<String>()
        finalSubjects.addAll(matchedCore.filter { it !in genericSlotCodes })
        if (matchedElectives.isNotEmpty() && !isOnlyUnselectedElective) {
            finalSubjects.add("FREE_ELECTIVE")
        }
        finalSubjects.addAll(matchedCore.filter { it in genericSlotCodes })

        if (finalSubjects.isEmpty() && !isOnlyUnselectedElective && !mappedSubjectCode.isNullOrBlank()) {
            finalSubjects.add(mappedSubjectCode)
        }

        return SubjectAnalysis(
            subjectCodes = finalSubjects.toList(),
            matchedElectiveOptions = matchedElectives.toList(),
            isOnlyUnselectedElective = isOnlyUnselectedElective
        )
    }

    fun extractSubjects(
        text: String,
        mappedSubjectCode: String? = null,
        selectedElective: ElectiveOption? = null
    ): List<String> = analyze(text, mappedSubjectCode, selectedElective).subjectCodes

    private fun scoreTokenAgainstKeywords(token: String, keywords: List<String>): Double {
        var best = 0.0
        for (kw in keywords) {
            if (kw == token) {
                best = maxOf(best, 10.0)
            } else if (kw.startsWith(token) && token.length >= 4) {
                // Half-word prefix match (e.g. "literat" -> "literature", "probab" -> "probability")
                best = maxOf(best, 5.0 + (token.length.toDouble() / kw.length.toDouble()) * 4.0)
            } else if (abs(kw.length - token.length) <= 1 && token.length >= 5 && levenshtein(token, kw) <= 1) {
                best = maxOf(best, 6.5)
            }
        }
        return best
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) {
                    prev
                } else {
                    1 + min(prev, min(dp[j], dp[j - 1]))
                }
                prev = temp
            }
        }
        return dp[b.length]
    }

    private fun normalizeSlangText(text: String): String {
        return text
            .replace('-', ' ')
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
