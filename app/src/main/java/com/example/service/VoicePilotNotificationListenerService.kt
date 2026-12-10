package com.example.service

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.safety.SensitiveDataRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reads active notifications on explicit user request and redacts OTPs,
 * banking alerts, passwords, card numbers, and private keys before speaking.
 * Notification content is strictly untrusted and never routed into the command parser.
 */
class VoicePilotNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        _isConnected.value = false
    }

    fun summarizeNotifications(context: Context): String {
        val list: Array<StatusBarNotification> = runCatching { activeNotifications }.getOrNull()
            ?: return "Unable to read notifications right now."

        val pm = context.packageManager
        val filtered = list.filter { sbn ->
            val flags = sbn.notification.flags
            val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isForeground = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            sbn.packageName != context.packageName && !isOngoing && !isForeground
        }

        if (filtered.isEmpty()) {
            return "You have no active notifications."
        }

        var redactedCount = 0
        val summaries = mutableListOf<String>()

        for (sbn in filtered.take(5)) {
            val extras = sbn.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val appLabel = runCatching {
                val appInfo = pm.getApplicationInfo(sbn.packageName, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(sbn.packageName.substringAfterLast('.'))

            if (SensitiveDataRedactor.isSensitiveNotification(sbn.packageName, title, text)) {
                redactedCount++
            } else {
                val safeTitle = SensitiveDataRedactor.sanitizeUntrustedDisplayText(title, 40)
                val safeText = SensitiveDataRedactor.sanitizeUntrustedDisplayText(text, 70)
                val item = buildString {
                    append(appLabel)
                    if (safeTitle.isNotEmpty()) append(": ").append(safeTitle)
                    if (safeText.isNotEmpty()) append(", ").append(safeText)
                }
                if (item.isNotBlank()) summaries.add(item)
            }
        }

        return buildString {
            append("You have ${filtered.size} notification${if (filtered.size == 1) "" else "s"}. ")
            if (summaries.isNotEmpty()) {
                append(summaries.joinToString(". "))
                append(". ")
            }
            if (redactedCount > 0) {
                append("$redactedCount sensitive security notification${if (redactedCount == 1) "" else "s"} redacted.")
            }
        }.trim()
    }

    companion object {
        @Volatile
        var instance: VoicePilotNotificationListenerService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }
}
