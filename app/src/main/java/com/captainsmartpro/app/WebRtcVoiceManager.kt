package com.captainsmartpro.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoiceCallState {
    IDLE,
    RINGING_INCOMING,
    CONNECTING,
    CONNECTED,
    OFFLINE_FALLBACK,
    ENDED,
    FAILED
}

data class VoiceSessionInfo(
    val state: VoiceCallState = VoiceCallState.IDLE,
    val peerName: String = "",
    val callBannerLabel: String = "Idle",
    val isAdminInitiated: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val isNumberHidden: Boolean = true,
    val elapsedSeconds: Long = 0L,
    val formattedTimer: String = "00:00",
    val statusMessage: String = "Ready"
)

class WebRtcVoiceManager(private val context: Context) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var elapsedSeconds: Long = 0L
    private var isTimerRunning: Boolean = false

    private var ttsReady = false
    private var pendingSpeech: Pair<String, String>? = null
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            pendingSpeech?.let { (text, lang) ->
                pendingSpeech = null
                speakInternal(text, lang)
            }
        }
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!isTimerRunning) return
            elapsedSeconds += 1L
            _sessionState.value = _sessionState.value.copy(
                elapsedSeconds = elapsedSeconds,
                formattedTimer = formatDuration(elapsedSeconds)
            )
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val _sessionState = MutableStateFlow(VoiceSessionInfo())
    val sessionState: StateFlow<VoiceSessionInfo> = _sessionState.asStateFlow()

    fun startIncomingRing(
        callerName: String,
        isFromAdmin: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = "hi"
    ) {
        if (!isAdminOnline) {
            rejectBecauseAdminOffline(callerName, isFromAdmin)
            return
        }

        val safeName = sanitizeDisplayName(
            callerName,
            fallback = if (isFromAdmin) "Admin" else "Rider"
        )
        stopTimer()
        elapsedSeconds = 0L
        startRingtone()

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.RINGING_INCOMING,
            peerName = safeName,
            callBannerLabel = "Incoming Call",
            isAdminInitiated = isFromAdmin,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isFromAdmin) "Admin Calling" else "Rider $safeName Calling"
        )

        val prompt = if (isFromAdmin) {
            adminIncomingPrompt(languageCode)
        } else {
            riderIncomingPrompt(safeName, languageCode)
        }
        announce(prompt, languageCode)

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safeName)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isFromAdmin)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, true)
        }
        startForegroundCallService(serviceIntent)
    }

    fun startOnlineCall(
        peerName: String,
        isAdminInitiated: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = "hi"
    ) {
        if (!isAdminOnline) {
            rejectBecauseAdminOffline(peerName, isAdminInitiated)
            return
        }

        val safePeer = sanitizeDisplayName(
            peerName,
            fallback = if (isAdminInitiated) "Rider" else "Admin"
        )
        stopRingtone()
        stopTimer()
        elapsedSeconds = 0L

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.CONNECTING,
            peerName = safePeer,
            callBannerLabel = "Calling...",
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isAdminInitiated) "Calling $safePeer..." else "Calling Admin..."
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

        if (isAdminInitiated) {
            announce(adminIncomingPrompt(languageCode), languageCode)
        }
    }

    fun acceptIncomingCall(peerName: String? = null, languageCode: String = "hi") {
        markCallConnected(peerName = peerName, languageCode = languageCode)
    }

    fun markCallConnected(peerName: String? = null, languageCode: String = "hi") {
        stopRingtone()
        val targetPeer = sanitizeDisplayName(
            peerName ?: _sessionState.value.peerName,
            fallback = if (_sessionState.value.isAdminInitiated) "Rider" else "Admin"
        )

        val acceptIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_ACCEPT_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, targetPeer)
        }
        startForegroundCallService(acceptIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)
        startTimerFromZero()

        _sessionState.value = _sessionState.value.copy(
            state = VoiceCallState.CONNECTED,
            peerName = targetPeer,
            callBannerLabel = "Connected",
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = "Connected with $targetPeer"
        )

        announce(acceptedPrompt(targetPeer, languageCode), languageCode)
    }

    fun startAdminOfflineFallbackCall(
        riderName: String,
        isAdmin: Boolean,
        isAdminOnline: Boolean = false,
        languageCode: String = "hi"
    ) {
        if (!isAdmin || !isAdminOnline) {
            rejectBecauseAdminOffline(riderName, isAdminInitiated = true)
            return
        }

        val safeRider = sanitizeDisplayName(riderName, "Rider")
        stopRingtone()
        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safeRider)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, true)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, true)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, false)
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)
        startTimerFromZero()

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.OFFLINE_FALLBACK,
            peerName = safeRider,
            callBannerLabel = "Connected",
            isAdminInitiated = true,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = "Admin call active for $safeRider"
        )
        announce(adminIncomingPrompt(languageCode), languageCode)
    }

    private fun rejectBecauseAdminOffline(peerName: String, isAdminInitiated: Boolean) {
        stopRingtone()
        stopTimer()
        val stopIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        runCatching { context.startService(stopIntent) }
        configureAudioFocus(active = false)

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.ENDED,
            peerName = sanitizeDisplayName(peerName, fallback = if (isAdminInitiated) "Rider" else "Admin"),
            callBannerLabel = "Call Unavailable",
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = false,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = "Admin is offline. Call not available."
        )
    }

    fun toggleMute(): Boolean {
        val nextMuted = !_sessionState.value.isMuted
        runCatching { audioManager?.isMicrophoneMute = nextMuted }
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

    fun declineOrEndCall() {
        endCall()
    }

    fun endCall() {
        stopRingtone()
        stopTimer()

        val stopIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        runCatching { context.startService(stopIntent) }

        configureAudioFocus(active = false)
        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.ENDED,
            peerName = "",
            callBannerLabel = "Call Ended",
            isAdminInitiated = false,
            isMuted = false,
            isSpeakerOn = false,
            isNumberHidden = true,
            elapsedSeconds = elapsedSeconds,
            formattedTimer = formatDuration(elapsedSeconds),
            statusMessage = "Call ended"
        )
    }

    fun release() {
        endCall()
        runCatching {
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }

    private fun startRingtone() {
        runCatching {
            stopRingtone()
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ringtone = RingtoneManager.getRingtone(context, uri)?.apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    isLooping = true
                }
                play()
            }
        }
    }

    private fun stopRingtone() {
        runCatching {
            ringtone?.stop()
            ringtone = null
        }
    }

    private fun startTimerFromZero() {
        elapsedSeconds = 0L
        isTimerRunning = true
        mainHandler.removeCallbacks(timerRunnable)
        mainHandler.postDelayed(timerRunnable, 1000L)
    }

    private fun stopTimer() {
        isTimerRunning = false
        mainHandler.removeCallbacks(timerRunnable)
    }

    private fun formatDuration(totalSeconds: Long): String {
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    private fun sanitizeDisplayName(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("[+\\d][\\d\\s-]{5,}"), "").trim()
        return if (cleaned.isBlank()) fallback else cleaned
    }

    private fun adminIncomingPrompt(lang: String): String = when (lang.lowercase()) {
        "as" -> "এডমিনে কল কৰিছে, অনুগ্ৰহ কৰি একচেপ্ট কৰক।"
        "bn" -> "অ্যাডমিন কল করেছেন, অনুগ্রহ করে অ্যাক্সেপ্ট করুন।"
        "en" -> "Admin is calling, please accept the call."
        else -> "एडमिन ने कॉल किया है, आप एक्सेप्ट कीजिए।"
    }

    private fun riderIncomingPrompt(name: String, lang: String): String = when (lang.lowercase()) {
        "as" -> "ৰাইডাৰ $name এ কল কৰিছে, ৰিচিভ কৰক।"
        "bn" -> "রাইডার $name কল করেছেন, রিসিভ করুন।"
        "en" -> "Rider $name is calling, please receive."
        else -> "राइडर $name ने कॉल किया है, रिसीव कीजिए।"
    }

    private fun acceptedPrompt(name: String, lang: String): String = when (lang.lowercase()) {
        "as" -> "$name এ একচেপ্ট কৰি লৈছে, আপুনি কথা পাতক।"
        "bn" -> "$name অ্যাক্সেপ্ট করে নিয়েছে, আপনি কথা বলুন।"
        "en" -> "$name has accepted the call, you can speak now."
        else -> "$name ने एक्सेप्ट कर लिया है, आप बात कीजिए।"
    }

    private fun announce(text: String, languageCode: String) {
        if (!ttsReady) {
            pendingSpeech = text to languageCode
            return
        }
        speakInternal(text, languageCode)
    }

    private fun speakInternal(text: String, languageCode: String) {
        runCatching {
            val locale = when (languageCode.lowercase()) {
                "as" -> Locale("as", "IN")
                "bn" -> Locale("bn", "IN")
                "en" -> Locale.ENGLISH
                else -> Locale("hi", "IN")
            }
            tts?.language = locale
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "csp_call_tts")
        }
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
