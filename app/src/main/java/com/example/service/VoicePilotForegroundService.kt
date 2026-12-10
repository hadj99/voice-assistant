package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.VoicePilotApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service for background listening.
 * Always displays a visible ongoing notification with an explicit Stop action,
 * and shows the floating top VoiceOverlayBarController HUD when SYSTEM_ALERT_WINDOW is granted.
 */
class VoicePilotForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var overlayController: VoiceOverlayBarController? = null
    private var overlaySyncJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServiceGracefully()
            return START_NOT_STICKY
        }

        ensureNotificationChannel()
        val notification = buildNotification("Listening for commands…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val app = application as? VoicePilotApp
        if (overlayController == null && app != null) {
            overlayController = VoiceOverlayBarController(
                context = this,
                onStopClicked = { app.pilotController.panicStop() },
                onConfirmClicked = { app.pilotController.confirmPendingAction() },
                onCancelClicked = { app.pilotController.cancelPendingAction() }
            )
        }
        if (overlayController?.canShowOverlay() == true) {
            overlayController?.show()
            startOverlaySync(app)
        }

        if (!running) {
            running = true
            _isRunning.value = true
            scheduleNextListenCycle(delayMs = 250L)
        }

        return START_STICKY
    }

    private fun startOverlaySync(app: VoicePilotApp?) {
        if (app == null || overlaySyncJob != null) return
        overlaySyncJob = scope.launch {
            combine(
                app.pilotController.uiState,
                app.voiceCoordinator.partialText,
                app.voiceCoordinator.rmsDb,
                app.preferencesRepository.settingsFlow
            ) { ui, partial, rms, settings ->
                Tuple4(ui, partial, rms, settings)
            }.collect { (ui, partial, rms, settings) ->
                overlayController?.update(
                    uiState = ui,
                    partialText = partial,
                    rmsDb = rms,
                    wakeWordEnabled = settings.wakeWordEnabled,
                    wakePhrase = settings.wakePhrase
                )
            }
        }
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun scheduleNextListenCycle(delayMs: Long) {
        handler.removeCallbacksAndMessages(null)
        if (!running) return
        handler.postDelayed({
            if (!running) return@postDelayed
            val app = application as? VoicePilotApp ?: return@postDelayed
            if (app.ttsManager.isSpeaking.value) {
                // Wait for TTS reply to finish so we don't transcribe our own voice
                scheduleNextListenCycle(delayMs = 450L)
                return@postDelayed
            }
            scope.launch {
                val settings = app.preferencesRepository.settingsFlow.first()
                updateNotification(
                    if (settings.wakeWordEnabled) {
                        "Listening for \"${settings.wakePhrase}\" • Tap Stop to end"
                    } else {
                        "Background listening active • Tap Stop to end"
                    }
                )
                app.voiceCoordinator.startListening(
                    preferOffline = settings.offlineAsrEnabled,
                    onFinalResult = { transcript ->
                        app.pilotController.handleBackgroundTranscript(transcript)
                        if (running) scheduleNextListenCycle(delayMs = 650L)
                    },
                    onError = { _, _ ->
                        if (running) scheduleNextListenCycle(delayMs = 1100L)
                    }
                )
            }
        }, delayMs)
    }

    private fun stopServiceGracefully() {
        running = false
        _isRunning.value = false
        handler.removeCallbacksAndMessages(null)
        overlaySyncJob?.cancel()
        overlaySyncJob = null
        overlayController?.hide()
        val app = application as? VoicePilotApp
        app?.voiceCoordinator?.stopListening()
        scope.launch {
            app?.preferencesRepository?.setBackgroundListeningActive(false)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        _isRunning.value = false
        handler.removeCallbacksAndMessages(null)
        overlaySyncJob?.cancel()
        overlaySyncJob = null
        overlayController?.hide()
        (application as? VoicePilotApp)?.voiceCoordinator?.stopListening()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val existing = mgr.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_listening),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_listening_desc)
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(statusText: String) {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        mgr.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, VoicePilotForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop",
                stopPending
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "voicepilot_listening_channel"
        const val NOTIFICATION_ID = 4041
        const val ACTION_STOP = "com.example.action.STOP_LISTENING"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, VoicePilotForegroundService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoicePilotForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
