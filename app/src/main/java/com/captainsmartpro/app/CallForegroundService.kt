package com.captainsmartpro.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import java.util.Locale

object CallSessionBridge {
    const val ACTION_START_CALL = "com.captainsmartpro.app.ACTION_START_CALL"
    const val ACTION_ACCEPT_CALL = "com.captainsmartpro.app.ACTION_ACCEPT_CALL"
    const val ACTION_STOP_CALL = "com.captainsmartpro.app.ACTION_STOP_CALL"
    const val ACTION_TOGGLE_MUTE = "com.captainsmartpro.app.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.captainsmartpro.app.ACTION_TOGGLE_SPEAKER"
    const val ACTION_CALL_STATE_CHANGED = "com.captainsmartpro.app.ACTION_CALL_STATE_CHANGED"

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
    @Volatile var lastCallStartedAtMs: Long = 0L
    @Volatile var totalCallsInSession: Int = 0
    @Volatile var isOfflineFallbackActive: Boolean = false

    fun formatElapsedDetailed(): String {
        val hours = elapsedSeconds / 3600L
        val mins = (elapsedSeconds % 3600L) / 60L
        val secs = elapsedSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}

class CallForegroundService : Service() {

    private val tag = "CaptainSmartCallSvc"
    private val channelId = "csp_call_channel"
    private val notificationId = 4591
    private val timerHandler = Handler(Looper.getMainLooper())
    private var isTimerRunning = false
    private var wakeLock: PowerManager.WakeLock? = null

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
            broadcastCallState("ACTIVE")
            timerHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        acquireWakeLockSafe()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CallSessionBridge.ACTION_STOP_CALL -> {
                applyAudioRouting(resetNormal = true)
                resetSessionState()
                broadcastCallState("ENDED")
                releaseWakeLockSafe()
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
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
                CallSessionBridge.lastCallStartedAtMs = System.currentTimeMillis()
                acquireWakeLockSafe()
                applyAudioRouting(resetNormal = false)
                startServiceTimer()
                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                broadcastCallState("CONNECTED")
                return START_STICKY
            }

            CallSessionBridge.ACTION_TOGGLE_MUTE -> {
                CallSessionBridge.isMuted = !CallSessionBridge.isMuted
                applyAudioRouting(resetNormal = false)
                if (CallSessionBridge.isCallActive) {
                    updateForegroundNotification(
                        peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                        modelLabel = CallSessionBridge.currentModeLabel
                    )
                }
                broadcastCallState("MUTE_TOGGLED")
                return START_STICKY
            }

            CallSessionBridge.ACTION_TOGGLE_SPEAKER -> {
                CallSessionBridge.isSpeakerOn = !CallSessionBridge.isSpeakerOn
                applyAudioRouting(resetNormal = false)
                if (CallSessionBridge.isCallActive) {
                    updateForegroundNotification(
                        peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                        modelLabel = CallSessionBridge.currentModeLabel
                    )
                }
                broadcastCallState("SPEAKER_TOGGLED")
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

                if (!CallSessionBridge.isCallActive) {
                    CallSessionBridge.totalCallsInSession += 1
                }
                CallSessionBridge.isCallActive = true
                CallSessionBridge.isRinging = isRinging
                CallSessionBridge.isSpeakerOn = true
                CallSessionBridge.isOfflineFallbackActive = isOfflineFallback
                CallSessionBridge.currentPeer = peer
                CallSessionBridge.callDirection = direction
                CallSessionBridge.currentModeLabel = when {
                    isAdminCall && isOfflineFallback -> "Admin Offline Call"
                    isAdminCall -> "Admin Live Call"
                    else -> "Rider Online Call"
                }

                acquireWakeLockSafe()
                applyAudioRouting(resetNormal = false)

                if (isRinging) {
                    stopServiceTimer()
                    CallSessionBridge.elapsedSeconds = 0L
                } else {
                    CallSessionBridge.lastCallStartedAtMs = System.currentTimeMillis()
                    startServiceTimer()
                }

                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                broadcastCallState(if (isRinging) "RINGING" else "STARTED")
                return START_STICKY
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyAudioRouting(resetNormal: Boolean) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (resetNormal) {
                am.isMicrophoneMute = false
                am.isSpeakerphoneOn = false
                am.mode = AudioManager.MODE_NORMAL
                return
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isMicrophoneMute = CallSessionBridge.isMuted
            am.isSpeakerphoneOn = CallSessionBridge.isSpeakerOn
        }
    }

    private fun acquireWakeLockSafe() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                @Suppress("DEPRECATION")
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CaptainSmartPro:CallWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60L * 60L * 1000L)
            }
        }
    }

    private fun releaseWakeLockSafe() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun broadcastCallState(state: String) {
        runCatching {
            val intent = Intent(CallSessionBridge.ACTION_CALL_STATE_CHANGED).apply {
                setPackage(packageName)
                putExtra("state", state)
                putExtra("peer", CallSessionBridge.currentPeer)
                putExtra("is_active", CallSessionBridge.isCallActive)
                putExtra("is_ringing", CallSessionBridge.isRinging)
                putExtra("is_muted", CallSessionBridge.isMuted)
                putExtra("is_speaker", CallSessionBridge.isSpeakerOn)
                putExtra("elapsed_seconds", CallSessionBridge.elapsedSeconds)
                putExtra("mode_label", CallSessionBridge.currentModeLabel)
            }
            sendBroadcast(intent)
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
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    notificationId,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(notificationId, notification)
            }
        }.onFailure { err ->
            Log.w(tag, "startForeground fallback: ${err.message}")
            runCatching { startForeground(notificationId, notification) }
        }
    }

    private fun resetSessionState() {
        stopServiceTimer()
        CallSessionBridge.isCallActive = false
        CallSessionBridge.isRinging = false
        CallSessionBridge.isMuted = false
        CallSessionBridge.isOfflineFallbackActive = false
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
            ).apply {
                description = "Live rider and admin audio call controls"
                setShowBadge(false)
            }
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

        val muteIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_TOGGLE_MUTE
        }
        val mutePending = PendingIntent.getService(
            this,
            103,
            muteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val speakerIntent = Intent(this, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_TOGGLE_SPEAKER
        }
        val speakerPending = PendingIntent.getService(
            this,
            104,
            speakerIntent,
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
            .setOnlyAlertOnce(true)

        if (CallSessionBridge.isRinging && CallSessionBridge.callDirection == "INCOMING") {
            builder.addAction(android.R.drawable.ic_menu_call, "Accept", acceptPending)
        } else if (CallSessionBridge.isCallActive) {
            builder.addAction(
                android.R.drawable.ic_lock_silent_mode,
                if (CallSessionBridge.isMuted) "Unmute" else "Mute",
                mutePending
            )
            builder.addAction(
                android.R.drawable.ic_lock_silent_mode_off,
                if (CallSessionBridge.isSpeakerOn) "Earpiece" else "Speaker",
                speakerPending
            )
        }
        builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "End", endPending)

        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (CallSessionBridge.isCallActive) {
            updateForegroundNotification(
                peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                modelLabel = CallSessionBridge.currentModeLabel
            )
        }
    }

    override fun onDestroy() {
        applyAudioRouting(resetNormal = true)
        resetSessionState()
        releaseWakeLockSafe()
        super.onDestroy()
    }
}
