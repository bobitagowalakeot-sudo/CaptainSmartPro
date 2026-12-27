package com.captainsmartpro.app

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
import java.util.Locale

object CallSessionBridge {
    const val ACTION_START_CALL = "com.captainsmartpro.app.ACTION_START_CALL"
    const val ACTION_ACCEPT_CALL = "com.captainsmartpro.app.ACTION_ACCEPT_CALL"
    const val ACTION_STOP_CALL = "com.captainsmartpro.app.ACTION_STOP_CALL"
    const val ACTION_TOGGLE_MUTE = "com.captainsmartpro.app.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.captainsmartpro.app.ACTION_TOGGLE_SPEAKER"

    const val EXTRA_PEER_LABEL = "extra_peer_label"
    const val EXTRA_IS_ADMIN_CALL = "extra_is_admin_call"
    const val EXTRA_IS_OFFLINE_FALLBACK = "extra_is_offline_fallback"
    const val EXTRA_IS_RINGING = "extra_is_ringing"
    const val EXTRA_CALL_DIRECTION = "extra_call_direction"

    @Volatile var isCallActive: Boolean = false
    @Volatile var isRinging: Boolean = false
    @Volatile var isMuted: Boolean = false
    @Volatile var isSpeakerOn: Boolean = true
    @Volatile var currentPeer: String = ""
    @Volatile var currentModeLabel: String = "Idle"
    @Volatile var callDirection: String = "IDLE"
    @Volatile var elapsedSeconds: Long = 0L
}

class CallForegroundService : Service() {

    private val channelId = "csp_call_channel"
    private val notificationId = 4591
    private val timerHandler = Handler(Looper.getMainLooper())
    private var isTimerRunning = false

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!isTimerRunning || !CallSessionBridge.isCallActive || CallSessionBridge.isRinging) {
                return
            }
            CallSessionBridge.elapsedSeconds += 1L
            updateForegroundNotification(
                peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                modelLabel = CallSessionBridge.currentModeLabel
            )
            timerHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CallSessionBridge.ACTION_STOP_CALL -> {
                resetSessionState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            CallSessionBridge.ACTION_ACCEPT_CALL -> {
                val peer = intent.getStringExtra(CallSessionBridge.EXTRA_PEER_LABEL)
                    ?: CallSessionBridge.currentPeer.ifBlank { "Admin" }
                CallSessionBridge.currentPeer = peer
                CallSessionBridge.isRinging = false
                CallSessionBridge.isCallActive = true
                CallSessionBridge.isSpeakerOn = true
                CallSessionBridge.elapsedSeconds = 0L
                startServiceTimer()
                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                return START_STICKY
            }

            CallSessionBridge.ACTION_TOGGLE_MUTE -> {
                CallSessionBridge.isMuted = !CallSessionBridge.isMuted
                if (CallSessionBridge.isCallActive) {
                    updateForegroundNotification(
                        peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                        modelLabel = CallSessionBridge.currentModeLabel
                    )
                }
                return START_STICKY
            }

            CallSessionBridge.ACTION_TOGGLE_SPEAKER -> {
                CallSessionBridge.isSpeakerOn = !CallSessionBridge.isSpeakerOn
                if (CallSessionBridge.isCallActive) {
                    updateForegroundNotification(
                        peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                        modelLabel = CallSessionBridge.currentModeLabel
                    )
                }
                return START_STICKY
            }

            else -> {
                val peer = intent?.getStringExtra(CallSessionBridge.EXTRA_PEER_LABEL)
                    ?: CallSessionBridge.currentPeer.ifBlank { "Admin" }
                val isAdminCall = intent?.getBooleanExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, false) ?: false
                val isOfflineFallback = intent?.getBooleanExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false) ?: false
                val isRinging = intent?.getBooleanExtra(CallSessionBridge.EXTRA_IS_RINGING, false) ?: false
                val direction = intent?.getStringExtra(CallSessionBridge.EXTRA_CALL_DIRECTION)
                    ?: if (isRinging) "INCOMING" else "OUTGOING"

                CallSessionBridge.isCallActive = true
                CallSessionBridge.isRinging = isRinging
                CallSessionBridge.isSpeakerOn = true
                CallSessionBridge.currentPeer = peer
                CallSessionBridge.callDirection = direction
                CallSessionBridge.currentModeLabel = when {
                    isAdminCall && isOfflineFallback -> "Admin Offline Call"
                    isAdminCall -> "Admin Live Call"
                    else -> "Rider Online Call"
                }

                if (isRinging) {
                    stopServiceTimer()
                    CallSessionBridge.elapsedSeconds = 0L
                } else {
                    startServiceTimer()
                }

                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                return START_STICKY
            }
        }
    }

    private fun startServiceTimer() {
        isTimerRunning = true
        timerHandler.removeCallbacks(timerRunnable)
        timerHandler.postDelayed(timerRunnable, 1000L)
    }

    private fun stopServiceTimer() {
        isTimerRunning = false
        timerHandler.removeCallbacks(timerRunnable)
    }

    private fun formatTimer(seconds: Long): String {
        val mins = seconds / 60L
        val secs = seconds % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private fun updateForegroundNotification(peer: String, modelLabel: String) {
        val notification = buildNotification(peer, modelLabel)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(notificationId, notification)
        }
    }

    private fun resetSessionState() {
        stopServiceTimer()
        CallSessionBridge.isCallActive = false
        CallSessionBridge.isRinging = false
        CallSessionBridge.isMuted = false
        CallSessionBridge.currentPeer = ""
        CallSessionBridge.currentModeLabel = "Idle"
        CallSessionBridge.callDirection = "IDLE"
        CallSessionBridge.elapsedSeconds = 0L
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "Captain Smart Pro Calls",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(peer: String, modelLabel: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val acceptIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_ACCEPT_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, peer)
        }
        val acceptPending = PendingIntent.getService(
            this,
            101,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        val endPending = PendingIntent.getService(
            this,
            102,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusText = if (CallSessionBridge.isRinging) {
            "Incoming Call: $peer"
        } else {
            val micState = if (CallSessionBridge.isMuted) "Muted" else "Mic On"
            val spkState = if (CallSessionBridge.isSpeakerOn) "Speaker" else "Earpiece"
            val timerText = formatTimer(CallSessionBridge.elapsedSeconds)
            "Connected: $peer • $timerText • $micState • $spkState"
        }

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Captain Smart Pro • $modelLabel")
            .setContentText(statusText)
            .setContentIntent(pendingIntent)
            .setOngoing(true)

        if (CallSessionBridge.isRinging && CallSessionBridge.callDirection == "INCOMING") {
            builder.addAction(android.R.drawable.ic_menu_call, "Accept", acceptPending)
        }
        builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "End", endPending)

        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        resetSessionState()
        super.onDestroy()
    }
}
