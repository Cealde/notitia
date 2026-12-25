package com.notitia.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.ref.WeakReference

data class ListenerLiveState(
    val isConnected: Boolean = false,
    val lastEventAt: Long? = null,
    val lastGroupSeen: String? = null,
    val lastStatusNote: String? = null,
    val latestDisabledGroupPrompt: String? = null
)

object ListenerHealthTracker {
    private val _state = MutableStateFlow(ListenerLiveState())
    val state: StateFlow<ListenerLiveState> = _state.asStateFlow()

    @Volatile
    private var serviceRef: WeakReference<WhatsAppListenerService>? = null

    fun attachService(service: WhatsAppListenerService) {
        serviceRef = WeakReference(service)
        _state.update { it.copy(isConnected = true) }
    }

    fun detachService() {
        serviceRef = null
        _state.update { it.copy(isConnected = false) }
    }

    fun recordProcessedEvent(groupName: String, note: String, isDisabledGroup: Boolean) {
        _state.update { current ->
            current.copy(
                lastEventAt = System.currentTimeMillis(),
                lastGroupSeen = groupName,
                lastStatusNote = note,
                latestDisabledGroupPrompt = if (isDisabledGroup) groupName else current.latestDisabledGroupPrompt
            )
        }
    }

    fun recordRescanSummary(summary: String) {
        _state.update { current ->
            current.copy(
                lastEventAt = System.currentTimeMillis(),
                lastStatusNote = summary
            )
        }
    }

    fun clearDisabledGroupPrompt(groupName: String? = null) {
        _state.update { current ->
            if (groupName == null || current.latestDisabledGroupPrompt == groupName) {
                current.copy(latestDisabledGroupPrompt = null)
            } else {
                current
            }
        }
    }

    fun syncActiveNotificationsNow(onComplete: ((String) -> Unit)? = null): Boolean {
        val svc = serviceRef?.get()
        if (svc == null) {
            onComplete?.invoke("Listener not connected — enable Notification Access in Settings")
            return false
        }
        svc.syncActiveNotifications(onComplete)
        return true
    }
}
