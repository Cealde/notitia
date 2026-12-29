package com.notitia.app.domain.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.notitia.app.data.local.NotitiaDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_MARK_TODO_DONE = "com.notitia.app.ACTION_MARK_TODO_DONE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = NotitiaDatabase.getInstance(appContext)
                val prefs = com.notitia.app.data.preferences.UserPreferences(appContext)
                val scheduler = DeadlineReminderScheduler(appContext, db.todoDao(), prefs)
                when (intent.action) {
                    ACTION_MARK_TODO_DONE -> {
                        val todoId = intent.getLongExtra(DeadlineReminderScheduler.KEY_TODO_ID, -1L)
                        if (todoId > 0L) {
                            db.todoDao().setDone(todoId, true, System.currentTimeMillis())
                            scheduler.cancelReminder(todoId)
                        }
                    }
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        scheduler.rescheduleAllPending()
                        scheduler.ensurePeriodicSweep()
                        ClassRingerScheduler.syncAndScheduleNext(appContext)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                pendingResult.finish()
            }
        }
    }
}
