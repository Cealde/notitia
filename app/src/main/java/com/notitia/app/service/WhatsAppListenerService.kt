package com.notitia.app.service

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.notitia.app.NotitiaApplication
import com.notitia.app.domain.ingestion.GroupImportanceDetector
import com.notitia.app.domain.ingestion.IngestOutcome
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WhatsAppListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )
    private val ingestMutex = Mutex()

    override fun onListenerConnected() {
        super.onListenerConnected()
        ListenerHealthTracker.attachService(this)
        syncActiveNotifications()
    }

    override fun onListenerDisconnected() {
        ListenerHealthTracker.detachService()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName !in WhatsAppNotificationParser.WHATSAPP_PACKAGES) return
        processStatusBarNotifications(listOf(sbn), reportSummary = false)
    }

    fun syncActiveNotifications(onComplete: ((String) -> Unit)? = null) {
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        val waList = active
            .filter { it.packageName in WhatsAppNotificationParser.WHATSAPP_PACKAGES }
            .sortedBy { it.postTime }

        if (waList.isEmpty()) {
            val msg = "Rescan complete: no active WhatsApp notifications found"
            ListenerHealthTracker.recordRescanSummary(msg)
            onComplete?.invoke(msg)
            return
        }

        processStatusBarNotifications(waList, reportSummary = true, onComplete = onComplete)
    }

    private fun processStatusBarNotifications(
        notifications: List<StatusBarNotification>,
        reportSummary: Boolean,
        onComplete: ((String) -> Unit)? = null
    ) {
        val payloads = notifications.mapNotNull { sbn ->
            val notif = sbn.notification ?: return@mapNotNull null
            runCatching { sbn.postTime to buildRawPayload(sbn, notif) }.getOrNull()
        }
        val container = (applicationContext as? NotitiaApplication)?.container ?: return

        serviceScope.launch {
            var newMessages = 0
            var discoveredDisabled = 0
            var totalMessagesSeen = 0

            val ingestAttempt = runCatching {
                ingestMutex.withLock {
                container.timetableRepository.ensureInitialized()
                val knownGroupNames = container.database.watchedGroupDao()
                    .getAllSnapshot()
                    .map { it.groupName }
                    .toMutableSet()

                for ((postTime, payload) in payloads) {
                    val parsed = WhatsAppNotificationParser.parse(payload, knownGroupNames)
                        ?: continue
                    knownGroupNames.add(parsed.groupName)

                    val group = container.ingestionCoordinator.recordSeenGroup(parsed.groupName, postTime)
                        ?: continue
                    if (!group.isEnabled) {
                        val shouldPrompt = GroupImportanceDetector.shouldPromptGroupWatch(
                            groupName = group.groupName,
                            messages = parsed.messages,
                            classifier = container.classifier
                        )
                        if (shouldPrompt) {
                            discoveredDisabled++
                        }
                        ListenerHealthTracker.recordProcessedEvent(
                            groupName = group.groupName,
                            note = if (shouldPrompt) "Detected important subject group (disabled)" else "Detected new group (disabled)",
                            isDisabledGroup = shouldPrompt
                        )
                        continue
                    }

                    val notifMentionsYou = listOfNotNull(
                        payload.extraSubText,
                        payload.extraTitle,
                        payload.messagingStyleConversationTitle
                    ).any { it.contains("mentioned you", ignoreCase = true) }

                    var storedInNotif = 0
                    for (msg in parsed.messages) {
                        totalMessagesSeen++
                        val outcome = container.ingestionCoordinator.ingestMessage(
                            groupName = group.groupName,
                            sender = msg.sender,
                            text = msg.text,
                            timestamp = msg.timestamp,
                            explicitlyMentionedYou = notifMentionsYou
                        )
                        if (outcome is IngestOutcome.Stored) {
                            storedInNotif++
                            newMessages++
                        }
                    }
                    if (storedInNotif > 0) {
                        ListenerHealthTracker.recordProcessedEvent(
                            groupName = group.groupName,
                            note = "Captured $storedInNotif message(s)",
                            isDisabledGroup = false
                        )
                    }
                }
                }
            }
            ingestAttempt.onFailure { err ->
                ListenerHealthTracker.recordRescanSummary("Listener error: ${err.javaClass.simpleName}: ${err.message ?: "unknown"}")
            }

            if (reportSummary) {
                val summary = buildString {
                    append("Rescanned ${payloads.size} WhatsApp notification(s): ")
                    append("$newMessages new added")
                    if (discoveredDisabled > 0) {
                        append(", $discoveredDisabled disabled group(s) found")
                    } else if (newMessages == 0 && totalMessagesSeen > 0) {
                        append(" (all up to date)")
                    }
                }
                ListenerHealthTracker.recordRescanSummary(summary)
                onComplete?.invoke(summary)
            }
        }
    }

    private fun buildRawPayload(
        sbn: StatusBarNotification,
        notification: Notification
    ): RawNotificationPayload {
        val extras = notification.extras
        val messagingStyle = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        }.getOrNull()

        val styleMessages = messagingStyle?.messages?.map { msg ->
            RawStyleMessage(
                sender = msg.person?.name?.toString(),
                text = msg.text?.toString(),
                timestamp = msg.timestamp
            )
        }.orEmpty()

        val textLines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

        val isGroupExtra = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && extras != null && extras.containsKey(Notification.EXTRA_IS_GROUP_CONVERSATION)) {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        } else {
            extras?.takeIf { it.containsKey("android.isGroupConversation") }
                ?.getBoolean("android.isGroupConversation")
        }

        val hiddenConvTitle = extras?.getCharSequence("android.hiddenConversationTitle")?.toString()

        return RawNotificationPayload(
            packageName = sbn.packageName,
            flags = notification.flags,
            postTime = sbn.postTime,
            isGroupConversationExtra = isGroupExtra,
            messagingStyleConversationTitle = messagingStyle?.conversationTitle?.toString(),
            messagingStyleIsGroup = messagingStyle?.isGroupConversation,
            messagingStyleMessages = styleMessages,
            extraConversationTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            extraHiddenConversationTitle = hiddenConvTitle,
            extraTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            extraText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            extraBigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            extraSubText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            extraTextLines = textLines
        )
    }

    override fun onDestroy() {
        ListenerHealthTracker.detachService()
        serviceScope.cancel()
        super.onDestroy()
    }
}
