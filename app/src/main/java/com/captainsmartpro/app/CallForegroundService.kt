package com.captainsmartpro.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.util.Locale

/**
 * Shared live call state bridge between MainActivity, WebRTC signaling,
 * Notification controls, and the Floating Top-Corner Overlay.
 */
object CallSessionBridge {
    const val ACTION_START_CALL = "com.captainsmartpro.app.ACTION_START_CALL"
    const val ACTION_ACCEPT_CALL = "com.captainsmartpro.app.ACTION_ACCEPT_CALL"
    const val ACTION_STOP_CALL = "com.captainsmartpro.app.ACTION_STOP_CALL"
    const val ACTION_TOGGLE_MUTE = "com.captainsmartpro.app.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.captainsmartpro.app.ACTION_TOGGLE_SPEAKER"
    const val ACTION_SHOW_OVERLAY = "com.captainsmartpro.app.ACTION_SHOW_OVERLAY"
    const val ACTION_HIDE_OVERLAY = "com.captainsmartpro.app.ACTION_HIDE_OVERLAY"
    const val ACTION_UPDATE_WEBRTC_STATE = "com.captainsmartpro.app.ACTION_UPDATE_WEBRTC_STATE"
    const val ACTION_CALL_STATE_CHANGED = "com.captainsmartpro.app.ACTION_CALL_STATE_CHANGED"

    const val EXTRA_PEER_LABEL = "extra_peer_label"
    const val EXTRA_IS_ADMIN_CALL = "extra_is_admin_call"
    const val EXTRA_IS_OFFLINE_FALLBACK = "extra_is_offline_fallback"
    const val EXTRA_IS_RINGING = "extra_is_ringing"
    const val EXTRA_CALL_DIRECTION = "extra_call_direction"
    const val EXTRA_WEBRTC_STATE = "extra_webrtc_state"
    const val EXTRA_CALL_SIGNAL_ID = "extra_call_signal_id"

    @Volatile var isCallActive: Boolean = false
    @Volatile var isRinging: Boolean = false
    @Volatile var isMuted: Boolean = false
    @Volatile var isSpeakerOn: Boolean = true
    @Volatile var currentPeer: String = ""
    @Volatile var currentModeLabel: String = "Idle"
    @Volatile var callDirection: String = "IDLE"
    @Volatile var webRtcState: String = "IDLE"
    @Volatile var activeCallSignalId: String = ""
    @Volatile var elapsedSeconds: Long = 0L
    @Volatile var lastCallStartedAtMs: Long = 0L
    @Volatile var totalCallsInSession: Int = 0
    @Volatile var isOfflineFallbackActive: Boolean = false
    @Volatile var isOverlayVisible: Boolean = false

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

/**
 * Upgraded CallForegroundService:
 * 1. Keeps call alive in background with PARTIAL_WAKE_LOCK + WIFI_MODE_FULL_LOW_LATENCY.
 * 2. Requests AudioFocus (USAGE_VOICE_COMMUNICATION) so audio never cuts out.
 * 3. Displays a draggable top-corner Floating Overlay Pill over ANY app (if Overlay permission is granted).
 * 4. High-importance call notification with fullScreenIntent for lock screen & background ringing.
 * 5. Ready for WebRTC connection state updates (IDLE / RINGING / CONNECTING / CONNECTED / RECONNECTING / ENDED).
 */
class CallForegroundService : Service() {

    private val tag = "CaptainSmartCallSvc"
    private val channelId = "csp_call_channel_v3"
    private val notificationId = 4591
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isTimerRunning = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    // Floating top-corner overlay pill shown over any app during a call
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayTitleText: TextView? = null
    private var overlayTimerText: TextView? = null
    private var overlayParams: WindowManager.LayoutParams? = null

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
            updateFloatingOverlayText()
            broadcastCallState("ACTIVE")
            mainHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        createNotificationChannel()
        acquireLocksSafe()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CallSessionBridge.ACTION_STOP_CALL -> {
                removeFloatingOverlay()
                applyAudioRouting(resetNormal = true)
                resetSessionState()
                broadcastCallState("ENDED")
                releaseLocksSafe()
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
                CallSessionBridge.webRtcState = "CONNECTED"
                CallSessionBridge.elapsedSeconds = 0L
                CallSessionBridge.lastCallStartedAtMs = System.currentTimeMillis()
                acquireLocksSafe()
                applyAudioRouting(resetNormal = false)
                startServiceTimer()
                showOrUpdateFloatingOverlay()
                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                broadcastCallState("CONNECTED")
                return START_STICKY
            }

            CallSessionBridge.ACTION_UPDATE_WEBRTC_STATE -> {
                val newState = intent.getStringExtra(CallSessionBridge.EXTRA_WEBRTC_STATE) ?: "CONNECTED"
                CallSessionBridge.webRtcState = newState
                if (newState == "CONNECTED" && CallSessionBridge.isRinging) {
                    CallSessionBridge.isRinging = false
                    CallSessionBridge.elapsedSeconds = 0L
                    startServiceTimer()
                }
                showOrUpdateFloatingOverlay()
                updateForegroundNotification(
                    peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                    modelLabel = CallSessionBridge.currentModeLabel
                )
                broadcastCallState(newState)
                return START_STICKY
            }

            CallSessionBridge.ACTION_SHOW_OVERLAY -> {
                showOrUpdateFloatingOverlay()
                return START_STICKY
            }

            CallSessionBridge.ACTION_HIDE_OVERLAY -> {
                removeFloatingOverlay()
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
                    updateFloatingOverlayText()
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
                    updateFloatingOverlayText()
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
                val signalId = intent?.getStringExtra(CallSessionBridge.EXTRA_CALL_SIGNAL_ID).orEmpty()

                if (!CallSessionBridge.isCallActive) {
                    CallSessionBridge.totalCallsInSession += 1
                }
                CallSessionBridge.isCallActive = true
                CallSessionBridge.isRinging = isRinging
                CallSessionBridge.isSpeakerOn = true
                CallSessionBridge.isOfflineFallbackActive = isOfflineFallback
                CallSessionBridge.currentPeer = peer
                CallSessionBridge.callDirection = direction
                CallSessionBridge.activeCallSignalId = signalId
                CallSessionBridge.webRtcState = if (isRinging) "RINGING" else "CONNECTING"
                CallSessionBridge.currentModeLabel = when {
                    isAdminCall && isOfflineFallback -> "Admin Offline Call"
                    isAdminCall -> "Admin Live Call"
                    else -> "Rider Online Call"
                }

                acquireLocksSafe()
                applyAudioRouting(resetNormal = false)

                if (isRinging) {
                    stopServiceTimer()
                    CallSessionBridge.elapsedSeconds = 0L
                } else {
                    CallSessionBridge.lastCallStartedAtMs = System.currentTimeMillis()
                    startServiceTimer()
                }

                showOrUpdateFloatingOverlay()
                updateForegroundNotification(peer, CallSessionBridge.currentModeLabel)
                broadcastCallState(if (isRinging) "RINGING" else "STARTED")
                return START_STICKY
            }
        }
    }

    /**
     * Shows a draggable top-right corner call pill over ANY app on the phone.
     * Requires SYSTEM_ALERT_WINDOW (Overlay) permission.
     */
    private fun showOrUpdateFloatingOverlay() {
        mainHandler.post {
            if (!CallSessionBridge.isCallActive) return@post
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Log.w(tag, "Overlay permission not granted; skipping top-corner call pill.")
                return@post
            }
            if (overlayView != null) {
                updateFloatingOverlayText()
                return@post
            }

            runCatching {
                val container = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(20).toFloat()
                        setColor(Color.parseColor("#E613264F"))
                        setStroke(dp(1), Color.parseColor("#E0B422"))
                    }
                }

                val dot = View(this).apply {
                    val size = dp(8)
                    layoutParams = LinearLayout.LayoutParams(size, size).apply {
                        marginEnd = dp(8)
                    }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#22C55E"))
                    }
                }

                val textColumn = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }

                val titleTv = TextView(this).apply {
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    text = CallSessionBridge.currentPeer.ifBlank { "Live Call" }
                }

                val timerTv = TextView(this).apply {
                    setTextColor(Color.parseColor("#FFF3C4"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    text = formatOverlayStatus()
                }

                textColumn.addView(titleTv)
                textColumn.addView(timerTv)
                container.addView(dot)
                container.addView(textColumn)

                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    x = dp(10)
                    y = dp(46)
                }

                // Allow dragging the corner pill & tapping to re-open MainActivity
                var initX = 0
                var initY = 0
                var touchX = 0f
                var touchY = 0f
                var isClick = true

                container.setOnTouchListener { _, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            initX = params.x
                            initY = params.y
                            touchX = event.rawX
                            touchY = event.rawY
                            isClick = true
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (touchX - event.rawX).toInt()
                            val dy = (event.rawY - touchY).toInt()
                            if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) {
                                isClick = false
                            }
                            params.x = (initX + dx).coerceAtLeast(0)
                            params.y = (initY + dy).coerceAtLeast(0)
                            runCatching { windowManager?.updateViewLayout(container, params) }
                            true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (isClick) {
                                val openIntent = Intent(this@CallForegroundService, MainActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                }
                                runCatching { startActivity(openIntent) }
                            }
                            true
                        }
                        else -> false
                    }
                }

                overlayView = container
                overlayTitleText = titleTv
                overlayTimerText = timerTv
                overlayParams = params
                windowManager?.addView(container, params)
                CallSessionBridge.isOverlayVisible = true
            }.onFailure { err ->
                Log.w(tag, "Unable to add floating call overlay: ${err.message}")
            }
        }
    }

    private fun updateFloatingOverlayText() {
        mainHandler.post {
            val tvTitle = overlayTitleText ?: return@post
            val tvTimer = overlayTimerText ?: return@post
            tvTitle.text = CallSessionBridge.currentPeer.ifBlank { "Live Call" }
            tvTimer.text = formatOverlayStatus()
        }
    }

    private fun formatOverlayStatus(): String {
        val stateLabel = when {
            CallSessionBridge.isRinging -> "Ringing..."
            CallSessionBridge.webRtcState == "CONNECTING" -> "Connecting..."
            CallSessionBridge.webRtcState == "RECONNECTING" -> "Reconnecting..."
            else -> formatTimer(CallSessionBridge.elapsedSeconds)
        }
        val muteTag = if (CallSessionBridge.isMuted) " • Muted" else ""
        return "$stateLabel$muteTag"
    }

    private fun removeFloatingOverlay() {
        mainHandler.post {
            overlayView?.let { v ->
                runCatching { windowManager?.removeView(v) }
            }
            overlayView = null
            overlayTitleText = null
            overlayTimerText = null
            overlayParams = null
            CallSessionBridge.isOverlayVisible = false
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    @Suppress("DEPRECATION")
    private fun applyAudioRouting(resetNormal: Boolean) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (resetNormal) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                } else {
                    am.abandonAudioFocus(null)
                }
                am.isMicrophoneMute = false
                am.isSpeakerphoneOn = false
                am.mode = AudioManager.MODE_NORMAL
                return
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (audioFocusRequest == null) {
                    audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build()
                        )
                        .setAcceptsDelayedFocusGain(false)
                        .build()
                }
                audioFocusRequest?.let { am.requestAudioFocus(it) }
            } else {
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }

            am.mode = AudioManager.MODE_IN_COMMUNICATION
            am.isMicrophoneMute = CallSessionBridge.isMuted
            am.isSpeakerphoneOn = CallSessionBridge.isSpeakerOn
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocksSafe() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CaptainSmartPro:CallWakeLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(60L * 60L * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "CaptainSmartPro:CallWifiLock").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocksSafe() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        runCatching {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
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
                putExtra("webrtc_state", CallSessionBridge.webRtcState)
                putExtra("mode_label", CallSessionBridge.currentModeLabel)
            }
            sendBroadcast(intent)
        }
    }

    private fun startServiceTimer() {
        isTimerRunning = true
        mainHandler.removeCallbacks(timerRunnable)
        mainHandler.postDelayed(timerRunnable, 1000L)
    }

    private fun stopServiceTimer() {
        isTimerRunning = false
        mainHandler.removeCallbacks(timerRunnable)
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
            Log.w(tag, "startForeground microphone fallback: ${err.message}")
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
        CallSessionBridge.webRtcState = "IDLE"
        CallSessionBridge.activeCallSignalId = ""
        CallSessionBridge.elapsedSeconds = 0L
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "Captain Smart Pro Live Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Live rider and admin audio call controls"
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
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
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .setFullScreenIntent(pendingIntent, CallSessionBridge.isRinging)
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
            showOrUpdateFloatingOverlay()
            updateForegroundNotification(
                peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
                modelLabel = CallSessionBridge.currentModeLabel
            )
        }
    }

    override fun onDestroy() {
        removeFloatingOverlay()
        applyAudioRouting(resetNormal = true)
        resetSessionState()
        releaseLocksSafe()
        super.onDestroy()
    }
}