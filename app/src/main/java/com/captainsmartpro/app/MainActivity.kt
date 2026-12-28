package com.captainsmartpro.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.max

private val NavyBg = Color(0xFF0A162E)
private val NavyPanel = Color(0xFF13264F)
private val NavyField = Color(0xFF0E1D3D)
private val GoldAccent = Color(0xFFE0B422)
private val GoldSoft = Color(0xFFFFF3C4)
private val GreenBtn = Color(0xFF1E9E4A)
private val RedBtn = Color(0xFFC62828)
private val BorderGold = Color(0xFFD4AF37)

enum class RiderVehicleType(val label: String) {
    BIKE("Bike"),
    SCOOTY("Scooty"),
    EV_SCOOTY("EV Scooty"),
    AUTO("Auto"),
    CAB("Cab"),
    E_RICKSHAW("E-Rickshaw")
}

enum class AppScreen {
    RIDER_HOME,
    SUBSCRIPTION_QR,
    LIVE_CHAT,
    GROUP_CHAT,
    REFER_EARN,
    HISTORY_12H,
    ADMIN_LOCK,
    ADMIN_DASHBOARD,
    ADMIN_RIDERS,
    ADMIN_BLOCKED,
    ADMIN_SUBSCRIBED,
    NOTIFICATIONS
}

enum class ProofStatus { PENDING, APPROVED, REJECTED }

data class RiderAccount(
    val id: String,
    val name: String,
    val phone: String,
    val vehicle: RiderVehicleType,
    val isOnline: Boolean,
    val isApproved: Boolean,
    val validityDays: Int,
    val hoursLeft: Int = 0,
    val earnings: Int = 0,
    val todayRides: Int = 0,
    val totalRides: Int = 0,
    val referralCount: Int = 0,
    val gps: String = "27.4728, 94.912",
    val isBlocked: Boolean = false
)

data class RideHistoryRecord(
    val id: String,
    val pickupKm: String,
    val dropKm: String,
    val amount: String,
    val pickupAddress: String,
    val dropAddress: String,
    val status: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class NotificationItem(
    val id: String,
    val title: String,
    val body: String,
    val fromAdmin: Boolean,
    val createdAtMillis: Long,
    val isRead: Boolean = false
)

data class ChatProofItem(
    val id: String,
    val senderName: String,
    val phone: String,
    val tag: String,
    val textOrMedia: String,
    val mediaUri: Uri? = null,
    val isAudio: Boolean = false,
    val isVideo: Boolean = false,
    val isPhoto: Boolean = false,
    val mediaResId: Int = android.R.drawable.ic_menu_gallery,
    val isGroup: Boolean = false,
    val createdAtMillis: Long,
    val status: ProofStatus = ProofStatus.PENDING
)

data class SocialLinkItem(
    val name: String,
    val badge: String,
    val color: Color,
    val url: String
)

private data class UiStrings(
    val homeTitle: String,
    val recharge: String,
    val todayRides: String,
    val totalRides: String,
    val pickupMax: String,
    val dropMax: String,
    val minFare: String,
    val onlyRapido: String,
    val playTts: String,
    val savePrefs: String,
    val ttsTtsOn: String,
    val ttsTtsOff: String,
    val ttsSaved: String,
    val ttsExpired: String
)

private fun stringsForLanguage(lang: String): UiStrings = when (lang) {
    "Hindi" -> UiStrings(
        "होम", "रिचार्ज", "आज की राइड", "कुल राइड्स",
        "पिकअप अधिकतम (Km)", "ड्रॉप अधिकतम (Km)", "न्यूनतम किराया + टिप (₹)",
        "सिर्फ Rapido", "आवाज / TTS", "सेटिंग्स सेव करें",
        "वॉइस अलर्ट चालू", "वॉइस अलर्ट बंद", "सेटिंग्स सेव हो गई", "प्लान खत्म है, पहले रिचार्ज करें"
    )
    "Assamese" -> UiStrings(
        "হোম", "ৰিচাৰ্জ", "আজিৰ ৰাইড", "মুঠ ৰাইড",
        "পিকআপ সৰ্বোচ্চ (Km)", "ড্ৰপ সৰ্বোচ্চ (Km)", "সৰ্বনিম্ন ভাৰা + টিপ (₹)",
        "কেৱল Rapido", "ভয়েছ / TTS", "ছেটিংছ সংৰক্ষণ কৰক",
        "ভয়েছ এলাৰ্ট অন", "ভয়েছ এলাৰ্ট অফ", "ছেটিংছ সংৰক্ষণ হ'ল", "প্লেন শেষ হৈছে, প্ৰথমে ৰিচাৰ্জ কৰক"
    )
    "Bengali" -> UiStrings(
        "হোম", "রিচার্জ", "আজকের রাইড", "মোট রাইড",
        "পিকআপ সর্বোচ্চ (Km)", "ড্রপ সর্বোচ্চ (Km)", "সর্বনিম্ন ভাড়া + টিপ (₹)",
        "শুধু Rapido", "ভয়েস / TTS", "সেটিংস সেভ করুন",
        "ভয়েস অ্যালার্ট চালু", "ভয়েস অ্যালার্ট বন্ধ", "সেটিংস সেভ হয়েছে", "প্ল্যান শেষ, আগে রিচার্জ করুন"
    )
    "Tamil" -> UiStrings(
        "முகப்பு", "ரீசார்ஜ்", "இன்றைய பயணம்", "மொத்த பயணம்",
        "பிக்கப் அதிகபட்சம் (Km)", "டிராப் அதிகபட்சம் (Km)", "குறைந்தபட்ச கட்டணம் (₹)",
        "Rapido மட்டும்", "குரல் / TTS", "அமைப்புகளைச் சேமி",
        "குரல் எச்சரிக்கை இயக்கப்பட்டது", "குரல் எச்சரிக்கை அணைக்கப்பட்டது", "சேமிக்கப்பட்டது", "திட்டம் முடிந்தது"
    )
    "Telugu" -> UiStrings(
        "హోమ్", "రీఛార్జ్", "నేటి రైడ్స్", "మొత్తం రైడ్స్",
        "పికప్ గరిష్టం (Km)", "డ్రాప్ గరిష్టం (Km)", "కనీస ఛార్జీ (₹)",
        "Rapido మాత్రమే", "వాయిస్ / TTS", "సెట్టింగ్స్ సేవ్ చేయండి",
        "వాయిస్ ఆన్", "వాయిస్ ఆఫ్", "సేవ్ చేయబడింది", "ప్లాన్ ముగిసింది"
    )
    "Kannada" -> UiStrings(
        "ಮುಖಪುಟ", "ರೀಚಾರ್ಜ್", "ಇಂದಿನ ರೈಡ್", "ಒಟ್ಟು ರೈಡ್",
        "ಪಿಕ್ಅಪ್ ಗರಿಷ್ಠ (Km)", "ಡ್ರಾಪ್ ಗರಿಷ್ಠ (Km)", "ಕನಿಷ್ಠ ದರ (₹)",
        "Rapido ಮಾತ್ರ", "ಧ್ವನಿ / TTS", "ಉಳಿಸಿ",
        "ಧ್ವನಿ ಆನ್", "ಧ್ವನಿ ಆಫ್", "ಉಳಿಸಲಾಗಿದೆ", "ಪ್ಲಾನ್ ಮುಗಿದಿದೆ"
    )
    "Malayalam" -> UiStrings(
        "ഹോം", "റീചാർജ്", "ഇന്നത്തെ യാത്ര", "ആകെ യാത്ര",
        "പിക്കപ്പ് പരമാവധി (Km)", "ഡ്രോപ്പ് പരമാവധി (Km)", "കുറഞ്ഞ നിരക്ക് (₹)",
        "Rapido മാത്രം", "ശബ്ദം / TTS", "സേവ് ചെയ്യുക",
        "വോയ്‌സ് ഓൺ", "വോയ്‌സ് ഓഫ്", "സേവ് ചെയ്തു", "പ്ലാൻ കഴിഞ്ഞു"
    )
    "Marathi" -> UiStrings(
        "होम", "रिचार्ज", "आजच्या राइड्स", "एकूण राइड्स",
        "पिकअप कमाल (Km)", "ड्रॉप कमाल (Km)", "किमान भाडे (₹)",
        "फक्त Rapido", "आवाज / TTS", "सेटिंग्ज जतन करा",
        "व्हॉइस चालू", "व्हॉइस बंद", "जतन केले", "प्लॅन संपला"
    )
    "Gujarati" -> UiStrings(
        "હોમ", "રિચાર્જ", "આજની રાઈડ", "કુલ રાઈડ",
        "પિકઅપ મહત્તમ (Km)", "ડ્રોપ મહત્તમ (Km)", "લઘુત્તમ ભાડું (₹)",
        "માત્ર Rapido", "અવાજ / TTS", "સેવ કરો",
        "વોઈસ ચાલુ", "વોઈસ બંધ", "સેવ થયું", "પ્લાન પૂરો થયો"
    )
    "Punjabi" -> UiStrings(
        "ਹੋਮ", "ਰੀਚਾਰਜ", "ਅੱਜ ਦੀਆਂ ਰਾਈਡਾਂ", "ਕੁੱਲ ਰਾਈਡਾਂ",
        "ਪਿਕਅੱਪ ਵੱਧ ਤੋਂ ਵੱਧ (Km)", "ਡ੍ਰੌਪ ਵੱਧ ਤੋਂ ਵੱਧ (Km)", "ਘੱਟੋ-ਘੱਟ ਕਿਰਾਇਆ (₹)",
        "ਸਿਰਫ਼ Rapido", "ਆਵਾਜ਼ / TTS", "ਸੈਟਿੰਗਾਂ ਸੇਵ ਕਰੋ",
        "ਵੌਇਸ ਚਾਲੂ", "ਵੌਇਸ ਬੰਦ", "ਸੇਵ ਹੋ ਗਿਆ", "ਪਲਾਨ ਖ਼ਤਮ"
    )
    else -> UiStrings(
        "Home", "RECHARGE", "Today Rides", "Total Rides",
        "Pickup Max (Km)", "Drop Max (Km)", "Min Fare + Tip (₹)",
        "Only Rapido", "Play Sound / TTS", "SAVE RIDER PREFERENCES",
        "Voice alerts on", "Voice alerts off", "Preferences saved", "Plan expired. Recharge first."
    )
}

private fun localeForLanguage(lang: String): Locale = when (lang) {
    "Hindi" -> Locale("hi", "IN")
    "Assamese" -> Locale("as", "IN")
    "Bengali" -> Locale("bn", "IN")
    "Tamil" -> Locale("ta", "IN")
    "Telugu" -> Locale("te", "IN")
    "Malayalam" -> Locale("ml", "IN")
    "Kannada" -> Locale("kn", "IN")
    "Marathi" -> Locale("mr", "IN")
    "Gujarati" -> Locale("gu", "IN")
    "Punjabi" -> Locale("pa", "IN")
    else -> Locale("en", "IN")
}

private fun ttsMessageForKey(lang: String, key: String): String = when (key) {
    "welcome" -> when (lang) {
        "Hindi" -> "Welcome, Captain Smart Pro में आपका दिल से स्वागत है"
        "Assamese" -> "Welcome, Captain Smart Pro লৈ আপোনাক আন্তৰিক স্বাগতম"
        "Bengali" -> "Welcome, Captain Smart Pro-তে আপনাকে আন্তরিক স্বাগতম"
        "Tamil" -> "Welcome, Captain Smart Pro-க்கு உங்களை மனமார்ந்த வரவேற்கிறோம்"
        "Telugu" -> "Welcome, Captain Smart Pro కు మీకు హృదయపూర్వక స్వాగతం"
        "Kannada" -> "Welcome, Captain Smart Pro ಗೆ ನಿಮಗೆ ಹೃತ್ಪೂರ್ವಕ ಸ್ವಾಗತ"
        "Malayalam" -> "Welcome, Captain Smart Pro-ലേക്ക് ഹൃദയംഗമമായ സ്വാഗതം"
        "Marathi" -> "Welcome, Captain Smart Pro मध्ये तुमचे मनापासून स्वागत आहे"
        "Gujarati" -> "Welcome, Captain Smart Pro માં તમારું હાર્દિક સ્વાગત છે"
        "Punjabi" -> "Welcome, Captain Smart Pro ਵਿੱਚ ਤੁਹਾਡਾ ਦਿਲੋਂ ਸਵਾਗਤ ਹੈ"
        else -> "Welcome, heartiest welcome to Captain Smart Pro"
    }
    "ride_accepted" -> when (lang) {
        "Hindi" -> "राइड एक्सेप्ट हो गई"
        "Assamese" -> "ৰাইড গ্ৰহণ কৰা হ'ল"
        "Bengali" -> "রাইড গ্রহণ করা হয়েছে"
        else -> "Ride accepted"
    }
    else -> stringsForLanguage(lang).ttsSaved
}

@Suppress("DEPRECATION")
private fun setSpeakerphoneCompat(audioManager: AudioManager?, enabled: Boolean) {
    audioManager?.isSpeakerphoneOn = enabled
}

private fun adjustDaysClamped(current: Int, delta: Int): Int =
    (current + delta).coerceIn(0, 365)

private fun saveMediaToGallery(
    context: Context,
    uriSource: Uri?,
    resId: Int,
    fileName: String,
    isVideo: Boolean
): Boolean = runCatching {
    val resolver = context.contentResolver
    if (isVideo && uriSource != null) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$fileName.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/CaptainSmartPro")
            }
        }
        val dst = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openInputStream(uriSource)?.use { inp ->
            resolver.openOutputStream(dst)?.use { out -> inp.copyTo(out) }
        }
        return true
    }
    if (uriSource != null) {
        val mime = resolver.getType(uriSource) ?: "image/jpeg"
        val ext = if (mime.startsWith("video")) "mp4" else "jpg"
        val collection = when {
            mime.startsWith("audio") -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            mime.startsWith("video") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${fileName}.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
        }
        val dst = resolver.insert(collection, values) ?: return false
        val copied = resolver.openInputStream(uriSource)?.use { inp ->
            resolver.openOutputStream(dst)?.use { out -> inp.copyTo(out) }
        } ?: return false
        return copied >= 0
    }
    val bmp = BitmapFactory.decodeResource(context.resources, resId)
        ?.let { Bitmap.createScaledBitmap(it, 256, 256, true) } ?: return false
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CaptainSmartPro")
        }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    resolver.openOutputStream(uri)?.use { out ->
        bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
    }
    true
}.getOrDefault(false)

private object ActiveRecorderHolder {
    var recorder: MediaRecorder? = null
    var filePath: String? = null
}

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ringtone: Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val savedLang = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
            .getString("selected_language", "English") ?: "English"
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val loc = localeForLanguage(savedLang)
                val avail = tts?.isLanguageAvailable(loc) ?: TextToSpeech.LANG_MISSING_DATA
                tts?.language = if (avail >= TextToSpeech.LANG_AVAILABLE) loc else Locale("hi", "IN")
                ttsReady = true
            }
        }
        setContent {
            MaterialTheme {
                CaptainSmartProApp(
                    onSpeak = { msg, locale ->
                        if (ttsReady && AutoAcceptGateConfig.ttsEnabled) {
                            val avail = tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_MISSING_DATA
                            tts?.language = if (avail >= TextToSpeech.LANG_AVAILABLE) locale else Locale("hi", "IN")
                            tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "ui_tts")
                        }
                    },
                    onPlayRing = { play ->
                        runCatching {
                            if (play) {
                                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                                ringtone?.stop()
                                ringtone = RingtoneManager.getRingtone(this, uri)
                                ringtone?.play()
                            } else {
                                ringtone?.stop()
                            }
                        }
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        ringtone?.stop()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun whiteFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    disabledTextColor = Color(0xFFCBD5E1),
    focusedContainerColor = NavyField,
    unfocusedContainerColor = NavyField,
    disabledContainerColor = NavyField.copy(alpha = 0.6f),
    focusedBorderColor = GoldAccent,
    unfocusedBorderColor = BorderGold.copy(alpha = 0.65f),
    cursorColor = GoldAccent,
    focusedLabelColor = GoldSoft,
    unfocusedLabelColor = Color(0xFFCBD5E1)
)

@Composable
fun CaptainSmartProApp(
    onSpeak: (String, Locale) -> Unit,
    onPlayRing: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val nowMillis = remember { System.currentTimeMillis() }
    val prefs = remember { context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE) }

    var screen by remember { mutableStateOf(AppScreen.RIDER_HOME) }
    var showMenu by remember { mutableStateOf(false) }
    var showLangDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showReferralDialog by remember { mutableStateOf(false) }
    var showTrialDialog by remember { mutableStateOf(false) }
    var showSocialEditDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showOtpLoginDialog by remember { mutableStateOf(false) }

    var otpPhoneInput by remember { mutableStateOf(prefs.getString("rider_otp_phone", "") ?: "") }
    var otpCodeInput by remember { mutableStateOf("") }
    var generatedOtp by remember { mutableStateOf<String?>(null) }
    var otpVerified by remember { mutableStateOf(prefs.getBoolean("rider_otp_verified", false)) }

    var selectedLanguage by remember { mutableStateOf(prefs.getString("selected_language", "English") ?: "English") }
    val ui = remember(selectedLanguage) { stringsForLanguage(selectedLanguage) }
    val activeLocale = remember(selectedLanguage) { localeForLanguage(selectedLanguage) }

    var adminOnline by remember { mutableStateOf(prefs.getBoolean("admin_online", true)) }
    var wrongPassAttempts by remember { mutableIntStateOf(prefs.getInt("wrong_pass_attempts", 0)) }
    var lockoutUntilMillis by remember { mutableLongStateOf(prefs.getLong("lockout_until_millis", 0L)) }
    var knownAdminDeviceId by remember { mutableStateOf(prefs.getString("known_admin_device_id", null)) }
    val currentDeviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "device_default"
    }
    val isNewAdminDevice = knownAdminDeviceId != null && knownAdminDeviceId != currentDeviceId
    var passwordVerifiedThisSession by remember { mutableStateOf(false) }
    var adminSecurityVerified by remember { mutableStateOf(false) }
    var adminPasswordInput by remember { mutableStateOf("") }
    var wifeSecurityAnswer by remember { mutableStateOf("") }

    var callMinimized by remember { mutableStateOf(false) }
    var adminQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var adminQrUri by remember { mutableStateOf<Uri?>(null) }
    var adminQrLabel by remember { mutableStateOf("Default UPI QR") }
    var newRiderPlanDays by remember { mutableStateOf(prefs.getString("new_rider_plan_days", "7") ?: "7") }
    var oldRiderPlanDays by remember { mutableStateOf(prefs.getString("old_rider_plan_days", "3") ?: "3") }
    var unreadNotifCount by remember { mutableIntStateOf(0) }

    var notifications by remember {
        mutableStateOf(
            listOf(
                NotificationItem("n1", "Captain Smart Pro", "Welcome! All messages & alerts stay here for 24 hours.", true, nowMillis)
            )
        )
    }
    // Fake sample rides removed; only real accepted rides appear
    var rideHistory by remember { mutableStateOf(emptyList<RideHistoryRecord>()) }

    var todayRideCount by remember { mutableIntStateOf(0) }
    var todayEarningRupees by remember { mutableIntStateOf(0) }
    var allTodayEarningRupees by remember { mutableIntStateOf(0) }
    var showTargetCelebration by remember { mutableStateOf(false) }
    var celebrationShownFor2000 by remember { mutableStateOf(false) }
    var showOfflineCallNotice by remember { mutableStateOf(false) }
    var offlineRecordingActive by remember { mutableStateOf(false) }

    var callPeerName by remember { mutableStateOf<String?>(null) }
    var callStatusText by remember { mutableStateOf("Ringing...") }
    var callMuted by remember { mutableStateOf(false) }
    var callSpeakerOn by remember { mutableStateOf(true) }

    var upiId by remember { mutableStateOf(prefs.getString("admin_upi_id", "captain.smart@upi") ?: "captain.smart@upi") }
    var price1M by remember { mutableStateOf(prefs.getString("plan_1m_price", "30") ?: "30") }
    var disc1M by remember { mutableStateOf(prefs.getString("plan_1m_disc", "0") ?: "0") }
    var price2M by remember { mutableStateOf(prefs.getString("plan_2m_price", "55") ?: "55") }
    var disc2M by remember { mutableStateOf(prefs.getString("plan_2m_disc", "10") ?: "10") }
    var price3M by remember { mutableStateOf(prefs.getString("plan_3m_price", "75") ?: "75") }
    var disc3M by remember { mutableStateOf(prefs.getString("plan_3m_disc", "20") ?: "20") }

    var socialFb by remember { mutableStateOf(prefs.getString("social_fb", "https://facebook.com") ?: "https://facebook.com") }
    var socialWa by remember { mutableStateOf(prefs.getString("social_wa", "https://whatsapp.com") ?: "https://whatsapp.com") }
    var socialTg by remember { mutableStateOf(prefs.getString("social_tg", "https://t.me") ?: "https://t.me") }
    var socialYt by remember { mutableStateOf(prefs.getString("social_yt", "https://youtube.com") ?: "https://youtube.com") }
    var socialIg by remember { mutableStateOf(prefs.getString("social_ig", "https://instagram.com") ?: "https://instagram.com") }
    var socialX by remember { mutableStateOf(prefs.getString("social_x", "https://x.com") ?: "https://x.com") }
    var groupInviteCallActive by remember { mutableStateOf(prefs.getBoolean("group_invite_call_active", false)) }
    var referralBonusDays by remember { mutableStateOf(prefs.getString("referral_bonus_days", "5") ?: "5") }
    var freeTrialDays by remember { mutableStateOf(prefs.getString("free_trial_days", "1") ?: "1") }
    var aboutText by remember { mutableStateOf("Captain Smart Pro • Dibrugarh Fleet Dispatcher") }
    var noticeText by remember { mutableStateOf("") }
    var activeNotice by remember { mutableStateOf(prefs.getString("public_notice_24h", "") ?: "") }
    var activeNoticeAtMillis by remember { mutableLongStateOf(prefs.getLong("public_notice_at_millis", 0L)) }

    // Default to 1 active rider (user) instead of fake 4 sample riders
    var riders by remember {
        mutableStateOf(
            listOf(
                RiderAccount("9954681428", "Dina Keot", "9954681428", RiderVehicleType.BIKE, true, true, 32, 0, 0, 0, 0, 0, "27.4785, 94.9150")
            )
        )
    }

    var selectedRiderId by remember { mutableStateOf(prefs.getString("selected_rider_id", "9954681428") ?: "9954681428") }
    val currentRider = riders.firstOrNull { it.id == selectedRiderId || it.phone.contains(selectedRiderId) }
        ?: riders.first()
    val riderUnlocked = currentRider.validityDays > 0 && !currentRider.isBlocked

    var pickupMax by remember { mutableStateOf(prefs.getString("pickup_max", "50") ?: "50") }
    var dropMax by remember { mutableStateOf(prefs.getString("drop_max", "100") ?: "100") }
    var minFareTip by remember { mutableStateOf(prefs.getString("min_fare_tip", "50") ?: "50") }
    var pickupCapEnabled by remember { mutableStateOf(prefs.getBoolean("pickup_cap_enabled", true)) }
    var dropCapEnabled by remember { mutableStateOf(prefs.getBoolean("drop_cap_enabled", true)) }
    var minFareEnabled by remember { mutableStateOf(prefs.getBoolean("min_fare_enabled", true)) }
    var onlyRapido by remember { mutableStateOf(prefs.getBoolean("only_rapido", true)) }
    var olaUberEnabled by remember { mutableStateOf(prefs.getBoolean("ola_uber_enabled", false)) }
    var playSoundTts by remember { mutableStateOf(prefs.getBoolean("play_sound_tts", true)) }
    var autoAcceptOn by remember { mutableStateOf(prefs.getBoolean("auto_accept_on", false)) }
    var matchButtonEnabled by remember { mutableStateOf(prefs.getBoolean("match_button_enabled", true)) }
    var gpsLiveOn by remember { mutableStateOf(false) }
    var parcelOnlyOn by remember { mutableStateOf(false) }
    var overlayGranted by remember { mutableStateOf(false) }

    var riderSearchQuery by remember { mutableStateOf("") }
    var riderFilterMode by remember { mutableStateOf("ONLINE") }
    var inspectRider by remember { mutableStateOf<RiderAccount?>(null) }
    var customDaysText by remember { mutableStateOf("30") }
    var adminMsgText by remember { mutableStateOf("") }

    var chatItems by remember {
        mutableStateOf(
            listOf(
                ChatProofItem("g1", "ADMIN", "ADMIN", "GROUP", "hi", isGroup = true, createdAtMillis = nowMillis - TimeUnit.HOURS.toMillis(4)),
                ChatProofItem("g2", "Babatu keot", "9954681428", "GROUP", "hi", isGroup = true, createdAtMillis = nowMillis - TimeUnit.HOURS.toMillis(3))
            )
        )
    }
    var draftChat by remember { mutableStateOf("") }
    var attachedUri by remember { mutableStateOf<Uri?>(null) }
    var attachedLabel by remember { mutableStateOf<String?>(null) }
    var attachedIsVideo by remember { mutableStateOf(false) }
    var attachedIsAudio by remember { mutableStateOf(false) }
    var chatTargetGroup by remember { mutableStateOf(false) }
    var isRecordingAudio by remember { mutableStateOf(false) }
    var audioRecordSeconds by remember { mutableIntStateOf(0) }
    var pendingAudioFile by remember { mutableStateOf<String?>(null) }
    var pendingMediaPreview by remember { mutableStateOf<String?>(null) }
    var pendingMediaIsVideo by remember { mutableStateOf(false) }
    var pendingMediaIsPhoto by remember { mutableStateOf(false) }
    var pendingMediaUri by remember { mutableStateOf<Uri?>(null) }

    // Progressive 180ms -> 181ms -> 182ms... retry configuration
    LaunchedEffect(riderUnlocked, autoAcceptOn, matchButtonEnabled, playSoundTts) {
        AutoAcceptGateConfig.isPlanActive = riderUnlocked
        AutoAcceptGateConfig.autoAcceptEnabled = riderUnlocked && autoAcceptOn
        AutoAcceptGateConfig.ttsEnabled = playSoundTts
        prefs.edit()
            .putBoolean("auto_accept_on", autoAcceptOn)
            .putBoolean("match_button_enabled", matchButtonEnabled)
            .putLong("auto_accept_delay_ms", 180L)
            .putLong("auto_accept_retry_start_ms", 180L)
            .putLong("auto_accept_retry_step_ms", 1L)
            .putBoolean("auto_accept_retry_until_accepted", true)
            .putBoolean("auto_accept_progressive_retry", true)
            .putBoolean("accept_match_confirm_all", riderUnlocked && autoAcceptOn && matchButtonEnabled)
            .putBoolean("language_agnostic_accept", true)
            .apply()
        if (!riderUnlocked) {
            autoAcceptOn = false
            gpsLiveOn = false
            parcelOnlyOn = false
        }
    }

    LaunchedEffect(currentRider.earnings, todayEarningRupees) {
        val totalIncome = max(currentRider.earnings, allTodayEarningRupees)
        if (totalIncome >= 2000 && !celebrationShownFor2000) {
            celebrationShownFor2000 = true
            showTargetCelebration = true
        }
    }

    val isAdminScreen = screen == AppScreen.ADMIN_LOCK ||
        screen == AppScreen.ADMIN_DASHBOARD ||
        screen == AppScreen.ADMIN_RIDERS ||
        screen == AppScreen.ADMIN_BLOCKED ||
        screen == AppScreen.ADMIN_SUBSCRIBED

    val qrPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            adminQrUri = uri
            adminQrLabel = uri.lastPathSegment ?: "uploaded_qr.png"
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    adminQrBitmap = BitmapFactory.decodeStream(stream)
                }
                val qrFile = File(context.filesDir, "admin_qr.png")
                adminQrBitmap?.let { bmp ->
                    FileOutputStream(qrFile).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                    prefs.edit().putString("admin_qr_path", qrFile.absolutePath).apply()
                }
            }
            prefs.edit().putString("admin_qr_uri", uri.toString()).apply()
            Toast.makeText(context, "QR Uploaded & Active: $adminQrLabel", Toast.LENGTH_SHORT).show()
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: ""
            val label = uri.lastPathSegment ?: "media"
            attachedUri = uri
            attachedIsVideo = mime.startsWith("video")
            attachedIsAudio = mime.startsWith("audio")
            attachedLabel = label
            pendingMediaUri = uri
            pendingMediaIsVideo = attachedIsVideo
            pendingMediaIsPhoto = !attachedIsVideo && !attachedIsAudio
            pendingMediaPreview = when {
                attachedIsVideo -> "[VIDEO] $label"
                attachedIsAudio -> "[AUDIO] $label"
                else -> "[PHOTO] $label"
            }
            Toast.makeText(context, "Preview ready: $label", Toast.LENGTH_SHORT).show()
        }
    }

    var pendingCallPeer by remember { mutableStateOf<String?>(null) }
    var pendingCallIsAdmin by remember { mutableStateOf(false) }
    var pendingCallOffline by remember { mutableStateOf(false) }

    fun launchForegroundCallService(peer: String, isAdminSide: Boolean, offlineMode: Boolean) {
        val hasMicPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) return
        runCatching {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_START_CALL
                putExtra(CallSessionBridge.EXTRA_PEER_LABEL, peer)
                putExtra(CallSessionBridge.EXTRA_IS_ADMIN_CALL, isAdminSide)
                putExtra(CallSessionBridge.EXTRA_IS_OFFLINE_FALLBACK, offlineMode || (isAdminSide && !adminOnline))
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val peer = pendingCallPeer
        if (peer != null) {
            callPeerName = peer
            callStatusText = if (pendingCallOffline || (pendingCallIsAdmin && !adminOnline)) {
                "Offline / Direct Call Ringing..."
            } else if (granted) {
                "Online Live Call Ringing..."
            } else {
                "Mic permission denied (In-app call only)"
            }
            callMuted = !granted
            callSpeakerOn = true
            runCatching {
                audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
                audioManager?.isMicrophoneMute = !granted
                setSpeakerphoneCompat(audioManager, true)
            }
            if (granted) launchForegroundCallService(peer, pendingCallIsAdmin, pendingCallOffline)
            onPlayRing(true)
            onSpeak("Calling $peer", activeLocale)
            pendingCallPeer = null
        }
    }

    fun startAudioCall(peer: String, isAdminSide: Boolean, offlineMode: Boolean = false) {
        val hasMicPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm && !offlineMode) {
            pendingCallPeer = peer
            pendingCallIsAdmin = isAdminSide
            pendingCallOffline = offlineMode
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        callPeerName = peer
        callStatusText = if (offlineMode || (isAdminSide && !adminOnline)) "Offline / Direct Call Ringing..." else "Online Live Call Ringing..."
        callMuted = false
        callSpeakerOn = true
        runCatching {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager?.isMicrophoneMute = false
            setSpeakerphoneCompat(audioManager, true)
        }
        if (hasMicPerm) launchForegroundCallService(peer, isAdminSide, offlineMode)
        onPlayRing(true)
        onSpeak("Calling $peer", activeLocale)
    }

    fun endAudioCall(declined: Boolean = false) {
        onPlayRing(false)
        runCatching {
            audioManager?.isMicrophoneMute = false
            setSpeakerphoneCompat(audioManager, false)
            audioManager?.mode = AudioManager.MODE_NORMAL
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = CallSessionBridge.ACTION_STOP_CALL
            }
            context.startService(intent)
        }
        Toast.makeText(context, if (declined) "Call declined" else "Call ended", Toast.LENGTH_SHORT).show()
        callPeerName = null
    }

    val activeChatItems = remember(chatItems, nowMillis) {
        chatItems.filter { item ->
            val maxAge = TimeUnit.HOURS.toMillis(if (item.isGroup || item.isAudio) 24L else 12L)
            (nowMillis - item.createdAtMillis) < maxAge
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(NavyBg).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: OTP badge removed from Rider/Admin header; profile icon + name/phone/vehicle shown
            Row(
                modifier = Modifier.fillMaxWidth().background(NavyPanel).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    Surface(
                        color = GoldAccent,
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.clickable {
                            showMenu = false
                            if (isAdminScreen) {
                                passwordVerifiedThisSession = false
                                adminSecurityVerified = false
                                adminPasswordInput = ""
                                wifeSecurityAnswer = ""
                                screen = AppScreen.RIDER_HOME
                            } else {
                                passwordVerifiedThisSession = false
                                adminSecurityVerified = false
                                adminPasswordInput = ""
                                wifeSecurityAnswer = ""
                                screen = AppScreen.ADMIN_LOCK
                            }
                        }
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = NavyBg, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(if (isAdminScreen) "RIDER" else "ADMIN", color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }

                    if (!isAdminScreen) {
                        Box(
                            modifier = Modifier.size(28.dp).clip(CircleShape).background(GoldAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(currentRider.name.firstOrNull()?.uppercaseChar()?.toString() ?: "R", color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }

                    Column {
                        Text("Captain Smart Pro", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        Text(
                            if (isAdminScreen) "• ${if (adminOnline) "Admin Online" else "Admin Offline"}"
                            else "${currentRider.name} • ${currentRider.phone} • ${currentRider.vehicle.label} • ${currentRider.validityDays}d",
                            color = GoldSoft,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = Color.White)
                }

                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = NavyPanel) {
                    if (!isAdminScreen) {
                        MenuRow(Icons.Default.QrCode2, "Subscription Plan & QR") { showMenu = false; screen = AppScreen.SUBSCRIPTION_QR }
                        MenuRow(Icons.Default.Notifications, if (unreadNotifCount > 0) "Notifications (24h) • $unreadNotifCount" else "Notifications (24h)") {
                            showMenu = false; unreadNotifCount = 0; screen = AppScreen.NOTIFICATIONS
                        }
                        MenuRow(Icons.Default.Chat, "Live Chat") { showMenu = false; chatTargetGroup = false; screen = AppScreen.LIVE_CHAT }
                        MenuRow(Icons.Default.Groups, "Captain Smart Group") { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                        MenuRow(Icons.Default.Call, "Admin Call") {
                            showMenu = false
                            if (!adminOnline) showOfflineCallNotice = true else startAudioCall("Admin", isAdminSide = true, offlineMode = false)
                        }
                        MenuRow(Icons.Default.CardGiftcard, "Refer & Earn (+${referralBonusDays}d)") { showMenu = false; screen = AppScreen.REFER_EARN }
                        MenuRow(Icons.Default.History, "12h Ride History") { showMenu = false; screen = AppScreen.HISTORY_12H }
                        MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                        MenuRow(Icons.Default.Info, "About") { showMenu = false; showAboutDialog = true }
                    } else {
                        MenuRow(Icons.Default.Notifications, "Notifications (24h)") { showMenu = false; unreadNotifCount = 0; screen = AppScreen.NOTIFICATIONS }
                        MenuRow(Icons.Default.Person, "Blocked Riders (${riders.count { it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_BLOCKED }
                        MenuRow(Icons.Default.Groups, "Captain Smart Group") { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                        MenuRow(Icons.Default.ManageAccounts, "Subscription Plan (${riders.count { it.validityDays > 0 && !it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_SUBSCRIBED }
                        MenuRow(Icons.Default.QrCode2, "Plans, Discounts, UPI & QR") { showMenu = false; showQrDialog = true }
                        MenuRow(Icons.Default.Link, "Social Media Links") { showMenu = false; showSocialEditDialog = true }
                        MenuRow(Icons.Default.CardGiftcard, "Refer & Earn Settings") { showMenu = false; showReferralDialog = true }
                        MenuRow(Icons.Default.Timer, "Free Trial Days") { showMenu = false; showTrialDialog = true }
                        MenuRow(Icons.Default.Edit, "Edit About Text") { showMenu = false; showAboutDialog = true }
                        // Keep Live Chat inside Admin scope (do NOT switch to Rider Panel)
                        MenuRow(Icons.Default.Chat, "Live Chat (Admin)") { showMenu = false; chatTargetGroup = false; screen = AppScreen.LIVE_CHAT }
                        MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    AppScreen.RIDER_HOME -> RiderHomeCompactScreen(
                        ui = ui,
                        rider = currentRider,
                        unlocked = riderUnlocked,
                        todayEarningRupees = todayEarningRupees,
                        activeNotice = activeNotice,
                        activeNoticeAtMillis = activeNoticeAtMillis,
                        pickupMax = pickupMax,
                        dropMax = dropMax,
                        minFareTip = minFareTip,
                        pickupCapEnabled = pickupCapEnabled,
                        dropCapEnabled = dropCapEnabled,
                        minFareEnabled = minFareEnabled,
                        onlyRapido = onlyRapido,
                        olaUberEnabled = olaUberEnabled,
                        playSoundTts = playSoundTts,
                        autoAcceptOn = autoAcceptOn,
                        matchButtonEnabled = matchButtonEnabled,
                        gpsLiveOn = gpsLiveOn,
                        parcelOnlyOn = parcelOnlyOn,
                        overlayGranted = overlayGranted,
                        socialLinks = listOf(
                            SocialLinkItem("Facebook", "f", Color(0xFF1877F2), socialFb),
                            SocialLinkItem("WhatsApp", "W", Color(0xFF25D366), socialWa),
                            SocialLinkItem("Telegram", "T", Color(0xFF229ED9), socialTg),
                            SocialLinkItem("YouTube", "Y", Color(0xFFFF0000), socialYt),
                            SocialLinkItem("Instagram", "I", Color(0xFFE1306C), socialIg),
                            SocialLinkItem("Twitter", "X", Color(0xFF1DA1F2), socialX)
                        ),
                        onRechargeClick = { screen = AppScreen.SUBSCRIPTION_QR },
                        onOpenAccessibility = {
                            onSpeak("Accessibility", activeLocale)
                            runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                        },
                        onOpenBattery = {
                            onSpeak("Battery", activeLocale)
                            runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)) }
                        },
                        onOpenOverlay = {
                            onSpeak("Overlay", activeLocale)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                }
                                overlayGranted = Settings.canDrawOverlays(context)
                            }
                        },
                        onPickupChange = { pickupMax = it },
                        onDropChange = { dropMax = it },
                        onFareChange = { minFareTip = it },
                        onPickupCapToggle = { pickupCapEnabled = it; onSpeak(if (it) "Pickup filter on" else "Pickup filter off", activeLocale) },
                        onDropCapToggle = { dropCapEnabled = it; onSpeak(if (it) "Drop filter on" else "Drop filter off", activeLocale) },
                        onMinFareToggle = { minFareEnabled = it; onSpeak(if (it) "Fare filter on" else "Fare filter off", activeLocale) },
                        onOnlyRapidoChange = { onlyRapido = it; onSpeak(if (it) "Only Rapido on" else "All apps", activeLocale) },
                        onOlaUberChange = { olaUberEnabled = it; onSpeak(if (it) "Ola Uber on" else "Ola Uber off", activeLocale) },
                        onTtsChange = { enabled ->
                            playSoundTts = enabled
                            AutoAcceptGateConfig.ttsEnabled = enabled
                            onSpeak(if (enabled) ui.ttsTtsOn else ui.ttsTtsOff, activeLocale)
                        },
                        onToggleAuto = {
                            if (!riderUnlocked) {
                                onSpeak(ui.ttsExpired, activeLocale)
                                screen = AppScreen.SUBSCRIPTION_QR
                            } else {
                                autoAcceptOn = !autoAcceptOn
                                onSpeak(if (autoAcceptOn) "Auto accept 180ms progressive on" else "Auto accept off", activeLocale)
                            }
                        },
                        onToggleMatch = {
                            matchButtonEnabled = !matchButtonEnabled
                            onSpeak(if (matchButtonEnabled) "Match button on" else "Match button off", activeLocale)
                        },
                        onToggleGps = {
                            if (!riderUnlocked) screen = AppScreen.SUBSCRIPTION_QR
                            else { gpsLiveOn = !gpsLiveOn; onSpeak(if (gpsLiveOn) "GPS live on" else "GPS live off", activeLocale) }
                        },
                        onToggleParcel = {
                            if (!riderUnlocked) screen = AppScreen.SUBSCRIPTION_QR
                            else { parcelOnlyOn = !parcelOnlyOn; onSpeak(if (parcelOnlyOn) "Parcel mode on" else "Parcel mode off", activeLocale) }
                        },
                        onSavePrefs = {
                            AutoAcceptGateConfig.maxPickupKm = if (pickupCapEnabled) (pickupMax.toDoubleOrNull() ?: 50.0) else 999.0
                            AutoAcceptGateConfig.maxDropKm = if (dropCapEnabled) (dropMax.toDoubleOrNull() ?: 100.0) else 999.0
                            AutoAcceptGateConfig.minFareRupees = if (minFareEnabled) (minFareTip.toIntOrNull() ?: 50) else 0
                            AutoAcceptGateConfig.parcelOnlyMode = parcelOnlyOn
                            AutoAcceptGateConfig.ttsEnabled = playSoundTts
                            prefs.edit()
                                .putString("pickup_max", pickupMax)
                                .putString("drop_max", dropMax)
                                .putString("min_fare_tip", minFareTip)
                                .putBoolean("pickup_cap_enabled", pickupCapEnabled)
                                .putBoolean("drop_cap_enabled", dropCapEnabled)
                                .putBoolean("min_fare_enabled", minFareEnabled)
                                .putBoolean("only_rapido", onlyRapido)
                                .putBoolean("ola_uber_enabled", olaUberEnabled)
                                .putBoolean("play_sound_tts", playSoundTts)
                                .putBoolean("match_button_enabled", matchButtonEnabled)
                                .putLong("auto_accept_delay_ms", 180L)
                                .putLong("auto_accept_retry_start_ms", 180L)
                                .putLong("auto_accept_retry_step_ms", 1L)
                                .putBoolean("auto_accept_retry_until_accepted", true)
                                .putBoolean("auto_accept_progressive_retry", true)
                                .putBoolean("language_agnostic_accept", true)
                                .apply()
                            onSpeak(ui.ttsSaved, activeLocale)
                            Toast.makeText(context, ui.ttsSaved, Toast.LENGTH_SHORT).show()
                        },
                        onOpenSocial = { url -> RiderSyncHelper.openSocialLink(context, url) }
                    )

                    AppScreen.SUBSCRIPTION_QR -> SubscriptionQrScreen(
                        upiId = upiId,
                        qrBitmap = adminQrBitmap,
                        qrLabel = adminQrLabel,
                        isExpired = !riderUnlocked && !currentRider.isBlocked,
                        isBlocked = currentRider.isBlocked,
                        price1M = price1M, disc1M = disc1M,
                        price2M = price2M, disc2M = disc2M,
                        price3M = price3M, disc3M = disc3M,
                        onBack = { chatTargetGroup = false; screen = AppScreen.LIVE_CHAT },
                        onGoHomeFromSub = {
                            if (riderUnlocked) screen = AppScreen.RIDER_HOME
                            else Toast.makeText(context, "Plan expired or blocked. Recharge / Contact Admin first.", Toast.LENGTH_SHORT).show()
                        },
                        onPayUpi = { planLabel ->
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=$upiId&pn=CaptainSmartPro&tn=$planLabel"))
                            runCatching { context.startActivity(intent) }.onFailure {
                                Toast.makeText(context, "UPI: $upiId", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSendProof = { planLabel ->
                            chatItems = chatItems + ChatProofItem(
                                "p_${System.currentTimeMillis()}",
                                currentRider.name,
                                currentRider.phone,
                                planLabel,
                                "[PHOTO] payment_proof.jpg",
                                isPhoto = true,
                                createdAtMillis = System.currentTimeMillis(),
                                status = ProofStatus.PENDING
                            )
                            chatTargetGroup = false
                            screen = AppScreen.LIVE_CHAT
                        }
                    )

                    AppScreen.LIVE_CHAT, AppScreen.GROUP_CHAT -> {
                        val isGroup = screen == AppScreen.GROUP_CHAT
                        LiveChatScreen(
                            title = if (isGroup) "Captain Smart Pro Group" else "Live Chat • Proof",
                            autoDeleteNote = if (isGroup) "24h auto-delete • Numbers hidden" else "12h auto-delete",
                            items = activeChatItems.filter { it.isGroup == isGroup },
                            isGroupChat = isGroup,
                            isAdmin = isAdminScreen,
                            draft = draftChat,
                            attachedLabel = attachedLabel,
                            isRecordingAudio = isRecordingAudio,
                            audioRecordSeconds = audioRecordSeconds,
                            pendingAudioFile = pendingAudioFile,
                            pendingMediaPreview = pendingMediaPreview,
                            showGroupInviteBadge = isGroup && groupInviteCallActive,
                            onInviteGroupCall = {
                                if (groupInviteCallActive) startAudioCall("Captain Smart Pro Group", isAdminSide = true, offlineMode = false)
                                else Toast.makeText(context, "Waiting for Admin group call invite", Toast.LENGTH_SHORT).show()
                            },
                            onDraftChange = { draftChat = it },
                            onBack = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else if (riderUnlocked) AppScreen.RIDER_HOME else AppScreen.SUBSCRIPTION_QR },
                            onGoRiderHome = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else AppScreen.RIDER_HOME },
                            onPickMedia = { mediaPickerLauncher.launch("*/*") },
                            onAudioRec = {
                                if (!isRecordingAudio) {
                                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (!hasMic) {
                                        pendingCallPeer = currentRider.name
                                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        runCatching {
                                            val outFile = File(context.cacheDir, "csp_rec_${System.currentTimeMillis()}.m4a")
                                            val rec = MediaRecorder().apply {
                                                setAudioSource(MediaRecorder.AudioSource.MIC)
                                                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                                setOutputFile(outFile.absolutePath)
                                                prepare()
                                                start()
                                            }
                                            prefs.edit().putString("active_rec_path", outFile.absolutePath).apply()
                                            ActiveRecorderHolder.recorder = rec
                                            ActiveRecorderHolder.filePath = outFile.absolutePath
                                            isRecordingAudio = true
                                            pendingAudioFile = null
                                        }
                                    }
                                } else {
                                    runCatching { ActiveRecorderHolder.recorder?.apply { stop(); release() } }
                                    val path = ActiveRecorderHolder.filePath
                                    ActiveRecorderHolder.recorder = null
                                    if (path != null && File(path).exists()) {
                                        prefs.edit().putString("last_audio_path", path).apply()
                                    }
                                    isRecordingAudio = false
                                    pendingAudioFile = "rec_${audioRecordSeconds}s.m4a"
                                }
                            },
                            onConfirmPendingMedia = {
                                val now = System.currentTimeMillis()
                                if (pendingAudioFile != null) {
                                    val label = "[AUDIO] $pendingAudioFile"
                                    chatItems = chatItems + ChatProofItem("a_$now", currentRider.name, currentRider.phone, if (isGroup) "GROUP" else "Voice Note", label, isAudio = true, isGroup = isGroup, createdAtMillis = now)
                                    pendingAudioFile = null
                                } else if (pendingMediaPreview != null) {
                                    chatItems = chatItems + ChatProofItem("m_$now", currentRider.name, currentRider.phone, "Plan Proof", pendingMediaPreview ?: "[MEDIA]", mediaUri = pendingMediaUri, isVideo = pendingMediaIsVideo, isPhoto = pendingMediaIsPhoto, isGroup = isGroup, createdAtMillis = now)
                                    pendingMediaPreview = null; pendingMediaUri = null; attachedUri = null; attachedLabel = null
                                }
                            },
                            onRejectPendingMedia = {
                                isRecordingAudio = false; pendingAudioFile = null; pendingMediaPreview = null; pendingMediaUri = null; attachedUri = null; attachedLabel = null
                            },
                            onOnlineCall = { startAudioCall("Admin", isAdminSide = true, offlineMode = false) },
                            onSend = {
                                if (draftChat.isNotBlank() || attachedUri != null) {
                                    val label = when {
                                        attachedIsVideo -> "[VIDEO] ${attachedLabel ?: "video.mp4"}"
                                        attachedIsAudio -> "[AUDIO] ${attachedLabel ?: "audio.m4a"}"
                                        attachedUri != null -> "[PHOTO] ${attachedLabel ?: "photo.jpg"}"
                                        else -> draftChat.trim()
                                    }
                                    chatItems = chatItems + ChatProofItem("m_${System.currentTimeMillis()}", currentRider.name, currentRider.phone, "Chat", label, mediaUri = attachedUri, isAudio = attachedIsAudio, isVideo = attachedIsVideo, isPhoto = attachedUri != null && !attachedIsAudio && !attachedIsVideo, isGroup = isGroup, createdAtMillis = System.currentTimeMillis())
                                    draftChat = ""; attachedUri = null; attachedLabel = null; attachedIsVideo = false; attachedIsAudio = false
                                }
                            },
                            onDownloadMedia = { item ->
                                val ok = saveMediaToGallery(context, item.mediaUri, item.mediaResId, "CSP_${item.id}", item.isVideo)
                                Toast.makeText(context, if (ok) "Downloaded" else "Failed", Toast.LENGTH_SHORT).show()
                            },
                            onApprove = { item, days ->
                                chatItems = chatItems.map { if (it.id == item.id) it.copy(status = ProofStatus.APPROVED) else it }
                                riders = riders.map { r ->
                                    if (r.phone == item.phone) {
                                        val next = adjustDaysClamped(r.validityDays, days)
                                        prefs.edit().putInt("rider_${r.id}_days", next).putBoolean("rider_${r.id}_approved", true).apply()
                                        r.copy(validityDays = next, isApproved = true)
                                    } else r
                                }
                            },
                            onFakeCancel = { item ->
                                chatItems = chatItems.map { if (it.id == item.id) it.copy(status = ProofStatus.REJECTED) else it }
                            },
                            onManageAccount = { item ->
                                riders.firstOrNull { it.phone == item.phone }?.let { inspectRider = it; customDaysText = "30" }
                            },
                            onDeleteMessage = { item -> chatItems = chatItems.filterNot { it.id == item.id } },
                            onClearAllMessages = { chatItems = chatItems.filterNot { it.isGroup == isGroup } }
                        )
                    }

                    AppScreen.REFER_EARN -> ReferEarnScreen(
                        code = currentRider.phone,
                        bonusDays = referralBonusDays,
                        newRiderDays = newRiderPlanDays,
                        oldRiderDays = oldRiderPlanDays,
                        referralCount = currentRider.referralCount,
                        onBack = { screen = AppScreen.RIDER_HOME },
                        onCopyCode = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("ReferralCode", currentRider.phone))
                            Toast.makeText(context, "Code copied: ${currentRider.phone}", Toast.LENGTH_SHORT).show()
                        },
                        onShareWhatsApp = {
                            val msg = "Captain Smart Pro Referral Code: ${currentRider.phone} (+${referralBonusDays} days bonus)"
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(msg)}")).apply { setPackage("com.whatsapp") }
                            runCatching { context.startActivity(intent) }.recoverCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(msg)}")))
                            }
                        }
                    )

                    AppScreen.NOTIFICATIONS -> {
                        val activeNotifs = notifications.filter { (System.currentTimeMillis() - it.createdAtMillis) < TimeUnit.HOURS.toMillis(24L) }
                        NotificationsScreen(
                            items = activeNotifs,
                            onBack = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else AppScreen.RIDER_HOME },
                            onDelete = { id -> notifications = notifications.filterNot { it.id == id } },
                            onClearAll = { notifications = emptyList() }
                        )
                    }

                    AppScreen.HISTORY_12H -> {
                        val activeHistory = rideHistory.filter { (System.currentTimeMillis() - it.createdAtMillis) < TimeUnit.HOURS.toMillis(12L) }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = { screen = AppScreen.RIDER_HOME }) { Text("← Back", color = Color.White, fontSize = 12.sp) }
                                if (activeHistory.isNotEmpty()) {
                                    TextButton(onClick = { rideHistory = emptyList() }) { Text("All Remove", color = Color(0xFFFFCA5A5), fontSize = 11.sp) }
                                }
                            }
                            Text("12h Ride History • Accepted: ${activeHistory.size}", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(activeHistory, key = { it.id }) { rec ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(10.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${rec.status} • ${rec.amount}", color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { rideHistory = rideHistory.filterNot { it.id == rec.id } })
                                        }
                                        Text("Pickup: ${rec.pickupKm} • ${rec.pickupAddress}", color = Color.White, fontSize = 11.sp)
                                        Text("Drop: ${rec.dropKm} • ${rec.dropAddress}", color = GoldSoft, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    AppScreen.ADMIN_LOCK -> {
                        val now = System.currentTimeMillis()
                        val suspended = lockoutUntilMillis > now
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Admin Login", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            if (suspended) {
                                val minsLeft = ((lockoutUntilMillis - now) / 60000L).coerceAtLeast(1L)
                                Text("ID Suspended for 1 hour due to 3 wrong passwords (${minsLeft}m left).", color = Color(0xFFFFCA5A5), fontWeight = FontWeight.Bold)
                            }
                            OutlinedTextField(
                                value = adminPasswordInput, onValueChange = { adminPasswordInput = it }, enabled = !suspended,
                                modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp), colors = whiteFieldColors(),
                                placeholder = { Text("Hidden Password", color = Color(0xFF94A3B8), fontSize = 12.sp) }
                            )
                            if (passwordVerifiedThisSession && isNewAdminDevice && !adminSecurityVerified) {
                                Text("New device detected - What is your wife name?", color = GoldSoft, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                OutlinedTextField(
                                    value = wifeSecurityAnswer, onValueChange = { wifeSecurityAnswer = it },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp), colors = whiteFieldColors()
                                )
                            }
                            Button(
                                enabled = !suspended,
                                onClick = {
                                    if (!passwordVerifiedThisSession) {
                                        if (adminPasswordInput.trim().equals("dinakeot1990", ignoreCase = true)) {
                                            wrongPassAttempts = 0
                                            prefs.edit().putInt("wrong_pass_attempts", 0).putLong("lockout_until_millis", 0L).apply()
                                            passwordVerifiedThisSession = true
                                            if (knownAdminDeviceId == null || knownAdminDeviceId == currentDeviceId) {
                                                knownAdminDeviceId = currentDeviceId
                                                prefs.edit().putString("known_admin_device_id", currentDeviceId).apply()
                                                adminPasswordInput = ""
                                                screen = AppScreen.ADMIN_DASHBOARD
                                            }
                                        } else {
                                            wrongPassAttempts += 1
                                            if (wrongPassAttempts >= 3) {
                                                val until = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1L)
                                                lockoutUntilMillis = until; wrongPassAttempts = 0
                                                prefs.edit().putInt("wrong_pass_attempts", 0).putLong("lockout_until_millis", until).apply()
                                            }
                                            Toast.makeText(context, "Wrong password ($wrongPassAttempts/3)", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        val norm = wifeSecurityAnswer.trim().replace(Regex("\\s+"), " ")
                                        if (adminSecurityVerified || norm.equals("Babita Gowala Keot", ignoreCase = true)) {
                                            adminSecurityVerified = true
                                            knownAdminDeviceId = currentDeviceId
                                            prefs.edit().putString("known_admin_device_id", currentDeviceId).apply()
                                            adminPasswordInput = ""; wifeSecurityAnswer = ""
                                            screen = AppScreen.ADMIN_DASHBOARD
                                        } else {
                                            Toast.makeText(context, "Wrong answer", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                            ) { Text("CONTINUE", fontWeight = FontWeight.Bold) }
                        }
                    }

                    AppScreen.ADMIN_DASHBOARD -> AdminDashboardScreen(
                        riders = riders,
                        adminOnline = adminOnline,
                        onToggleAdminOnline = { adminOnline = !adminOnline; onSpeak(if (adminOnline) "Admin online" else "Admin offline", activeLocale) },
                        todayRides = todayRideCount,
                        todayEarning = todayEarningRupees,
                        allTodayEarning = allTodayEarningRupees,
                        totalAcceptedRides = riders.sumOf { it.totalRides },
                        qrBitmap = adminQrBitmap,
                        groupInviteCallActive = groupInviteCallActive,
                        onToggleGroupInviteCall = { groupInviteCallActive = !groupInviteCallActive },
                        activeNotice = activeNotice,
                        noticeInput = noticeText,
                        socialLinks = listOf(
                            SocialLinkItem("Facebook", "f", Color(0xFF1877F2), socialFb),
                            SocialLinkItem("WhatsApp", "W", Color(0xFF25D366), socialWa),
                            SocialLinkItem("Telegram", "T", Color(0xFF229ED9), socialTg),
                            SocialLinkItem("YouTube", "Y", Color(0xFFFF0000), socialYt),
                            SocialLinkItem("Instagram", "I", Color(0xFFE1306C), socialIg),
                            SocialLinkItem("Twitter", "X", Color(0xFF1DA1F2), socialX)
                        ),
                        onNoticeInputChange = { noticeText = it },
                        onPublishNotice = {
                            val trimmed = noticeText.trim()
                            if (trimmed.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                activeNotice = trimmed; activeNoticeAtMillis = now
                                prefs.edit().putString("public_notice_24h", trimmed).putLong("public_notice_at_millis", now).apply()
                                notifications = listOf(NotificationItem("pub_$now", "Admin Public Notice", trimmed, true, now)) + notifications
                                noticeText = ""
                            }
                        },
                        onClearNotice = { activeNotice = ""; activeNoticeAtMillis = 0L; prefs.edit().remove("public_notice_24h").apply() },
                        onOpenLinks = { showSocialEditDialog = true },
                        onOpenRiders = { mode -> riderFilterMode = mode; screen = AppScreen.ADMIN_RIDERS },
                        onOpenSocial = { url -> RiderSyncHelper.openSocialLink(context, url) }
                    )

                    AppScreen.ADMIN_RIDERS -> AdminRidersScreen(
                        riders = riders,
                        filterMode = riderFilterMode,
                        query = riderSearchQuery,
                        onQueryChange = { riderSearchQuery = it },
                        onBack = { screen = AppScreen.ADMIN_DASHBOARD },
                        onInspect = { inspectRider = it; customDaysText = "30" }
                    )

                    AppScreen.ADMIN_BLOCKED -> {
                        val blockedList = riders.filter { it.isBlocked }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { screen = AppScreen.ADMIN_DASHBOARD }) { Text("← Back", color = Color.White, fontSize = 11.sp) }
                            Text("Blocked Riders (${blockedList.size})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(blockedList, key = { it.id }) { br ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, RedBtn, RoundedCornerShape(10.dp)).clickable { inspectRider = br; customDaysText = "30" }.padding(10.dp)
                                    ) {
                                        Text("${br.name} • ${br.phone} • ${br.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    AppScreen.ADMIN_SUBSCRIBED -> {
                        val activeSubs = riders.filter { it.validityDays > 0 && !it.isBlocked }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { screen = AppScreen.ADMIN_DASHBOARD }) { Text("← Back", color = Color.White, fontSize = 11.sp) }
                            Text("Active Subscription Riders (${activeSubs.size})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(activeSubs, key = { it.id }) { sr ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).clickable { inspectRider = sr; customDaysText = "30" }.padding(10.dp)
                                    ) {
                                        Text("${sr.name} • ${sr.phone} • ${sr.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Validity: ${sr.validityDays}d • Rides: ${sr.totalRides}", color = Color(0xFF4ADE80), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // OTP Mobile Login Dialog (kept accessible from initial setup if needed)
        if (showOtpLoginDialog) {
            AlertDialog(
                onDismissRequest = { showOtpLoginDialog = false },
                containerColor = NavyPanel,
                title = { Text("Rider OTP Mobile Login", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = otpPhoneInput,
                            onValueChange = { otpPhoneInput = it.filter { ch -> ch.isDigit() || ch == '+' }.take(14) },
                            singleLine = true,
                            label = { Text("Mobile Number", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            colors = whiteFieldColors()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = {
                                    val clean = otpPhoneInput.trim()
                                    if (clean.length >= 10) {
                                        val code = ((System.currentTimeMillis() % 8999L) + 1000L).toString()
                                        generatedOtp = code
                                        Toast.makeText(context, "OTP sent to $clean (Demo OTP: $code)", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Enter valid mobile number", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                            ) { Text("Send OTP", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            if (generatedOtp != null) {
                                Text("OTP: $generatedOtp", color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedTextField(
                            value = otpCodeInput,
                            onValueChange = { otpCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                            singleLine = true,
                            label = { Text("Enter OTP", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            colors = whiteFieldColors()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val clean = otpPhoneInput.trim()
                            if (generatedOtp != null && otpCodeInput.trim() == generatedOtp && clean.length >= 10) {
                                otpVerified = true
                                selectedRiderId = clean
                                if (riders.none { it.phone == clean || it.id == clean }) {
                                    riders = listOf(
                                        RiderAccount(clean, "Rider $clean", clean, currentRider.vehicle, true, true, freeTrialDays.toIntOrNull() ?: 1)
                                    ) + riders
                                }
                                prefs.edit()
                                    .putString("rider_otp_phone", clean)
                                    .putString("selected_rider_id", clean)
                                    .putBoolean("rider_otp_verified", true)
                                    .apply()
                                showOtpLoginDialog = false
                                otpCodeInput = ""
                                Toast.makeText(context, "OTP verified! Logged in as $clean", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Invalid OTP", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GreenBtn, contentColor = Color.White)
                    ) { Text("Verify & Login") }
                },
                dismissButton = {
                    TextButton(onClick = { showOtpLoginDialog = false }) { Text("Close", color = GoldSoft) }
                }
            )
        }

        // Active Call Overlay
        callPeerName?.let { peer ->
            if (callMinimized) {
                Surface(
                    color = GreenBtn, shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp).clickable { callMinimized = false }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Live Call: $peer • Tap to open", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Dialog(onDismissRequest = { callMinimized = true }) {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(NavyPanel).border(2.dp, GoldAccent, RoundedCornerShape(18.dp)).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(peer, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(callStatusText, color = GoldSoft, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { callMuted = !callMuted; runCatching { audioManager?.isMicrophoneMute = callMuted } },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (callMuted) GoldAccent else NavyField, contentColor = if (callMuted) NavyBg else Color.White)
                            ) { Text(if (callMuted) "Muted" else "Mute", fontSize = 11.sp) }
                            Button(
                                onClick = { callSpeakerOn = !callSpeakerOn; runCatching { setSpeakerphoneCompat(audioManager, callSpeakerOn) } },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (callSpeakerOn) GreenBtn else NavyField, contentColor = Color.White)
                            ) { Text(if (callSpeakerOn) "Speaker ON" else "Earpiece", fontSize = 11.sp) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = { onPlayRing(false); callStatusText = "Connected (Live Audio)" }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Answer", fontWeight = FontWeight.Bold) }
                            Button(onClick = { endAudioCall(declined = false) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Disconnect", fontWeight = FontWeight.Bold) }
                        }
                        TextButton(onClick = { callMinimized = true }) { Text("Background / Use App During Call", color = GoldSoft, fontSize = 11.sp) }
                    }
                }
            }
        }

        // Rider Inspector Dialog
        inspectRider?.let { r ->
            Dialog(onDismissRequest = { inspectRider = null }) {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(14.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("${r.name} • ${r.phone} • ${r.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Validity: ${r.validityDays}d • Rides: ${r.totalRides} • GPS: ${r.gps}", color = Color(0xFF4ADE80), fontSize = 10.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-7, -1, 1, 30).forEach { delta ->
                            OutlinedButton(
                                onClick = {
                                    val next = adjustDaysClamped(r.validityDays, delta)
                                    riders = riders.map { if (it.id == r.id) it.copy(validityDays = next, isApproved = next > 0) else it }
                                    prefs.edit().putInt("rider_${r.id}_days", next).apply()
                                    inspectRider = r.copy(validityDays = next)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(2.dp)
                            ) { Text(if (delta > 0) "+${delta}d" else "${delta}d", color = GoldSoft, fontSize = 10.sp) }
                        }
                    }
                    OutlinedTextField(value = customDaysText, onValueChange = { customDaysText = it }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val add = customDaysText.toIntOrNull() ?: 30
                                val next = if (r.validityDays <= 0 && add == 0) 30 else adjustDaysClamped(r.validityDays, add)
                                riders = riders.map { if (it.id == r.id) it.copy(validityDays = next, isApproved = true, isBlocked = false) else it }
                                inspectRider = null
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)
                        ) { Text("Approve", fontSize = 11.sp) }
                        Button(
                            onClick = {
                                val nextBlk = !r.isBlocked
                                riders = riders.map { if (it.id == r.id) it.copy(isBlocked = nextBlk) else it }
                                inspectRider = null
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = RedBtn)
                        ) { Text(if (r.isBlocked) "Unblock" else "Block", fontSize = 11.sp) }
                    }
                    Button(
                        onClick = {
                            riders = riders.filterNot { it.id == r.id }
                            prefs.edit()
                                .remove("rider_${r.id}_days")
                                .putBoolean("rider_${r.id}_deleted", true)
                                .putBoolean("rider_${r.phone}_deleted", true)
                                .putInt("rider_${r.phone}_trial_reset", freeTrialDays.toIntOrNull() ?: 1)
                                .apply()
                            inspectRider = null
                            Toast.makeText(context, "Account deleted permanently (Fresh trial enabled)", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D))
                    ) { Text("Delete ID", fontSize = 11.sp) }
                    OutlinedTextField(value = adminMsgText, onValueChange = { adminMsgText = it }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors(), placeholder = { Text("Personal message (12h auto-delete)", color = Color(0xFF94A3B8), fontSize = 10.sp) })
                    Button(
                        onClick = {
                            if (adminMsgText.isNotBlank()) {
                                val m = adminMsgText.trim()
                                chatItems = chatItems + ChatProofItem("adm_${System.currentTimeMillis()}", "ADMIN", r.phone, "ADMIN", m, createdAtMillis = System.currentTimeMillis())
                                adminMsgText = ""; inspectRider = null
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                    ) { Text("Send Message", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        if (showOfflineCallNotice) {
            AlertDialog(
                onDismissRequest = { offlineRecordingActive = false; showOfflineCallNotice = false },
                containerColor = NavyPanel,
                title = { Text("Admin Offline / Call OFF", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = { Text("Admin is currently offline. Calls are disabled. Send a voice recording (auto-deletes in 24 hours).", color = Color.White, fontSize = 12.sp) },
                confirmButton = { TextButton(onClick = { offlineRecordingActive = false; showOfflineCallNotice = false }) { Text("CLOSE", color = GoldAccent) } }
            )
        }

        if (showTargetCelebration) {
            AlertDialog(
                onDismissRequest = { showTargetCelebration = false },
                containerColor = NavyPanel,
                title = { Text("Congratulations! बधाई हो!", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = { Text("Target ₹2000 completed! Great riding milestone achieved on Captain Smart Pro.", color = Color.White, fontSize = 13.sp) },
                confirmButton = { Button(onClick = { showTargetCelebration = false }, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("OK") } }
            )
        }

        if (showLangDialog) {
            AlertDialog(
                onDismissRequest = { showLangDialog = false },
                containerColor = NavyPanel,
                title = { Text("Indian Languages", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column {
                        listOf(
                            "English" to "English", "Hindi" to "हिंदी (Hindi)", "Assamese" to "অসমীয়া (Assamese)",
                            "Bengali" to "বাংলা (Bengali)", "Tamil" to "தமிழ் (Tamil)", "Telugu" to "తెలుగు (Telugu)",
                            "Kannada" to "ಕನ್ನಡ (Kannada)", "Malayalam" to "മലയാളം (Malayalam)", "Marathi" to "मराठी (Marathi)",
                            "Gujarati" to "ગુજરાતી (Gujarati)", "Punjabi" to "ਪੰਜਾਬੀ (Punjabi)"
                        ).forEach { (lang, display) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                    selectedLanguage = lang
                                    prefs.edit().putString("selected_language", lang).apply()
                                    showLangDialog = false
                                    onSpeak(ttsMessageForKey(lang, "welcome"), localeForLanguage(lang))
                                }.padding(horizontal = 8.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(display, color = if (lang == selectedLanguage) GoldAccent else Color.White, fontSize = 13.sp)
                                Text(if (lang == selectedLanguage) "✓" else "○", color = if (lang == selectedLanguage) GoldAccent else Color.LightGray)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showLangDialog = false }) { Text("CLOSE", color = GoldAccent) } }
            )
        }

        if (showQrDialog) {
            AlertDialog(
                onDismissRequest = { showQrDialog = false },
                containerColor = NavyPanel,
                title = { Text("Subscription Plan, UPI & QR", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = upiId, onValueChange = { upiId = it }, label = { Text("UPI ID", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price1M, onValueChange = { price1M = it }, modifier = Modifier.weight(1f), label = { Text("1M ₹", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                            OutlinedTextField(value = disc1M, onValueChange = { disc1M = it }, modifier = Modifier.weight(1f), label = { Text("1M %", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price2M, onValueChange = { price2M = it }, modifier = Modifier.weight(1f), label = { Text("2M ₹", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                            OutlinedTextField(value = disc2M, onValueChange = { disc2M = it }, modifier = Modifier.weight(1f), label = { Text("2M %", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price3M, onValueChange = { price3M = it }, modifier = Modifier.weight(1f), label = { Text("3M ₹", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                            OutlinedTextField(value = disc3M, onValueChange = { disc3M = it }, modifier = Modifier.weight(1f), label = { Text("3M %", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
                        }
                        Button(onClick = { qrPickerLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) {
                            Text("UPLOAD QR CODE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        prefs.edit()
                            .putString("admin_upi_id", upiId)
                            .putString("plan_1m_price", price1M).putString("plan_1m_disc", disc1M)
                            .putString("plan_2m_price", price2M).putString("plan_2m_disc", disc2M)
                            .putString("plan_3m_price", price3M).putString("plan_3m_disc", disc3M)
                            .apply()
                        showQrDialog = false
                    }) { Text("SAVE") }
                }
            )
        }

        if (showReferralDialog) {
            AlertDialog(
                onDismissRequest = { showReferralDialog = false },
                containerColor = NavyPanel,
                title = { Text("Refer & Earn Settings", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = oldRiderPlanDays, onValueChange = { oldRiderPlanDays = it }, label = { Text("Old Rider Days", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = newRiderPlanDays, onValueChange = { newRiderPlanDays = it }, label = { Text("New Rider Days", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors())
                    }
                },
                confirmButton = { Button(onClick = { prefs.edit().putString("old_rider_plan_days", oldRiderPlanDays).putString("new_rider_plan_days", newRiderPlanDays).apply(); showReferralDialog = false }) { Text("SAVE") } }
            )
        }

        if (showTrialDialog) {
            AlertDialog(
                onDismissRequest = { showTrialDialog = false },
                containerColor = NavyPanel,
                title = { Text("Trial Days", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = { OutlinedTextField(value = freeTrialDays, onValueChange = { freeTrialDays = it }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors()) },
                confirmButton = { Button(onClick = { prefs.edit().putString("free_trial_days", freeTrialDays).apply(); showTrialDialog = false }) { Text("SAVE") } }
            )
        }

        if (showSocialEditDialog) {
            AlertDialog(
                onDismissRequest = { showSocialEditDialog = false },
                containerColor = NavyPanel,
                title = { Text("Edit Social Media Links", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(value = socialFb, onValueChange = { socialFb = it }, singleLine = true, label = { Text("Facebook", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = socialWa, onValueChange = { socialWa = it }, singleLine = true, label = { Text("WhatsApp", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = socialTg, onValueChange = { socialTg = it }, singleLine = true, label = { Text("Telegram", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = socialYt, onValueChange = { socialYt = it }, singleLine = true, label = { Text("YouTube", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = socialIg, onValueChange = { socialIg = it }, singleLine = true, label = { Text("Instagram", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                        OutlinedTextField(value = socialX, onValueChange = { socialX = it }, singleLine = true, label = { Text("Twitter / X", color = GoldSoft, fontSize = 10.sp) }, textStyle = TextStyle(color = Color.White, fontSize = 11.sp), colors = whiteFieldColors())
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        prefs.edit()
                            .putString("social_fb", socialFb.trim())
                            .putString("social_wa", socialWa.trim())
                            .putString("social_tg", socialTg.trim())
                            .putString("social_yt", socialYt.trim())
                            .putString("social_ig", socialIg.trim())
                            .putString("social_x", socialX.trim())
                            .apply()
                        showSocialEditDialog = false
                        Toast.makeText(context, "Social links saved", Toast.LENGTH_SHORT).show()
                    }) { Text("SAVE") }
                }
            )
        }

        if (showAboutDialog) {
            AlertDialog(
                onDismissRequest = { showAboutDialog = false },
                containerColor = NavyPanel,
                title = { Text("About", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = { OutlinedTextField(value = aboutText, onValueChange = { aboutText = it }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors()) },
                confirmButton = { Button(onClick = { showAboutDialog = false }) { Text("SAVE") } }
            )
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = Color.White, fontSize = 12.sp) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp)) },
        onClick = onClick
    )
}

@Composable
private fun RiderHomeCompactScreen(
    ui: UiStrings,
    rider: RiderAccount,
    unlocked: Boolean,
    todayEarningRupees: Int,
    activeNotice: String,
    activeNoticeAtMillis: Long,
    pickupMax: String,
    dropMax: String,
    minFareTip: String,
    pickupCapEnabled: Boolean,
    dropCapEnabled: Boolean,
    minFareEnabled: Boolean,
    onlyRapido: Boolean,
    olaUberEnabled: Boolean,
    playSoundTts: Boolean,
    autoAcceptOn: Boolean,
    matchButtonEnabled: Boolean,
    gpsLiveOn: Boolean,
    parcelOnlyOn: Boolean,
    overlayGranted: Boolean,
    socialLinks: List<SocialLinkItem>,
    onRechargeClick: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenOverlay: () -> Unit,
    onPickupChange: (String) -> Unit,
    onDropChange: (String) -> Unit,
    onFareChange: (String) -> Unit,
    onPickupCapToggle: (Boolean) -> Unit,
    onDropCapToggle: (Boolean) -> Unit,
    onMinFareToggle: (Boolean) -> Unit,
    onOnlyRapidoChange: (Boolean) -> Unit,
    onOlaUberChange: (Boolean) -> Unit,
    onTtsChange: (Boolean) -> Unit,
    onToggleAuto: () -> Unit,
    onToggleMatch: () -> Unit,
    onToggleGps: () -> Unit,
    onToggleParcel: () -> Unit,
    onSavePrefs: () -> Unit,
    onOpenSocial: (String) -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        val noticeValid = activeNotice.isNotBlank() && (System.currentTimeMillis() - activeNoticeAtMillis) < TimeUnit.HOURS.toMillis(24L)
        if (noticeValid) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF78350F)).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }

        // Compact Rider Profile Card (vehicle locked after creation; no Change OTP button)
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(GoldAccent, Color(0xFF9A6B11)))).clickable {
                    val ok = saveMediaToGallery(context, null, android.R.drawable.ic_menu_gallery, "RiderPhoto_${rider.phone}", false)
                    Toast.makeText(context, if (ok) "Rider photo downloaded" else "Download failed", Toast.LENGTH_SHORT).show()
                },
                contentAlignment = Alignment.Center
            ) {
                Text(rider.name.firstOrNull()?.uppercaseChar()?.toString() ?: "R", color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("${rider.name} • ${rider.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("${rider.phone} • ${rider.validityDays}d left", color = GoldSoft, fontSize = 10.sp)
            }
            Button(
                onClick = onRechargeClick,
                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(26.dp)
            ) { Text(ui.recharge, fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactStat("Today Ride / Earning", "${rider.todayRides} • ₹$todayEarningRupees", Modifier.weight(1f))
            CompactStat("Total Ride / Earning", "${rider.totalRides} • ₹${rider.earnings}", Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.weight(1f).height(28.dp), contentPadding = PaddingValues(2.dp)) { Text("Accessibility", color = Color.White, fontSize = 10.sp, maxLines = 1) }
            OutlinedButton(onClick = onOpenBattery, modifier = Modifier.weight(1f).height(28.dp), contentPadding = PaddingValues(2.dp)) { Text("Battery", color = Color.White, fontSize = 10.sp, maxLines = 1) }
            OutlinedButton(onClick = onOpenOverlay, modifier = Modifier.weight(1f).height(28.dp), contentPadding = PaddingValues(2.dp)) {
                Text(if (overlayGranted) "Overlay ✓" else "Overlay", color = GoldSoft, fontSize = 10.sp, maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Rapido • Uber • 180ms+ Auto", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text(if (autoAcceptOn && unlocked) "Active (180,181,182...ms)" else "Locked / Standby", color = Color.LightGray, fontSize = 10.sp)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onToggleMatch,
                modifier = Modifier.weight(1f).height(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (matchButtonEnabled && unlocked) GoldAccent else NavyField, contentColor = if (matchButtonEnabled && unlocked) NavyBg else Color.White)
            ) { Text(if (matchButtonEnabled) "MATCH ON" else "MATCH OFF", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
            Button(
                onClick = onToggleAuto,
                modifier = Modifier.weight(1f).height(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (autoAcceptOn && unlocked) GreenBtn else GoldAccent, contentColor = if (autoAcceptOn && unlocked) Color.White else NavyBg)
            ) { Text(if (autoAcceptOn && unlocked) "AUTO ON" else "AUTO OFF", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPill("GPS LIVE", gpsLiveOn && unlocked, Modifier.weight(1f), onToggleGps)
            CompactPill("PARCEL ON", parcelOnlyOn && unlocked, Modifier.weight(1f), onToggleParcel)
            CompactPill("OVERLAY", overlayGranted, Modifier.weight(1f), onOpenOverlay)
        }

        SwitchableInputRow(ui.pickupMax, pickupMax, onPickupChange, pickupCapEnabled, onPickupCapToggle, unlocked)
        SwitchableInputRow(ui.dropMax, dropMax, onDropChange, dropCapEnabled, onDropCapToggle, unlocked)
        SwitchableInputRow(ui.minFare, minFareTip, onFareChange, minFareEnabled, onMinFareToggle, unlocked)
        CompactSwitch(ui.onlyRapido, onlyRapido, onOnlyRapidoChange)
        CompactSwitch("Ola Uber", olaUberEnabled, onOlaUberChange)
        CompactSwitch(ui.playTts, playSoundTts, onTtsChange)

        Button(
            onClick = onSavePrefs,
            modifier = Modifier.fillMaxWidth().height(34.dp),
            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
        ) { Text(ui.savePrefs, fontWeight = FontWeight.Bold, fontSize = 11.sp) }

        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun CompactStat(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(vertical = 3.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.LightGray, fontSize = 9.sp, maxLines = 1)
        Text(value, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun CompactPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier = modifier.clip(RoundedCornerShape(7.dp)).background(if (active) GreenBtn else NavyPanel).border(1.dp, if (active) Color(0xFF4ADE80) else BorderGold.copy(alpha = 0.5f), RoundedCornerShape(7.dp)).clickable(onClick = onClick).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun SwitchableInputRow(label: String, value: String, onValueChange: (String) -> Unit, capEnabled: Boolean, onCapToggle: (Boolean) -> Unit, unlocked: Boolean) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        OutlinedTextField(value = value, onValueChange = onValueChange, enabled = unlocked && capEnabled, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold), colors = whiteFieldColors(), modifier = Modifier.width(66.dp).height(40.dp))
        Switch(checked = capEnabled, onCheckedChange = onCapToggle, modifier = Modifier.height(28.dp))
    }
}

@Composable
private fun CompactSwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 0.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White, fontSize = 11.sp)
        Switch(checked = checked, onCheckedChange = onChecked, modifier = Modifier.height(30.dp))
    }
}

@Composable
private fun FullNameSocialBar(links: List<SocialLinkItem>, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { links.take(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { links.drop(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
    }
}

@Composable
private fun SocialChip(item: SocialLinkItem, modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    Row(modifier = modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(7.dp)).background(Brush.horizontalGradient(listOf(NavyField, item.color.copy(alpha = 0.35f)))).border(1.dp, GoldSoft.copy(alpha = 0.45f), RoundedCornerShape(7.dp)).clickable { onOpen(item.url) }.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(item.color), contentAlignment = Alignment.Center) { Text(item.badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 9.sp) }
        Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SubscriptionQrScreen(
    upiId: String, qrBitmap: Bitmap?, qrLabel: String, isExpired: Boolean, isBlocked: Boolean,
    price1M: String, disc1M: String, price2M: String, disc2M: String, price3M: String, disc3M: String,
    onBack: () -> Unit, onGoHomeFromSub: () -> Unit, onPayUpi: (String) -> Unit, onSendProof: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onBack) { Text("Live Chat Proof", color = GoldSoft, fontSize = 11.sp) }
                Button(onClick = onGoHomeFromSub, colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Back", color = Color.White, fontSize = 11.sp) }
            }
        }
        if (isBlocked) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF7F1D1D)).padding(12.dp)) {
                    Text("Your ID is blocked", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Live Chat से Admin को मैसेज करें।", color = GoldSoft, fontSize = 11.sp)
                }
            }
        } else if (isExpired) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF991B1B)).padding(12.dp)) {
                    Text("महत्वपूर्ण सूचना", color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("बिना Active Plan के आप Captain Smart Pro की सुविधाओं का पूरा लाभ नहीं उठा पाएंगे", color = GoldSoft, fontSize = 11.sp)
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (isExpired) "Plan Expired • Recharge Required" else "Subscription Plans & QR ($qrLabel)", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("UPI: $upiId", color = Color.White, fontSize = 11.sp)
                if (qrBitmap != null) {
                    Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "QR", contentScale = ContentScale.Fit, modifier = Modifier.size(160.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
                }
            }
        }
        items(listOf(
            Triple("1 Month Plan", "₹$price1M ($disc1M% OFF) • +30d", "1M"),
            Triple("2 Month Plan", "₹$price2M ($disc2M% OFF) • +60d", "2M"),
            Triple("3 Month Plan", "₹$price3M ($disc3M% OFF) • +90d", "3M")
        )) { (title, sub, _) ->
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$title • $sub", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { onPayUpi(title) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Pay UPI", fontSize = 11.sp) }
                    Button(onClick = { onSendProof(title) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send Proof", fontSize = 11.sp) }
                }
            }
        }
    }
}

@Composable
private fun LiveChatScreen(
    title: String, autoDeleteNote: String, items: List<ChatProofItem>, isGroupChat: Boolean, isAdmin: Boolean,
    draft: String, attachedLabel: String?, isRecordingAudio: Boolean, audioRecordSeconds: Int,
    pendingAudioFile: String?, pendingMediaPreview: String?, showGroupInviteBadge: Boolean,
    onInviteGroupCall: () -> Unit, onDraftChange: (String) -> Unit, onBack: () -> Unit, onGoRiderHome: () -> Unit,
    onPickMedia: () -> Unit, onAudioRec: () -> Unit, onConfirmPendingMedia: () -> Unit, onRejectPendingMedia: () -> Unit,
    onOnlineCall: () -> Unit, onSend: () -> Unit, onDownloadMedia: (ChatProofItem) -> Unit,
    onApprove: (ChatProofItem, Int) -> Unit, onFakeCancel: (ChatProofItem) -> Unit,
    onManageAccount: (ChatProofItem) -> Unit, onDeleteMessage: (ChatProofItem) -> Unit, onClearAllMessages: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("← Back", color = Color.White, fontSize = 11.sp) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                Text(autoDeleteNote, color = Color.LightGray, fontSize = 10.sp)
            }
            if (items.isNotEmpty()) TextButton(onClick = onClearAllMessages) { Text("Clear All", color = Color(0xFFFFCA5A5), fontSize = 10.sp) }
            Button(onClick = onOnlineCall, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Call", fontSize = 11.sp) }
            Button(onClick = onGoRiderHome, colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Back", fontSize = 11.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = draft, onValueChange = onDraftChange, modifier = Modifier.weight(1f), textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors(), placeholder = { Text(attachedLabel?.let { "Ready ($it)" } ?: "Type message...", color = Color(0xFF94A3B8), fontSize = 11.sp) })
            Button(onClick = onSend, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onPickMedia, modifier = Modifier.weight(1f)) { Text("Photo / Video / File", color = Color.White, fontSize = 11.sp) }
            Button(onClick = onAudioRec, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (isRecordingAudio) RedBtn else NavyPanel)) {
                Text(if (isRecordingAudio) "Stop (${audioRecordSeconds}s)" else "Audio Rec", color = Color.White, fontSize = 11.sp)
            }
        }
        if (showGroupInviteBadge) {
            Button(onClick = onInviteGroupCall, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Invite Audio Call Active • Tap to Join", fontSize = 11.sp) }
        }
        val previewLabel = pendingAudioFile?.let { "Audio Ready: $it" } ?: pendingMediaPreview
        if (previewLabel != null) {
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(previewLabel, color = GoldSoft, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Button(onClick = onConfirmPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Send", fontSize = 11.sp) }
                Button(onClick = onRejectPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Reject", fontSize = 11.sp) }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { item ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (isGroupChat && !isAdmin) "${item.senderName} • ${item.status.name}" else "${item.senderName} (${item.phone}) • ${item.status.name}", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDeleteMessage(item) })
                    }
                    Text(item.textOrMedia, color = Color.White, fontSize = 12.sp)
                    if (item.isPhoto || item.isVideo || item.isAudio || item.mediaUri != null) {
                        Text("Download", color = GoldAccent, fontSize = 11.sp, modifier = Modifier.clickable { onDownloadMedia(item) })
                    }
                    if (!isGroupChat && isAdmin && item.status == ProofStatus.PENDING) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { onApprove(item, 30) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Approve 30d", fontSize = 10.sp) }
                            Button(onClick = { onFakeCancel(item) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Fake Cancel", fontSize = 10.sp) }
                            OutlinedButton(onClick = { onManageAccount(item) }, modifier = Modifier.weight(1f)) { Text("Manage", color = GoldSoft, fontSize = 10.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReferEarnScreen(code: String, bonusDays: String, newRiderDays: String, oldRiderDays: String, referralCount: Int, onBack: () -> Unit, onCopyCode: () -> Unit, onShareWhatsApp: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back", color = Color.White, fontSize = 12.sp) }
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NavyPanel).border(1.5.dp, BorderGold, RoundedCornerShape(14.dp)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("REFER & EARN PROGRAM", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                CompactStat("Old Rider", "+${oldRiderDays}d", Modifier.weight(1f))
                CompactStat("New Rider", "+${newRiderDays}d", Modifier.weight(1f))
            }
            Text("Referral Code: $code • Referrals: $referralCount • Bonus: +${bonusDays}d", color = Color.White, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onCopyCode, modifier = Modifier.weight(1f)) { Text("COPY CODE", color = GoldSoft, fontSize = 11.sp) }
                Button(onClick = onShareWhatsApp, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("WHATSAPP SHARE", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun AdminDashboardScreen(
    riders: List<RiderAccount>, adminOnline: Boolean, onToggleAdminOnline: () -> Unit,
    todayRides: Int, todayEarning: Int, allTodayEarning: Int, totalAcceptedRides: Int, qrBitmap: Bitmap?,
    groupInviteCallActive: Boolean, onToggleGroupInviteCall: () -> Unit,
    activeNotice: String, noticeInput: String, socialLinks: List<SocialLinkItem>,
    onNoticeInputChange: (String) -> Unit, onPublishNotice: () -> Unit, onClearNotice: () -> Unit,
    onOpenLinks: () -> Unit, onOpenRiders: (String) -> Unit, onOpenSocial: (String) -> Unit
) {
    val onlineCount = riders.count { it.isOnline }
    val offlineCount = riders.count { !it.isOnline }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactStat("Total Riders", "${riders.size}", Modifier.weight(1f).clickable { onOpenRiders("ALL") })
            CompactStat("Online", "$onlineCount", Modifier.weight(1f).clickable { onOpenRiders("ONLINE") })
            CompactStat("Offline", "$offlineCount", Modifier.weight(1f).clickable { onOpenRiders("OFFLINE") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactStat("Today Ride", "$todayRides", Modifier.weight(1f))
            CompactStat("Today Earning", "₹$todayEarning", Modifier.weight(1f))
            CompactStat("All Accepted", "$totalAcceptedRides", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onOpenRiders("ALL") }, modifier = Modifier.weight(1f)) { Text("All Riders", fontSize = 11.sp) }
            Button(onClick = onToggleAdminOnline, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (adminOnline) GreenBtn else RedBtn)) {
                Text(if (adminOnline) "Admin: ONLINE" else "Admin: OFFLINE", fontSize = 11.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactStat("All Today Earning", "₹$allTodayEarning", Modifier.weight(1f))
            OutlinedButton(onClick = onToggleGroupInviteCall, modifier = Modifier.weight(1f)) { Text(if (groupInviteCallActive) "Group Call ON" else "Group Call OFF", color = GoldSoft, fontSize = 10.sp) }
        }
        if (qrBitmap != null) {
            Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "Admin QR", modifier = Modifier.size(96.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
        }
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Publish Notice", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (activeNotice.isNotBlank()) Text("Active Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp)
            OutlinedTextField(value = noticeInput, onValueChange = onNoticeInputChange, modifier = Modifier.fillMaxWidth(), textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = onPublishNotice, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("PUBLISH NOTICE", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onClearNotice) { Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp) }
            }
        }
        OutlinedButton(onClick = onOpenLinks, modifier = Modifier.fillMaxWidth()) { Text("Social Links", color = GoldSoft, fontSize = 11.sp) }
        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun AdminRidersScreen(riders: List<RiderAccount>, filterMode: String, query: String, onQueryChange: (String) -> Unit, onBack: () -> Unit, onInspect: (RiderAccount) -> Unit) {
    var localFilter by remember(filterMode) { mutableStateOf(filterMode) }
    val filtered = riders.filter { r ->
        val okMode = when (localFilter) { "ONLINE" -> r.isOnline; "OFFLINE" -> !r.isOnline; else -> true }
        val okQuery = query.isBlank() || r.name.contains(query, true) || r.phone.contains(query, true)
        okMode && okQuery
    }
    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back", color = Color.White, fontSize = 11.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactPill("ALL (${riders.size})", localFilter == "ALL", Modifier.weight(1f)) { localFilter = "ALL" }
            CompactPill("ONLINE (${riders.count { it.isOnline }})", localFilter == "ONLINE", Modifier.weight(1f)) { localFilter = "ONLINE" }
            CompactPill("OFFLINE (${riders.count { !it.isOnline }})", localFilter == "OFFLINE", Modifier.weight(1f)) { localFilter = "OFFLINE" }
        }
        OutlinedTextField(value = query, onValueChange = onQueryChange, modifier = Modifier.fillMaxWidth(), textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors(), placeholder = { Text("Search rider...", color = Color(0xFF94A3B8), fontSize = 11.sp) })
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { r ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).clickable { onInspect(r) }.padding(10.dp)) {
                    Text("${r.name} • ${r.phone}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("${r.vehicle.label} • ${r.validityDays}d • Ref:${r.referralCount}", color = GoldSoft, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun NotificationsScreen(items: List<NotificationItem>, onBack: () -> Unit, onDelete: (String) -> Unit, onClearAll: () -> Unit) {
    val context = LocalContext.current
    val player = remember { MediaPlayer() }
    var selectedNotif by remember { mutableStateOf<NotificationItem?>(null) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var durationSec by remember { mutableIntStateOf(0) }
    var playingNotifAudio by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { runCatching { player.stop(); player.release() } } }

    LaunchedEffect(playingNotifAudio, selectedNotif) {
        while (playingNotifAudio && selectedNotif != null) {
            kotlinx.coroutines.delay(1000L)
            val curPos = runCatching { if (player.isPlaying) player.currentPosition / 1000 else -1 }.getOrDefault(-1)
            if (curPos >= 0) elapsedSec = curPos else elapsedSec += 1
            if (durationSec > 0 && elapsedSec >= durationSec) { elapsedSec = durationSec; playingNotifAudio = false }
        }
    }

    selectedNotif?.let { sel ->
        AlertDialog(
            onDismissRequest = { playingNotifAudio = false; runCatching { player.stop(); player.reset() }; selectedNotif = null },
            containerColor = NavyPanel,
            title = { Text(sel.title, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sel.body, color = Color.White, fontSize = 12.sp)
                    if (sel.body.startsWith("[AUDIO]")) {
                        Text("Time: ${elapsedSec / 60}:${elapsedSec % 60}", color = Color(0xFF4ADE80), fontSize = 12.sp)
                        Button(onClick = {
                            if (!playingNotifAudio) {
                                elapsedSec = 0
                                val prefsAudio = context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
                                val savedPath = prefsAudio.getString("last_audio_path", null)
                                var started = false
                                if (savedPath != null && File(savedPath).exists()) {
                                    runCatching {
                                        player.reset()
                                        player.setDataSource(savedPath)
                                        player.prepare()
                                        val durMs = player.duration
                                        if (durMs > 0) durationSec = (durMs / 1000).coerceAtLeast(1)
                                        player.start()
                                        started = true
                                    }
                                }
                                if (!started) Toast.makeText(context, "Audio file not found", Toast.LENGTH_SHORT).show()
                                playingNotifAudio = started
                            } else {
                                playingNotifAudio = false
                                runCatching { player.stop(); player.reset() }
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) {
                            Text(if (playingNotifAudio) "Stop Audio" else "Play Audio", fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { playingNotifAudio = false; runCatching { player.stop(); player.reset() }; selectedNotif = null }) { Text("CLOSE", color = GoldAccent) } }
        )
    }

    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onBack) { Text("← Back", color = Color.White, fontSize = 11.sp) }
            Text("Notifications (24h)", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (items.isNotEmpty()) TextButton(onClick = onClearAll) { Text("Clear All", color = Color(0xFFFFCA5A5), fontSize = 11.sp) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { n ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).clickable { selectedNotif = n; elapsedSec = 0; playingNotifAudio = false }.padding(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(n.title, color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDelete(n.id) })
                    }
                    Text(n.body, color = Color.White, fontSize = 11.sp)
                }
            }
        }
    }
}