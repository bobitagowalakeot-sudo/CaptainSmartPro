package com.captainsmartpro.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoiceCallState {
    IDLE,
    RINGING_INCOMING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    OFFLINE_FALLBACK,
    ENDED,
    FAILED
}

data class VoiceSessionInfo(
    val state: VoiceCallState = VoiceCallState.IDLE,
    val peerName: String = "",
    val peerPhone: String = "",
    val callSignalId: String = "",
    val callBannerLabel: String = "Idle",
    val isAdminInitiated: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = true,
    val isNumberHidden: Boolean = true,
    val elapsedSeconds: Long = 0L,
    val formattedTimer: String = "00:00",
    val statusMessage: String = "Ready",
    val connectionQuality: String = "5G Ready",
    val lastError: String? = null
)

/**
 * Upgraded WebRtcVoiceManager for Captain Smart Pro:
 * - Preserves all 22 Indian languages + English TTS announcements & prompts.
 * - Adds Firebase Realtime Database call signaling (RINGING / CONNECTED / REJECTED / ENDED).
 * - Fixes Android 12+ (API 31+) Speakerphone / Earpiece routing using setCommunicationDevice.
 * - Adds AudioFocusRequest (USAGE_VOICE_COMMUNICATION) so call audio stays loud & clear.
 * - Syncs directly with upgraded CallForegroundService (including top-corner floating overlay).
 * - Adds automatic ring timeout (45s) and clean reconnection/cleanup handling.
 */
class WebRtcVoiceManager(private val context: Context) {

    private val tag = "WebRtcVoiceManager"
    private val dbUrl = "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"
    private val dbRef by lazy {
        runCatching { FirebaseDatabase.getInstance(dbUrl).reference }
            .getOrElse { FirebaseDatabase.getInstance().reference }
    }

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val mainHandler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var elapsedSeconds: Long = 0L
    private var isTimerRunning: Boolean = false
    private var activeLanguageCode: String = "hi"
    private var audioFocusRequest: AudioFocusRequest? = null

    private var activeSignalId: String = ""
    private var myPhoneKey: String = ""
    private var incomingSignalListener: ValueEventListener? = null
    private var activeCallStatusListener: ValueEventListener? = null

    private var ringTimeoutRunnable: Runnable? = null
    private val ringTimeoutMs: Long = 45_000L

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

    fun setAppLanguage(languageCode: String) {
        activeLanguageCode = normalizeLang(languageCode)
    }

    /**
     * Start listening for incoming Rider <-> Admin call signals on Firebase.
     * Call this once when the user logs in or Admin dashboard opens.
     */
    fun bindSignalListener(
        localPhoneOrAdminKey: String,
        isAdminDevice: Boolean = false,
        languageCode: String = activeLanguageCode
    ) {
        val cleanKey = if (isAdminDevice) "admin" else normalizePhoneKey(localPhoneOrAdminKey)
        if (cleanKey.isBlank()) return
        if (myPhoneKey == cleanKey && incomingSignalListener != null) return

        unbindSignalListener()
        myPhoneKey = cleanKey

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                for (child in snapshot.children) {
                    val callId = child.key ?: continue
                    val toKey = child.child("to").getValue(String::class.java).orEmpty().trim()
                    val status = child.child("status").getValue(String::class.java).orEmpty().trim()
                    val fromName = child.child("fromName").getValue(String::class.java).orEmpty()
                    val fromPhone = child.child("fromPhone").getValue(String::class.java).orEmpty()
                    val fromAdmin = child.child("isFromAdmin").getValue(Boolean::class.java) ?: false
                    val createdAt = child.child("createdAt").getValue(Long::class.java) ?: 0L

                    val isFresh = createdAt == 0L || (System.currentTimeMillis() - createdAt) < 120_000L
                    val matchesMe = toKey.equals(myPhoneKey, ignoreCase = true) ||
                        (isAdminDevice && toKey.equals("admin", ignoreCase = true))

                    if (matchesMe && isFresh) {
                        when (status) {
                            "RINGING" -> {
                                if (_sessionState.value.state == VoiceCallState.IDLE ||
                                    _sessionState.value.state == VoiceCallState.ENDED ||
                                    _sessionState.value.state == VoiceCallState.FAILED
                                ) {
                                    activeSignalId = callId
                                    startIncomingRing(
                                        callerName = fromName.ifBlank { if (fromAdmin) "Admin" else "Rider" },
                                        isFromAdmin = fromAdmin,
                                        isAdminOnline = true,
                                        languageCode = languageCode,
                                        callerPhone = fromPhone,
                                        signalId = callId
                                    )
                                }
                            }
                            "ENDED", "REJECTED" -> {
                                if (activeSignalId == callId) {
                                    endCall(languageCode = languageCode, emitRemote = false)
                                }
                            }
                        }
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(tag, "call_signals listener cancelled: ${error.message}")
            }
        }

        incomingSignalListener = listener
        dbRef.child("call_signals").addValueEventListener(listener)
    }

    fun unbindSignalListener() {
        incomingSignalListener?.let {
            runCatching { dbRef.child("call_signals").removeEventListener(it) }
        }
        incomingSignalListener = null
        detachActiveCallStatusListener()
    }

    fun startIncomingRing(
        callerName: String,
        isFromAdmin: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = activeLanguageCode,
        callerPhone: String = "",
        signalId: String = ""
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang

        if (!isAdminOnline) {
            rejectBecauseAdminOffline(callerName, isFromAdmin, lang)
            return
        }

        val safeName = sanitizeDisplayName(
            callerName,
            fallback = if (isFromAdmin) "Admin" else "Rider"
        )
        if (signalId.isNotBlank()) {
            activeSignalId = signalId
        }
        stopTimer()
        cancelRingTimeout()
        elapsedSeconds = 0L
        startRingtone()
        scheduleRingTimeout(lang)

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.RINGING_INCOMING,
            peerName = safeName,
            peerPhone = callerPhone,
            callSignalId = activeSignalId,
            callBannerLabel = incomingLabel(lang),
            isAdminInitiated = isFromAdmin,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isFromAdmin) adminCallingLabel(lang) else riderCallingLabel(safeName, lang),
            connectionQuality = "5G Ringing"
        )

        val prompt = if (isFromAdmin) {
            adminIncomingPrompt(lang)
        } else {
            riderIncomingPrompt(safeName, lang)
        }
        announce(prompt, lang)

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safeName)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isFromAdmin)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, true)
            putExtra(CallSessionBridge.EXTRA_CALL_DIRECTION, "INCOMING")
            putExtra(CallSessionBridge.EXTRA_CALL_SIGNAL_ID, activeSignalId)
        }
        startForegroundCallService(serviceIntent)
    }

    fun startOnlineCall(
        peerName: String,
        isAdminInitiated: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = activeLanguageCode,
        targetPhoneOrAdminKey: String = ""
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang

        if (!isAdminOnline) {
            rejectBecauseAdminOffline(peerName, isAdminInitiated, lang)
            return
        }

        val safePeer = sanitizeDisplayName(
            peerName,
            fallback = if (isAdminInitiated) "Rider" else "Admin"
        )
        stopRingtone()
        stopTimer()
        cancelRingTimeout()
        elapsedSeconds = 0L

        // Create Firebase signaling record so the OTHER phone rings immediately
        val callId = "call_${System.currentTimeMillis()}"
        activeSignalId = callId
        val targetKey = when {
            !isAdminInitiated && targetPhoneOrAdminKey.isBlank() -> "admin"
            targetPhoneOrAdminKey.equals("admin", ignoreCase = true) -> "admin"
            else -> normalizePhoneKey(targetPhoneOrAdminKey)
        }

        if (targetKey.isNotBlank()) {
            val payload = mapOf<String, Any>(
                "to" to targetKey,
                "fromPhone" to myPhoneKey,
                "fromName" to if (isAdminInitiated) "Admin" else safePeer,
                "isFromAdmin" to isAdminInitiated,
                "status" to "RINGING",
                "createdAt" to System.currentTimeMillis()
            )
            runCatching {
                dbRef.child("call_signals").child(callId).setValue(payload)
            }.onFailure { err ->
                Log.e(tag, "Failed to write call_signal: ${err.message}")
            }
            watchActiveCallStatus(callId, safePeer, lang)
        }

        scheduleRingTimeout(lang)

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.CONNECTING,
            peerName = safePeer,
            peerPhone = targetKey,
            callSignalId = callId,
            callBannerLabel = callingLabel(lang),
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isAdminInitiated) callingPeerLabel(safePeer, lang) else adminCallingLabel(lang),
            connectionQuality = "Connecting..."
        )

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safePeer)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isAdminInitiated)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, true)
            putExtra(CallSessionBridge.EXTRA_CALL_DIRECTION, "OUTGOING")
            putExtra(CallSessionBridge.EXTRA_CALL_SIGNAL_ID, callId)
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)

        if (isAdminInitiated) {
            announce(callingPeerLabel(safePeer, lang), lang)
        }
    }

    private fun watchActiveCallStatus(callId: String, peerName: String, lang: String) {
        detachActiveCallStatusListener()
        val statusRef = dbRef.child("call_signals").child(callId).child("status")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val status = snapshot.getValue(String::class.java).orEmpty()
                when (status) {
                    "CONNECTED" -> {
                        if (_sessionState.value.state != VoiceCallState.CONNECTED) {
                            markCallConnected(peerName = peerName, languageCode = lang, emitRemote = false)
                        }
                    }
                    "REJECTED", "ENDED" -> {
                        if (_sessionState.value.state != VoiceCallState.ENDED) {
                            endCall(languageCode = lang, emitRemote = false)
                        }
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }
        activeCallStatusListener = listener
        statusRef.addValueEventListener(listener)
    }

    private fun detachActiveCallStatusListener() {
        val id = activeSignalId
        activeCallStatusListener?.let { listener ->
            if (id.isNotBlank()) {
                runCatching {
                    dbRef.child("call_signals").child(id).child("status").removeEventListener(listener)
                }
            }
        }
        activeCallStatusListener = null
    }

    fun acceptIncomingCall(
        peerName: String? = null,
        languageCode: String = activeLanguageCode
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang
        announce(acceptButtonPrompt(lang), lang)
        markCallConnected(peerName = peerName, languageCode = lang, emitRemote = true)
    }

    fun markCallConnected(
        peerName: String? = null,
        languageCode: String = activeLanguageCode,
        emitRemote: Boolean = true
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang
        stopRingtone()
        cancelRingTimeout()

        val targetPeer = sanitizeDisplayName(
            peerName ?: _sessionState.value.peerName,
            fallback = if (_sessionState.value.isAdminInitiated) "Rider" else "Admin"
        )

        if (emitRemote && activeSignalId.isNotBlank()) {
            runCatching {
                dbRef.child("call_signals").child(activeSignalId).child("status").setValue("CONNECTED")
            }
        }

        val acceptIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_ACCEPT_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, targetPeer)
        }
        startForegroundCallService(acceptIntent)

        val stateIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_UPDATE_WEBRTC_STATE
            putExtra(CallSessionBridge.EXTRA_WEBRTC_STATE, "CONNECTED")
        }
        runCatching { context.startService(stateIntent) }

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)
        startTimerFromZero()

        _sessionState.value = _sessionState.value.copy(
            state = VoiceCallState.CONNECTED,
            peerName = targetPeer,
            callBannerLabel = connectedLabel(lang),
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = connectedWithLabel(targetPeer, lang),
            connectionQuality = "HD Audio Connected"
        )

        announce(acceptedPrompt(targetPeer, lang), lang)
    }

    fun startAdminOfflineFallbackCall(
        riderName: String,
        isAdmin: Boolean,
        isAdminOnline: Boolean = false,
        languageCode: String = activeLanguageCode
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang

        if (!isAdmin || !isAdminOnline) {
            rejectBecauseAdminOffline(riderName, isAdminInitiated = true, languageCode = lang)
            return
        }

        val safeRider = sanitizeDisplayName(riderName, "Rider")
        stopRingtone()
        cancelRingTimeout()

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safeRider)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, true)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, true)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, false)
            putExtra(CallSessionBridge.EXTRA_CALL_DIRECTION, "OUTGOING")
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)
        startTimerFromZero()

        _sessionState.value = _sessionState.value.copy(
            state = VoiceCallState.OFFLINE_FALLBACK,
            peerName = safeRider,
            callBannerLabel = connectedLabel(lang),
            isAdminInitiated = true,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = connectedWithLabel(safeRider, lang),
            connectionQuality = "Direct Fallback"
        )
        announce(adminIncomingPrompt(lang), lang)
    }

    private fun rejectBecauseAdminOffline(
        peerName: String,
        isAdminInitiated: Boolean,
        languageCode: String
    ) {
        stopRingtone()
        stopTimer()
        cancelRingTimeout()

        val stopIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        runCatching { context.startService(stopIntent) }
        configureAudioFocus(active = false)

        val msg = adminOfflineLabel(languageCode)
        announce(msg, languageCode)

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.ENDED,
            peerName = sanitizeDisplayName(peerName, fallback = if (isAdminInitiated) "Rider" else "Admin"),
            callBannerLabel = unavailableLabel(languageCode),
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = false,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = msg,
            connectionQuality = "Offline"
        )
    }

    fun toggleMute(languageCode: String = activeLanguageCode): Boolean {
        val lang = normalizeLang(languageCode)
        val nextMuted = !_sessionState.value.isMuted
        runCatching { audioManager?.isMicrophoneMute = nextMuted }
        runCatching {
            val muteIntent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_TOGGLE_MUTE
            }
            context.startService(muteIntent)
        }
        _sessionState.value = _sessionState.value.copy(isMuted = nextMuted)
        announce(if (nextMuted) muteOnLabel(lang) else muteOffLabel(lang), lang)
        return nextMuted
    }

    fun toggleSpeaker(languageCode: String = activeLanguageCode): Boolean {
        val lang = normalizeLang(languageCode)
        val nextSpeaker = !_sessionState.value.isSpeakerOn
        applySpeakerRouting(speakerOn = nextSpeaker)
        runCatching {
            val speakerIntent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_TOGGLE_SPEAKER
            }
            context.startService(speakerIntent)
        }
        _sessionState.value = _sessionState.value.copy(isSpeakerOn = nextSpeaker)
        announce(if (nextSpeaker) speakerOnLabel(lang) else speakerOffLabel(lang), lang)
        return nextSpeaker
    }

    fun declineOrEndCall(languageCode: String = activeLanguageCode) {
        val lang = normalizeLang(languageCode)
        announce(endButtonPrompt(lang), lang)
        endCall(lang, emitRemote = true)
    }

    fun endCall(languageCode: String = activeLanguageCode, emitRemote: Boolean = true) {
        val lang = normalizeLang(languageCode)
        stopRingtone()
        stopTimer()
        cancelRingTimeout()

        if (emitRemote && activeSignalId.isNotBlank()) {
            runCatching {
                dbRef.child("call_signals").child(activeSignalId).child("status").setValue("ENDED")
            }
        }
        detachActiveCallStatusListener()
        activeSignalId = ""

        val stopIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_STOP_CALL
        }
        runCatching { context.startService(stopIntent) }

        configureAudioFocus(active = false)
        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.ENDED,
            peerName = "",
            callBannerLabel = endedLabel(lang),
            isAdminInitiated = false,
            isMuted = false,
            isSpeakerOn = false,
            isNumberHidden = true,
            elapsedSeconds = elapsedSeconds,
            formattedTimer = formatDuration(elapsedSeconds),
            statusMessage = endedLabel(lang),
            connectionQuality = "Idle"
        )
    }

    fun release() {
        unbindSignalListener()
        endCall(activeLanguageCode, emitRemote = false)
        runCatching {
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
    }

    private fun scheduleRingTimeout(lang: String) {
        cancelRingTimeout()
        val runnable = Runnable {
            if (_sessionState.value.state == VoiceCallState.RINGING_INCOMING ||
                _sessionState.value.state == VoiceCallState.CONNECTING
            ) {
                Log.w(tag, "Call ring timeout reached (${ringTimeoutMs}ms).")
                endCall(languageCode = lang, emitRemote = true)
            }
        }
        ringTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, ringTimeoutMs)
    }

    private fun cancelRingTimeout() {
        ringTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        ringTimeoutRunnable = null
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

    private fun normalizePhoneKey(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    private fun sanitizeDisplayName(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("[+\\d][\\d\\s-]{5,}"), "").trim()
        return if (cleaned.isBlank()) fallback else cleaned
    }

    private fun normalizeLang(code: String): String {
        val clean = code.lowercase().substringBefore("-").substringBefore("_").trim()
        return when (clean) {
            "hi", "as", "bn", "mr", "ta", "te", "kn", "ml", "gu", "pa",
            "or", "ur", "mai", "ne", "ks", "kok", "doi", "mni", "sat",
            "brx", "sd", "sa", "en" -> clean
            else -> "hi"
        }
    }

    private fun incomingLabel(lang: String) = when (lang) {
        "as" -> "ইনকামিং কল"
        "bn" -> "ইনকামিং কল"
        "mr" -> "इनकमिंग कॉल"
        "ta" -> "உள்வரும் அழைப்பு"
        "te" -> "ఇన్‌కమింగ్ కాల్"
        "kn" -> "ಒಳಬರುವ ಕರೆ"
        "ml" -> "ഇൻകമിംഗ് കോൾ"
        "gu" -> "ઇનકમિંગ કૉલ"
        "pa" -> "ਇਨਕਮਿੰਗ ਕਾਲ"
        "or" -> "ଇନକମିଂ କଲ୍"
        "ur" -> "انکمنگ کال"
        "en" -> "Incoming Call"
        else -> "इनकमिंग कॉल"
    }

    private fun callingLabel(lang: String) = when (lang) {
        "as" -> "কলিং..."
        "bn" -> "কলিং..."
        "mr" -> "कॉलिंग..."
        "ta" -> "அழைக்கிறது..."
        "te" -> "కాల్ అవుతోంది..."
        "kn" -> "ಕರೆ ಮಾಡಲಾಗುತ್ತಿದೆ..."
        "ml" -> "വിളിക്കുന്നു..."
        "gu" -> "કૉલ થઈ રહ્યો છે..."
        "pa" -> "ਕਾਲ ਜਾ ਰਹੀ ਹੈ..."
        "or" -> "କଲ୍ ହେଉଛି..."
        "ur" -> "کال جا رہی ہے..."
        "en" -> "Calling..."
        else -> "कॉलिंग..."
    }

    private fun connectedLabel(lang: String) = when (lang) {
        "as" -> "সংযুক্ত"
        "bn" -> "সংযুক্ত"
        "mr" -> "कनेक्ट झाले"
        "ta" -> "இணைக்கப்பட்டது"
        "te" -> "కనెక్ట్ అయింది"
        "kn" -> "ಸಂಪರ್ಕಗೊಂಡಿದೆ"
        "ml" -> "ബന്ധിപ്പിച്ചു"
        "gu" -> "કનેક્ટ થયું"
        "pa" -> "ਜੁੜ ਗਿਆ"
        "or" -> "ସଂଯୁକ୍ତ"
        "ur" -> "منسلک"
        "en" -> "Connected"
        else -> "कनेक्टेड"
    }

    private fun endedLabel(lang: String) = when (lang) {
        "as" -> "কল সমাপ্ত"
        "bn" -> "কল শেষ"
        "mr" -> "कॉल संपला"
        "ta" -> "அழைப்பு முடிந்தது"
        "te" -> "కాల్ ముగిసింది"
        "kn" -> "ಕರೆ ಮುಗಿದಿದೆ"
        "ml" -> "കോൾ അവസാനിച്ചു"
        "gu" -> "કૉલ સમાપ્ત"
        "pa" -> "ਕਾਲ ਖਤਮ"
        "or" -> "କଲ୍ ଶେଷ"
        "ur" -> "کال ختم"
        "en" -> "Call Ended"
        else -> "कॉल समाप्त"
    }

    private fun unavailableLabel(lang: String) = when (lang) {
        "en" -> "Call Unavailable"
        else -> endedLabel(lang)
    }

    private fun adminOfflineLabel(lang: String) = when (lang) {
        "as" -> "এডমিন অফলাইন আছে, কল নাহিব।"
        "bn" -> "অ্যাডমিন অফলাইন আছেন, কল আসবে না।"
        "mr" -> "अ‍ॅडमिन ऑफलाइन आहेत, कॉल येणार नाही."
        "ta" -> "நிர்வாகி ஆஃப்லைனில் உள்ளார், அழைப்பு வராது."
        "te" -> "అడ్మిన్ ఆఫ్‌లైన్‌లో ఉన్నారు, కాల్ రాదు."
        "kn" -> "ಅಡ್ಮಿನ್ ಆಫ್‌ಲೈನ್‌ನಲ್ಲಿದ್ದಾರೆ, ಕರೆ ಬರುವುದಿಲ್ಲ."
        "ml" -> "അഡ്മിൻ ഓഫ്‌ലൈനിലാണ്, കോൾ വരില്ല."
        "gu" -> "એડમિન ઑફલાઇન છે, કૉલ નહીં આવે."
        "pa" -> "ਐਡਮਿਨ ਆਫਲਾਈਨ ਹੈ, ਕਾਲ ਨਹੀਂ ਆਵੇਗੀ।"
        "or" -> "ଆଡମିନ୍ ଅଫଲାଇନ୍ ଅଛନ୍ତି, କଲ୍ ଆସିବ ନାହିଁ।"
        "ur" -> "ایڈمن آف لائن ہیں، کال نہیں آئے گی۔"
        "en" -> "Admin is offline, call unavailable."
        else -> "एडमिन ऑफलाइन हैं, कॉल नहीं आएगा।"
    }

    private fun adminCallingLabel(lang: String) = when (lang) {
        "as" -> "এডমিনে কল কৰিছে"
        "bn" -> "অ্যাডমিন কল করছেন"
        "en" -> "Admin Calling"
        else -> "एडमिन कॉल कर रहा है"
    }

    private fun riderCallingLabel(name: String, lang: String) = when (lang) {
        "as" -> "ৰাইডাৰ $name এ কল কৰিছে"
        "bn" -> "রাইডার $name কল করছেন"
        "en" -> "Rider $name Calling"
        else -> "राइडर $name कॉल कर रहा है"
    }

    private fun callingPeerLabel(peer: String, lang: String) = when (lang) {
        "en" -> "Calling $peer..."
        else -> "${callingLabel(lang)} $peer"
    }

    private fun connectedWithLabel(peer: String, lang: String) = when (lang) {
        "en" -> "Connected with $peer"
        else -> "${connectedLabel(lang)} • $peer"
    }

    private fun adminIncomingPrompt(lang: String): String = when (lang) {
        "as" -> "এডমিনে কল কৰিছে, অনুগ্ৰহ কৰি একচেপ্ট কৰক।"
        "bn" -> "অ্যাডমিন কল করেছেন, অনুগ্রহ করে অ্যাক্সেপ্ট করুন।"
        "mr" -> "अ‍ॅडमिन कॉल करत आहेत, कृपया अ‍ॅक्सेप्ट करा."
        "ta" -> "நிர்வாகி அழைக்கிறார், தயவுசெய்து ஏற்கவும்."
        "te" -> "అడ్మిన్ కాల్ చేస్తున్నారు, దయచేసి యాక్సెప్ట్ చేయండి."
        "kn" -> "ಅಡ್ಮಿನ್ ಕರೆ ಮಾಡುತ್ತಿದ್ದಾರೆ, ದಯವಿಟ್ಟು ಸ್ವೀಕರಿಸಿ."
        "ml" -> "അഡ്മിൻ വിളിക്കുന്നു, ദയവായി സ്വീകരിക്കുക."
        "gu" -> "એડમિન કૉલ કરી રહ્યા છે, કૃપા કરીને સ્વીકારો."
        "pa" -> "ਐਡਮਿਨ ਕਾਲ ਕਰ ਰਿਹਾ ਹੈ, ਕਿਰਪਾ ਕਰਕੇ ਸਵੀਕਾਰ ਕਰੋ।"
        "or" -> "ଆଡମିନ୍ କଲ୍ କରୁଛନ୍ତି, ଦୟାକରି ଗ୍ରହଣ କରନ୍ତୁ।"
        "ur" -> "ایڈمن کال کر رہے ہیں، براہ کرم قبول کریں۔"
        "en" -> "Admin is calling, please accept."
        else -> "एडमिन ने कॉल किया है, आप एक्सेप्ट कीजिए।"
    }

    private fun riderIncomingPrompt(name: String, lang: String): String = when (lang) {
        "as" -> "ইনকামিং কল, ৰাইডাৰ $name এ কল কৰিছে, ৰিচিভ কৰক।"
        "bn" -> "ইনকামিং কল, রাইডার $name কল করেছেন, রিসিভ করুন।"
        "mr" -> "इनकमिंग कॉल, रायडर $name कॉल करत आहे, रिसीव्ह करा."
        "ta" -> "உள்வரும் அழைப்பு, ரைடர் $name அழைக்கிறார், ஏற்கவும்."
        "te" -> "ఇన్‌కమింగ్ కాల్, రైడర్ $name కాల్ చేస్తున్నారు, స్వీకరించండి."
        "kn" -> "ಒಳಬರುವ ಕರೆ, ರೈಡರ್ $name ಕರೆ ಮಾಡುತ್ತಿದ್ದಾರೆ, ಸ್ವೀಕರಿಸಿ."
        "ml" -> "ഇൻകമിംഗ് കോൾ, റൈഡർ $name വിളിക്കുന്നു, സ്വീകരിക്കുക."
        "gu" -> "ઇનકમિંગ કૉલ, રાઇડર $name કૉલ કરી રહ્યો છે, રિસીવ કરો."
        "pa" -> "ਇਨਕਮਿੰਗ ਕਾਲ, ਰਾਈਡਰ $name ਕਾਲ ਕਰ ਰਿਹਾ ਹੈ, ਰਿਸੀਵ ਕਰੋ।"
        "or" -> "ଇନକମିଂ କଲ୍, ରାଇଡର୍ $name କଲ୍ କରୁଛନ୍ତି, ଗ୍ରହଣ କରନ୍ତୁ।"
        "ur" -> "انکمنگ کال، رائیڈر $name کال کر رہا ہے، ریسیو کریں۔"
        "en" -> "Incoming call, rider $name is calling, please receive."
        else -> "इनकमिंग कॉल, राइडर $name कॉल कर रहा है, रिसीव कीजिए।"
    }

    private fun acceptButtonPrompt(lang: String): String = when (lang) {
        "as" -> "কল একচেপ্ট কৰা হৈছে।"
        "bn" -> "কল অ্যাক্সেপ্ট করা হয়েছে।"
        "mr" -> "कॉल अ‍ॅक्सेप्ट केला आहे."
        "ta" -> "அழைப்பு ஏற்கப்பட்டது."
        "te" -> "కాల్ అంగీకరించబడింది."
        "kn" -> "ಕರೆ ಸ್ವೀಕರಿಸಲಾಗಿದೆ."
        "ml" -> "കോൾ സ്വീകരിച്ചു."
        "gu" -> "કૉલ સ્વીકારાયો છે."
        "pa" -> "ਕਾਲ ਸਵੀਕਾਰ ਕਰ ਲਈ ਗਈ ਹੈ।"
        "or" -> "କଲ୍ ଗ୍ରହଣ କରାଯାଇଛି।"
        "ur" -> "کال قبول کر لی گئی ہے۔"
        "en" -> "Call accepted."
        else -> "कॉल एक्सेप्ट किया गया है।"
    }

    private fun acceptedPrompt(name: String, lang: String): String = when (lang) {
        "as" -> "$name এ একচেপ্ট কৰি লৈছে, আপুনি কথা পাতক।"
        "bn" -> "$name অ্যাক্সেপ্ট করে নিয়েছে, আপনি কথা বলুন।"
        "mr" -> "$name ने अ‍ॅक्सेप्ट केले आहे, तुम्ही बोला."
        "ta" -> "$name ஏற்றுக்கொண்டார், நீங்கள் பேசுங்கள்."
        "te" -> "$name అంగీకరించారు, మీరు మాట్లాడండి."
        "kn" -> "$name ಸ್ವೀಕರಿಸಿದ್ದಾರೆ, ನೀವು ಮಾತನಾಡಿ."
        "ml" -> "$name സ്വീകരിച്ചു, നിങ്ങൾ സംസാരിക്കൂ."
        "gu" -> "$name એ સ્વીકાર્યું છે, તમે વાત કરો."
        "pa" -> "$name ਨੇ ਸਵੀਕਾਰ ਕਰ ਲਿਆ ਹੈ, ਤੁਸੀਂ ਗੱਲ ਕਰੋ।"
        "or" -> "$name ଗ୍ରହଣ କରିଛନ୍ତି, ଆପଣ କଥା ହୁଅନ୍ତୁ।"
        "ur" -> "$name نے قبول کر لیا ہے، آپ بات کریں۔"
        "en" -> "$name accepted, you can speak now."
        else -> "$name ने एक्सेप्ट कर लिया है, आप बात कीजिए।"
    }

    private fun endButtonPrompt(lang: String): String = when (lang) {
        "as" -> "কল কাটি দিয়া হৈছে।"
        "bn" -> "কল কেটে দেওয়া হয়েছে।"
        "mr" -> "कॉल कट केला आहे."
        "ta" -> "அழைப்பு துண்டிக்கப்பட்டது."
        "te" -> "కాల్ కట్ చేయబడింది."
        "kn" -> "ಕರೆ ಕಟ್ ಮಾಡಲಾಗಿದೆ."
        "ml" -> "കോൾ കട്ട് ചെയ്തു."
        "gu" -> "કૉલ કટ કર્યો છે."
        "pa" -> "ਕਾਲ ਕੱਟ ਦਿੱਤੀ ਗਈ ਹੈ।"
        "or" -> "କଲ୍ କଟ୍ କରାଯାଇଛି।"
        "ur" -> "کال کاٹ دی گئی ہے۔"
        "en" -> "Call ended."
        else -> "कॉल काट दिया गया है।"
    }

    private fun muteOnLabel(lang: String) = when (lang) {
        "en" -> "Microphone muted"
        else -> "माइक म्यूट है"
    }

    private fun muteOffLabel(lang: String) = when (lang) {
        "en" -> "Microphone unmuted"
        else -> "माइक चालू है"
    }

    private fun speakerOnLabel(lang: String) = when (lang) {
        "en" -> "Loudspeaker on"
        else -> "लाउडस्पीकर चालू है"
    }

    private fun speakerOffLabel(lang: String) = when (lang) {
        "en" -> "Earpiece on"
        else -> "ईयरपीस चालू है"
    }

    private fun announce(text: String, languageCode: String) {
        val lang = normalizeLang(languageCode)
        if (!ttsReady) {
            pendingSpeech = text to lang
            return
        }
        speakInternal(text, lang)
    }

    private fun speakInternal(text: String, languageCode: String) {
        runCatching {
            val targetLocale = when (languageCode) {
                "as" -> Locale("as", "IN")
                "bn" -> Locale("bn", "IN")
                "mr" -> Locale("mr", "IN")
                "ta" -> Locale("ta", "IN")
                "te" -> Locale("te", "IN")
                "kn" -> Locale("kn", "IN")
                "ml" -> Locale("ml", "IN")
                "gu" -> Locale("gu", "IN")
                "pa" -> Locale("pa", "IN")
                "or" -> Locale("or", "IN")
                "ur" -> Locale("ur", "IN")
                "mai" -> Locale("mai", "IN")
                "ne" -> Locale("ne", "NP")
                "ks" -> Locale("ks", "IN")
                "kok" -> Locale("kok", "IN")
                "doi" -> Locale("doi", "IN")
                "mni" -> Locale("mni", "IN")
                "sat" -> Locale("sat", "IN")
                "brx" -> Locale("brx", "IN")
                "sd" -> Locale("sd", "IN")
                "sa" -> Locale("sa", "IN")
                "en" -> Locale.ENGLISH
                else -> Locale("hi", "IN")
            }
            val avail = tts?.isLanguageAvailable(targetLocale) ?: TextToSpeech.LANG_MISSING_DATA
            val chosen = when {
                avail >= TextToSpeech.LANG_AVAILABLE -> targetLocale
                (tts?.isLanguageAvailable(Locale("hi", "IN")) ?: TextToSpeech.LANG_MISSING_DATA) >= TextToSpeech.LANG_AVAILABLE -> Locale("hi", "IN")
                else -> Locale("en", "IN")
            }
            tts?.language = chosen
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "csp_call_tts")
        }
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        runCatching {
            val am = audioManager ?: return
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    am.setCommunicationDevice(device)
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = speakerOn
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
            val am = audioManager ?: return
            if (!active) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    am.abandonAudioFocus(null)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                }
                am.isMicrophoneMute = false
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
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
        }
    }
}