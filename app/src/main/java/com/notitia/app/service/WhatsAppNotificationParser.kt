package com.notitia.app.service

data class RawStyleMessage(
    val sender: String?,
    val text: String?,
    val timestamp: Long
)

data class RawNotificationPayload(
    val packageName: String,
    val flags: Int,
    val postTime: Long,
    val isGroupConversationExtra: Boolean? = null,
    val messagingStyleConversationTitle: String? = null,
    val messagingStyleIsGroup: Boolean? = null,
    val messagingStyleMessages: List<RawStyleMessage> = emptyList(),
    val extraConversationTitle: String? = null,
    val extraHiddenConversationTitle: String? = null,
    val extraTitle: String? = null,
    val extraText: String? = null,
    val extraBigText: String? = null,
    val extraSubText: String? = null,
    val extraTextLines: List<String> = emptyList()
)

data class ParsedWhatsAppMessage(
    val sender: String,
    val text: String,
    val timestamp: Long
)

data class ParsedWhatsAppNotification(
    val groupName: String,
    val messages: List<ParsedWhatsAppMessage>
)

object WhatsAppNotificationParser {

    val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    private const val FLAG_GROUP_SUMMARY = 0x00000200 // Notification.FLAG_GROUP_SUMMARY

    private val invisibleCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]""")
    private val unreadCountSuffixRegex = Regex("""\s*\(\d+\s+(?:new\s+)?messages?\)$""", RegexOption.IGNORE_CASE)
    private val senderAtGroupRegex = Regex("""^(.+?)\s+@\s+(.+)$""")
    private val senderColonTextRegex = Regex("""^([^:\n]{1,48}):\s+(.+)$""", RegexOption.DOT_MATCHES_ALL)

    private val ignoredSystemTexts = setOf(
        "checking for new messages",
        "this message was deleted",
        "you deleted this message",
        "backing up messages",
        "waiting for this message"
    )

    fun parse(
        payload: RawNotificationPayload,
        knownGroupNames: Set<String> = emptySet()
    ): ParsedWhatsAppNotification? {
        if (payload.packageName !in WHATSAPP_PACKAGES) return null
        if ((payload.flags and FLAG_GROUP_SUMMARY) != 0) return null

        val styleTitle = normalizeGroupTitle(payload.messagingStyleConversationTitle)
        val convTitle = normalizeGroupTitle(payload.extraConversationTitle)
        val hiddenConvTitle = normalizeGroupTitle(payload.extraHiddenConversationTitle)
        val rawExtraTitle = cleanString(payload.extraTitle)

        var fallbackSender: String? = null
        var resolvedGroupName: String? = styleTitle ?: convTitle ?: hiddenConvTitle

        if (resolvedGroupName == null && rawExtraTitle != null) {
            val atMatch = senderAtGroupRegex.matchEntire(rawExtraTitle)
            if (atMatch != null) {
                fallbackSender = cleanString(atMatch.groupValues[1])
                resolvedGroupName = normalizeGroupTitle(atMatch.groupValues[2])
            } else {
                val strippedExtraTitle = normalizeGroupTitle(rawExtraTitle)
                val explicitlyGroup = payload.messagingStyleIsGroup == true || payload.isGroupConversationExtra == true
                val matchesKnownGroup = strippedExtraTitle != null &&
                    knownGroupNames.any { known ->
                        val normKnown = normalizeGroupTitle(known)
                        normKnown != null && normKnown.equals(strippedExtraTitle, ignoreCase = true)
                    }

                if (explicitlyGroup || matchesKnownGroup) {
                    resolvedGroupName = strippedExtraTitle
                }
            }
        }

        val groupName = resolvedGroupName ?: return null

        val messages = extractMessages(
            payload = payload,
            groupName = groupName,
            fallbackSender = fallbackSender,
            rawExtraTitle = rawExtraTitle
        )
        if (messages.isEmpty()) return null

        return ParsedWhatsAppNotification(
            groupName = groupName,
            messages = messages
        )
    }

    private fun extractMessages(
        payload: RawNotificationPayload,
        groupName: String,
        fallbackSender: String?,
        rawExtraTitle: String?
    ): List<ParsedWhatsAppMessage> {
        if (payload.messagingStyleMessages.isNotEmpty()) {
            val extracted = payload.messagingStyleMessages.mapNotNull { msg ->
                val text = cleanString(msg.text) ?: return@mapNotNull null
                if (isSystemNoise(text)) return@mapNotNull null
                val sender = cleanString(msg.sender)
                    ?: fallbackSender
                    ?: rawExtraTitle?.takeUnless { it.equals(groupName, ignoreCase = true) }
                    ?: groupName
                val ts = if (msg.timestamp > 0L) msg.timestamp else payload.postTime
                ParsedWhatsAppMessage(sender = sender, text = text, timestamp = ts)
            }
            if (extracted.isNotEmpty()) return extracted
        }

        if (payload.extraTextLines.isNotEmpty()) {
            val extracted = payload.extraTextLines.mapNotNull { rawLine ->
                val line = cleanString(rawLine) ?: return@mapNotNull null
                if (isSystemNoise(line)) return@mapNotNull null
                val colonMatch = senderColonTextRegex.matchEntire(line)
                if (colonMatch != null) {
                    val sender = cleanString(colonMatch.groupValues[1]) ?: fallbackSender ?: groupName
                    val body = cleanString(colonMatch.groupValues[2]) ?: return@mapNotNull null
                    if (isSystemNoise(body)) return@mapNotNull null
                    ParsedWhatsAppMessage(sender = sender, text = body, timestamp = payload.postTime)
                } else {
                    ParsedWhatsAppMessage(sender = fallbackSender ?: groupName, text = line, timestamp = payload.postTime)
                }
            }
            if (extracted.isNotEmpty()) return extracted
        }

        val bodyRaw = cleanString(payload.extraBigText) ?: cleanString(payload.extraText) ?: return emptyList()
        if (isSystemNoise(bodyRaw)) return emptyList()

        val colonMatch = if (fallbackSender == null && (rawExtraTitle == null || normalizeGroupTitle(rawExtraTitle).equals(groupName, ignoreCase = true))) {
            senderColonTextRegex.matchEntire(bodyRaw)
        } else {
            null
        }

        return if (colonMatch != null) {
            val sender = cleanString(colonMatch.groupValues[1]) ?: groupName
            val body = cleanString(colonMatch.groupValues[2]) ?: return emptyList()
            if (isSystemNoise(body)) return emptyList()
            listOf(ParsedWhatsAppMessage(sender = sender, text = body, timestamp = payload.postTime))
        } else {
            val sender = fallbackSender
                ?: rawExtraTitle?.takeUnless { normalizeGroupTitle(it).equals(groupName, ignoreCase = true) }
                ?: groupName
            listOf(ParsedWhatsAppMessage(sender = sender, text = bodyRaw, timestamp = payload.postTime))
        }
    }

    fun normalizeGroupTitle(raw: String?): String? {
        val cleaned = cleanString(raw) ?: return null
        val withoutCount = unreadCountSuffixRegex.replace(cleaned, "").trim()
        return withoutCount.ifEmpty { null }
    }

    fun cleanString(raw: String?): String? {
        if (raw == null) return null
        val normalized = raw
            .replace('\u00A0', ' ')
            .replace(invisibleCharsRegex, "")
            .trim()
        return normalized.ifEmpty { null }
    }

    private fun isSystemNoise(text: String): Boolean {
        val lower = text.lowercase()
        return lower in ignoredSystemTexts || lower.endsWith("new messages")
    }
}
