package com.notitia.app

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.data.local.MessageEntity
import com.notitia.app.domain.classifier.RuleBasedMessageClassifier
import com.notitia.app.domain.ingestion.QuestionAnswerCorrelator
import com.notitia.app.domain.timetable.BringItemParser
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.timetable.SubjectMatcher
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class SyntheticNineThousandDiagnosticTest {

    private data class SynMsg(
        val sender: String,
        val text: String,
        val b2bId: Int?,
        val timestamp: Long
    )

    private fun parseFile(path: String): List<SynMsg> {
        val file = File(path)
        if (!file.exists()) return emptyList()
        val hdr = Regex("""^(\d{1,2})/(\d{1,2})/(\d{2,4}),\s+(\d{1,2}):(\d{2})(?:[\s\u202f\u00a0]*([APap][Mm]))?\s*-\s*([^:\n]+):\s*(.*)$""")
        val zone = ZoneId.systemDefault()
        val out = mutableListOf<SynMsg>()
        var inB2b = false
        var b2bCounter = 0
        var activeB2b: Int? = null
        file.forEachLine(Charsets.UTF_8) { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed == "[B2B] {") {
                inB2b = true
                b2bCounter++
                activeB2b = b2bCounter
                return@forEachLine
            }
            if (trimmed == "}" && inB2b) {
                inB2b = false
                activeB2b = null
                return@forEachLine
            }
            val m = hdr.matchEntire(rawLine)
            if (m != null) {
                val month = m.groupValues[1].toInt()
                val day = m.groupValues[2].toInt()
                val yrRaw = m.groupValues[3].toInt()
                val year = if (yrRaw < 100) 2000 + yrRaw else yrRaw
                var hour = m.groupValues[4].toInt()
                val min = m.groupValues[5].toInt()
                val ampm = m.groupValues[6].uppercase()
                if (ampm == "PM" && hour < 12) hour += 12
                if (ampm == "AM" && hour == 12) hour = 0
                val ts = runCatching {
                    ZonedDateTime.of(year, month, day, hour, min, 0, 0, zone).toInstant().toEpochMilli()
                }.getOrDefault(1767580800000L)
                out.add(SynMsg(m.groupValues[7].trim(), m.groupValues[8].trim(), activeB2b, ts))
            } else if (out.isNotEmpty()) {
                val last = out.removeAt(out.lastIndex)
                out.add(last.copy(text = "${last.text}\n$rawLine"))
            }
        }
        return out
    }

    private fun normalize(text: String): String {
        var s = text.replace('\n', ' ')
        s = Regex("""\b\d{1,2}:\d{2}(?:-\d{1,2}:\d{2})?(?:\s*[ap]m)?\b""", RegexOption.IGNORE_CASE).replace(s, "<TIME>")
        s = Regex("""\b[1-9](?:st|nd|rd|th)\s*(?:hr|hrs|hour|hours|period)\b""", RegexOption.IGNORE_CASE).replace(s, "<HR>")
        s = Regex("""\b(?:Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)\b""", RegexOption.IGNORE_CASE).replace(s, "<DAY>")
        s = Regex("""\b(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*\s+\d{1,2}\b""", RegexOption.IGNORE_CASE).replace(s, "<DATE>")
        s = Regex("""\b[ASN]-?\d{3}[A-D]?(?:\s*A&C)?\b""", RegexOption.IGNORE_CASE).replace(s, "<ROOM>")
        s = Regex("""\b(?:23|22|24)[A-Z]{3}\d{3}\b""").replace(s, "<CODE>")
        s = Regex("""\b\d+(?:\s*,\s*\d+)+\b""").replace(s, "<ROLLS>")
        s = Regex("""\b\d+\b""").replace(s, "<N>")
        return s.take(100)
    }

    @Test
    fun `diagnostic run over synthetic 9000 messages`() {
        val path = """c:\Users\msi41\Downloads\synthetic_9000_messages.txt"""
        val msgs = parseFile(path)
        if (msgs.isEmpty()) return // Skip if file not present on another machine

        val classifier = RuleBasedMessageClassifier()
        val byCat = mutableMapOf<MessageCategory, Int>()
        val samplesByCat = mutableMapOf<MessageCategory, MutableMap<String, Int>>()
        var bringCount = 0
        var attendanceFiltered = 0
        var qaCorrelated = 0

        val b2bGroups = msgs.filter { it.b2bId != null }.groupBy { it.b2bId!! }
        for ((_, group) in b2bGroups) {
            val recent = mutableListOf<MessageEntity>()
            group.forEachIndexed { idx, sm ->
                val cls = classifier.classify(sm.text, sm.timestamp)
                if (cls.category == MessageCategory.OTHER) {
                    val qa = QuestionAnswerCorrelator.correlate(recent.asReversed(), sm.text, sm.timestamp, classifier)
                    if (qa != null) qaCorrelated++
                }
                recent.add(
                    MessageEntity(
                        id = idx.toLong() + 1,
                        groupName = "S4 CSE B",
                        sender = sm.sender,
                        text = sm.text,
                        timestamp = sm.timestamp,
                        category = cls.category,
                        dedupHash = "h_${sm.b2bId}_$idx"
                    )
                )
            }
        }

        val auditLines = mutableListOf<String>()
        for (m in msgs) {
            val roll = RollNumberMatcher.evaluate(m.text, "B", 32, "132")
            if (roll.isAttendanceChatter) {
                attendanceFiltered++
                continue
            }
            val cls = classifier.classify(m.text, m.timestamp)
            val bring = BringItemParser.parse(m.text, "S4 CSE B", null, null, m.timestamp)
            if (bring != null && cls.category == MessageCategory.OTHER) bringCount++
            byCat[cls.category] = (byCat[cls.category] ?: 0) + 1
            val bucket = samplesByCat.getOrPut(cls.category) { mutableMapOf() }
            val key = normalize(m.text)
            bucket[key] = (bucket[key] ?: 0) + 1
        }

        auditLines.add("TOTAL=${msgs.size} B2B_BLOCKS=${b2bGroups.size} ATTENDANCE_FILTERED=$attendanceFiltered BRING_ONLY=$bringCount QA_CORRELATED_IN_B2B=$qaCorrelated")
        auditLines.add("CATEGORY COUNTS:")
        byCat.entries.sortedByDescending { it.value }.forEach { (cat, cnt) ->
            auditLines.add("  $cat: $cnt")
        }
        for (cat in MessageCategory.entries) {
            val bucket = samplesByCat[cat] ?: continue
            auditLines.add("\n=== $cat (top 25 templates, ${bucket.size} unique) ===")
            bucket.entries.sortedByDescending { it.value }.take(25).forEach { (tpl, cnt) ->
                auditLines.add("  ${cnt}x | $tpl")
            }
        }

        val outFile = File("""C:\Users\msi41\.gemini\antigravity\brain\c2760b10-1aa7-4f42-a534-d7896335f85c\scratch\syn9k_audit.txt""")
        outFile.parentFile.mkdirs()
        outFile.writeText(auditLines.joinToString("\n"), Charsets.UTF_8)
        assertTrue(msgs.size == 9000)
    }
}
