package com.captainsmartpro.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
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
import android.util.Base64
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
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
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
    val isBlocked: Boolean = false,
    val photoUriStr: String? = null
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
    val isRead: Boolean = false,
    val mediaUri: Uri? = null,
    val isPhoto: Boolean = false,
    val isVideo: Boolean = false,
    val isAudio: Boolean = false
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
        "वॉइस अलर्ट चालू", "वॉइस अलर्ट बंद", "सेटिंग्स सेव हो गई", "प्लान खत्म है, पहले रिचार्ज करें और एडमिन अप्रूवल लें",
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
        "Punjabi" -> "Welcome, Captain Smart Pro ਵਿੱਚ ਤੁਹਾਡਾ ਦਿਲੋਂ ਸਵਾਗત ਹੈ"
        else -> "Welcome, heartiest welcome to Captain Smart Pro"
    }
    "ride_accepted" -> when (lang) {
        "Hindi" -> "राइड एक्सेप्ट हो गई"
        "Assamese" -> "ৰাইড গ্ৰহণ কৰা হ'ল"
        "Bengali" -> "রাইড গ্রহণ করা হয়েছে"
        "Malayalam" -> "റൈഡ് സ്വീകരിച്ചു"
        "Tamil" -> "பயணம் ஏற்கப்பட்டது"
        "Telugu" -> "రైడ్ అంగీకరించబడింది"
        "Kannada" -> "ರೈಡ್ ಸ್ವೀಕರಿಸಲಾಗಿದೆ"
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

private fun loadRideHistoryFromPrefs(prefs: SharedPreferences): List<RideHistoryRecord> {
    val now = System.currentTimeMillis()
    val twelveHoursMs = TimeUnit.HOURS.toMillis(12L)
    val raw = prefs.getString("ride_history_json", "[]") ?: "[]"
    val list = mutableListOf<RideHistoryRecord>()
    runCatching {
        val arr = JSONArray(raw)
        val cleanArr = JSONArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val created = obj.optLong("createdAtMillis", 0L)
            if (created > 0L && (now - created) < twelveHoursMs) {
                cleanArr.put(obj)
                list.add(
                    RideHistoryRecord(
                        id = obj.optString("id", "r_$created"),
                        pickupKm = obj.optString("pickupKm", "N/A"),
                        dropKm = obj.optString("dropKm", "N/A"),
                        amount = obj.optString("amount", "₹0"),
                        pickupAddress = obj.optString("pickupAddress", "Pickup Location"),
                        dropAddress = obj.optString("dropAddress", "Drop Location"),
                        status = obj.optString("status", "Accepted"),
                        createdAtMillis = created
                    )
                )
            }
        }
        if (cleanArr.length() != arr.length()) {
            prefs.edit().putString("ride_history_json", cleanArr.toString()).apply()
        }
    }
    return list.sortedByDescending { it.createdAtMillis }
}

private fun saveRideHistoryToPrefs(prefs: SharedPreferences, items: List<RideHistoryRecord>) {
    val arr = JSONArray()
    items.forEach { rec ->
        arr.put(
            JSONObject().apply {
                put("id", rec.id)
                put("pickupKm", rec.pickupKm)
                put("dropKm", rec.dropKm)
                put("amount", rec.amount)
                put("pickupAddress", rec.pickupAddress)
                put("dropAddress", rec.dropAddress)
                put("status", rec.status)
                put("createdAtMillis", rec.createdAtMillis)
            }
        )
    }
    prefs.edit().putString("ride_history_json", arr.toString()).apply()
}

private fun encodePhotoUriToBase64(context: Context, uri: Uri?): String {
    if (uri == null) return ""
    return runCatching {
        val input = context.contentResolver.openInputStream(uri) ?: return ""
        val orig = BitmapFactory.decodeStream(input) ?: return ""
        input.close()
        val maxDim = 320
        val scale = (maxDim.toFloat() / maxOf(orig.width, orig.height).coerceAtLeast(1)).coerceAtMost(1f)
        val scaled = Bitmap.createScaledBitmap(
            orig,
            (orig.width * scale).toInt().coerceAtLeast(1),
            (orig.height * scale).toInt().coerceAtLeast(1),
            true
        )
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrDefault("")
}

private fun decodeRiderBitmap(context: Context, photoData: String?): Bitmap? {
    if (photoData.isNullOrBlank()) return null
    return runCatching {
        if (photoData.startsWith("content://") || photoData.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(photoData))?.use {
                BitmapFactory.decodeStream(it)
            }
        } else {
            val cleanB64 = photoData.substringAfter("base64,", photoData)
            val bytes = Base64.decode(cleanB64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }.getOrNull()
}

private fun saveRiderPhotoBitmapToGallery(
    context: Context,
    photoData: String?,
    fileName: String
): Boolean {
    val bmp = decodeRiderBitmap(context, photoData) ?: return false
    return runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CaptainSmartPro")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val dst = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.openOutputStream(dst)?.use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(dst, values, null, null)
        }
        true
    }.getOrDefault(false)
}

private fun pushRealGpsLocation(
    context: Context,
    phone: String,
    isOnline: Boolean,
    onResult: (Double?, Double?, String) -> Unit
) {
    val clean = RiderSyncHelper.normalizePhone(phone)
    if (clean.isBlank()) return
    val fineOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val coarseOk = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (!fineOk && !coarseOk) {
        RiderSyncHelper.pushRiderHeartbeat(clean, isOnline = isOnline, lat = null, lng = null)
        return
    }
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
    val lastLoc = runCatching {
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    }.getOrNull()
    if (lastLoc != null) {
        val state = if (lastLoc.hasSpeed() && lastLoc.speed > 1.2f) "Moving" else "Stationary"
        RiderSyncHelper.pushRiderHeartbeat(clean, isOnline = isOnline, lat = lastLoc.latitude, lng = lastLoc.longitude)
        onResult(lastLoc.latitude, lastLoc.longitude, state)
    }
    val listener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            val state = if (loc.hasSpeed() && loc.speed > 1.2f) "Moving" else "Stationary"
            RiderSyncHelper.pushRiderHeartbeat(clean, isOnline = isOnline, lat = loc.latitude, lng = loc.longitude)
            onResult(loc.latitude, loc.longitude, state)
        }
    }
    runCatching {
        if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000L, 5f, listener)
        }
        if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, listener)
        }
    }
}

private fun listenCallSignals(
    dbRef: DatabaseReference,
    myPhoneKey: String,
    isAdminDevice: Boolean,
    onIncomingCall: (callerName: String, callId: String) -> Unit,
    onCallConnected: () -> Unit,
    onCallEnded: () -> Unit
): ValueEventListener {
    val ref = dbRef.child("call_signals")
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            for (child in snapshot.children) {
                val rawTo = child.child("to").getValue(String::class.java)?.trim().orEmpty()
                val target = if (rawTo.equals("admin", ignoreCase = true)) "admin" else RiderSyncHelper.normalizePhone(rawTo)
                val status = child.child("status").getValue(String::class.java) ?: ""
                val caller = child.child("fromName").getValue(String::class.java) ?: "Admin"
                val callId = child.key ?: continue
                val isForMe = (isAdminDevice && target.equals("admin", ignoreCase = true)) ||
                    (myPhoneKey.isNotBlank() && target == myPhoneKey)
                if (isForMe) {
                    when (status) {
                        "RINGING" -> onIncomingCall(caller, callId)
                        "CONNECTED" -> onCallConnected()
                        "ENDED", "REJECTED" -> onCallEnded()
                    }
                }
            }
        }
        override fun onCancelled(error: DatabaseError) = Unit
    }
    ref.addValueEventListener(listener)
    return listener
}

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
        val relPath = when {
            mime.startsWith("audio") -> "Music/CaptainSmartPro"
            mime.startsWith("video") -> "Movies/CaptainSmartPro"
            else -> "Pictures/CaptainSmartPro"
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${fileName}.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val dst = resolver.insert(collection, values) ?: return false
        val copied = resolver.openInputStream(uriSource)?.use { inp ->
            resolver.openOutputStream(dst)?.use { out -> inp.copyTo(out) } ?: -1L
        } ?: -1L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(dst, values, null, null)
        }
        copied > 0L
    } else {
        false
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
    val prefs: SharedPreferences = remember {
        context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
    }
    val dbRef = remember {
        runCatching { FirebaseDatabase.getInstance(CSP_DB_URL).reference }
            .getOrElse { FirebaseDatabase.getInstance().reference }
    }

    var screen by remember { mutableStateOf(AppScreen.RIDER_HOME) }
    var showMenu by remember { mutableStateOf(false) }
    var showLangDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showReferralDialog by remember { mutableStateOf(false) }
    var showTrialDialog by remember { mutableStateOf(false) }
    var showSocialEditDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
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
    var wrongPassAttempts by remember { mutableIntStateOf(prefs.getInt("wrong_pass_attempts", 0)) }
    var lockoutUntilMillis by remember { mutableLongStateOf(prefs.getLong("lockout_until_millis", 0L)) }
    var freshResetEpoch by remember { mutableLongStateOf(prefs.getLong("fresh_reset_epoch", 0L)) }

    LaunchedEffect(Unit) {
        if (!prefs.getBoolean("auth_v23_migrated", false)) {
            wrongPassAttempts = 0
            lockoutUntilMillis = 0L
            prefs.edit()
                .putInt("wrong_pass_attempts", 0)
                .putLong("lockout_until_millis", 0L)
                .putBoolean("auth_v23_migrated", true)
                .apply()
        }
    }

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
    var callConnected by remember { mutableStateOf(false) }
    var callElapsedSeconds by remember { mutableIntStateOf(0) }
    var activeCallSignalId by remember { mutableStateOf<String?>(null) }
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
    var rideHistory by remember { mutableStateOf(loadRideHistoryFromPrefs(prefs)) }

    var todayRideCount by remember { mutableIntStateOf(prefs.getInt("today_rides_count", 0)) }
    var todayEarningRupees by remember { mutableIntStateOf(prefs.getInt("today_earning_rupees", 0)) }
    var allTodayEarningRupees by remember { mutableIntStateOf(prefs.getInt("total_earning_rupees", 0)) }
    var showTargetCelebration by remember { mutableStateOf(false) }
    var celebrationShownFor2000 by remember { mutableStateOf(false) }
    var showOfflineCallNotice by remember { mutableStateOf(false) }
    var offlineRecordingActive by remember { mutableStateOf(false) }
    var offlineRecordingSeconds by remember { mutableIntStateOf(0) }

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

    var liveGpsString by remember { mutableStateOf("No GPS") }
    var liveMoveState by remember { mutableStateOf("Stationary") }

    var riders by remember { mutableStateOf(emptyList<RiderAccount>()) }
    var selectedRiderId by remember { mutableStateOf(prefs.getString("selected_rider_id", "") ?: "") }
    val currentRider = riders.firstOrNull { it.id == selectedRiderId || it.phone.contains(selectedRiderId) }
        ?: RiderAccount(
            id = selectedRiderId.ifBlank { "guest" },
            name = riderNameInput.ifBlank { if (otpVerified && selectedRiderId.isNotBlank()) "Rider $selectedRiderId" else "Guest Rider" },
            phone = selectedRiderId,
            vehicle = riderVehicleInput,
            isOnline = false,
            isApproved = false,
            validityDays = 0,
            gps = liveGpsString,
            movementState = liveMoveState,
            photoUriStr = riderPhotoUri?.toString()
        )
    val riderUnlocked = otpVerified && currentRider.isApproved && currentRider.validityDays > 0 && !currentRider.isBlocked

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
    var parcelOnlyOn by remember { mutableStateOf(prefs.getBoolean("parcel_only_on", false)) }
    var overlayGranted by remember { mutableStateOf(false) }

    var riderSearchQuery by remember { mutableStateOf("") }
    var riderFilterMode by remember { mutableStateOf("ONLINE") }
    var inspectRider by remember { mutableStateOf<RiderAccount?>(null) }
    var customDaysText by remember { mutableStateOf("30") }
    var adminMsgText by remember { mutableStateOf("") }
    var previewPhotoRider by remember { mutableStateOf<RiderAccount?>(null) }

    var chatItems by remember { mutableStateOf(emptyList<ChatProofItem>()) }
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

    val isAdminScreen = screen == AppScreen.ADMIN_LOCK ||
        screen == AppScreen.ADMIN_DASHBOARD ||
        screen == AppScreen.ADMIN_RIDERS ||
        screen == AppScreen.ADMIN_BLOCKED ||
        screen == AppScreen.ADMIN_SUBSCRIBED

    val photoPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            riderPhotoUri = uri
            prefs.edit().putString("rider_photo_uri", uri.toString()).apply()
        }
    }

    // Live BroadcastReceiver so accepted rides appear immediately in 12h Ride History & stats
    DisposableEffect(context) {
        val filter = IntentFilter("${context.packageName}.ACTION_RIDE_ACCEPTED")
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                rideHistory = loadRideHistoryFromPrefs(prefs)
                todayRideCount = prefs.getInt("today_rides_count", 0)
                todayEarningRupees = prefs.getInt("today_earning_rupees", 0)
                allTodayEarningRupees = prefs.getInt("total_earning_rupees", 0)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    LaunchedEffect(screen) {
        if (screen == AppScreen.HISTORY_12H || screen == AppScreen.RIDER_HOME || screen == AppScreen.ADMIN_DASHBOARD) {
            rideHistory = loadRideHistoryFromPrefs(prefs)
            todayRideCount = prefs.getInt("today_rides_count", todayRideCount)
            todayEarningRupees = prefs.getInt("today_earning_rupees", todayEarningRupees)
            allTodayEarningRupees = prefs.getInt("total_earning_rupees", allTodayEarningRupees)
        }
    }

    LaunchedEffect(callConnected, callPeerName) {
        if (callConnected && callPeerName != null) {
            callElapsedSeconds = 0
            while (callConnected && callPeerName != null) {
                kotlinx.coroutines.delay(1000L)
                callElapsedSeconds += 1
            }
        } else {
            callElapsedSeconds = 0
        }
    }

    DisposableEffect(selectedRiderId, isAdminScreen) {
        val myKey = RiderSyncHelper.normalizePhone(selectedRiderId)
        val callListener = listenCallSignals(
            dbRef = dbRef,
            myPhoneKey = myKey,
            isAdminDevice = isAdminScreen,
            onIncomingCall = { caller, callId ->
                if (callPeerName == null) {
                    activeCallSignalId = callId
                    callPeerName = caller
                    callConnected = false
                    callStatusText = "Incoming Live Call..."
                    onPlayRing(true)
                }
            },
            onCallConnected = {
                onPlayRing(false)
                callConnected = true
                callStatusText = "Connected (Live Audio)"
            },
            onCallEnded = {
                onPlayRing(false)
                callConnected = false
                callPeerName = null
                activeCallSignalId = null
            }
        )
        onDispose {
            runCatching { dbRef.child("call_signals").removeEventListener(callListener) }
        }
    }

    fun triggerFreshAccountForAllRiders() {
        val epoch = System.currentTimeMillis()
        freshResetEpoch = epoch
        prefs.edit()
            .putLong("fresh_reset_epoch", epoch)
            .putBoolean("rider_otp_verified", false)
            .remove("rider_otp_phone")
            .remove("selected_rider_id")
            .apply()
        riders.forEach { r ->
            RiderSyncHelper.deleteRiderPermanently(r.id, r.phone)
        }
        dbRef.child("riders").removeValue()
        dbRef.child("captain_smart_pro").child("riders").removeValue()
        dbRef.child("config").child("freshResetEpoch").setValue(epoch)
        dbRef.child("captain_smart_pro").child("config").child("freshResetEpoch").setValue(epoch)
        riders = emptyList()
        otpVerified = false
        selectedRiderId = ""
        autoAcceptOn = false
        gpsLiveOn = false
        parcelOnlyOn = false
        Toast.makeText(context, "Fresh Account applied to ALL riders! Re-login required.", Toast.LENGTH_LONG).show()
    }

    fun triggerFreshAccountForSingleRider(r: RiderAccount) {
        val epoch = System.currentTimeMillis()
        RiderSyncHelper.deleteRiderPermanently(r.id, r.phone)
        dbRef.child("riders").child(r.id).removeValue()
        dbRef.child("captain_smart_pro").child("riders").child(r.id).removeValue()
        dbRef.child("riders").child(r.id).child("freshResetEpoch").setValue(epoch)
        prefs.edit()
            .remove("rider_${r.id}_days")
            .putBoolean("rider_${r.id}_deleted", true)
            .putBoolean("rider_${r.phone}_deleted", true)
            .apply()
        if (selectedRiderId == r.id || selectedRiderId == r.phone) {
            otpVerified = false
            selectedRiderId = ""
            prefs.edit().putBoolean("rider_otp_verified", false).remove("selected_rider_id").apply()
        }
        riders = riders.filterNot { it.id == r.id || it.phone == r.phone }
        inspectRider = null
        Toast.makeText(context, "Fresh Account created for ${r.phone}", Toast.LENGTH_SHORT).show()
    }

    DisposableEffect(Unit) {
        val ridersListener = RiderSyncHelper.listenAllRiders { synced ->
            riders = synced.mapIndexedNotNull { idx, row ->
                val phoneKey = RiderSyncHelper.normalizePhone(row.phone).ifBlank { (idx + 1).toString() }
                if (prefs.getBoolean("rider_${phoneKey}_deleted", false)) return@mapIndexedNotNull null
                val veh = RiderVehicleType.entries.firstOrNull {
                    it.label.equals(row.vehicle, ignoreCase = true)
                } ?: RiderVehicleType.BIKE
                val gpsStr = if (row.lat != null && row.lng != null) {
                    "${"%.4f".format(row.lat)}, ${"%.4f".format(row.lng)}"
                } else "No GPS"
                RiderAccount(
                    id = phoneKey,
                    name = row.name.ifBlank { "Rider ${idx + 1}" },
                    phone = row.phone,
                    vehicle = veh,
                    isOnline = row.isOnline && row.validityDays > 0 && !row.isBlocked,
                    isApproved = row.validityDays > 0 && !row.isBlocked,
                    validityDays = row.validityDays,
                    referralCount = row.referralCount,
                    gps = gpsStr,
                    movementState = row.movementState,
                    isBlocked = row.isBlocked,
                    photoUriStr = row.photoUrl.ifBlank { null }
                )
            }
            val localToday = prefs.getInt("today_rides_count", 0)
            val localTotal = prefs.getInt("total_rides_count", 0)
            val localTodayEarn = prefs.getInt("today_earning_rupees", 0)
            val localTotalEarn = prefs.getInt("total_earning_rupees", 0)
            todayRideCount = max(localToday, riders.sumOf { it.todayRides })
            todayEarningRupees = max(localTodayEarn, rideHistory.sumOf {
                it.amount.replace("₹", "").trim().toIntOrNull() ?: 0
            })
            allTodayEarningRupees = max(localTotalEarn, riders.sumOf { it.earnings }.coerceAtLeast(todayEarningRupees))
        }
        val socialListener = RiderSyncHelper.listenSocialLinks { map ->
            map["facebook"]?.takeIf { it.isNotBlank() }?.let { socialFb = it }
            map["whatsapp"]?.takeIf { it.isNotBlank() }?.let { socialWa = it }
            map["telegram"]?.takeIf { it.isNotBlank() }?.let { socialTg = it }
            map["youtube"]?.takeIf { it.isNotBlank() }?.let { socialYt = it }
            map["instagram"]?.takeIf { it.isNotBlank() }?.let { socialIg = it }
            map["twitter"]?.takeIf { it.isNotBlank() }?.let { socialX = it }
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
                    val created = child.child("createdAtMillis").getValue(Long::class.java) ?: nowMillis
                    if ((nowMillis - created) < TimeUnit.HOURS.toMillis(24L)) {
                        loaded.add(ChatProofItem(id, sender, phone, "GROUP", text, isGroup = true, createdAtMillis = created))
                    }
                }
                chatItems = chatItems.filterNot { it.isGroup } + loaded
            }
            override fun onCancelled(error: DatabaseError) = Unit
        }
        groupChatRef.addValueEventListener(groupChatListener)
        onDispose {
            runCatching { dbRef.child("riders").removeEventListener(ridersListener) }
            runCatching { dbRef.child("config").removeEventListener(socialListener) }
            runCatching { groupChatRef.removeEventListener(groupChatListener) }
        }
    }

    val activeSocialLinks = remember(socialFb, socialWa, socialTg, socialYt, socialIg, socialX) {
        listOf(
            SocialLinkItem("Facebook", "f", Color(0xFF1877F2), socialFb),
            SocialLinkItem("WhatsApp", "W", Color(0xFF25D366), socialWa),
            SocialLinkItem("Telegram", "T", Color(0xFF229ED9), socialTg),
            SocialLinkItem("YouTube", "Y", Color(0xFFFF0000), socialYt),
            SocialLinkItem("Instagram", "I", Color(0xFFE1306C), socialIg),
            SocialLinkItem("Twitter", "X", Color(0xFF1DA1F2), socialX)
        )
    }

    LaunchedEffect(otpVerified, selectedRiderId, gpsLiveOn, riderUnlocked) {
        val cleanPhone = RiderSyncHelper.normalizePhone(selectedRiderId)
        if (otpVerified && cleanPhone.isNotEmpty()) {
            pushRealGpsLocation(context, cleanPhone, isOnline = riderUnlocked) { lat, lng, state ->
                if (lat != null && lng != null) {
                    liveGpsString = "${"%.4f".format(lat)}, ${"%.4f".format(lng)}"
                    liveMoveState = state
                }
            }
        }
    }

    LaunchedEffect(offlineRecordingActive) {
        if (offlineRecordingActive) {
            offlineRecordingSeconds = 0
            while (offlineRecordingActive) {
                kotlinx.coroutines.delay(1000L)
                offlineRecordingSeconds += 1
            }
        }
    }

    LaunchedEffect(isRecordingAudio) {
        if (isRecordingAudio) {
            audioRecordSeconds = 0
            while (isRecordingAudio) {
                kotlinx.coroutines.delay(1000L)
                audioRecordSeconds += 1
            }
        }
    }

    LaunchedEffect(
        riderUnlocked, autoAcceptOn, matchButtonEnabled, playSoundTts,
        parcelOnlyOn, pickupCapEnabled, dropCapEnabled, minFareEnabled,
        onlyRapido, olaUberEnabled
    ) {
        AutoAcceptGateConfig.isPlanActive = riderUnlocked
        AutoAcceptGateConfig.autoAcceptEnabled = riderUnlocked && autoAcceptOn
        AutoAcceptGateConfig.ttsEnabled = playSoundTts
        AutoAcceptGateConfig.parcelOnlyMode = parcelOnlyOn
        prefs.edit()
            .putBoolean("is_plan_active", riderUnlocked)
            .putBoolean("auto_accept_on", autoAcceptOn)
            .putBoolean("match_button_enabled", matchButtonEnabled)
            .putBoolean("parcel_only_on", parcelOnlyOn)
            .putBoolean("pickup_cap_enabled", pickupCapEnabled)
            .putBoolean("drop_cap_enabled", dropCapEnabled)
            .putBoolean("min_fare_enabled", minFareEnabled)
            .putBoolean("only_rapido", onlyRapido)
            .putBoolean("ola_uber_enabled", olaUberEnabled)
            .putBoolean("play_sound_tts", playSoundTts)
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

    LaunchedEffect(Unit) {
        val savedQrPath = prefs.getString("admin_qr_path", null)
        if (savedQrPath != null) {
            val qrFile = File(savedQrPath)
            if (qrFile.exists()) {
                adminQrBitmap = BitmapFactory.decodeFile(qrFile.absolutePath)
                adminQrLabel = "Uploaded QR Active"
            }
        }
        if (adminQrBitmap == null) {
            val savedQr = prefs.getString("admin_qr_uri", null)
            if (savedQr != null) {
                val uri = Uri.parse(savedQr)
                adminQrUri = uri
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { s ->
                        adminQrBitmap = BitmapFactory.decodeStream(s)
                    }
                }
            }
        }
    }

    LaunchedEffect(adminOnline) { prefs.edit().putBoolean("admin_online", adminOnline).apply() }
    LaunchedEffect(groupOnlyAdminChat) { prefs.edit().putBoolean("group_only_admin_chat", groupOnlyAdminChat).apply() }
    LaunchedEffect(newRiderPlanDays, oldRiderPlanDays, referralBonusDays, freeTrialDays) {
        prefs.edit()
            .putString("new_rider_plan_days", newRiderPlanDays)
            .putString("old_rider_plan_days", oldRiderPlanDays)
            .putString("referral_bonus_days", referralBonusDays)
            .putString("free_trial_days", freeTrialDays)
            .apply()
    }
    LaunchedEffect(upiId, price1M, disc1M, price2M, disc2M, price3M, disc3M) {
        prefs.edit()
            .putString("admin_upi_id", upiId)
            .putString("plan_1m_price", price1M).putString("plan_1m_disc", disc1M)
            .putString("plan_2m_price", price2M).putString("plan_2m_disc", disc2M)
            .putString("plan_3m_price", price3M).putString("plan_3m_disc", disc3M)
            .apply()
    }
    LaunchedEffect(socialFb, socialWa, socialTg, socialYt, socialIg, socialX) {
        prefs.edit()
            .putString("social_fb", socialFb)
            .putString("social_wa", socialWa)
            .putString("social_tg", socialTg)
            .putString("social_yt", socialYt)
            .putString("social_ig", socialIg)
            .putString("social_x", socialX)
            .apply()
    }
    LaunchedEffect(groupInviteCallActive) { prefs.edit().putBoolean("group_invite_call_active", groupInviteCallActive).apply() }
    LaunchedEffect(onlyRapido, olaUberEnabled, playSoundTts) {
        prefs.edit()
            .putBoolean("only_rapido", onlyRapido)
            .putBoolean("ola_uber_enabled", olaUberEnabled)
            .putBoolean("play_sound_tts", playSoundTts)
            .apply()
    }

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
            val label = uri.lastPathSegment ?: "photo.jpg"
            attachedUri = uri
            attachedIsVideo = false
            attachedIsAudio = false
            attachedLabel = label
            pendingMediaUri = uri
            pendingMediaIsVideo = false
            pendingMediaIsPhoto = true
            pendingMediaPreview = "[PHOTO] $label"
            Toast.makeText(context, "Photo ready: $label", Toast.LENGTH_SHORT).show()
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
            callConnected = false
            callStatusText = if (pendingCallOffline || (pendingCallIsAdmin && !adminOnline)) "Offline / Direct Call Ringing..."
            else if (granted) "Online Live Call Ringing..."
            else "Mic permission denied (In-app call only)"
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

    fun startAudioCall(peer: String, targetPhone: String = "", isAdminSide: Boolean = false, offlineMode: Boolean = false) {
        val hasMicPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm && !offlineMode) {
            pendingCallPeer = peer
            pendingCallIsAdmin = isAdminSide
            pendingCallOffline = offlineMode
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        val callId = "call_${System.currentTimeMillis()}"
        activeCallSignalId = callId
        val targetKey = if (targetPhone.equals("admin", ignoreCase = true)) "admin" else RiderSyncHelper.normalizePhone(targetPhone)
        if (targetKey.isNotEmpty()) {
            dbRef.child("call_signals").child(callId).setValue(
                mapOf(
                    "to" to targetKey,
                    "fromName" to if (isAdminSide) "Admin" else currentRider.name,
                    "status" to "RINGING",
                    "createdAt" to System.currentTimeMillis()
                )
            )
        }
        callPeerName = peer
        callConnected = false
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
        activeCallSignalId?.let { id ->
            dbRef.child("call_signals").child(id).child("status").setValue(if (declined) "REJECTED" else "ENDED")
        }
        activeCallSignalId = null
        callConnected = false
        callElapsedSeconds = 0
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
                            passwordVerifiedThisSession = false
                            adminSecurityVerified = false
                            adminPasswordInput = ""
                            wifeSecurityAnswer = ""
                            screen = if (isAdminScreen) AppScreen.RIDER_HOME else AppScreen.ADMIN_LOCK
                        }
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = NavyBg, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(if (isAdminScreen) "RIDER" else "ADMIN", color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }

                    if (!isAdminScreen) {
                        Box(modifier = Modifier.clickable { previewPhotoRider = currentRider }) {
                            RiderPhotoAvatar(currentRider.name, currentRider.photoUriStr, Modifier.size(30.dp))
                        }
                    }

                    Column {
                        Text("Captain Smart Pro", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        Text(
                            if (isAdminScreen) "• ${if (adminOnline) "Admin Online" else "Admin Offline"} • Mobile Data"
                            else if (!otpVerified) "Please Login to Create Account"
                            else "${currentRider.name} • ${currentRider.phone} • ${currentRider.vehicle.label} • ${currentRider.validityDays}d",
                            color = GoldSoft,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isAdminScreen) {
                            Surface(
                                color = if (adminOnline) Color(0xFF14532D) else Color(0xFF7F1D1D),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .border(1.dp, if (adminOnline) Color(0xFF4ADE80) else Color(0xFFF87171), RoundedCornerShape(6.dp))
                                    .clickable {
                                        adminOnline = !adminOnline
                                        val label = if (adminOnline) "Admin Online" else "Admin Offline"
                                        onSpeak(label, activeLocale)
                                        Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
                                    }
                            ) {
                                Text(if (adminOnline) "ONLINE" else "OFFLINE", color = if (adminOnline) Color(0xFF4ADE80) else Color(0xFFFFCA5A5), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
                            }
                        }
                        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = Color.White)
                        }
                    }

                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = NavyPanel) {
                        if (!isAdminScreen) {
                            MenuRow(Icons.Default.QrCode2, ui.subscriptionQr) { showMenu = false; screen = AppScreen.SUBSCRIPTION_QR }
                            MenuRow(Icons.Default.Notifications, if (unreadNotifCount > 0) "${ui.notifications} • $unreadNotifCount" else ui.notifications) {
                                showMenu = false; unreadNotifCount = 0; screen = AppScreen.NOTIFICATIONS
                            }
                            MenuRow(Icons.Default.Chat, ui.liveChat) { showMenu = false; chatTargetGroup = false; screen = AppScreen.LIVE_CHAT }
                            MenuRow(Icons.Default.Groups, ui.groupChat) { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                            MenuRow(Icons.Default.Call, "Admin Call") {
                                showMenu = false
                                if (!adminOnline) showOfflineCallNotice = true else startAudioCall("Admin", "admin", isAdminSide = false, offlineMode = false)
                            }
                            MenuRow(Icons.Default.CardGiftcard, "${ui.referEarn} (+${referralBonusDays}d)") { showMenu = false; screen = AppScreen.REFER_EARN }
                            MenuRow(Icons.Default.History, ui.history12h) { showMenu = false; screen = AppScreen.HISTORY_12H }
                            MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                            MenuRow(Icons.Default.Info, ui.about) { showMenu = false; showAboutDialog = true }
                        } else {
                            MenuRow(Icons.Default.RestartAlt, "Fresh Account (All Riders)") { showMenu = false; showFreshAllConfirmDialog = true }
                            MenuRow(Icons.Default.Notifications, if (unreadNotifCount > 0) "${ui.notifications} • $unreadNotifCount" else ui.notifications) { showMenu = false; unreadNotifCount = 0; screen = AppScreen.NOTIFICATIONS }
                            MenuRow(Icons.Default.Person, "Blocked Riders (${riders.count { it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_BLOCKED }
                            MenuRow(Icons.Default.Groups, ui.groupChat) { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                            MenuRow(Icons.Default.ManageAccounts, "Subscription Plan (${riders.count { it.validityDays > 0 && !it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_SUBSCRIBED }
                            MenuRow(Icons.Default.QrCode2, "Plans, Discounts, UPI & QR") { showMenu = false; showQrDialog = true }
                            MenuRow(Icons.Default.Link, "Social Media Links") { showMenu = false; showSocialEditDialog = true }
                            MenuRow(Icons.Default.CardGiftcard, "Refer & Earn Settings") { showMenu = false; showReferralDialog = true }
                            MenuRow(Icons.Default.Timer, "Free Trial Days") { showMenu = false; showTrialDialog = true }
                            MenuRow(Icons.Default.Edit, "Edit About Text") { showMenu = false; showAboutDialog = true }
                            MenuRow(Icons.Default.Chat, "${ui.liveChat} (Admin)") { showMenu = false; chatTargetGroup = false; screen = AppScreen.LIVE_CHAT }
                            MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    AppScreen.RIDER_HOME -> RiderHomeCompactScreen(
                        ui = ui,
                        rider = currentRider,
                        otpVerified = otpVerified,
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
                        overlayGranted = overlayGranted || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(context)),
                        socialLinks = activeSocialLinks,
                        onOpenLogin = { otpPhoneInput = ""; otpCodeInput = ""; generatedOtp = null; showOtpLoginDialog = true },
                        onRechargeClick = { screen = AppScreen.SUBSCRIPTION_QR },
                        onPreviewPhoto = { previewPhotoRider = currentRider },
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
                            if (enabled) onSpeak(ui.ttsTtsOn, activeLocale)
                            Toast.makeText(context, if (enabled) ui.ttsTtsOn else ui.ttsTtsOff, Toast.LENGTH_SHORT).show()
                        },
                        onToggleAuto = {
                            if (!riderUnlocked) {
                                onSpeak(ui.ttsExpired, activeLocale)
                                screen = AppScreen.SUBSCRIPTION_QR
                            } else {
                                autoAcceptOn = !autoAcceptOn
                                onSpeak(if (autoAcceptOn) "Auto accept on" else "Auto accept off", activeLocale)
                            }
                        },
                        onToggleMatch = {
                            matchButtonEnabled = !matchButtonEnabled
                            val msg = if (matchButtonEnabled) "Match button on" else "Match button off"
                            onSpeak(msg, activeLocale)
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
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
                                .putBoolean("is_plan_active", riderUnlocked)
                                .putString("pickup_max", pickupMax)
                                .putString("drop_max", dropMax)
                                .putString("min_fare_tip", minFareTip)
                                .putBoolean("pickup_cap_enabled", pickupCapEnabled)
                                .putBoolean("drop_cap_enabled", dropCapEnabled)
                                .putBoolean("min_fare_enabled", minFareEnabled)
                                .putBoolean("parcel_only_on", parcelOnlyOn)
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
                        onCloseApp = { (context as? ComponentActivity)?.finish() },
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
                            title = if (isGroup) {
                                if (groupInviteCallActive) "${ui.groupChat} • Audio Call Invite Active" else ui.groupChat
                            } else "${ui.liveChat} • Proof",
                            autoDeleteNote = if (isGroup) "24h auto-delete • Numbers hidden" else "12h auto-delete • Waiting Admin Approval",
                            items = activeChatItems.filter { it.isGroup == isGroup },
                            riders = riders,
                            isGroupChat = isGroup,
                            isAdmin = isAdminScreen,
                            onlyAdminMode = groupOnlyAdminChat,
                            onToggleOnlyAdmin = { groupOnlyAdminChat = it },
                            draft = draftChat,
                            attachedLabel = attachedLabel,
                            isRecordingAudio = isRecordingAudio,
                            audioRecordSeconds = audioRecordSeconds,
                            pendingAudioFile = pendingAudioFile,
                            pendingMediaPreview = pendingMediaPreview,
                            showGroupInviteBadge = isGroup && groupInviteCallActive,
                            onInviteGroupCall = {
                                if (groupInviteCallActive) startAudioCall("Captain Smart Pro Group", "group", isAdminSide = isAdminScreen, offlineMode = false)
                                else Toast.makeText(context, "Waiting for Admin group call invite", Toast.LENGTH_SHORT).show()
                            },
                            onDraftChange = { draftChat = it },
                            onBack = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else if (riderUnlocked) AppScreen.RIDER_HOME else AppScreen.SUBSCRIPTION_QR },
                            onGoRiderHome = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else AppScreen.RIDER_HOME },
                            onPickMedia = { mediaPickerLauncher.launch("image/*") },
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
                                                setAudioEncodingBitRate(64000)
                                                setAudioSamplingRate(22050)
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
                                val audioName = pendingAudioFile
                                val mediaName = pendingMediaPreview
                                if (audioName != null) {
                                    val label = "[AUDIO] $audioName"
                                    chatItems = chatItems + ChatProofItem("a_$now", currentRider.name, currentRider.phone, if (isGroup) "GROUP" else "Voice Note", label, isAudio = true, isGroup = isGroup, createdAtMillis = now)
                                    notifications = listOf(NotificationItem("na_$now", "Audio from ${currentRider.name}", label, false, now, isAudio = true)) + notifications
                                    pendingAudioFile = null
                                    Toast.makeText(context, "Audio sent", Toast.LENGTH_SHORT).show()
                                } else if (mediaName != null) {
                                    chatItems = chatItems + ChatProofItem("m_$now", currentRider.name, currentRider.phone, if (isGroup) "GROUP" else "1 Month Plan (₹$price1M)", mediaName, mediaUri = pendingMediaUri, isVideo = false, isPhoto = true, isGroup = isGroup, createdAtMillis = now)
                                    notifications = listOf(NotificationItem("nm_$now", "Photo from ${currentRider.name}", mediaName, false, now, mediaUri = pendingMediaUri, isPhoto = true, isVideo = false)) + notifications
                                    pendingMediaPreview = null; pendingMediaUri = null; attachedUri = null; attachedLabel = null
                                    Toast.makeText(context, "Photo sent", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onRejectPendingMedia = {
                                isRecordingAudio = false; pendingAudioFile = null; pendingMediaPreview = null; pendingMediaUri = null; attachedUri = null; attachedLabel = null
                                Toast.makeText(context, "Cancelled", Toast.LENGTH_SHORT).show()
                            },
                            onOnlineCall = { startAudioCall("Admin", "admin", isAdminSide = isAdminScreen, offlineMode = false) },
                            onSend = {
                                if (isGroup && groupOnlyAdminChat && !isAdminScreen) {
                                    Toast.makeText(context, "Only Admin can message in group right now", Toast.LENGTH_SHORT).show()
                                    return@LiveChatScreen
                                }
                                if (draftChat.isNotBlank() || attachedUri != null) {
                                    val now = System.currentTimeMillis()
                                    val label = when {
                                        attachedIsAudio -> "[AUDIO] ${attachedLabel ?: "audio.m4a"}"
                                        attachedUri != null -> "[PHOTO] ${attachedLabel ?: "photo.jpg"}"
                                        else -> draftChat.trim()
                                    }
                                    val isPhotoFlag = attachedUri != null && !attachedIsAudio
                                    val item = ChatProofItem("m_$now", if (isAdminScreen) "ADMIN" else currentRider.name, currentRider.phone, "Chat", label, mediaUri = attachedUri, isAudio = attachedIsAudio, isVideo = false, isPhoto = isPhotoFlag, isGroup = isGroup, createdAtMillis = now)
                                    chatItems = chatItems + item
                                    if (isGroup) {
                                        dbRef.child("group_chat").child("m_$now").setValue(
                                            mapOf("senderName" to item.senderName, "phone" to item.phone, "textOrMedia" to label, "createdAtMillis" to now)
                                        )
                                    }
                                    notifications = listOf(NotificationItem("n_$now", "New Message from ${item.senderName}", label, isAdminScreen, now, mediaUri = attachedUri, isPhoto = isPhotoFlag, isVideo = false, isAudio = attachedIsAudio)) + notifications
                                    draftChat = ""; attachedUri = null; attachedLabel = null; attachedIsVideo = false; attachedIsAudio = false
                                }
                            },
                            onDownloadMedia = { item ->
                                if (item.isAudio) {
                                    Toast.makeText(context, "Audio playback only (download disabled)", Toast.LENGTH_SHORT).show()
                                    return@LiveChatScreen
                                }
                                val ok = saveMediaToGallery(context, item.mediaUri, item.mediaResId, "CSP_${item.id}", item.isVideo)
                                Toast.makeText(context, if (ok) "Downloaded" else "No media URI found", Toast.LENGTH_SHORT).show()
                            },
                            onPreviewRider = { r -> previewPhotoRider = r },
                            onApprove = { item, days ->
                                chatItems = chatItems.map { if (it.id == item.id) it.copy(status = ProofStatus.APPROVED) else it }
                                val existingDays = riders.firstOrNull { it.phone == item.phone }?.validityDays ?: 0
                                val next = adjustDaysClamped(existingDays, days)
                                RiderSyncHelper.setExactValidityDays(item.phone, next)
                                Toast.makeText(context, "Approved +${days}d", Toast.LENGTH_SHORT).show()
                            },
                            onFakeCancel = { item ->
                                chatItems = chatItems.map { if (it.id == item.id) it.copy(status = ProofStatus.REJECTED) else it }
                                Toast.makeText(context, "Fake payment cancelled", Toast.LENGTH_SHORT).show()
                            },
                            onManageAccount = { item ->
                                val target = riders.firstOrNull { it.phone == item.phone }
                                if (target != null) { inspectRider = target; customDaysText = "30" }
                                else Toast.makeText(context, "Rider account not found", Toast.LENGTH_SHORT).show()
                            },
                            onDeleteMessage = { item ->
                                chatItems = chatItems.filterNot { it.id == item.id }
                                if (isGroup) dbRef.child("group_chat").child(item.id).removeValue()
                                Toast.makeText(context, "Message removed", Toast.LENGTH_SHORT).show()
                            },
                            onClearAllMessages = {
                                chatItems = chatItems.filterNot { it.isGroup == isGroup }
                                if (isGroup) RiderSyncHelper.clearGroupChatInDb()
                                Toast.makeText(context, "All messages cleared", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    AppScreen.REFER_EARN -> ReferEarnScreen(
                        code = currentRider.phone.ifBlank { "LOGIN_REQ" },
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
                            val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(msg)}")).apply { setPackage("com.whatsapp") }
                            runCatching { context.startActivity(waIntent) }.recoverCatching {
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
                                    TextButton(onClick = {
                                        rideHistory = emptyList()
                                        saveRideHistoryToPrefs(prefs, emptyList())
                                        Toast.makeText(context, "Ride history cleared", Toast.LENGTH_SHORT).show()
                                    }) { Text("All Remove", color = Color(0xFFFFCA5A5), fontSize = 11.sp) }
                                }
                            }
                            Text("${ui.history12h} • Accepted: ${activeHistory.size}", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (activeHistory.isEmpty()) {
                                Text("No ride history (auto-deletes after 12h).", color = Color.LightGray, fontSize = 12.sp)
                            } else {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(activeHistory, key = { it.id }) { rec ->
                                        Column(
                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(10.dp)
                                        ) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${rec.status} • Amount: ${rec.amount}", color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable {
                                                    val updated = rideHistory.filterNot { it.id == rec.id }
                                                    rideHistory = updated
                                                    saveRideHistoryToPrefs(prefs, updated)
                                                })
                                            }
                                            Text("Pickup: ${rec.pickupKm} • ${rec.pickupAddress}", color = Color.White, fontSize = 11.sp)
                                            Text("Drop: ${rec.dropKm} • ${rec.dropAddress}", color = GoldSoft, fontSize = 11.sp)
                                        }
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
                                Text("ID Suspended for 1 hour due to 3 wrong passwords ($minsLeft min left).", color = Color(0xFFFFCA5A5), fontWeight = FontWeight.Bold)
                            }
                            OutlinedTextField(
                                value = adminPasswordInput, onValueChange = { adminPasswordInput = it }, enabled = !suspended,
                                modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp), colors = whiteFieldColors(),
                                placeholder = { Text("Hidden Password", color = Color(0xFF94A3B8), fontSize = 12.sp) }
                            )
                            if (passwordVerifiedThisSession && isNewAdminDevice && !adminSecurityVerified) {
                                Text("New device detected – What is your wife name?", color = GoldSoft, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                OutlinedTextField(
                                    value = wifeSecurityAnswer, onValueChange = { wifeSecurityAnswer = it },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp), colors = whiteFieldColors(),
                                    placeholder = { Text("Enter answer", color = Color(0xFF94A3B8), fontSize = 12.sp) }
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
                                            } else {
                                                Toast.makeText(context, "New device: answer wife name", Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            wrongPassAttempts += 1
                                            if (wrongPassAttempts >= 3) {
                                                val until = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1L)
                                                lockoutUntilMillis = until; wrongPassAttempts = 0
                                                prefs.edit().putInt("wrong_pass_attempts", 0).putLong("lockout_until_millis", until).apply()
                                                Toast.makeText(context, "3 wrong attempts: ID suspended for 1 hour", Toast.LENGTH_LONG).show()
                                            } else {
                                                prefs.edit().putInt("wrong_pass_attempts", wrongPassAttempts).apply()
                                                Toast.makeText(context, "Wrong password ($wrongPassAttempts/3)", Toast.LENGTH_SHORT).show()
                                            }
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
                                            Toast.makeText(context, "Wrong answer for: What is your wife name?", Toast.LENGTH_SHORT).show()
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
                        onToggleAdminOnline = { adminOnline = !adminOnline },
                        todayRides = todayRideCount,
                        todayEarning = todayEarningRupees,
                        allTodayEarning = allTodayEarningRupees,
                        qrLabel = adminQrLabel,
                        qrBitmap = adminQrBitmap,
                        groupInviteCallActive = groupInviteCallActive,
                        onToggleGroupInviteCall = {
                            groupInviteCallActive = !groupInviteCallActive
                            Toast.makeText(context, if (groupInviteCallActive) "Group audio call invite sent to all riders" else "Group audio call invite stopped", Toast.LENGTH_SHORT).show()
                        },
                        onUploadQr = { qrPickerLauncher.launch("image/*") },
                        activeNotice = activeNotice,
                        noticeInput = noticeText,
                        socialLinks = activeSocialLinks,
                        onNoticeInputChange = { noticeText = it },
                        onPublishNotice = {
                            val trimmed = noticeText.trim()
                            if (trimmed.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                activeNotice = trimmed; activeNoticeAtMillis = now
                                prefs.edit().putString("public_notice_24h", trimmed).putLong("public_notice_at_millis", now).apply()
                                notifications = listOf(NotificationItem("pub_$now", "Admin Public Notice", trimmed, true, now)) + notifications
                                noticeText = ""
                                Toast.makeText(context, "Notice published to all riders (24h)", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onClearNotice = {
                            activeNotice = ""; activeNoticeAtMillis = 0L
                            prefs.edit().remove("public_notice_24h").remove("public_notice_at_millis").apply()
                            Toast.makeText(context, "Notice removed from all riders", Toast.LENGTH_SHORT).show()
                        },
                        onOpenUpiQr = { showQrDialog = true },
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
                        onInspect = { inspectRider = it; customDaysText = "30" },
                        onPreviewPhoto = { previewPhotoRider = it }
                    )

                    AppScreen.ADMIN_BLOCKED -> {
                        val blockedList = riders.filter { it.isBlocked }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { screen = AppScreen.ADMIN_DASHBOARD }) { Text("← Back", color = Color.White, fontSize = 11.sp) }
                            Text("Blocked Riders (${blockedList.size})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            if (blockedList.isEmpty()) Text("No blocked riders.", color = Color.LightGray, fontSize = 12.sp)
                            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(blockedList, key = { it.id }) { br ->
                                    val reqs = chatItems.filter { it.phone == br.phone }
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, RedBtn, RoundedCornerShape(10.dp)).clickable { inspectRider = br; customDaysText = "30" }.padding(10.dp)
                                    ) {
                                        Text("${br.name} • ${br.phone} • ${br.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Requests/Messages: ${reqs.size} • GPS: ${br.gps} (${br.movementState})", color = GoldSoft, fontSize = 11.sp)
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
                            if (activeSubs.isEmpty()) Text("No riders with active subscription plan.", color = Color.LightGray, fontSize = 12.sp)
                            else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(activeSubs, key = { it.id }) { sr ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).clickable { inspectRider = sr; customDaysText = "30" }.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(modifier = Modifier.clickable { previewPhotoRider = sr }) {
                                            RiderPhotoAvatar(sr.name, sr.photoUriStr, Modifier.size(34.dp))
                                        }
                                        Column {
                                            Text("${sr.name} • ${sr.phone} • ${sr.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            Text("Validity: ${sr.validityDays}d • Rides: ${sr.totalRides} • GPS: ${sr.gps}", color = Color(0xFF4ADE80), fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        previewPhotoRider?.let { pr ->
            AlertDialog(
                onDismissRequest = { previewPhotoRider = null },
                containerColor = NavyPanel,
                title = { Text("${pr.name} • ${pr.vehicle.label}", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RiderPhotoAvatar(pr.name, pr.photoUriStr, Modifier.size(160.dp))
                        if (isAdminScreen) {
                            Text("Mobile: ${pr.phone} • Validity: ${pr.validityDays}d", color = GoldSoft, fontSize = 12.sp)
                        } else {
                            Text("Validity: ${pr.validityDays}d", color = GoldSoft, fontSize = 12.sp)
                        }
                        Text("GPS: ${pr.gps} (${pr.movementState})", color = Color(0xFF4ADE80), fontSize = 11.sp)
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val ok = saveRiderPhotoBitmapToGallery(context, pr.photoUriStr, "RiderPhoto_${pr.phone}")
                            Toast.makeText(context, if (ok) "Rider photo downloaded to Gallery" else "No real photo uploaded yet", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                    ) { Text("Download Photo", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { previewPhotoRider = null }) { Text("Close", color = Color.White) }
                }
            )
        }

        if (showFreshAllConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showFreshAllConfirmDialog = false },
                containerColor = NavyPanel,
                title = { Text("Fresh Account (All Riders)", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = { Text("सभी राइडर्स के पुराने अकाउंट, वैलिडिटी और लॉगिन हट जाएंगे। हर राइडर को फिर से लॉगिन करके नया फ्रेश अकाउंट बनाना होगा। जारी रखें?", color = Color.White, fontSize = 12.sp) },
                confirmButton = {
                    Button(
                        onClick = { showFreshAllConfirmDialog = false; triggerFreshAccountForAllRiders() },
                        colors = ButtonDefaults.buttonColors(containerColor = RedBtn)
                    ) { Text("RESET ALL", fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { showFreshAllConfirmDialog = false }) { Text("Cancel", color = GoldSoft) }
                }
            )
        }

        if (showOtpLoginDialog) {
            AlertDialog(
                onDismissRequest = { showOtpLoginDialog = false },
                containerColor = NavyPanel,
                title = { Text("Rider Registration & OTP", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = riderNameInput,
                            onValueChange = { riderNameInput = it },
                            singleLine = true,
                            label = { Text("Rider Name *", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            colors = whiteFieldColors()
                        )
                        OutlinedTextField(
                            value = otpPhoneInput,
                            onValueChange = { otpPhoneInput = it.filter { ch -> ch.isDigit() || ch == '+' }.take(14) },
                            singleLine = true,
                            label = { Text("Mobile Number *", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            colors = whiteFieldColors()
                        )
                        OutlinedButton(onClick = { photoPickerLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (riderPhotoUri != null) "Rider Photo Uploaded ✓" else "Upload Rider Photo *", color = GoldSoft, fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            RiderVehicleType.entries.take(3).forEach { veh ->
                                FilterChip(selected = riderVehicleInput == veh, onClick = { riderVehicleInput = veh }, label = { Text(veh.label, fontSize = 10.sp) })
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            RiderVehicleType.entries.drop(3).forEach { veh ->
                                FilterChip(selected = riderVehicleInput == veh, onClick = { riderVehicleInput = veh }, label = { Text(veh.label, fontSize = 10.sp) })
                            }
                        }
                        OutlinedTextField(
                            value = referralCodeInput,
                            onValueChange = { referralCodeInput = it },
                            singleLine = true,
                            label = { Text("Referral Code (Optional)", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                            colors = whiteFieldColors()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = {
                                    val clean = otpPhoneInput.trim()
                                    if (riderNameInput.isBlank() || clean.length < 10 || riderPhotoUri == null) {
                                        Toast.makeText(context, "Name, Mobile & Photo are required", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val code = ((System.currentTimeMillis() % 8999L) + 1000L).toString()
                                        generatedOtp = code
                                        Toast.makeText(context, "OTP sent to $clean (Demo OTP: $code)", Toast.LENGTH_LONG).show()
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
                            label = { Text("Enter OTP *", color = GoldSoft, fontSize = 11.sp) },
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            colors = whiteFieldColors()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val clean = RiderSyncHelper.normalizePhone(otpPhoneInput.trim())
                            if (riderNameInput.isBlank() || clean.length < 10 || riderPhotoUri == null) {
                                Toast.makeText(context, "Complete Name, Photo & Mobile first", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            if (generatedOtp != null && otpCodeInput.trim() == generatedOtp) {
                                otpVerified = true
                                selectedRiderId = clean
                                val trialDays = freeTrialDays.toIntOrNull() ?: 1
                                val photoB64 = encodePhotoUriToBase64(context, riderPhotoUri)
                                prefs.edit()
                                    .putString("rider_profile_name", riderNameInput.trim())
                                    .putString("rider_vehicle_type", riderVehicleInput.name)
                                    .putString("rider_photo_uri", riderPhotoUri.toString())
                                    .putBoolean("rider_${clean}_deleted", false)
                                    .apply()
                                RiderSyncHelper.saveRiderAccount(
                                    phone = clean,
                                    name = riderNameInput.trim(),
                                    vehicle = riderVehicleInput.label,
                                    validityDays = trialDays,
                                    permissions = mapOf("overlay" to overlayGranted, "tts" to playSoundTts),
                                    otpVerified = true,
                                    retryStartMs = 180,
                                    photoB64 = photoB64
                                )
                                RiderSyncHelper.pushRiderHeartbeat(clean, isOnline = true)
                                prefs.edit()
                                    .putString("rider_otp_phone", clean)
                                    .putString("selected_rider_id", clean)
                                    .putBoolean("rider_otp_verified", true)
                                    .apply()
                                showOtpLoginDialog = false
                                otpCodeInput = ""
                                onSpeak(ttsMessageForKey(selectedLanguage, "welcome"), activeLocale)
                                Toast.makeText(context, "OTP verified! Account active: ${riderNameInput.trim()}", Toast.LENGTH_SHORT).show()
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

        callPeerName?.let { peer ->
            val timerStr = String.format(Locale.US, "%02d:%02d", callElapsedSeconds / 60, callElapsedSeconds % 60)
            if (callMinimized) {
                Surface(
                    color = GreenBtn, shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp).clickable { callMinimized = false }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (callConnected) "Live Call: $peer • $timerStr" else "Live Call: $peer • Tap to open", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Dialog(onDismissRequest = { callMinimized = true }) {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(NavyPanel).border(2.dp, GoldAccent, RoundedCornerShape(18.dp)).padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(modifier = Modifier.size(64.dp).clip(CircleShape).background(GoldAccent.copy(alpha = 0.2f)).border(1.5.dp, GoldAccent, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(32.dp))
                        }
                        Text(peer, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(if (callConnected) "Connected • $timerStr" else callStatusText, color = if (callConnected) Color(0xFF4ADE80) else GoldSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
                            Button(onClick = {
                                onPlayRing(false)
                                callConnected = true
                                callStatusText = "Connected (Live Audio)"
                                activeCallSignalId?.let { dbRef.child("call_signals").child(it).child("status").setValue("CONNECTED") }
                            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Answer", fontWeight = FontWeight.Bold) }
                            Button(onClick = { endAudioCall(declined = false) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Disconnect Call", fontWeight = FontWeight.Bold) }
                        }
                        TextButton(onClick = { callMinimized = true }) { Text("Background / Use App During Call", color = GoldSoft, fontSize = 11.sp) }
                    }
                }
            }
        }

        inspectRider?.let { r ->
            Dialog(onDismissRequest = { inspectRider = null }) {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(14.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(modifier = Modifier.clickable { previewPhotoRider = r }) {
                            RiderPhotoAvatar(r.name, r.photoUriStr, Modifier.size(46.dp))
                        }
                        Column {
                            Text(r.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("ID: ${r.phone} • ${r.vehicle.label} • ${r.validityDays}d", color = GoldSoft, fontSize = 11.sp)
                            Text("GPS: ${r.gps} (${r.movementState})", color = Color(0xFF4ADE80), fontSize = 10.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                inspectRider = null
                                if (!adminOnline) showOfflineCallNotice = true else startAudioCall(r.name, r.phone, isAdminSide = true, offlineMode = false)
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)
                        ) { Text("Online Call", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        Button(
                            onClick = {
                                val dialNum = r.phone.trim()
                                if (dialNum.isNotEmpty()) {
                                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialNum"))
                                    runCatching { context.startActivity(dialIntent) }
                                        .onFailure { Toast.makeText(context, "Phone: $dialNum", Toast.LENGTH_SHORT).show() }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                        ) { Text("Offline Call\n${r.phone}", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                    OutlinedButton(
                        onClick = { triggerFreshAccountForSingleRider(r) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Fresh Account", color = GoldAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = {
                            val coords = r.gps.replace(" ", "")
                            val mapIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$coords?q=$coords(${Uri.encode(r.name)})"))
                            runCatching { context.startActivity(mapIntent) }
                                .onFailure { Toast.makeText(context, "GPS: ${r.gps}", Toast.LENGTH_SHORT).show() }
                        },
                        modifier = Modifier.fillMaxWidth().height(34.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NavyField, contentColor = Color(0xFF4ADE80))
                    ) { Text("Track GPS (Live Location)", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-7, -1, 1, 30).forEach { delta ->
                            OutlinedButton(
                                onClick = {
                                    val next = adjustDaysClamped(r.validityDays, delta)
                                    RiderSyncHelper.setExactValidityDays(r.phone, next)
                                    inspectRider = r.copy(validityDays = next)
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(2.dp)
                            ) { Text(if (delta > 0) "+${delta}d" else "${delta}d", color = GoldSoft, fontSize = 10.sp) }
                        }
                    }
                    OutlinedTextField(value = customDaysText, onValueChange = { customDaysText = it }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors(), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                val add = customDaysText.toIntOrNull() ?: 30
                                val next = if (r.validityDays <= 0 && add == 0) 30 else adjustDaysClamped(r.validityDays, add)
                                RiderSyncHelper.setExactValidityDays(r.phone, next)
                                RiderSyncHelper.setRiderBlocked(r.phone, false)
                                inspectRider = null
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)
                        ) { Text("Approve", fontSize = 11.sp) }
                        Button(
                            onClick = {
                                val nextBlk = !r.isBlocked
                                RiderSyncHelper.setRiderBlocked(r.phone, nextBlk)
                                inspectRider = null
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = RedBtn)
                        ) { Text(if (r.isBlocked) "Unblock" else "Block", fontSize = 11.sp) }
                    }
                    Button(
                        onClick = { triggerFreshAccountForSingleRider(r) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D))
                    ) { Text("Delete ID (Fresh Account)", fontSize = 11.sp) }
                    OutlinedTextField(value = adminMsgText, onValueChange = { adminMsgText = it }, textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors(), modifier = Modifier.fillMaxWidth(), placeholder = { Text("Personal message (12h auto-delete)", color = Color(0xFF94A3B8), fontSize = 11.sp) })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { mediaPickerLauncher.launch("image/*") }, modifier = Modifier.weight(1f)) {
                            Text("Attach Photo", color = GoldSoft, fontSize = 10.sp)
                        }
                        Button(
                            onClick = {
                                if (adminMsgText.isNotBlank() || attachedUri != null) {
                                    val m = adminMsgText.trim().ifBlank { attachedLabel ?: "[PHOTO]" }
                                    val isPhotoFlag = attachedUri != null
                                    RiderSyncHelper.saveRiderNote(r.phone, m)
                                    chatItems = chatItems + ChatProofItem("adm_${System.currentTimeMillis()}", "ADMIN", r.phone, "ADMIN", m, mediaUri = attachedUri, isAudio = false, isVideo = false, isPhoto = isPhotoFlag, createdAtMillis = System.currentTimeMillis())
                                    notifications = listOf(NotificationItem("na_${System.currentTimeMillis()}", "Message from Admin", m, true, System.currentTimeMillis(), mediaUri = attachedUri, isPhoto = isPhotoFlag, isVideo = false, isAudio = false)) + notifications
                                    adminMsgText = ""; attachedUri = null; attachedLabel = null; inspectRider = null
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                        ) { Text("Send", fontSize = 12.sp) }
                    }
                }
            }
        }

        if (showOfflineCallNotice) {
            AlertDialog(
                onDismissRequest = { offlineRecordingActive = false; showOfflineCallNotice = false },
                containerColor = NavyPanel,
                title = { Text("Admin Offline / Call OFF", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Admin is currently offline. Calls are disabled. Send a voice recording (auto-deletes in 24 hours).", color = Color.White, fontSize = 12.sp)
                        if (offlineRecordingActive) {
                            Text("Recording... ${offlineRecordingSeconds}s", color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = {
                                if (!offlineRecordingActive) {
                                    offlineRecordingActive = true
                                } else {
                                    offlineRecordingActive = false
                                    chatItems = chatItems + ChatProofItem(
                                        "off_${System.currentTimeMillis()}",
                                        currentRider.name,
                                        currentRider.phone,
                                        "OFFLINE_VOICE_24H",
                                        "[AUDIO] offline_voice_${offlineRecordingSeconds}s.m4a (24h auto-delete)",
                                        isAudio = true,
                                        createdAtMillis = System.currentTimeMillis()
                                    )
                                    showOfflineCallNotice = false
                                    Toast.makeText(context, "Voice sent (auto-deletes in 24h)", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = if (offlineRecordingActive) RedBtn else GoldAccent, contentColor = if (offlineRecordingActive) Color.White else NavyBg)
                        ) {
                            Text(if (offlineRecordingActive) "STOP & SEND VOICE" else "RECORD VOICE (24H DELETE)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { offlineRecordingActive = false; showOfflineCallNotice = false }) { Text("CLOSE", color = GoldAccent) } }
            )
        }

        if (showTargetCelebration) {
            AlertDialog(
                onDismissRequest = { showTargetCelebration = false },
                containerColor = NavyPanel,
                title = { Text("Congratulations! बधाई हो!", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp) },
                text = { Text("Target ₹2000 completed! Great riding milestone achieved on Captain Smart Pro.", color = Color.White, fontSize = 13.sp) },
                confirmButton = { Button(onClick = { showTargetCelebration = false }, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("OK", fontWeight = FontWeight.Bold) } }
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
                            "English" to "English", "Hindi" to "हिंदी (Hindi)", "Kannada" to "ಕನ್ನಡ (Kannada)",
                            "Telugu" to "తెలుగు (Telugu)", "Tamil" to "தமிழ் (Tamil)", "Bengali" to "বাংলা (Bengali)",
                            "Marathi" to "मराठी (Marathi)", "Malayalam" to "മലയാളം (Malayalam)", "Assamese" to "অসমীয়া (Assamese)",
                            "Gujarati" to "ગુજરાતી (Gujarati)", "Punjabi" to "ਪੰਜਾਬੀ (Punjabi)"
                        ).forEach { (lang, display) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                    selectedLanguage = lang
                                    prefs.edit().putString("selected_language", lang).apply()
                                    showLangDialog = false
                                    screen = AppScreen.RIDER_HOME
                                    val loc = localeForLanguage(lang)
                                    onSpeak("${stringsForLanguage(lang).homeTitle}. ${ttsMessageForKey(lang, "welcome")}", loc)
                                }.padding(horizontal = 8.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(display, color = if (lang == selectedLanguage) GoldAccent else Color.White, fontSize = 13.sp, fontWeight = if (lang == selectedLanguage) FontWeight.Bold else FontWeight.Normal)
                                Text(if (lang == selectedLanguage) "✓" else "○", color = if (lang == selectedLanguage) GoldAccent else Color.LightGray, fontSize = 14.sp)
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
                        if (adminQrBitmap != null) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Image(bitmap = adminQrBitmap!!.asImageBitmap(), contentDescription = "Uploaded QR Preview", contentScale = ContentScale.Fit, modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
                            }
                        }
                        Button(onClick = { qrPickerLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) {
                            Text("UPLOAD QR CODE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = { Button(onClick = { showQrDialog = false }) { Text("SAVE") } }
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
                confirmButton = { Button(onClick = { showReferralDialog = false }) { Text("SAVE") } }
            )
        }

        if (showTrialDialog) {
            AlertDialog(
                onDismissRequest = { showTrialDialog = false },
                containerColor = NavyPanel,
                title = { Text("Trial Days", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = { OutlinedTextField(value = freeTrialDays, onValueChange = { freeTrialDays = it }, textStyle = TextStyle(color = Color.White, fontSize = 13.sp), colors = whiteFieldColors()) },
                confirmButton = { Button(onClick = { showTrialDialog = false }) { Text("SAVE") } }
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
                        RiderSyncHelper.saveSocialLinks(
                            mapOf(
                                "facebook" to socialFb.trim(),
                                "whatsapp" to socialWa.trim(),
                                "telegram" to socialTg.trim(),
                                "youtube" to socialYt.trim(),
                                "instagram" to socialIg.trim(),
                                "twitter" to socialX.trim()
                            )
                        )
                        showSocialEditDialog = false
                        Toast.makeText(context, "Social links saved & synced", Toast.LENGTH_SHORT).show()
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
private fun RiderPhotoAvatar(name: String, photoUriStr: String? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bmp = remember(photoUriStr) { decodeRiderBitmap(context, photoUriStr) }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape).border(1.5.dp, GoldSoft, CircleShape)
        )
    } else {
        val initial = name.firstOrNull()?.uppercaseChar()?.toString() ?: "R"
        Box(
            modifier = modifier
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(GoldAccent, Color(0xFF9A6B11))))
                .border(1.5.dp, GoldSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(initial, color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 15.sp)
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
    otpVerified: Boolean,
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
    onOpenLogin: () -> Unit,
    onRechargeClick: () -> Unit,
    onPreviewPhoto: () -> Unit,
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
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val noticeValid = activeNotice.isNotBlank() && (System.currentTimeMillis() - activeNoticeAtMillis) < TimeUnit.HOURS.toMillis(24L)
        if (noticeValid) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF78350F)).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(modifier = Modifier.clickable { onPreviewPhoto() }) {
                RiderPhotoAvatar(rider.name, rider.photoUriStr, Modifier.size(38.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(if (otpVerified) "${rider.name} • ${rider.vehicle.label}" else "No Account Yet", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(if (otpVerified) "${rider.phone} • Validity: ${rider.validityDays}d" else "Tap LOGIN to create account", color = GoldSoft, fontSize = 10.sp)
            }
            if (!otpVerified) {
                Button(
                    onClick = onOpenLogin,
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier.height(26.dp)
                ) { Text("LOGIN", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactStat(ui.todayRides, "${rider.todayRides} • ₹$todayEarningRupees", Modifier.weight(1f))
            CompactStat(ui.totalRides, "${rider.totalRides} • ₹${rider.earnings}", Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.weight(1f).height(30.dp), contentPadding = PaddingValues(2.dp)) { Text("Accessibility", color = Color.White, fontSize = 10.sp, maxLines = 1) }
            OutlinedButton(onClick = onOpenBattery, modifier = Modifier.weight(1f).height(30.dp), contentPadding = PaddingValues(2.dp)) { Text("Battery", color = Color.White, fontSize = 10.sp, maxLines = 1) }
            OutlinedButton(onClick = onOpenOverlay, modifier = Modifier.weight(1f).height(30.dp), contentPadding = PaddingValues(2.dp)) { Text(if (overlayGranted) "Overlay ✓" else "Overlay", color = GoldSoft, fontSize = 10.sp, maxLines = 1) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onToggleMatch,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.weight(1f).height(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (matchButtonEnabled && unlocked) GoldAccent else NavyField, contentColor = if (matchButtonEnabled && unlocked) NavyBg else Color.White)
            ) { Text(if (matchButtonEnabled) "MATCH ON" else "MATCH OFF", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
            Button(
                onClick = onToggleAuto,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.weight(1f).height(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (autoAcceptOn && unlocked) GreenBtn else GoldAccent, contentColor = if (autoAcceptOn && unlocked) Color.White else NavyBg)
            ) { Text(if (autoAcceptOn && unlocked) "AUTO ON" else "AUTO OFF", fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPill("GPS LIVE", gpsLiveOn && unlocked, Modifier.weight(1f), onToggleGps)
            CompactPill(if (parcelOnlyOn && unlocked) "PARCEL ON" else "PARCEL OFF", parcelOnlyOn && unlocked, Modifier.weight(1f), onToggleParcel)
            CompactPill("OVERLAY", overlayGranted, Modifier.weight(1f), onOpenOverlay)
        }

        SwitchableInputRow(ui.pickupMax, pickupMax, onPickupChange, pickupCapEnabled, onPickupCapToggle)
        SwitchableInputRow(ui.dropMax, dropMax, onDropChange, dropCapEnabled, onDropCapToggle)
        SwitchableInputRow(ui.minFare, minFareTip, onFareChange, minFareEnabled, onMinFareToggle)
        CompactSwitch(ui.onlyRapido, onlyRapido, onOnlyRapidoChange)
        CompactSwitch("Ola, Uber", olaUberEnabled, onOlaUberChange)
        CompactSwitch(ui.playTts, playSoundTts, onTtsChange)

        Button(
            onClick = onSavePrefs,
            modifier = Modifier.fillMaxWidth().height(36.dp),
            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
        ) { Text(ui.savePrefs, fontWeight = FontWeight.Bold, fontSize = 11.sp) }

        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun CompactStat(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(vertical = 4.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.LightGray, fontSize = 10.sp)
        Text(value, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun CompactPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier = modifier.clip(RoundedCornerShape(7.dp)).background(if (active) GreenBtn else NavyPanel).border(1.dp, if (active) Color(0xFF4ADE80) else BorderGold.copy(alpha = 0.5f), RoundedCornerShape(7.dp)).clickable(onClick = onClick).padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun SwitchableInputRow(label: String, value: String, onChange: (String) -> Unit, capEnabled: Boolean, onCapToggle: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        OutlinedTextField(value = value, onValueChange = onChange, enabled = true, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold), colors = whiteFieldColors(), modifier = Modifier.width(68.dp).height(42.dp))
        Switch(checked = capEnabled, onCheckedChange = onCapToggle, modifier = Modifier.height(30.dp))
    }
}

@Composable
private fun CompactSwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White, fontSize = 11.sp)
        Switch(checked = checked, onCheckedChange = onChecked, modifier = Modifier.height(32.dp))
    }
}

@Composable
private fun FullNameSocialBar(links: List<SocialLinkItem>, onOpen: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { links.take(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { links.drop(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
    }
}

@Composable
private fun SocialChip(item: SocialLinkItem, modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    Row(modifier = modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(7.dp)).background(Brush.horizontalGradient(listOf(NavyField, item.color.copy(alpha = 0.35f)))).border(1.dp, GoldSoft.copy(alpha = 0.45f), RoundedCornerShape(7.dp)).clickable { onOpen(item.url) }.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(item.color), contentAlignment = Alignment.Center) { Text(item.badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SubscriptionQrScreen(
    upiId: String, qrBitmap: Bitmap?, qrLabel: String, isExpired: Boolean, isBlocked: Boolean = false,
    price1M: String, disc1M: String, price2M: String, disc2M: String, price3M: String, disc3M: String,
    onBack: () -> Unit, onGoHomeFromSub: () -> Unit = onBack, onCloseApp: () -> Unit = {},
    onPayUpi: (String) -> Unit, onSendProof: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Live Chat Proof", color = GoldSoft, fontSize = 10.sp) }
                Button(onClick = onGoHomeFromSub, colors = ButtonDefaults.buttonColors(containerColor = RedBtn), shape = CircleShape, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) { Text("Back", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (isBlocked) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF7F1D1D), Color(0xFF450A0A)))).border(2.dp, RedBtn, RoundedCornerShape(10.dp)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Your ID is blocked", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Live Chat से Admin को मैसेज या रिक्वेस्ट भेजें। Admin अनब्लॉक करने पर ही ID खुलेगी।", color = GoldSoft, fontSize = 10.sp)
                }
            }
        } else if (isExpired) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF991B1B), Color(0xFF450A0A)))).border(2.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("महत्वपूर्ण सूचना", color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("अपना पसंदीदा Subscription Plan चुनकर Recharge ज़रूर करें।", color = Color.White, fontSize = 10.sp)
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (isExpired) "Plan Expired • Recharge Required" else "Subscription Plans & QR ($qrLabel)", color = if (isExpired) Color(0xFFFFCA5A5) else GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("UPI: $upiId", color = Color.White, fontSize = 10.sp)
                if (qrBitmap != null) Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "Uploaded UPI QR", contentScale = ContentScale.Fit, modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
                else Icon(Icons.Default.QrCode2, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(64.dp))
            }
        }
        items(listOf(
            Triple("1 Month Plan", "₹$price1M ($disc1M% OFF) • +30d", "1M"),
            Triple("2 Month Plan", "₹$price2M ($disc2M% OFF) • +60d", "2M"),
            Triple("3 Month Plan", "₹$price3M ($disc3M% OFF) • +90d", "3M")
        )) { (title, sub, _) ->
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("$title • $sub", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { onPayUpi(title) }, modifier = Modifier.weight(1f).height(32.dp), contentPadding = PaddingValues(2.dp), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Pay UPI", fontSize = 10.sp) }
                    Button(onClick = { onSendProof(title) }, modifier = Modifier.weight(1f).height(32.dp), contentPadding = PaddingValues(2.dp), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send Proof", fontSize = 10.sp) }
                }
            }
        }
    }
}

@Composable
private fun LiveChatScreen(
    title: String, autoDeleteNote: String, items: List<ChatProofItem>,
    riders: List<RiderAccount> = emptyList(),
    isAdmin: Boolean, isGroupChat: Boolean = false,
    onlyAdminMode: Boolean = false,
    onToggleOnlyAdmin: (Boolean) -> Unit = {},
    draft: String, attachedLabel: String?, isRecordingAudio: Boolean = false, audioRecordSeconds: Int = 0,
    pendingAudioFile: String? = null, pendingMediaPreview: String? = null, showGroupInviteBadge: Boolean = false,
    onInviteGroupCall: () -> Unit = {}, onDraftChange: (String) -> Unit, onBack: () -> Unit, onGoRiderHome: () -> Unit = onBack,
    onPickMedia: () -> Unit, onAudioRec: () -> Unit, onConfirmPendingMedia: () -> Unit = {}, onRejectPendingMedia: () -> Unit = {},
    onOnlineCall: () -> Unit, onSend: () -> Unit, onDownloadMedia: (ChatProofItem) -> Unit,
    onPreviewRider: (RiderAccount) -> Unit = {},
    onApprove: (ChatProofItem, Int) -> Unit, onFakeCancel: (ChatProofItem) -> Unit,
    onManageAccount: (ChatProofItem) -> Unit = {}, onDeleteMessage: (ChatProofItem) -> Unit = {}, onClearAllMessages: () -> Unit = {}
) {
    val context = LocalContext.current
    val mediaPlayer = remember { MediaPlayer() }
    var playingAudioId by remember { mutableStateOf<String?>(null) }
    var groupTab by remember { mutableStateOf("ONLINE") }
    DisposableEffect(Unit) { onDispose { runCatching { mediaPlayer.stop(); mediaPlayer.release() } } }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("← Back", color = Color.White, fontSize = 11.sp) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                Text(autoDeleteNote, color = Color.LightGray, fontSize = 10.sp)
            }
            if (items.isNotEmpty()) TextButton(onClick = onClearAllMessages, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Clear All", color = Color(0xFFFFCA5A5), fontSize = 10.sp) }
            Button(onClick = onOnlineCall, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Call", fontSize = 11.sp) }
            Button(onClick = onGoRiderHome, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Back", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        if (isGroupChat && isAdmin) {
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Only Admin Chat", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Switch(checked = onlyAdminMode, onCheckedChange = onToggleOnlyAdmin, modifier = Modifier.height(28.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = Color.White, fontSize = 12.sp),
                colors = whiteFieldColors(),
                placeholder = { Text(if (isGroupChat) "Type message or paste link..." else (attachedLabel?.let { "Ready ($it)" } ?: "Type message..."), color = Color(0xFF94A3B8), fontSize = 11.sp) }
            )
            Button(onClick = onSend, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        if (!isGroupChat) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onPickMedia, modifier = Modifier.weight(1f)) {
                    Text("Send Photo", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Button(onClick = onAudioRec, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (isRecordingAudio) RedBtn else NavyPanel, contentColor = Color.White)) {
                    Text(if (isRecordingAudio) "Stop (${audioRecordSeconds}s)" else "Audio Rec", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (isGroupChat) {
            val onlineRiders = riders.filter { it.isOnline && !it.isBlocked }
            val offlineRiders = riders.filter { !it.isOnline || it.isBlocked }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                CompactPill("Online (${onlineRiders.size})", groupTab == "ONLINE", Modifier.weight(1f)) { groupTab = "ONLINE" }
                CompactPill("Offline (${offlineRiders.size})", groupTab == "OFFLINE", Modifier.weight(1f)) { groupTab = "OFFLINE" }
            }
            val shown = if (groupTab == "ONLINE") onlineRiders else offlineRiders
            if (shown.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    shown.take(6).forEach { r ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onPreviewRider(r) }) {
                            RiderPhotoAvatar(r.name, r.photoUriStr, Modifier.size(30.dp))
                            Text(r.name, color = Color.White, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (showGroupInviteBadge) {
            Button(onClick = onInviteGroupCall, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn, contentColor = Color.White)) {
                Text("Invite Audio Call Active • Tap to Join / Leave", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        val previewLabel = pendingAudioFile?.let { "Audio Ready: $it" } ?: pendingMediaPreview
        if (previewLabel != null) {
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(previewLabel, color = GoldSoft, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Button(onClick = onConfirmPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Send", fontSize = 11.sp) }
                Button(onClick = onRejectPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = RedBtn), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text("Reject", fontSize = 11.sp) }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { item ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp)).padding(8.dp)) {
                    val headerText = if (item.isGroup && !isAdmin) "${item.senderName} • ${item.status.name}" else "${item.senderName} (${item.phone}) • ${item.status.name}"
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(headerText, color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDeleteMessage(item) })
                    }
                    Text(item.textOrMedia, color = Color.White, fontSize = 12.sp)
                    if (item.isPhoto && item.mediaUri != null) {
                        val bmp = remember(item.mediaUri) {
                            runCatching { context.contentResolver.openInputStream(item.mediaUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                        }
                        if (bmp != null) {
                            Image(bitmap = bmp.asImageBitmap(), contentDescription = "Sent Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(6.dp)).background(NavyField).clickable { onDownloadMedia(item) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (item.isAudio) {
                            val isPlaying = playingAudioId == item.id
                            Text(
                                if (isPlaying) "Stop Audio" else "Play Audio",
                                color = Color(0xFF4ADE80), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    if (isPlaying) {
                                        runCatching { mediaPlayer.stop(); mediaPlayer.reset() }
                                        playingAudioId = null
                                    } else {
                                        val savedPath = context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE).getString("last_audio_path", null)
                                        var played = false
                                        if (item.mediaUri != null) {
                                            runCatching { mediaPlayer.reset(); mediaPlayer.setDataSource(context, item.mediaUri); mediaPlayer.prepare(); mediaPlayer.start(); playingAudioId = item.id; played = true }
                                        }
                                        if (!played && savedPath != null && File(savedPath).exists()) {
                                            runCatching { mediaPlayer.reset(); mediaPlayer.setDataSource(savedPath); mediaPlayer.prepare(); mediaPlayer.start(); playingAudioId = item.id; played = true }
                                        }
                                        if (!played) Toast.makeText(context, "Audio file not found on device", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                        if (item.isPhoto && !item.isAudio) {
                            Text("Download", color = GoldAccent, fontSize = 11.sp, modifier = Modifier.clickable { onDownloadMedia(item) })
                        }
                    }
                    if (!isGroupChat && isAdmin && item.status == ProofStatus.PENDING) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Button(onClick = { onApprove(item, 30) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Approve 30d", fontSize = 10.sp) }
                            OutlinedButton(onClick = { onManageAccount(item) }, modifier = Modifier.weight(1f)) { Text("Manage Account", color = GoldSoft, fontSize = 10.sp) }
                            Button(onClick = { onFakeCancel(item) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Fake Cancel", fontSize = 10.sp) }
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
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF1B356B), NavyPanel)))
                .border(2.dp, BorderGold, RoundedCornerShape(16.dp))
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("REFER & EARN PROGRAM", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("3 Easy Steps • Share Code & Get Bonus Days", color = GoldSoft, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                CompactStat("STEP 1", "Share Code", Modifier.weight(1f))
                CompactStat("STEP 2", "New Join", Modifier.weight(1f))
                CompactStat("STEP 3", "Bonus", Modifier.weight(1f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1D4ED8), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.DirectionsBike, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Bike", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1D4ED8), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Text("Scooty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF15803D), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Text("EV Scooty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFFB45309), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Text("Auto", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1D4ED8), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) { Text("Cab", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                CompactStat("Old Rider", "+${oldRiderDays}d", Modifier.weight(1f))
                CompactStat("New Rider", "+${newRiderDays}d", Modifier.weight(1f))
            }
            Text("Referral Code: $code • Referrals: $referralCount • Bonus: +${bonusDays}d", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onCopyCode, modifier = Modifier.weight(1f)) { Text("COPY CODE", color = GoldSoft, fontSize = 11.sp) }
                Button(onClick = onShareWhatsApp, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("WHATSAPP SHARE", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun AdminDashboardScreen(
    riders: List<RiderAccount>, adminOnline: Boolean, onToggleAdminOnline: () -> Unit,
    todayRides: Int, todayEarning: Int, allTodayEarning: Int, qrLabel: String, qrBitmap: Bitmap?,
    groupInviteCallActive: Boolean, onToggleGroupInviteCall: () -> Unit, onUploadQr: () -> Unit,
    activeNotice: String = "", noticeInput: String, socialLinks: List<SocialLinkItem>,
    onNoticeInputChange: (String) -> Unit, onPublishNotice: () -> Unit, onClearNotice: () -> Unit = {},
    onOpenUpiQr: () -> Unit, onOpenLinks: () -> Unit, onOpenRiders: (String) -> Unit, onOpenSocial: (String) -> Unit
) {
    val onlineCount = riders.count { it.isOnline }
    val offlineCount = riders.count { !it.isOnline }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactStat("Total Riders", "${riders.size}", Modifier.weight(1f).clickable { onOpenRiders("ALL") })
            CompactStat("Online", "$onlineCount", Modifier.weight(1f).clickable { onOpenRiders("ONLINE") })
            CompactStat("Offline", "$offlineCount", Modifier.weight(1f).clickable { onOpenRiders("OFFLINE") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CompactStat("Today Ride", "$todayRides", Modifier.weight(1f))
            CompactStat("Today Earning", "₹$todayEarning", Modifier.weight(1f))
            CompactStat("All Today Earning", "₹$allTodayEarning", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { onOpenRiders("ALL") }, modifier = Modifier.weight(1f)) { Text("All Riders", fontSize = 11.sp) }
            Button(onClick = onToggleAdminOnline, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (adminOnline) GreenBtn else RedBtn)) {
                Text(if (adminOnline) "Admin: ONLINE" else "Admin: OFFLINE", fontSize = 11.sp)
            }
        }
        Button(
            onClick = onToggleGroupInviteCall,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = if (groupInviteCallActive) RedBtn else GreenBtn)
        ) {
            Text(if (groupInviteCallActive) "Stop Group Audio Call Invite" else "Invite All Riders (Group Audio Call)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Publish Notice", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (activeNotice.isNotBlank()) Text("Active Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp)
            OutlinedTextField(value = noticeInput, onValueChange = onNoticeInputChange, modifier = Modifier.fillMaxWidth(), textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onPublishNotice, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("PUBLISH NOTICE", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = onClearNotice) { Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp) }
            }
        }
        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun AdminRidersScreen(
    riders: List<RiderAccount>,
    filterMode: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onInspect: (RiderAccount) -> Unit,
    onPreviewPhoto: (RiderAccount) -> Unit
) {
    var localFilter by remember(filterMode) { mutableStateOf(filterMode) }
    val filtered = riders.filter { r ->
        val okMode = when (localFilter) { "ONLINE" -> r.isOnline; "OFFLINE" -> !r.isOnline; else -> true }
        val okQuery = query.isBlank() || r.name.contains(query, true) || r.phone.contains(query, true)
        okMode && okQuery
    }
    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onBack) { Text("← Back", color = Color.White, fontSize = 11.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPill("ALL (${riders.size})", localFilter == "ALL", Modifier.weight(1f)) { localFilter = "ALL" }
            CompactPill("ONLINE (${riders.count { it.isOnline }})", localFilter == "ONLINE", Modifier.weight(1f)) { localFilter = "ONLINE" }
            CompactPill("OFFLINE (${riders.count { !it.isOnline }})", localFilter == "OFFLINE", Modifier.weight(1f)) { localFilter = "OFFLINE" }
        }
        OutlinedTextField(value = query, onValueChange = onQueryChange, modifier = Modifier.fillMaxWidth(), textStyle = TextStyle(color = Color.White, fontSize = 12.sp), colors = whiteFieldColors())
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { r ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).clickable { onInspect(r) }.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.clickable { onPreviewPhoto(r) }) {
                            RiderPhotoAvatar(r.name, r.photoUriStr, Modifier.size(36.dp))
                        }
                        Column {
                            Text("${r.name} • ${r.phone}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text("${r.vehicle.label} • ${r.validityDays}d • GPS: ${r.gps} (${r.movementState})", color = GoldSoft, fontSize = 10.sp)
                        }
                    }
                    Icon(Icons.Default.MoreVert, contentDescription = null, tint = Color.LightGray)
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
            title = { Text(sel.title, color = GoldAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (sel.isPhoto && sel.mediaUri != null) {
                        val bmp = remember(sel.mediaUri) {
                            runCatching { context.contentResolver.openInputStream(sel.mediaUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                        }
                        if (bmp != null) {
                            Image(bitmap = bmp.asImageBitmap(), contentDescription = "Notification Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(8.dp)).background(NavyField))
                        }
                    } else if (sel.body.startsWith("[PHOTO]") || sel.isPhoto) {
                        Box(modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(NavyField).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) { Text("IMG", color = GoldSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    } else if (sel.body.startsWith("[VIDEO]") || sel.isVideo) {
                        Box(modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(NavyField).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) { Text("▶ VID", color = GoldSoft, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                    Text(sel.body, color = Color.White, fontSize = 12.sp)
                    if ((sel.isPhoto || sel.isVideo) && sel.mediaUri != null) {
                        Button(
                            onClick = {
                                val ok = saveMediaToGallery(context, sel.mediaUri, android.R.drawable.ic_menu_gallery, "Notif_${sel.id}", sel.isVideo)
                                Toast.makeText(context, if (ok) "Downloaded" else "Download failed", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)
                        ) { Text("Download Media", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    }
                    if (sel.body.startsWith("[AUDIO]") || sel.isAudio) {
                        val curM = elapsedSec / 60; val curS = elapsedSec % 60
                        val totM = durationSec / 60; val totS = durationSec % 60
                        Text(if (durationSec > 0) String.format("Time: %02d:%02d / %02d:%02d", curM, curS, totM, totS) else String.format("Time: %02d:%02d", curM, curS), color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = {
                                if (!playingNotifAudio) {
                                    elapsedSec = 0
                                    val regex = Regex("rec_(\\d+)s")
                                    durationSec = regex.find(sel.body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                                    val savedPath = context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE).getString("last_audio_path", null)
                                    var startedReal = false
                                    if (savedPath != null && File(savedPath).exists()) {
                                        runCatching {
                                            player.reset(); player.setDataSource(savedPath); player.prepare()
                                            val durMs = player.duration
                                            if (durMs > 0) durationSec = (durMs / 1000).coerceAtLeast(1)
                                            player.start(); startedReal = true
                                        }
                                    }
                                    if (!startedReal) Toast.makeText(context, "Playing audio stream (no local file found)", Toast.LENGTH_SHORT).show()
                                    playingNotifAudio = true
                                } else {
                                    playingNotifAudio = false
                                    runCatching { player.stop(); player.reset() }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)
                        ) { Text(if (playingNotifAudio) "Stop Audio" else "Play Audio", fontSize = 11.sp) }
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
        if (items.isEmpty()) Text("No notifications.", color = Color.LightGray, fontSize = 12.sp)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { n ->
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).clickable {
                        selectedNotif = n; elapsedSec = 0
                        durationSec = Regex("rec_(\\d+)s").find(n.body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                        playingNotifAudio = false
                    }.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(n.title, color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Remove", color = Color(0xFFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDelete(n.id) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (n.isPhoto || n.body.startsWith("[PHOTO]")) {
                            Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(NavyField).border(1.dp, GoldAccent, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("IMG", color = GoldSoft, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        } else if (n.isVideo || n.body.startsWith("[VIDEO]")) {
                            Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(NavyField).border(1.dp, GoldAccent, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("▶ VID", color = GoldSoft, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        } else if (n.isAudio || n.body.startsWith("[AUDIO]")) {
                            Box(modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(NavyField).border(1.dp, Color(0xFF4ADE80), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("♫ AUD", color = Color(0xFF4ADE80), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        }
                        Text(n.body, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    }
                    if (n.isAudio || n.isPhoto || n.isVideo || n.body.startsWith("[AUDIO]") || n.body.startsWith("[PHOTO]") || n.body.startsWith("[VIDEO]")) {
                        Text("24h Auto-Delete • Tap to preview / Remove to clear", color = GoldAccent, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}