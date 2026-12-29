package com.captainsmartpro.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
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

private const val CSP_DB_URL =
    "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"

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
    val gps: String = "No GPS",
    val movementState: String = "Stationary",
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
    val ttsExpired: String,
    val liveChat: String,
    val groupChat: String,
    val referEarn: String,
    val history12h: String,
    val notifications: String,
    val about: String,
    val subscriptionQr: String
)

private fun stringsForLanguage(lang: String): UiStrings = when (lang) {
    "Hindi" -> UiStrings(
        "होम", "रिचार्ज", "आज की राइड", "कुल राइड्स",
        "पिकअप अधिकतम (Km)", "ड्रॉप अधिकतम (Km)", "न्यूनतम किराया + टिप (₹)",
        "सिर्फ Rapido", "आवाज / TTS", "सेटिंग्स सेव करें",
        "वॉइस अलर्ट चालू", "वॉइस अलर्ट बंद", "सेटिंग्स सेव हो गई", "प्लान खत्म है, एडमिन अप्रूवल या रिचार्ज करें",
        "लाइव चैट", "कैप्टन स्मार्ट ग्रुप", "रेफर और कमाएं", "12 घंटे की राइड हिस्ट्री",
        "सूचनाएं (24h)", "ऐप के बारे में", "सब्सक्रिप्शन प्लान और QR"
    )
    "Malayalam" -> UiStrings(
        "ഹോം", "റീചാർജ്", "ഇന്നത്തെ യാത്ര", "ആകെ യാത്ര",
        "പിക്കപ്പ് പരമാവധി (Km)", "ഡ്രോപ്പ് പരമാവധി (Km)", "കുറഞ്ഞ നിരക്ക് (₹)",
        "Rapido മാത്രം", "ശബ്ദം / TTS", "സേവ് ചെയ്യുക",
        "വോയ്‌സ് ഓൺ", "വോയ്‌സ് ഓഫ്", "സേവ് ചെയ്തു", "പ്ലാൻ കഴിഞ്ഞു",
        "ലൈവ് ചാറ്റ്", "ക്യാപ്റ്റൻ സ്മാർട്ട് ഗ്രൂപ്പ്", "റഫർ & ഏൺ", "12 മണിക്കൂർ ഹിസ്റ്ററി",
        "അറിയിപ്പുകൾ (24h)", "വിവരങ്ങൾ", "സബ്സ്ക്രിപ്ഷൻ & QR"
    )
    "Tamil" -> UiStrings(
        "முகப்பு", "ரீசார்ஜ்", "இன்றைய பயணம்", "மொத்த பயணம்",
        "பிக்கப் அதிகபட்சம் (Km)", "டிராப் அதிகபட்சம் (Km)", "குறைந்தபட்ச கட்டணம் (₹)",
        "Rapido மட்டும்", "குரல் / TTS", "அமைப்புகளைச் சேமி",
        "குரல் எச்சரிக்கை இயக்கப்பட்டது", "குரல் எச்சரிக்கை அணைக்கப்பட்டது", "சேமிக்கப்பட்டது", "திட்டம் முடிந்தது",
        "நேரடி அரட்டை", "குழு அரட்டை", "பரிந்துரை & சம்பாதி", "12 மணி நேர வரலாறு",
        "அறிவிப்புகள் (24h)", "தகவல்", "திட்டம் & QR"
    )
    "Telugu" -> UiStrings(
        "హోమ్", "రీఛార్జ్", "నేటి రైడ్స్", "మొత్తం రైడ్స్",
        "పికప్ గరిష్టం (Km)", "డ్రాప్ గరిష్టం (Km)", "కనీస ఛార్జీ (₹)",
        "Rapido మాత్రమే", "వాయిస్ / TTS", "సెట్టింగ్స్ సేవ్ చేయండి",
        "వాయిస్ ఆన్", "వాయిస్ ఆఫ్", "సేవ్ చేయబడింది", "ప్లాన్ ముగిసింది",
        "లైవ్ చాట్", "గ్రూప్ చాట్", "రెఫర్ & ఎర్న్", "12గం హిస్టరీ",
        "నోటిఫికేషన్లు (24h)", "గురించి", "ప్లాన్ & QR"
    )
    "Kannada" -> UiStrings(
        "ಮುಖಪುಟ", "ರೀಚಾರ್ಜ್", "ಇಂದಿನ ರೈಡ್", "ಒಟ್ಟು ರೈಡ್",
        "ಪಿಕ್ಅಪ್ ಗರಿಷ್ಠ (Km)", "ಡ್ರಾಪ್ ಗರಿಷ್ಠ (Km)", "ಕನಿಷ್ಠ ದರ (₹)",
        "Rapido ಮಾತ್ರ", "ಧ್ವನಿ / TTS", "ಉಳಿಸಿ",
        "ಧ್ವನಿ ಆನ್", "ಧ್ವನಿ ಆಫ್", "ಉಳಿಸಲಾಗಿದೆ", "ಪ್ಲಾನ್ ಮುಗಿದಿದೆ",
        "ಲೈವ್ ಚಾಟ್", "ಗುಂಪು ಚಾಟ್", "ರೆಫರ್ & ಗಳಿಸಿ", "12ಗಂ ಇತಿಹಾಸ",
        "ಸೂಚನೆಗಳು (24h)", "ಮಾಹಿತಿ", "ಪ್ಲಾನ್ & QR"
    )
    "Bengali" -> UiStrings(
        "হোম", "রিচার্জ", "আজকের রাইড", "মোট রাইড",
        "পিকআপ সর্বোচ্চ (Km)", "ড্রপ সর্বোচ্চ (Km)", "সর্বনিম্ন ভাড়া + টিপ (₹)",
        "শুধু Rapido", "ভয়েস / TTS", "সেটিংস সেভ করুন",
        "ভয়েস অ্যালার্ট চালু", "ভয়েস অ্যালার্ট বন্ধ", "সেটিংস সেভ হয়েছে", "প্ল্যান শেষ, আগে রিচার্জ করুন",
        "লাইভ চ্যাট", "গ্রুপ চ্যাট", "রেফার ও আয়", "১২ ঘণ্টার হিস্ট্রি",
        "নোটিফিকেশন (24h)", "সম্পর্কে", "প্ল্যান ও QR"
    )
    "Assamese" -> UiStrings(
        "হোম", "ৰিচাৰ্জ", "আজিৰ ৰাইড", "মুঠ ৰাইড",
        "পিকআপ সৰ্বোচ্চ (Km)", "ড্ৰপ সৰ্বোচ্চ (Km)", "সৰ্বনিম্ন ভাৰা + টিপ (₹)",
        "কেৱল Rapido", "ভয়েছ / TTS", "ছেটিংছ সংৰক্ষণ কৰক",
        "ভয়েছ এলাৰ্ট অন", "ভয়েছ এলাৰ্ট অফ", "ছেটিংছ সংৰক্ষণ হ'ল", "প্লেন শেষ হৈছে, প্ৰথমে ৰিচাৰ্জ কৰক",
        "লাইভ চেট", "গ্ৰুপ চেট", "ৰেফাৰ আৰু আৰ্জন", "১২ ঘণ্টাৰ হিষ্ট্ৰী",
        "জাননী (24h)", "বিষয়ে", "প্লেন আৰু QR"
    )
    "Marathi" -> UiStrings(
        "होम", "रिचार्ज", "आजच्या राइड्स", "एकूण राइड्स",
        "पिकअप कमाल (Km)", "ड्रॉप कमाल (Km)", "किमान भाडे (₹)",
        "फक्त Rapido", "आवाज / TTS", "सेटिंग्ज जतन करा",
        "व्हॉइस चालू", "व्हॉइस बंद", "जतन केले", "प्लॅन संपला",
        "लाइव्ह चॅट", "ग्रुप चॅट", "रेफर आणि कमवा", "12 तास हिस्ट्री",
        "सूचना (24h)", "माहिती", "प्लॅन आणि QR"
    )
    "Gujarati" -> UiStrings(
        "હોમ", "રિચાર્જ", "આજની રાઈડ", "કુલ રાઈડ",
        "પિકઅપ મહત્તમ (Km)", "ડ્રોપ મહત્તમ (Km)", "લઘુત્તમ ભાડું (₹)",
        "માત્ર Rapido", "અવાજ / TTS", "સેવ કરો",
        "વોઈસ ચાલુ", "વોઈસ બંધ", "સેવ થયું", "પ્લાન પૂરો થયો",
        "લાઈવ ચેટ", "ગ્રુપ ચેટ", "રેફર અને કમાઓ", "12 કલાક હિસ્ટ્રી",
        "નોટિફિકેશન (24h)", "વિશે", "પ્લાન અને QR"
    )
    "Punjabi" -> UiStrings(
        "ਹੋਮ", "ਰੀਚਾਰਜ", "ਅੱਜ ਦੀਆਂ ਰਾਈਡਾਂ", "ਕੁੱਲ ਰਾਈਡਾਂ",
        "ਪਿਕਅੱਪ ਵੱਧ ਤੋਂ ਵੱਧ (Km)", "ਡ੍ਰੌਪ ਵੱਧ ਤੋਂ ਵੱਧ (Km)", "ਘੱਟੋ-ਘੱਟ ਕਿਰਾਇਆ (₹)",
        "ਸਿਰਫ਼ Rapido", "ਆਵਾਜ਼ / TTS", "ਸੈਟਿੰਗਾਂ ਸੇਵ ਕਰੋ",
        "ਵੌਇਸ ਚਾਲੂ", "ਵੌਇਸ ਬੰਦ", "ਸੇਵ ਹੋ ਗਿਆ", "ਪਲਾਨ ਖ਼ਤਮ",
        "ਲਾਈਵ ਚੈਟ", "ਗਰੁੱਪ ਚੈਟ", "ਰੈਫਰ ਅਤੇ ਕਮਾਓ", "12 ਘੰਟੇ ਹਿਸਟਰੀ",
        "ਸੂਚਨਾਵਾਂ (24h)", "ਬਾਰੇ", "ਪਲਾਨ ਅਤੇ QR"
    )
    else -> UiStrings(
        "Home", "RECHARGE", "Today Rides", "Total Rides",
        "Pickup Max (Km)", "Drop Max (Km)", "Min Fare + Tip (₹)",
        "Only Rapido", "Play Sound / TTS", "SAVE RIDER PREFERENCES",
        "Voice alerts on", "Voice alerts off", "Preferences saved", "Plan expired. Recharge & wait for Admin approval.",
        "Live Chat", "Captain Smart Group", "Refer & Earn", "12h Ride History",
        "Notifications (24h)", "About", "Subscription Plan & QR"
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
    "welcome" -> "Welcome, Captain Smart Pro में आपका दिल से स्वागत है"
    "ride_accepted" -> "राइड एक्सेप्ट हो गई"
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
): Boolean = try {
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
        true
    } else if (uriSource != null) {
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
        resolver.openInputStream(uriSource)?.use { inp ->
            resolver.openOutputStream(dst)?.use { out -> inp.copyTo(out) }
        }
        true
    } else {
        val bmp = BitmapFactory.decodeResource(context.resources, resId)
            ?: Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openOutputStream(uri)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        true
    }
} catch (_: Exception) {
    false
}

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
    val prefs: SharedPreferences = remember {
        context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
    }
    val dbRef = remember {
        runCatching { FirebaseDatabase.getInstance(CSP_DB_URL).reference }
            .getOrElse { FirebaseDatabase.getInstance().reference }
    }

    var screen by remember { mutableStateOf(AppScreen.RIDER_HOME) }
    var showMenu by remember { mutableStateOf(false) }
    var showOtpLoginDialog by remember { mutableStateOf(false) }
    var showFreshAllConfirmDialog by remember { mutableStateOf(false) }

    var riderNameInput by remember { mutableStateOf(prefs.getString("rider_profile_name", "") ?: "") }
    var riderPhotoUri by remember { mutableStateOf<Uri?>(prefs.getString("rider_photo_uri", null)?.let(Uri::parse)) }
    var riderVehicleInput by remember {
        mutableStateOf(
            RiderVehicleType.entries.firstOrNull { it.name == prefs.getString("rider_vehicle_type", "BIKE") }
                ?: RiderVehicleType.BIKE
        )
    }
    var referralCodeInput by remember { mutableStateOf("") }
    var otpPhoneInput by remember { mutableStateOf(prefs.getString("rider_otp_phone", "") ?: "") }
    var otpCodeInput by remember { mutableStateOf("") }
    var generatedOtp by remember { mutableStateOf<String?>(null) }
    var otpVerified by remember { mutableStateOf(prefs.getBoolean("rider_otp_verified", false)) }

    var selectedLanguage by remember { mutableStateOf(prefs.getString("selected_language", "English") ?: "English") }
    val ui = remember(selectedLanguage) { stringsForLanguage(selectedLanguage) }
    val activeLocale = remember(selectedLanguage) { localeForLanguage(selectedLanguage) }

    var adminOnline by remember { mutableStateOf(prefs.getBoolean("admin_online", true)) }
    var groupOnlyAdminChat by remember { mutableStateOf(prefs.getBoolean("group_only_admin_chat", false)) }
    var groupInviteCallActive by remember { mutableStateOf(prefs.getBoolean("group_invite_call_active", false)) }
    var freeTrialDays by remember { mutableStateOf(prefs.getString("free_trial_days", "1") ?: "1") }
    var riders by remember { mutableStateOf(emptyList<RiderAccount>()) }
    var selectedRiderId by remember { mutableStateOf(prefs.getString("selected_rider_id", "") ?: "") }

    val currentRider = riders.firstOrNull { it.id == selectedRiderId || it.phone.contains(selectedRiderId) }
        ?: RiderAccount(
            id = selectedRiderId.ifBlank { "guest" },
            name = riderNameInput.ifBlank { if (otpVerified) "Rider $selectedRiderId" else "Guest Rider" },
            phone = selectedRiderId,
            vehicle = riderVehicleInput,
            isOnline = false,
            isApproved = false,
            validityDays = 0
        )

    // प्लान खत्म होने पर अकाउंट/ऑटो-एक्सेप्ट बंद; रिचार्ज के बाद एडमिन अप्रूवल पर ही चालू
    val riderUnlocked = otpVerified && currentRider.isApproved && currentRider.validityDays > 0 && !currentRider.isBlocked

    var autoAcceptOn by remember { mutableStateOf(prefs.getBoolean("auto_accept_on", false)) }
    var matchButtonEnabled by remember { mutableStateOf(prefs.getBoolean("match_button_enabled", true)) }
    var playSoundTts by remember { mutableStateOf(prefs.getBoolean("play_sound_tts", true)) }
    var gpsLiveOn by remember { mutableStateOf(false) }
    var parcelOnlyOn by remember { mutableStateOf(false) }
    var chatItems by remember { mutableStateOf(emptyList<ChatProofItem>()) }
    var rideHistory by remember { mutableStateOf(emptyList<RideHistoryRecord>()) }
    var draftChat by remember { mutableStateOf("") }
    var callTimerSeconds by remember { mutableIntStateOf(0) }
    var callActive by remember { mutableStateOf(false) }
    var riderFilterTab by remember { mutableStateOf("ONLINE") }

    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            riderPhotoUri = uri
            prefs.edit().putString("rider_photo_uri", uri.toString()).apply()
        }
    }

    LaunchedEffect(callActive) {
        callTimerSeconds = 0
        while (callActive) {
            kotlinx.coroutines.delay(1000L)
            callTimerSeconds += 1
        }
    }

    LaunchedEffect(riderUnlocked, autoAcceptOn, matchButtonEnabled, playSoundTts) {
        AutoAcceptGateConfig.isPlanActive = riderUnlocked
        AutoAcceptGateConfig.autoAcceptEnabled = riderUnlocked && autoAcceptOn
        AutoAcceptGateConfig.ttsEnabled = playSoundTts
        if (!riderUnlocked) {
            autoAcceptOn = false
            gpsLiveOn = false
            parcelOnlyOn = false
        }
    }

    DisposableEffect(Unit) {
        val ridersListener = RiderSyncHelper.listenAllRiders { synced ->
            riders = synced.mapIndexedNotNull { idx, row ->
                val phoneKey = RiderSyncHelper.normalizePhone(row.phone).ifBlank { (idx + 1).toString() }
                if (prefs.getBoolean("rider_${phoneKey}_deleted", false)) return@mapIndexedNotNull null
                val veh = RiderVehicleType.entries.firstOrNull { it.label.equals(row.vehicle, true) } ?: RiderVehicleType.BIKE
                RiderAccount(
                    id = phoneKey,
                    name = row.name.ifBlank { "Rider ${idx + 1}" },
                    phone = row.phone,
                    vehicle = veh,
                    isOnline = row.isOnline && row.validityDays > 0 && !row.isBlocked,
                    isApproved = row.validityDays > 0 && !row.isBlocked,
                    validityDays = row.validityDays,
                    referralCount = row.referralCount,
                    isBlocked = row.isBlocked
                )
            }
        }
        val groupChatRef = dbRef.child("group_chat")
        val groupChatListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val loaded = mutableListOf<ChatProofItem>()
                for (child in snapshot.children) {
                    val id = child.key ?: continue
                    val sender = child.child("senderName").getValue(String::class.java) ?: "Member"
                    val phone = child.child("phone").getValue(String::class.java) ?: ""
                    val text = child.child("textOrMedia").getValue(String::class.java) ?: ""
                    val isAudio = child.child("isAudio").getValue(Boolean::class.java) ?: false
                    val isVideo = child.child("isVideo").getValue(Boolean::class.java) ?: false
                    val isPhoto = child.child("isPhoto").getValue(Boolean::class.java) ?: false
                    val created = child.child("createdAtMillis").getValue(Long::class.java) ?: nowMillis
                    if ((nowMillis - created) < TimeUnit.HOURS.toMillis(24L)) {
                        loaded.add(
                            ChatProofItem(
                                id = id, senderName = sender, phone = phone, tag = "GROUP",
                                textOrMedia = text, isAudio = isAudio, isVideo = isVideo,
                                isPhoto = isPhoto, isGroup = true, createdAtMillis = created
                            )
                        )
                    }
                }
                chatItems = chatItems.filterNot { it.isGroup } + loaded
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        groupChatRef.addValueEventListener(groupChatListener)
        onDispose {
            runCatching { dbRef.child("riders").removeEventListener(ridersListener) }
            runCatching { groupChatRef.removeEventListener(groupChatListener) }
        }
    }

    val activeHistory = remember(rideHistory, nowMillis) {
        rideHistory.filter { (nowMillis - it.createdAtMillis) < TimeUnit.HOURS.toMillis(12L) }
    }

    Column(modifier = Modifier.fillMaxSize().background(NavyBg).statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().background(NavyPanel).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Captain Smart Pro", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    if (!otpVerified) "Please Login to Create Account"
                    else "${currentRider.name} • ${currentRider.phone} • ${currentRider.vehicle.label} • ${currentRider.validityDays}d",
                    color = GoldSoft,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showMenu = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = Color.White)
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = NavyPanel) {
                DropdownMenuItem(text = { Text("Fresh Account (All Riders)", color = Color.White, fontSize = 12.sp) }, onClick = { showMenu = false; showFreshAllConfirmDialog = true })
                DropdownMenuItem(text = { Text(ui.groupChat, color = Color.White, fontSize = 12.sp) }, onClick = { showMenu = false; screen = AppScreen.GROUP_CHAT })
                DropdownMenuItem(text = { Text(ui.history12h, color = Color.White, fontSize = 12.sp) }, onClick = { showMenu = false; screen = AppScreen.HISTORY_12H })
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (screen) {
                AppScreen.GROUP_CHAT -> {
                    val activeGroup = chatItems.filter { it.isGroup && (nowMillis - it.createdAtMillis) < TimeUnit.HOURS.toMillis(24L) }
                    val onlineRiders = riders.filter { it.isOnline && !it.isBlocked }
                    val offlineRiders = riders.filter { !it.isOnline || it.isBlocked }
                    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { screen = AppScreen.RIDER_HOME }) { Text("← Back", color = Color.White) }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        groupInviteCallActive = !groupInviteCallActive
                                        callActive = groupInviteCallActive
                                        prefs.edit().putBoolean("group_invite_call_active", groupInviteCallActive).apply()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)
                                ) { Text(if (groupInviteCallActive) "End Group Call" else "Invite Group Call", fontSize = 10.sp) }
                                Button(
                                    onClick = {
                                        chatItems = chatItems.filterNot { it.isGroup }
                                        RiderSyncHelper.clearGroupChatInDb()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = RedBtn)
                                ) { Text("Clear All", fontSize = 10.sp) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Only Admin Chat", color = GoldSoft, fontSize = 12.sp)
                            Switch(checked = groupOnlyAdminChat, onCheckedChange = { groupOnlyAdminChat = it; prefs.edit().putBoolean("group_only_admin_chat", it).apply() })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            FilterChip(selected = riderFilterTab == "ONLINE", onClick = { riderFilterTab = "ONLINE" }, label = { Text("Online (${onlineRiders.size})", fontSize = 10.sp) })
                            FilterChip(selected = riderFilterTab == "OFFLINE", onClick = { riderFilterTab = "OFFLINE" }, label = { Text("Offline (${offlineRiders.size})", fontSize = 10.sp) })
                        }
                        val shownList = if (riderFilterTab == "ONLINE") onlineRiders else offlineRiders
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            shownList.take(6).forEach { r ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                                    saveMediaToGallery(context, null, android.R.drawable.ic_menu_gallery, "Rider_${r.phone}", false)
                                    Toast.makeText(context, "${r.name} photo downloaded", Toast.LENGTH_SHORT).show()
                                }) {
                                    Box(modifier = Modifier.size(34.dp).clip(CircleShape).background(GoldAccent), contentAlignment = Alignment.Center) {
                                        Text(r.name.take(1).uppercase(), color = NavyBg, fontWeight = FontWeight.Bold)
                                    }
                                    Text(r.name, color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = draftChat, onValueChange = { draftChat = it }, modifier = Modifier.weight(1f), colors = whiteFieldColors(), placeholder = { Text("Group message (24h auto-delete)", color = Color.Gray, fontSize = 11.sp) })
                            Button(
                                enabled = !groupOnlyAdminChat || adminOnline,
                                onClick = {
                                    if (draftChat.isNotBlank()) {
                                        val now = System.currentTimeMillis()
                                        val msg = draftChat.trim()
                                        dbRef.child("group_chat").child("g_$now").setValue(
                                            mapOf("senderName" to currentRider.name, "phone" to currentRider.phone, "textOrMedia" to msg, "createdAtMillis" to now)
                                        )
                                        draftChat = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                            ) { Text("Send", fontSize = 11.sp) }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activeGroup, key = { it.id }) { item ->
                                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(8.dp)) {
                                    Text(item.senderName, color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(item.textOrMedia, color = Color.White, fontSize = 12.sp)
                                    if (item.isAudio) {
                                        Text("Audio playback only (download disabled)", color = Color(0xFF4ADE80), fontSize = 10.sp)
                                    } else if (item.isPhoto || item.isVideo) {
                                        Text("Download", color = GoldAccent, fontSize = 10.sp, modifier = Modifier.clickable {
                                            val ok = saveMediaToGallery(context, item.mediaUri, item.mediaResId, "Group_${item.id}", item.isVideo)
                                            Toast.makeText(context, if (ok) "Downloaded" else "Failed", Toast.LENGTH_SHORT).show()
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
                AppScreen.HISTORY_12H -> {
                    Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { screen = AppScreen.RIDER_HOME }) { Text("← Back", color = Color.White) }
                        Text("12h Ride History (${activeHistory.size})", color = GoldAccent, fontWeight = FontWeight.Bold)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activeHistory, key = { it.id }) { rec ->
                                Text("${rec.status} • ${rec.amount} • ${rec.pickupKm} → ${rec.dropKm}", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (callActive) {
                            Surface(color = GreenBtn, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    String.format(Locale.US, "Group Audio Call • %02d:%02d", callTimerSeconds / 60, callTimerSeconds % 60),
                                    color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (!riderUnlocked && otpVerified) {
                            Surface(color = Color(0xFF7F1D1D), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Plan expired or awaiting Admin approval. Ride auto-accept is locked until Admin approves your subscription.",
                                    color = GoldSoft, fontSize = 12.sp, modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        Button(
                            onClick = { showOtpLoginDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (otpVerified) "Update Rider Profile / Re-Verify" else "Create Account (Photo + Name + 3D Vehicle + OTP)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                enabled = riderUnlocked,
                                onClick = {
                                    autoAcceptOn = !autoAcceptOn
                                    if (autoAcceptOn && playSoundTts) {
                                        onSpeak(ttsMessageForKey(selectedLanguage, "ride_accepted"), activeLocale)
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (autoAcceptOn && riderUnlocked) GreenBtn else NavyPanel)
                            ) { Text(if (autoAcceptOn && riderUnlocked) "AUTO ACCEPT ON" else "AUTO ACCEPT OFF", fontSize = 11.sp) }
                            OutlinedButton(onClick = { screen = AppScreen.GROUP_CHAT }, modifier = Modifier.weight(1f)) {
                                Text(ui.groupChat, color = GoldSoft, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOtpLoginDialog) {
        AlertDialog(
            onDismissRequest = { showOtpLoginDialog = false },
            containerColor = NavyPanel,
            title = { Text("Rider Registration & OTP", color = GoldAccent, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = riderNameInput, onValueChange = { riderNameInput = it }, label = { Text("Rider Name *", color = GoldSoft) }, colors = whiteFieldColors(), singleLine = true)
                    OutlinedTextField(value = otpPhoneInput, onValueChange = { otpPhoneInput = it.filter { c -> c.isDigit() }.take(10) }, label = { Text("Mobile Number *", color = GoldSoft) }, colors = whiteFieldColors(), singleLine = true)
                    OutlinedButton(onClick = { photoPickerLauncher.launch("image/*") }) {
                        Text(if (riderPhotoUri != null) "Photo Selected ✓" else "Upload Rider Photo *", color = GoldSoft)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RiderVehicleType.entries.take(3).forEach { veh ->
                            FilterChip(selected = riderVehicleInput == veh, onClick = { riderVehicleInput = veh }, label = { Text(veh.label, fontSize = 10.sp) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        RiderVehicleType.entries.drop(3).forEach { veh ->
                            FilterChip(selected = riderVehicleInput == veh, onClick = { riderVehicleInput = veh }, label = { Text(veh.label, fontSize = 10.sp) })
                        }
                    }
                    OutlinedTextField(value = referralCodeInput, onValueChange = { referralCodeInput = it }, label = { Text("Referral Code (Optional)", color = GoldSoft) }, colors = whiteFieldColors(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            if (riderNameInput.isBlank() || otpPhoneInput.length < 10 || riderPhotoUri == null) {
                                Toast.makeText(context, "Name, Mobile & Photo are required", Toast.LENGTH_SHORT).show()
                            } else {
                                generatedOtp = ((System.currentTimeMillis() % 8999L) + 1000L).toString()
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send OTP", fontSize = 11.sp) }
                        if (generatedOtp != null) Text("OTP: $generatedOtp", color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(value = otpCodeInput, onValueChange = { otpCodeInput = it.filter { c -> c.isDigit() }.take(6) }, label = { Text("Enter OTP *", color = GoldSoft) }, colors = whiteFieldColors(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val clean = RiderSyncHelper.normalizePhone(otpPhoneInput)
                    if (riderNameInput.isBlank() || clean.length < 10 || riderPhotoUri == null) {
                        Toast.makeText(context, "Complete Name, Photo & Mobile first", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (generatedOtp != null && otpCodeInput.trim() == generatedOtp) {
                        val trialDays = freeTrialDays.toIntOrNull() ?: 1
                        otpVerified = true
                        selectedRiderId = clean
                        prefs.edit()
                            .putString("rider_profile_name", riderNameInput.trim())
                            .putString("rider_vehicle_type", riderVehicleInput.name)
                            .putString("rider_otp_phone", clean)
                            .putString("selected_rider_id", clean)
                            .putBoolean("rider_otp_verified", true)
                            .putBoolean("rider_${clean}_deleted", false)
                            .apply()
                        RiderSyncHelper.saveRiderAccount(
                            phone = clean,
                            name = riderNameInput.trim(),
                            vehicle = riderVehicleInput.label,
                            validityDays = trialDays,
                            permissions = mapOf("tts" to playSoundTts),
                            otpVerified = true,
                            retryStartMs = 180
                        )
                        showOtpLoginDialog = false
                        onSpeak(ttsMessageForKey(selectedLanguage, "welcome"), activeLocale)
                    } else {
                        Toast.makeText(context, "Invalid OTP", Toast.LENGTH_SHORT).show()
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Verify & Login") }
            },
            dismissButton = { TextButton(onClick = { showOtpLoginDialog = false }) { Text("Close", color = GoldSoft) } }
        )
    }

    if (showFreshAllConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showFreshAllConfirmDialog = false },
            containerColor = NavyPanel,
            title = { Text("Fresh Account (All Riders)", color = GoldAccent, fontWeight = FontWeight.Bold) },
            text = { Text("सभी राइडर्स के पुराने अकाउंट और वैलिडिटी रीसेट हो जाएंगे। जारी रखें?", color = Color.White, fontSize = 12.sp) },
            confirmButton = {
                Button(onClick = {
                    showFreshAllConfirmDialog = false
                    riders.forEach { RiderSyncHelper.deleteRiderPermanently(it.id, it.phone) }
                    dbRef.child("riders").removeValue()
                    otpVerified = false
                    selectedRiderId = ""
                    prefs.edit().putBoolean("rider_otp_verified", false).remove("selected_rider_id").apply()
                }, colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("RESET ALL") }
            },
            dismissButton = { TextButton(onClick = { showFreshAllConfirmDialog = false }) { Text("Cancel", color = GoldSoft) } }
        )
    }
}