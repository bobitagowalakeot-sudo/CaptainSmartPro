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
    private var activeLanguageCode: String = "hi"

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

    fun startIncomingRing(
        callerName: String,
        isFromAdmin: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = activeLanguageCode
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
        stopTimer()
        elapsedSeconds = 0L
        startRingtone()

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.RINGING_INCOMING,
            peerName = safeName,
            callBannerLabel = incomingLabel(lang),
            isAdminInitiated = isFromAdmin,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isFromAdmin) adminCallingLabel(lang) else riderCallingLabel(safeName, lang)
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
        }
        startForegroundCallService(serviceIntent)
    }

    fun startOnlineCall(
        peerName: String,
        isAdminInitiated: Boolean,
        isAdminOnline: Boolean = true,
        languageCode: String = activeLanguageCode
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
        elapsedSeconds = 0L

        _sessionState.value = VoiceSessionInfo(
            state = VoiceCallState.CONNECTING,
            peerName = safePeer,
            callBannerLabel = callingLabel(lang),
            isAdminInitiated = isAdminInitiated,
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = if (isAdminInitiated) callingPeerLabel(safePeer, lang) else adminCallingLabel(lang)
        )

        val serviceIntent = Intent(context, CallForegroundService::class.java).apply {
            action = CallSessionBridge.ACTION_START_CALL
            putExtra(CallSessionBridge.EXTRA_PEER_LABEL, safePeer)
            putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isAdminInitiated)
            putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, false)
            putExtra(CallSessionBridge.EXTRA_IS_RINGING, true)
            putExtra(CallSessionBridge.EXTRA_CALL_DIRECTION, "OUTGOING")
        }
        startForegroundCallService(serviceIntent)

        configureAudioFocus(active = true)
        applySpeakerRouting(speakerOn = true)

        if (isAdminInitiated) {
            announce(adminIncomingPrompt(lang), lang)
        }
    }

    fun acceptIncomingCall(
        peerName: String? = null,
        languageCode: String = activeLanguageCode
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang
        announce(acceptButtonPrompt(lang), lang)
        markCallConnected(peerName = peerName, languageCode = lang)
    }

    fun markCallConnected(
        peerName: String? = null,
        languageCode: String = activeLanguageCode
    ) {
        val lang = normalizeLang(languageCode)
        activeLanguageCode = lang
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
            callBannerLabel = connectedLabel(lang),
            isMuted = false,
            isSpeakerOn = true,
            isNumberHidden = true,
            elapsedSeconds = 0L,
            formattedTimer = "00:00",
            statusMessage = connectedWithLabel(targetPeer, lang)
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
            statusMessage = connectedWithLabel(safeRider, lang)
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
            statusMessage = msg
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
        endCall(lang)
    }

    fun endCall(languageCode: String = activeLanguageCode) {
        val lang = normalizeLang(languageCode)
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
            callBannerLabel = endedLabel(lang),
            isAdminInitiated = false,
            isMuted = false,
            isSpeakerOn = false,
            isNumberHidden = true,
            elapsedSeconds = elapsedSeconds,
            formattedTimer = formatDuration(elapsedSeconds),
            statusMessage = endedLabel(lang)
        )
    }

    fun release() {
        endCall(activeLanguageCode)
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
            val locale = when (languageCode) {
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
