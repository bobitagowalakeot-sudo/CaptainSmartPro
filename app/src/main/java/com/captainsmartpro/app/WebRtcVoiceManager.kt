package com.captainsmartpro.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object CallSessionBridge {
    const val ACTION_START_CALL = "com.captainsmartpro.app.ACTION_START_CALL"
    const val ACTION_TOGGLE_MUTE = "com.captainsmartpro.app.ACTION_TOGGLE_MUTE"
    const val ACTION_TOGGLE_SPEAKER = "com.captainsmartpro.app.ACTION_TOGGLE_SPEAKER"
    const val ACTION_STOP_CALL = "com.captainsmartpro.app.ACTION_STOP_CALL"

    const val EXTRA_PEER_LABEL = "extra_peer_label"
    const val EXTRA_IS_ADMIN_CALL = "extra_is_admin_call"
    const val EXTRA_IS_OFFLINE_FALLBACK = "extra_is_offline_fallback"
    const val EXTRA_IS_RINGING = "extra_is_ringing"
}

class CallForegroundService : Service() {
    private val channelId = "captain_smart_call_channel"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CallSessionBridge.ACTION_STOP_CALL -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            CallSessionBridge.ACTION_START_CALL,
            CallSessionBridge.ACTION_TOGGLE_MUTE,
            CallSessionBridge.ACTION_TOGGLE_SPEAKER -> {
                val peer = intent.getStringExtra(CallSessionBridge.EXTRA_PEER_LABEL) ?: "Admin"
                val isFallback = intent.getBooleanExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
                val title = if (isFallback) "Offline Call: $peer" else "Voice Call: $peer"
                startForeground(1042, buildNotification(title))
            }
        }
        return START_STICKY
    }

    private fun buildNotification(title: String): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "Captain Smart Voice Calls",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText("Captain Smart Pro active")
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setOngoing(true)
            .build()
    }
}

enum class VoiceCallState {
    IDLE,
    CONNECTING,
    CONNECTED,
    OFFLINE_FALLBACK,
    ENDED,
    FAILED
}

data class VoiceSessionInfo(
    val state: VoiceCallState = VoiceCallState.IDLE,
    val peerName: String = "",
    val isAdminInitiated: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val statusMessage: String = "Ready"
)

class WebRtcVoiceManager(private val context: Context) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _sessionState = MutableStateFlow(VoiceSessionInfo())
    val sessionState: StateFlow<VoiceSessionInfo> = _sessionState.asStateFlow()

    fun startOnlineCall(peerName: String, isAdminInitiated: Boolean) {
        val safePeer = peerName.ifBlank { "Admin" }
        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.CONNECTING,
            peerName = safePeer,
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = true,
            statusMessage = "Online Live Call Ringing..."
        )

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safePeer)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isAdminInitiated)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, true)
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)
        _sessionState.value = _sessionState.value.copy(
            state = VoiceCallState.CONNECTED,
            statusMessage = "Connected with $safePeer"
        )
    }

    fun markCallConnected(peerName: String? = null) {
        val targetPeer = peerName?.takeIf { it.isNotBlank() }
            ?: _sessionState.value.peerName.ifBlank { "Admin" }
        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, targetPeer)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, _sessionState.value.isAdminInitiated)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, false)
        }
        startForegroundCallService(serviceIntent)
        _sessionState.value = _sessionState.value.copy(
            state = VoiceCallState.CONNECTED,
            peerName = targetPeer,
            statusMessage = "Connected with $targetPeer"
        )
    }

    fun startAdminOfflineFallbackCall(riderName: String, isAdmin: Boolean) {
        if (!isAdmin) {
            _sessionState.value = VoiceSessionInfo(
                state = VoiceCallState.FAILED,
                peerName = riderName,
                isAdminInitiated = false,
                isMuted = false,
                isSpeakerOn = _sessionState.value.isSpeakerOn,
                statusMessage = "Riders can only place online calls."
            )
            return
        }

        val safeRider = riderName.ifBlank { "Rider" }
        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safeRider)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, true)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, true)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, false)
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.OFFLINE_FALLBACK,
            peerName = safeRider,
            isAdminInitiated = true,
            isMuted = false,
            isSpeakerOn = true,
            statusMessage = "Admin offline call routed for $safeRider"
        )
    }

    fun toggleMute(): Boolean {
        val nextMuted = !_sessionState.value.isMuted
        runCatching {
            audioManager?.isMicrophoneMute = nextMuted
        }
        runCatching {
            val muteIntent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_TOGGLE_MUTE
            }
            context.startService(muteIntent)
        }
        _sessionState.value = _sessionState.value.copy(isMuted = nextMuted)
        return nextMuted
    }

    fun toggleSpeaker(): Boolean {
        val nextSpeaker = !_sessionState.value.isSpeakerOn
        applySpeakerRouting(speakerOn = nextSpeaker)
        runCatching {
            val speakerIntent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_TOGGLE_SPEAKER
            }
            context.startService(speakerIntent)
        }
        _sessionState.value = _sessionState.value.copy(isSpeakerOn = nextSpeaker)
        return nextSpeaker
    }

    fun endCall() {
        val stopIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        runCatching { context.startService(stopIntent) }

        configureAudioFocus(active = false)
        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.ENDED,
            peerName = "",
            isAdminInitiated = false,
            isMuted = false,
            isSpeakerOn = false,
            statusMessage = "Call ended"
        )
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager?.mode = if (speakerOn) {
                    AudioManager.MODE_IN_COMMUNICATION
                } else {
                    AudioManager.MODE_NORMAL
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun startForegroundCallService(intent: Intent) {
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private fun configureAudioFocus(active: Boolean) {
        runCatching {
            audioManager?.mode = if (active) {
                AudioManager.MODE_IN_COMMUNICATION
            } else {
                AudioManager.MODE_NORMAL
            }
            if (!active) {
                audioManager?.isMicrophoneMute = false
            }
        }
    }
}
