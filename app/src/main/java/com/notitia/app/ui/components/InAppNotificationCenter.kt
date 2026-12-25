package com.notitia.app.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class InAppNotification(
    val id: Long = System.nanoTime(),
    val message: String,
    val actionLabel: String? = null,
    val secondaryLabel: String? = null,
    val isAccent: Boolean = false,
    val onAction: (() -> Unit)? = null,
    val onSecondary: (() -> Unit)? = null
)

object InAppNotificationCenter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _current = MutableStateFlow<InAppNotification?>(null)
    val current: StateFlow<InAppNotification?> = _current.asStateFlow()

    private var autoDismissJob: Job? = null

    fun show(
        message: String,
        actionLabel: String? = null,
        secondaryLabel: String? = null,
        isAccent: Boolean = false,
        durationMs: Long = 5_000L,
        onAction: (() -> Unit)? = null,
        onSecondary: (() -> Unit)? = null
    ) {
        autoDismissJob?.cancel()
        val notif = InAppNotification(
            message = message,
            actionLabel = actionLabel,
            secondaryLabel = secondaryLabel,
            isAccent = isAccent,
            onAction = onAction,
            onSecondary = onSecondary
        )
        _current.value = notif
        if (durationMs > 0L) {
            autoDismissJob = scope.launch {
                delay(durationMs)
                if (_current.value?.id == notif.id) {
                    _current.value = null
                }
            }
        }
    }

    fun dismiss() {
        autoDismissJob?.cancel()
        _current.value = null
    }
}
