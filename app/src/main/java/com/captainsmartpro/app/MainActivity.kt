package com.captainsmartpro.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
private val GoldAccent = Color(0xFFFFE822)
private val GoldSoft = Color(0xFFFFF38C)
private val GreenBtn = Color(0xFF1E9E4A)
private val RedBtn = Color(0xFFCC2628)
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
    val ttsOn: String,
    val ttsOff: String,
    val ttsSaved: String,
    val ttsExpired: String
)

private fun stringsForLanguage(lang: String): UiStrings = when (lang) {
    "Hindi" -> UiStrings(
        "होम", "रिचार्ज", "आज की राइड", "कुल राइड",
        "पिकअप अधिकतम (Km)", "ड्रॉप अधिकतम (Km)", "न्यूनतम किराया + टिप (₹)",
        "केवल Rapido", "आवाज़ / TTS", "सेटिंग्स सेव करें",
        "वॉइस अलर्ट चालू", "वॉइस अलर्ट बंद", "सेटिंग्स सेव हो गई", "प्लान खत्म है, पहले रिचार्ज करें"
    )
    "Assamese" -> UiStrings(
        "হোম", "ৰিচাৰ্জ", "আজিৰ ৰাইড", "মুঠ ৰাইড",
        "পিকআপ সৰ্বাধিক (Km)", "ড্ৰপ সৰ্বাধিক (Km)", "সৰ্বনিম্ন ভাড়া + টিপ (₹)",
        "কেৱল Rapido", "ভয়েছ / TTS", "ছেটিংছ ছেভ কৰক",
        "ভয়েছ এলাৰ্ট অন", "ভয়েছ এলাৰ্ট অফ", "ছেটিংছ ছেভ হ'ল", "প্লেন শেষ হৈছে, আগতে ৰিচাৰ্জ কৰক"
    )
    "Bengali" -> UiStrings(
        "হোম", "রিচার্জ", "আজকের রাইড", "মোট রাইড",
        "পিকআপ সর্বোচ্চ (Km)", "ড্রপ সর্বোচ্চ (Km)", "সর্বনিম্ন ভাড়া + টিপ (₹)",
        "শুধু Rapido", "ভয়েস / TTS", "সেটিংস সেভ করুন",
        "ভয়েস অ্যালার্ট চালু", "ভয়েস অ্যালার্ট বন্ধ", "সেটিংস সেভ হয়েছে", "প্ল্যান শেষ, আগে রিচার্জ করুন"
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
    "Kannada" -> Locale("kn", "IN")
    "Malayalam" -> Locale("ml", "IN")
    "Marathi" -> Locale("mr", "IN")
    "Gujarati" -> Locale("gu", "IN")
    "Punjabi" -> Locale("pa", "IN")
    else -> Locale("en", "IN")
}

private fun ttsMessageForKey(lang: String, key: String): String = when (key) {
    "welcome" -> when (lang) {
        "Hindi" -> "सर, आपका स्वागत है"
        "Assamese" -> "ছাৰ, আপোনাক স্বাগতম"
        "Bengali" -> "স্যার, আপনাকে স্বাগতম"
        else -> "Sir welcome"
    }
    "ride_accepted" -> when (lang) {
        "Hindi" -> "राइड एक्सेप्ट हो गई"
        "Assamese" -> "ৰাইড গ্ৰহণ কৰা হ'ল"
        "Bengali" -> "রাইড গৃহীত হয়েছে"
        else -> "Ride accepted"
    }
    else -> stringsForLanguage(lang).ttsSaved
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
        val collection = if (mime.startsWith("video")) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$fileName.$ext")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/CaptainSmartPro")
            }
        }
        val dst = resolver.insert(collection, values) ?: return false
        resolver.openInputStream(uriSource)?.use { inp ->
            resolver.openOutputStream(dst)?.use { out -> inp.copyTo(out) }
        }
        return true
    }

    val bmp = BitmapFactory.decodeResource(context.resources, resId)
        ?: Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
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

private data class SocialLinkItem(
    val name: String,
    val badge: String,
    val color: Color,
    val url: String
)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ringtone: android.media.Ringtone? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
                ttsReady = true
            }
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = GoldAccent,
                    background = NavyBg,
                    surface = NavyPanel,
                    onPrimary = NavyBg,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                CaptainSmartProApp(
                    onSpeak = { msg, locale ->
                        if (ttsReady) {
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
        runCatching { ringtone?.stop() }
        runCatching { tts?.stop(); tts?.shutdown() }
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
private fun CaptainSmartProApp(
    onSpeak: (String, Locale) -> Unit,
    onPlayRing: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val nowMillis = remember { System.currentTimeMillis() }
    val prefs = remember { context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE) }

    var screen by remember { mutableStateOf(AppScreen.RIDER_HOME) }
    var showMenu by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showReferralDialog by remember { mutableStateOf(false) }
    var showTrialDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showSocialEditDialog by remember { mutableStateOf(false) }
    var showLangDialog by remember { mutableStateOf(false) }

    var selectedLanguage by remember { mutableStateOf(prefs.getString("selected_language", "English") ?: "English") }
    val ui = remember(selectedLanguage) { stringsForLanguage(selectedLanguage) }
    val activeLocale = remember(selectedLanguage) { localeForLanguage(selectedLanguage) }

    var adminOnline by remember { mutableStateOf(prefs.getBoolean("admin_online", true)) }
    var wrongPassAttempts by remember { mutableStateOf(prefs.getInt("wrong_pass_attempts", 0)) }
    var lockoutUntilMillis by remember { mutableStateOf(prefs.getLong("lockout_until_millis", 0L)) }
    var passwordVerifiedThisSession by remember { mutableStateOf(false) }
    var adminSecurityVerified by remember { mutableStateOf(false) }
    var adminPasswordInput by remember { mutableStateOf("") }
    var wifeSecurityAnswer by remember { mutableStateOf("") }

    var knownAdminDeviceId by remember { mutableStateOf(prefs.getString("known_admin_device_id", null)) }
    val currentDeviceId = remember {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "device_default"
    }
    val isNewAdminDevice = knownAdminDeviceId != null && knownAdminDeviceId != currentDeviceId

    var callMinimized by remember { mutableStateOf(false) }
    var adminQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var adminQrLabel by remember { mutableStateOf("Default UPI QR") }
    var freeTrialDays by remember { mutableStateOf(prefs.getString("free_trial_days", "7") ?: "7") }
    var newRiderPlanDays by remember { mutableStateOf(prefs.getString("new_rider_plan_days", "7") ?: "7") }
    var oldRiderPlanDays by remember { mutableStateOf(prefs.getString("old_rider_plan_days", "3") ?: "3") }
    var referralBonusDays by remember { mutableStateOf(prefs.getString("referral_bonus_days", "5") ?: "5") }
    var aboutText by remember { mutableStateOf("Captain Smart Pro • Dibrugarh Fleet Dispatcher") }

    var notifications by remember {
        mutableStateOf(
            listOf(
                NotificationItem(
                    id = "n1",
                    title = "Captain Smart Pro",
                    body = "Welcome! All messages & alerts stay here for 24 hours.",
                    fromAdmin = true,
                    createdAtMillis = nowMillis
                )
            )
        )
    }
    val unreadNotifCount = notifications.count { !it.isRead }

    var rideHistory by remember {
        mutableStateOf(
            listOf(
                RideHistoryRecord("r1", "1.4 Km", "6.8 Km", "₹120", "Boiragimoth, Dibrugarh", "Dibrugarh Railway Station", "Accepted", nowMillis - TimeUnit.MINUTES.toMillis(30)),
                RideHistoryRecord("r2", "0.9 Km", "4.2 Km", "₹85", "Chowkidingee, Dibrugarh", "AMCH Gate, Dibrugarh", "Accepted", nowMillis - TimeUnit.HOURS.toMillis(2))
            )
        )
    }

    var todayRideCount by remember { mutableStateOf(0) }
    var todayEarningRupees by remember { mutableStateOf(0) }
    var allTodayEarningRupees by remember { mutableStateOf(0) }
    var showTargetCelebration by remember { mutableStateOf(false) }
    var celebrationShownFor2000 by remember { mutableStateOf(false) }
    var showOfflineCallNotice by remember { mutableStateOf(false) }
    var offlineRecordingActive by remember { mutableStateOf(false) }
    var offlineRecordingSeconds by remember { mutableStateOf(0) }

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
    var activeNotice by remember { mutableStateOf(prefs.getString("public_notice_24h", "") ?: "") }
    var activeNoticeAtMillis by remember { mutableStateOf(prefs.getLong("public_notice_at_millis", 0L)) }

    var riders by remember {
        mutableStateOf(
            listOf(
                RiderAccount("9954012345", "Rahul Roy", "9954012345", RiderVehicleType.BIKE, true, true, 7, 0, 0, 0, 0, 0, "27.4732, 94.9187"),
                RiderAccount("9387690483", "Amit Das", "+919387690483", RiderVehicleType.BIKE, false, true, 90, 0, 0, 0, 4, 120, "27.4728, 94.912"),
                RiderAccount("6294914051", "Dipak Bora", "6294914051", RiderVehicleType.AUTO, false, true, 25, 0, 0, 2, 85, 0, "27.4655, 94.901"),
                RiderAccount("9954681428", "Dina Keot", "9954681428", RiderVehicleType.BIKE, false, true, 32, 0, 0, 4, 255, 5, "27.4785, 94.915")
            )
        )
    }

    var selectedRiderId by remember { mutableStateOf("9954012345") }
    val currentRider = riders.firstOrNull { it.id == selectedRiderId || it.phone.contains("9954012345") }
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
    var matchButtonEnabled by remember { mutableStateOf(prefs.getBoolean("match_button_enabled", false)) }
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
                ChatProofItem("p1", "Rahul Roy", "9954012345", "1 Month Plan (₹30)", "[AUDIO] rec_176831485851.m4a", isAudio = true, createdAtMillis = nowMillis - TimeUnit.HOURS.toMillis(2), status = ProofStatus.APPROVED),
                ChatProofItem("p2", "Rahul Roy", "9954012345", "1 Month Plan (₹30)", "[PHOTO] image_1000232697.jpg", isPhoto = true, createdAtMillis = nowMillis - TimeUnit.MINUTES.toMillis(25), status = ProofStatus.PENDING),
                ChatProofItem("g1", "Admin", "ADMIN", "GROUP", "Hi", isGroup = true, createdAtMillis = nowMillis - TimeUnit.HOURS.toMillis(3))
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
    var audioRecordSeconds by remember { mutableStateOf(0) }
    var pendingAudioFile by remember { mutableStateOf<String?>(null) }
    var pendingMediaPreview by remember { mutableStateOf<String?>(null) }
    var pendingMediaIsVideo by remember { mutableStateOf(false) }
    var pendingMediaIsPhoto by remember { mutableStateOf(false) }
    var pendingMediaUri by remember { mutableStateOf<Uri?>(null) }

    fun startAudioCall(peer: String, isAdminSide: Boolean, offlineMode: Boolean = false) {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMic && !offlineMode) {
            Toast.makeText(context, "Mic permission required", Toast.LENGTH_SHORT).show()
            return
        }
        callPeerName = peer
        callStatusText = if (offlineMode || (isAdminSide && !adminOnline)) "Offline / Direct Call Ringing..." else "Online Live Call Ringing..."
        callMuted = false
        callSpeakerOn = true
        runCatching {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager?.isMicrophoneMute = false
        }
        onPlayRing(true)
        onSpeak("Calling $peer", activeLocale)
    }

    fun endAudioCall(declined: Boolean = false) {
        onPlayRing(false)
        runCatching {
            audioManager?.isMicrophoneMute = false
            audioManager?.mode = AudioManager.MODE_NORMAL
        }
        Toast.makeText(context, if (declined) "Call declined" else "Call ended", Toast.LENGTH_SHORT).show()
        callPeerName = null
    }

    val qrPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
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
            pendingMediaPreview = if (attachedIsVideo) "[VIDEO] $label" else if (attachedIsAudio) "[AUDIO] $label" else "[PHOTO] $label"
            Toast.makeText(context, "Preview ready: $label", Toast.LENGTH_SHORT).show()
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

    LaunchedEffect(adminOnline) { prefs.edit().putBoolean("admin_online", adminOnline).apply() }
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
            .putString("social_fb", socialFb).putString("social_wa", socialWa)
            .putString("social_tg", socialTg).putString("social_yt", socialYt)
            .putString("social_ig", socialIg).putString("social_x", socialX)
            .apply()
    }

    val activeSocialLinks = remember(socialFb, socialWa, socialTg, socialYt, socialIg, socialX) {
        listOf(
            SocialLinkItem("Facebook", "F", Color(0xFF1877F2), socialFb),
            SocialLinkItem("WhatsApp", "W", Color(0xFF25D366), socialWa),
            SocialLinkItem("Telegram", "T", Color(0xFF229ED9), socialTg),
            SocialLinkItem("YouTube", "Y", Color(0xFFFF0000), socialYt),
            SocialLinkItem("Instagram", "I", Color(0xFFE1306C), socialIg),
            SocialLinkItem("X", "X", Color(0xFF1DA1F2), socialX)
        )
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = GoldAccent,
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.clickable {
                            showMenu = false
                            screen = if (isAdminScreen) AppScreen.RIDER_HOME else AppScreen.ADMIN_LOCK
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, tint = NavyBg, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("ADMIN", color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }

                    RiderPhotoAvatar(currentRider.name, Modifier.size(30.dp))

                    Column {
                        Text("Captain Smart Pro", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                        Text(
                            if (isAdminScreen) (if (adminOnline) "Admin Online" else "Admin Offline")
                            else "${currentRider.name} • ${currentRider.phone} • ${currentRider.validityDays}d",
                            color = GoldSoft,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isAdminScreen) {
                        Surface(
                            color = if (adminOnline) Color(0xFF14532D) else Color(0xFF7F1D1D),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.clickable {
                                adminOnline = !adminOnline
                                val label = if (adminOnline) "Admin Online" else "Admin Offline"
                                onSpeak(label, activeLocale)
                                Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text(
                                if (adminOnline) "ONLINE" else "OFFLINE",
                                color = if (adminOnline) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }

                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = Color.White)
                    }

                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = NavyPanel) {
                        if (!isAdminScreen) {
                            MenuRow(Icons.Default.Person, "My Profile / Login") { showMenu = false; screen = AppScreen.RIDER_HOME }
                            MenuRow(Icons.Default.QrCode2, "Subscription Plan & QR") { showMenu = false; screen = AppScreen.SUBSCRIPTION_QR }
                            MenuRow(Icons.Default.Notifications, if (unreadNotifCount > 0) "Notifications (24h • $unreadNotifCount)" else "Notifications (24h)") {
                                showMenu = false; screen = AppScreen.NOTIFICATIONS
                            }
                            MenuRow(Icons.Default.Chat, "Live Chat") { showMenu = false; chatTargetGroup = false; screen = AppScreen.LIVE_CHAT }
                            MenuRow(Icons.Default.Groups, "Captain Smart Group") { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                            MenuRow(Icons.Default.Call, "Admin Call") {
                                showMenu = false
                                if (!adminOnline) showOfflineCallNotice = true else startAudioCall("Admin", true, false)
                            }
                            MenuRow(Icons.Default.CardGiftcard, "Refer & Earn (+${referralBonusDays}d)") { showMenu = false; screen = AppScreen.REFER_EARN }
                            MenuRow(Icons.Default.History, "12h Ride History") { showMenu = false; screen = AppScreen.HISTORY_12H }
                            MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                            MenuRow(Icons.Default.Info, "About") { showMenu = false; showAboutDialog = true }
                        } else {
                            MenuRow(Icons.Default.Notifications, if (unreadNotifCount > 0) "Notifications (24h • $unreadNotifCount)" else "Notifications (24h)") {
                                showMenu = false; screen = AppScreen.NOTIFICATIONS
                            }
                            MenuRow(Icons.Default.Person, "Blocked Riders (${riders.count { it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_BLOCKED }
                            MenuRow(Icons.Default.Groups, "Captain Smart Group") { showMenu = false; chatTargetGroup = true; screen = AppScreen.GROUP_CHAT }
                            MenuRow(Icons.Default.ManageAccounts, "Subscription Plan (${riders.count { it.validityDays > 0 && !it.isBlocked }})") { showMenu = false; screen = AppScreen.ADMIN_SUBSCRIBED }
                            MenuRow(Icons.Default.QrCode2, "Plans, Discounts, UPI & QR") { showMenu = false; showQrDialog = true }
                            MenuRow(Icons.Default.Link, "Social Media Links") { showMenu = false; showSocialEditDialog = true }
                            MenuRow(Icons.Default.CardGiftcard, "Refer & Earn Settings") { showMenu = false; showReferralDialog = true }
                            MenuRow(Icons.Default.Timer, "Free Trial Days") { showMenu = false; showTrialDialog = true }
                            MenuRow(Icons.Default.Edit, "Edit About Text") { showMenu = false; showAboutDialog = true }
                            MenuRow(Icons.Default.Language, "Language ($selectedLanguage)") { showMenu = false; showLangDialog = true }
                            MenuRow(Icons.Default.DirectionsBike, "Rider Panel") { showMenu = false; screen = AppScreen.RIDER_HOME }
                        }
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
                        socialLinks = activeSocialLinks,
                        onRechargeClick = { screen = AppScreen.SUBSCRIPTION_QR },
                        onOpenAccessibility = { runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } },
                        onOpenBattery = { runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)) } },
                        onOpenOverlay = {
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
                        onOnlyRapidoChange = { onlyRapido = it; onSpeak(if (it) "Only Rapido" else "All apps", activeLocale) },
                        onOlaUberChange = { olaUberEnabled = it; onSpeak(if (it) "Ola Uber on" else "Ola Uber off", activeLocale) },
                        onTtsChange = { enabled ->
                            playSoundTts = enabled
                            Toast.makeText(context, if (enabled) ui.ttsOn else ui.ttsOff, Toast.LENGTH_SHORT).show()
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
                            else {
                                gpsLiveOn = !gpsLiveOn
                                onSpeak(if (gpsLiveOn) "GPS live on" else "GPS live off", activeLocale)
                            }
                        },
                        onToggleParcel = {
                            if (!riderUnlocked) screen = AppScreen.SUBSCRIPTION_QR
                            else {
                                parcelOnlyOn = !parcelOnlyOn
                                onSpeak(if (parcelOnlyOn) "Parcel mode on" else "Parcel mode off", activeLocale)
                            }
                        },
                        onSavePrefs = {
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
                                .putBoolean("auto_accept_on", autoAcceptOn)
                                .putBoolean("match_button_enabled", matchButtonEnabled)
                                .apply()
                            onSpeak(ui.ttsSaved, activeLocale)
                            Toast.makeText(context, ui.ttsSaved, Toast.LENGTH_SHORT).show()
                        },
                        onOpenSocial = { url ->
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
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
                            else Toast.makeText(context, "Plan expired or blocked.", Toast.LENGTH_SHORT).show()
                        },
                        onCloseApp = { (context as? ComponentActivity)?.finish() },
                        onPayUpi = { planLabel ->
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=$upiId&pn=CaptainSmartPro&tn=$planLabel"))
                            runCatching { context.startActivity(intent) }
                                .onFailure { Toast.makeText(context, "UPI: $upiId", Toast.LENGTH_SHORT).show() }
                        },
                        onSendProof = { planLabel ->
                            chatItems = chatItems + ChatProofItem(
                                "p_${System.currentTimeMillis()}",
                                currentRider.name,
                                currentRider.phone,
                                "Proof: $planLabel",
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
                            title = if (isGroup) "Captain Smart Pro Group" else "Live Chat",
                            autoDeleteNote = if (isGroup) "24h auto-delete • Numbers hidden" else "12h auto-delete",
                            items = activeChatItems.filter { it.isGroup == isGroup },
                            isAdmin = isAdminScreen,
                            draft = draftChat,
                            attachedLabel = attachedLabel,
                            isRecordingAudio = isRecordingAudio,
                            audioRecordSeconds = audioRecordSeconds,
                            pendingAudioFile = pendingAudioFile,
                            pendingMediaPreview = pendingMediaPreview,
                            showGroupInviteBadge = isGroup && groupInviteCallActive,
                            onInviteGroupCall = {
                                if (groupInviteCallActive) startAudioCall("Captain Smart Pro Group", true, false)
                                else Toast.makeText(context, "Waiting for Admin group call invite", Toast.LENGTH_SHORT).show()
                            },
                            onDraftChange = { draftChat = it },
                            onBack = { screen = if (riderUnlocked) AppScreen.RIDER_HOME else AppScreen.SUBSCRIPTION_QR },
                            onGoRiderHome = { screen = AppScreen.RIDER_HOME },
                            onPickMedia = { mediaPickerLauncher.launch("*/*") },
                            onAudioRec = {
                                if (!isRecordingAudio) {
                                    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                    if (!hasMic) {
                                        Toast.makeText(context, "Mic permission required", Toast.LENGTH_SHORT).show()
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
                                            prefs.edit().putString("last_audio_path", outFile.absolutePath).apply()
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
                                    chatItems = chatItems + ChatProofItem("m_$now", currentRider.name, currentRider.phone, if (isGroup) "GROUP" else "1 Month Plan", pendingMediaPreview!!, mediaUri = pendingMediaUri, isVideo = pendingMediaIsVideo, isPhoto = pendingMediaIsPhoto, isGroup = isGroup, createdAtMillis = now)
                                    pendingMediaPreview = null; pendingMediaUri = null; attachedLabel = null; attachedUri = null
                                }
                            },
                            onRejectPendingMedia = {
                                isRecordingAudio = false; pendingAudioFile = null; pendingMediaPreview = null; pendingMediaUri = null; attachedLabel = null; attachedUri = null
                            },
                            onOnlineCall = { startAudioCall("Admin", true, false) },
                            onSend = {
                                if (draftChat.isNotBlank() || attachedUri != null) {
                                    val label = when {
                                        attachedIsVideo -> "[VIDEO] ${attachedLabel ?: "video.mp4"}"
                                        attachedIsAudio -> "[AUDIO] ${attachedLabel ?: "audio.m4a"}"
                                        attachedUri != null -> "[PHOTO] ${attachedLabel ?: "photo.jpg"}"
                                        else -> draftChat.trim()
                                    }
                                    val now = System.currentTimeMillis()
                                    chatItems = chatItems + ChatProofItem("c_$now", currentRider.name, currentRider.phone, if (isGroup) "GROUP" else "1 Month Plan", label, mediaUri = attachedUri, isVideo = attachedIsVideo, isAudio = attachedIsAudio, isPhoto = attachedUri != null && !attachedIsVideo && !attachedIsAudio, isGroup = isGroup, createdAtMillis = now)
                                    notifications = listOf(NotificationItem("n_$now", "New Message from ${currentRider.name}", label, false, now)) + notifications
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
                                Toast.makeText(context, "Approved +${days}d", Toast.LENGTH_SHORT).show()
                            },
                            onFakeCancel = { item ->
                                chatItems = chatItems.map { if (it.id == item.id) it.copy(status = ProofStatus.REJECTED) else it }
                                Toast.makeText(context, "Fake payment cancelled", Toast.LENGTH_SHORT).show()
                            },
                            onManageAccount = { item ->
                                val target = riders.firstOrNull { it.phone == item.phone }
                                if (target != null) { inspectRider = target; customDaysText = "30" }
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
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("ReferralCode", currentRider.phone))
                            Toast.makeText(context, "Code copied: ${currentRider.phone}", Toast.LENGTH_SHORT).show()
                        },
                        onShareWhatsApp = {
                            val msg = "Captain Smart Pro Referral Code: ${currentRider.phone} (+$referralBonusDays days bonus)"
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(msg)}"))
                            runCatching { context.startActivity(intent) }
                        }
                    )

                    AppScreen.NOTIFICATIONS -> {
                        val activeNotifs = notifications.filter { (nowMillis - it.createdAtMillis) < TimeUnit.HOURS.toMillis(24L) }
                        NotificationsScreen(
                            items = activeNotifs,
                            onBack = { screen = if (isAdminScreen) AppScreen.ADMIN_DASHBOARD else AppScreen.RIDER_HOME },
                            onDelete = { id -> notifications = notifications.filterNot { it.id == id } },
                            onClearAll = { notifications = emptyList() }
                        )
                    }

                    AppScreen.HISTORY_12H -> {
                        val activeHistory = rideHistory.filter { (nowMillis - it.createdAtMillis) < TimeUnit.HOURS.toMillis(12L) }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                OutlinedButton(onClick = { screen = AppScreen.RIDER_HOME }) { Text("<- Back", color = Color.White, fontSize = 12.sp) }
                                if (activeHistory.isNotEmpty()) {
                                    TextButton(onClick = { rideHistory = emptyList() }) { Text("All Remove", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
                                }
                            }
                            Text("12h Ride History • Accepted: ${activeHistory.size}", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(activeHistory, key = { it.id }) { rec ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text("${rec.status} • ${rec.amount}", color = Color(0xFF4ADE80), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            Text("Remove", color = Color(0xFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { rideHistory = rideHistory.filterNot { it.id == rec.id } })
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
                                Text("ID Suspended for 1 hour due to 3 wrong passwords ($minsLeft min left).", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold)
                            }
                            OutlinedTextField(
                                value = adminPasswordInput,
                                onValueChange = { adminPasswordInput = it },
                                enabled = !suspended,
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                placeholder = { Text("Hidden Password", color = Color(0xFF94A3B8), fontSize = 12.sp) },
                                colors = whiteFieldColors()
                            )
                            if (passwordVerifiedThisSession && isNewAdminDevice && !adminSecurityVerified) {
                                Text("New device detected • What is your wife name?", color = GoldSoft, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = wifeSecurityAnswer,
                                    onValueChange = { wifeSecurityAnswer = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    placeholder = { Text("Enter answer", color = Color(0xFF94A3B8), fontSize = 12.sp) },
                                    colors = whiteFieldColors()
                                )
                            }
                            Button(
                                enabled = !suspended,
                                onClick = {
                                    if (!passwordVerifiedThisSession) {
                                        val validPass = adminPasswordInput.trim().equals("dinakeot1990", ignoreCase = true)
                                        if (validPass) {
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
                                                lockoutUntilMillis = until
                                                wrongPassAttempts = 0
                                                prefs.edit().putInt("wrong_pass_attempts", 0).putLong("lockout_until_millis", until).apply()
                                                Toast.makeText(context, "3 wrong attempts: ID suspended for 1 hour", Toast.LENGTH_LONG).show()
                                            } else {
                                                prefs.edit().putInt("wrong_pass_attempts", wrongPassAttempts).apply()
                                                Toast.makeText(context, "Wrong password ($wrongPassAttempts/3)", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else {
                                        val normalized = wifeSecurityAnswer.trim().replace(Regex("\\s+"), " ")
                                        val ok = adminSecurityVerified || normalized.equals("Babita Gowala Keot", ignoreCase = true)
                                        if (ok) {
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
                            ) {
                                Text("CONTINUE", fontWeight = FontWeight.Bold)
                            }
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
                        onToggleGroupInviteCall = { groupInviteCallActive = !groupInviteCallActive },
                        onUploadQr = { qrPickerLauncher.launch("image/*") },
                        activeNotice = activeNotice,
                        noticeInput = adminMsgText,
                        socialLinks = activeSocialLinks,
                        onNoticeInputChange = { adminMsgText = it },
                        onPublishNotice = {
                            val trimmed = adminMsgText.trim()
                            if (trimmed.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                activeNotice = trimmed; activeNoticeAtMillis = now
                                prefs.edit().putString("public_notice_24h", trimmed).putLong("public_notice_at_millis", now).apply()
                                notifications = listOf(NotificationItem("pub_$now", "Admin Public Notice", trimmed, true, now)) + notifications
                                adminMsgText = ""
                            }
                        },
                        onClearNotice = {
                            activeNotice = ""; activeNoticeAtMillis = 0L
                            prefs.edit().remove("public_notice_24h").remove("public_notice_at_millis").apply()
                        },
                        onOpenUpiQr = { showQrDialog = true },
                        onOpenLinks = { screen = AppScreen.RIDER_HOME },
                        onOpenRiders = { riderFilterMode = it; screen = AppScreen.ADMIN_RIDERS },
                        onOpenSocial = { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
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
                            OutlinedButton(onClick = { screen = AppScreen.ADMIN_DASHBOARD }) { Text("<- Back", color = Color.White, fontSize = 11.sp) }
                            Text("Blocked Riders (${blockedList.size})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(blockedList, key = { it.id }) { br ->
                                    Column(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, RedBtn, RoundedCornerShape(10.dp)).clickable { inspectRider = br; customDaysText = "30" }.padding(10.dp)
                                    ) {
                                        Text("${br.name} • ${br.phone} • ${br.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Text("Tap to review & Unblock", color = GoldSoft, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    AppScreen.ADMIN_SUBSCRIBED -> {
                        val activeSubs = riders.filter { it.validityDays > 0 && !it.isBlocked }
                        Column(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { screen = AppScreen.ADMIN_DASHBOARD }) { Text("<- Back", color = Color.White, fontSize = 11.sp) }
                            Text("Active Subscription Riders (${activeSubs.size})", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(activeSubs, key = { it.id }) { sr ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).clickable { inspectRider = sr; customDaysText = "30" }.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        RiderPhotoAvatar(sr.name, Modifier.size(34.dp))
                                        Column {
                                            Text("${sr.name} • ${sr.phone} • ${sr.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            Text("Validity: ${sr.validityDays}d • Rides: ${sr.totalRides} • Tap to manage", color = Color(0xFF4ADE80), fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        callPeerName?.let { peer ->
            if (callMinimized) {
                Surface(
                    color = GreenBtn,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 54.dp).clickable { callMinimized = false }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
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
                        Box(modifier = Modifier.size(64.dp).clip(CircleShape).background(GoldAccent.copy(alpha = 0.2f)).border(1.5.dp, GoldAccent, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Call, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(32.dp))
                        }
                        Text(peer, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(callStatusText, color = GoldSoft, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = { callMuted = !callMuted; audioManager?.isMicrophoneMute = callMuted }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (callMuted) GoldAccent else NavyField, contentColor = if (callMuted) NavyBg else Color.White)) {
                                Text(if (callMuted) "Muted" else "Mute", fontSize = 11.sp)
                            }
                            Button(onClick = { callSpeakerOn = !callSpeakerOn }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (callSpeakerOn) GreenBtn else NavyField, contentColor = Color.White)) {
                                Text(if (callSpeakerOn) "Speaker ON" else "Earpiece", fontSize = 11.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = { onPlayRing(false); callStatusText = "Connected (Live Audio)" }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) {
                                Text("Answer", fontSize = 11.sp)
                            }
                            Button(onClick = { endAudioCall(false) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) {
                                Text("Disconnect", fontSize = 11.sp)
                            }
                        }
                        TextButton(onClick = { callMinimized = true }) { Text("Background / Use App During Call", color = GoldSoft, fontSize = 11.sp) }
                    }
                }
            }
        }

        inspectRider?.let { r ->
            AlertDialog(
                onDismissRequest = { inspectRider = null },
                containerColor = NavyPanel,
                title = { Text("${r.name} • ${r.phone}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${r.vehicle.label} • ${r.validityDays}d • Rides: ${r.totalRides} • GPS: ${r.gps}", color = GoldSoft, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = { inspectRider = null; if (!adminOnline) showOfflineCallNotice = true else startAudioCall(r.name, true, false) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) {
                                Text("Online Call", fontSize = 11.sp)
                            }
                            OutlinedButton(onClick = {
                                val ok = saveMediaToGallery(context, null, android.R.drawable.ic_menu_gallery, "RiderPhoto_${r.phone}", false)
                                Toast.makeText(context, if (ok) "Rider photo downloaded" else "Download failed", Toast.LENGTH_SHORT).show()
                            }, modifier = Modifier.weight(1f)) {
                                Text("Download Photo", color = GoldSoft, fontSize = 10.sp)
                            }
                        }
                        Button(onClick = {
                            val coords = r.gps.replace(" ", "")
                            val mapIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$coords?q=$coords(${Uri.encode(r.name)})"))
                            runCatching { context.startActivity(mapIntent) }
                        }, modifier = Modifier.fillMaxWidth().height(34.dp), colors = ButtonDefaults.buttonColors(containerColor = NavyField, contentColor = Color(0xFF4ADE80))) {
                            Text("Track GPS (Live Location)", fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(-7, -1, 1, 30).forEach { delta ->
                                OutlinedButton(onClick = {
                                    val next = adjustDaysClamped(r.validityDays, delta)
                                    riders = riders.map { if (it.id == r.id) it.copy(validityDays = next, isApproved = next > 0) else it }
                                    prefs.edit().putInt("rider_${r.id}_days", next).apply()
                                    inspectRider = r.copy(validityDays = next)
                                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) {
                                    Text(if (delta > 0) "+${delta}d" else "${delta}d", color = GoldSoft, fontSize = 10.sp)
                                }
                            }
                        }
                        OutlinedTextField(value = customDaysText, onValueChange = { customDaysText = it }, singleLine = true, colors = whiteFieldColors(), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(onClick = {
                                val add = customDaysText.toIntOrNull() ?: 0
                                val next = adjustDaysClamped(r.validityDays, add)
                                riders = riders.map { if (it.id == r.id) it.copy(validityDays = next, isApproved = true, isBlocked = false) else it }
                                inspectRider = null
                            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Approve", fontSize = 11.sp) }
                            Button(onClick = {
                                riders = riders.map { if (it.id == r.id) it.copy(isBlocked = !it.isBlocked) else it }
                                inspectRider = null
                            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text(if (r.isBlocked) "Unblock" else "Block", fontSize = 11.sp) }
                        }
                        Button(onClick = {
                            riders = riders.filterNot { it.id == r.id }
                            prefs.edit()
                                .remove("rider_${r.id}_days").remove("rider_${r.id}_approved").remove("rider_${r.id}_blocked")
                                .putBoolean("rider_${r.id}_deleted", true)
                                .putInt("rider_${r.phone}_trial_reset", freeTrialDays.toIntOrNull() ?: 7)
                                .apply()
                            inspectRider = null
                            Toast.makeText(context, "Account deleted permanently (fresh trial enabled)", Toast.LENGTH_SHORT).show()
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7F1D1D))) { Text("Delete ID", fontSize = 11.sp) }

                        OutlinedTextField(value = adminMsgText, onValueChange = { adminMsgText = it }, placeholder = { Text("Personal message (12h auto-delete)", color = Color(0xFF94A3B8), fontSize = 11.sp) }, colors = whiteFieldColors(), modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            if (adminMsgText.isNotBlank()) {
                                val now = System.currentTimeMillis()
                                chatItems = chatItems + ChatProofItem("adm_$now", "Admin", r.phone, "ADMIN", adminMsgText.trim(), createdAtMillis = now)
                                adminMsgText = ""
                                inspectRider = null
                            }
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send Message", fontSize = 12.sp) }
                    }
                },
                confirmButton = {}
            )
        }

        if (showOfflineCallNotice) {
            AlertDialog(
                onDismissRequest = { offlineRecordingActive = false; showOfflineCallNotice = false },
                containerColor = NavyPanel,
                title = { Text("Admin Offline / Call OFF", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Admin is currently offline. Send a voice recording (auto-deletes in 24h).", color = Color.White, fontSize = 12.sp)
                        if (offlineRecordingActive) Text("Recording... ${offlineRecordingSeconds}s", color = Color(0xFF4ADE80), fontSize = 12.sp)
                        Button(
                            onClick = {
                                if (!offlineRecordingActive) offlineRecordingActive = true
                                else {
                                    offlineRecordingActive = false
                                    chatItems = chatItems + ChatProofItem("off_${System.currentTimeMillis()}", currentRider.name, currentRider.phone, "OFFLINE_VOICE_24H", "[AUDIO] offline_voice_${offlineRecordingSeconds}s.m4a", isAudio = true, createdAtMillis = System.currentTimeMillis())
                                    showOfflineCallNotice = false
                                    Toast.makeText(context, "Voice sent (auto-deletes in 24h)", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = if (offlineRecordingActive) RedBtn else GoldAccent, contentColor = if (offlineRecordingActive) Color.White else NavyBg)
                        ) { Text(if (offlineRecordingActive) "STOP & SEND VOICE" else "RECORD VOICE (24H DELETE)", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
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
                title = { Text("Indian Languages", color = GoldAccent, fontSize = 15.sp) },
                text = {
                    Column {
                        listOf(
                            "English" to "English", "Hindi" to "हिन्दी (Hindi)", "Assamese" to "অসমীয়া (Assamese)",
                            "Bengali" to "বাংলা (Bengali)", "Tamil" to "தமிழ் (Tamil)", "Telugu" to "తెలుగు (Telugu)",
                            "Kannada" to "ಕನ್ನಡ (Kannada)", "Malayalam" to "മലയാളം (Malayalam)", "Marathi" to "मराठी (Marathi)",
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
                                Text(display, color = if (lang == selectedLanguage) GoldAccent else Color.White, fontSize = 13.sp)
                                Text(if (lang == selectedLanguage) "✓" else "›", color = GoldAccent)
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
                title = { Text("Subscription Plan, UPI & QR", color = GoldAccent, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = upiId, onValueChange = { upiId = it }, label = { Text("UPI ID", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price1M, onValueChange = { price1M = it }, modifier = Modifier.weight(1f), label = { Text("1M ₹", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                            OutlinedTextField(value = disc1M, onValueChange = { disc1M = it }, modifier = Modifier.weight(1f), label = { Text("1M %", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price2M, onValueChange = { price2M = it }, modifier = Modifier.weight(1f), label = { Text("2M ₹", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                            OutlinedTextField(value = disc2M, onValueChange = { disc2M = it }, modifier = Modifier.weight(1f), label = { Text("2M %", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedTextField(value = price3M, onValueChange = { price3M = it }, modifier = Modifier.weight(1f), label = { Text("3M ₹", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                            OutlinedTextField(value = disc3M, onValueChange = { disc3M = it }, modifier = Modifier.weight(1f), label = { Text("3M %", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        }
                        adminQrBitmap?.let { bmp ->
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = "Uploaded QR Preview", contentScale = ContentScale.Fit, modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
                            }
                        }
                        Button(onClick = { qrPickerLauncher.launch("image/*") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) {
                            Text("UPLOAD QR CODE", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = { Button(onClick = { showQrDialog = false; Toast.makeText(context, "SAVED", Toast.LENGTH_SHORT).show() }) { Text("SAVE") } }
            )
        }

        if (showReferralDialog) {
            AlertDialog(
                onDismissRequest = { showReferralDialog = false },
                containerColor = NavyPanel,
                title = { Text("Refer & Earn Settings", color = GoldAccent, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = oldRiderPlanDays, onValueChange = { oldRiderPlanDays = it }, label = { Text("Old Rider Days", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = newRiderPlanDays, onValueChange = { newRiderPlanDays = it }, label = { Text("New Rider Days", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                    }
                },
                confirmButton = { Button(onClick = { showReferralDialog = false; Toast.makeText(context, "SAVED", Toast.LENGTH_SHORT).show() }) { Text("SAVE") } }
            )
        }

        if (showTrialDialog) {
            AlertDialog(
                onDismissRequest = { showTrialDialog = false },
                containerColor = NavyPanel,
                title = { Text("Trial Days", color = GoldAccent, fontSize = 15.sp) },
                text = { OutlinedTextField(value = freeTrialDays, onValueChange = { freeTrialDays = it }, singleLine = true, colors = whiteFieldColors()) },
                confirmButton = { Button(onClick = { showTrialDialog = false; Toast.makeText(context, "SAVED", Toast.LENGTH_SHORT).show() }) { Text("SAVE") } }
            )
        }

        if (showSocialEditDialog) {
            AlertDialog(
                onDismissRequest = { showSocialEditDialog = false },
                containerColor = NavyPanel,
                title = { Text("Edit Social Media Links", color = GoldAccent, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(value = socialFb, onValueChange = { socialFb = it }, label = { Text("Facebook", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = socialWa, onValueChange = { socialWa = it }, label = { Text("WhatsApp", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = socialTg, onValueChange = { socialTg = it }, label = { Text("Telegram", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = socialYt, onValueChange = { socialYt = it }, label = { Text("YouTube", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = socialIg, onValueChange = { socialIg = it }, label = { Text("Instagram", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                        OutlinedTextField(value = socialX, onValueChange = { socialX = it }, label = { Text("X", fontSize = 10.sp) }, singleLine = true, colors = whiteFieldColors())
                    }
                },
                confirmButton = { Button(onClick = { showSocialEditDialog = false; Toast.makeText(context, "Social links saved", Toast.LENGTH_SHORT).show() }) { Text("SAVE") } }
            )
        }

        if (showAboutDialog) {
            AlertDialog(
                onDismissRequest = { showAboutDialog = false },
                containerColor = NavyPanel,
                title = { Text("About", color = GoldAccent, fontSize = 15.sp) },
                text = { OutlinedTextField(value = aboutText, onValueChange = { aboutText = it }, colors = whiteFieldColors()) },
                confirmButton = { Button(onClick = { showAboutDialog = false; Toast.makeText(context, "SAVED", Toast.LENGTH_SHORT).show() }) { Text("SAVE") } }
            )
        }
    }
}

@Composable
private fun RiderPhotoAvatar(name: String, modifier: Modifier = Modifier) {
    val initial = name.firstOrNull()?.uppercaseChar()?.toString() ?: "R"
    Box(
        modifier = modifier.clip(CircleShape).background(Brush.verticalGradient(listOf(GoldAccent, Color(0xFF9A6B11)))).border(1.5.dp, GoldSoft, CircleShape),
        contentAlignment = Alignment.Center
    ) { Text(initial, color = NavyBg, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label, color = Color.White, fontSize = 12.sp) }, leadingIcon = { Icon(icon, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(18.dp)) }, onClick = onClick)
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
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val noticeValid = activeNotice.isNotBlank() && (System.currentTimeMillis() - activeNoticeAtMillis) < TimeUnit.HOURS.toMillis(24L)
        if (noticeValid) {
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF78350F)).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text("Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }
        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.clickable {
                val ok = saveMediaToGallery(context, null, android.R.drawable.ic_menu_gallery, "RiderPhoto_${rider.phone}", false)
                Toast.makeText(context, if (ok) "Rider photo downloaded" else "Download failed", Toast.LENGTH_SHORT).show()
            }) { RiderPhotoAvatar(rider.name, Modifier.size(38.dp)) }
            Column(modifier = Modifier.weight(1f)) {
                Text("${rider.name} • ${rider.vehicle.label}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text("${rider.phone} • Tap photo to download", color = GoldSoft, fontSize = 10.sp)
            }
            Button(onClick = onRechargeClick, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(26.dp)) {
                Text(ui.recharge, fontWeight = FontWeight.Bold, fontSize = 10.sp)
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
        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Rapido / Uber • 0.00s Auto", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                Text(if (autoAcceptOn && unlocked) "Active" else "Locked / Standby", color = Color(0xFFCBD5E1), fontSize = 10.sp)
            }
            Button(onClick = onToggleMatch, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), colors = ButtonDefaults.buttonColors(containerColor = if (matchButtonEnabled && unlocked) GoldAccent else NavyField, contentColor = if (matchButtonEnabled && unlocked) NavyBg else Color.White)) {
                Text(if (matchButtonEnabled) "MATCH ON" else "MATCH OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Button(onClick = onToggleAuto, modifier = Modifier.height(28.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp), colors = ButtonDefaults.buttonColors(containerColor = if (autoAcceptOn && unlocked) GreenBtn else GoldAccent, contentColor = if (autoAcceptOn && unlocked) Color.White else NavyBg)) {
                Text(if (autoAcceptOn && unlocked) "AUTO ON" else "AUTO OFF", fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPill("GPS LIVE", gpsLiveOn, Modifier.weight(1f), onToggleGps)
            CompactPill(if (parcelOnlyOn && unlocked) "PARCEL ON" else "PARCEL OFF", parcelOnlyOn, Modifier.weight(1f), onToggleParcel)
        }
        SwitchableInputRow(ui.pickupMax, pickupMax, onPickupChange, pickupCapEnabled, onPickupCapToggle, unlocked)
        SwitchableInputRow(ui.dropMax, dropMax, onDropChange, dropCapEnabled, onDropCapToggle, unlocked)
        SwitchableInputRow(ui.minFare, minFareTip, onFareChange, minFareEnabled, onMinFareToggle, unlocked)
        CompactSwitch(ui.onlyRapido, onlyRapido, onOnlyRapidoChange)
        CompactSwitch("Ola, Uber", olaUberEnabled, onOlaUberChange)
        CompactSwitch(ui.playTts, playSoundTts, onTtsChange)
        Button(onClick = onSavePrefs, modifier = Modifier.fillMaxWidth().height(36.dp), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) {
            Text(ui.savePrefs, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun CompactStat(title: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(vertical = 4.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color(0xFFCBD5E1), fontSize = 10.sp)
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
private fun SwitchableInputRow(label: String, value: String, onChange: (String) -> Unit, capEnabled: Boolean, onCapToggle: (Boolean) -> Unit, unlocked: Boolean) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        OutlinedTextField(value = value, onValueChange = onChange, enabled = unlocked && capEnabled, singleLine = true, textStyle = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold), colors = whiteFieldColors(), modifier = Modifier.width(86.dp).height(42.dp))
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { links.take(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { links.drop(3).forEach { SocialChip(it, Modifier.weight(1f), onOpen) } }
    }
}

@Composable
private fun SocialChip(item: SocialLinkItem, modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    Row(modifier = modifier.padding(horizontal = 2.dp).clip(RoundedCornerShape(7.dp)).background(Brush.horizontalGradient(listOf(NavyField, item.color.copy(alpha = 0.35f)))).border(1.dp, GoldSoft.copy(alpha = 0.45f), RoundedCornerShape(7.dp)).clickable { onOpen(item.url) }.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(item.color), contentAlignment = Alignment.Center) { Text(item.badge, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        Text(item.name, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SubscriptionQrScreen(
    upiId: String,
    qrBitmap: Bitmap?,
    qrLabel: String,
    isExpired: Boolean,
    isBlocked: Boolean,
    price1M: String, disc1M: String,
    price2M: String, disc2M: String,
    price3M: String, disc3M: String,
    onBack: () -> Unit,
    onGoHomeFromSub: () -> Unit,
    onCloseApp: () -> Unit,
    onPayUpi: (String) -> Unit,
    onSendProof: (String) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onBack) { Text("Live Chat Proof", color = GoldSoft, fontSize = 11.sp) }
                Button(onClick = onGoHomeFromSub, colors = ButtonDefaults.buttonColors(containerColor = RedBtn), shape = CircleShape) { Text("Back", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        if (isBlocked) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFF7F1D1D), Color(0xFF450A0A)))).border(2.dp, RedBtn, RoundedCornerShape(12.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Your ID is blocked", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Live Chat में Admin से मेसेज, फ़ोटो, वीडियो या रिकार्ड भेजें।", color = GoldSoft, fontSize = 11.sp)
                }
            }
        } else if (isExpired) {
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(Color(0xFF991B1B), Color(0xFF450A0A)))).border(2.dp, GoldAccent, RoundedCornerShape(12.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("महत्वपूर्ण सूचना", color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("अपना सब्सक्रिप्शन प्लान चुनकर Recharge ज़रूर करें।", color = Color.White, fontSize = 12.sp)
                }
            }
        }
        item {
            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(12.dp)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (isExpired) "Plan Expired • Recharge Required to Use App" else "Subscription Plans & QR ($qrLabel)", color = if (isExpired) Color(0xFFFCA5A5) else GoldAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("UPI: $upiId", color = Color.White, fontSize = 11.sp)
                if (qrBitmap != null) {
                    Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "Uploaded UPI QR", contentScale = ContentScale.Fit, modifier = Modifier.size(160.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp))
                } else {
                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(72.dp))
                }
            }
        }
        listOf(
            Triple("1 Month Plan", "₹$price1M ($disc1M% OFF)", "30d"),
            Triple("2 Month Plan", "₹$price2M ($disc2M% OFF)", "60d"),
            Triple("3 Month Plan", "₹$price3M ($disc3M% OFF)", "90d")
        ).forEach { (title, sub, _) ->
            item {
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$title • $sub", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onPayUpi(title) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Pay UPI", fontSize = 11.sp) }
                        Button(onClick = { onSendProof(title) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send Proof", fontSize = 11.sp) }
                    }
                }
            }
        }
        item { OutlinedButton(onClick = onCloseApp, modifier = Modifier.fillMaxWidth()) { Text("Close App", color = Color.White) } }
    }
}

@Composable
private fun LiveChatScreen(
    title: String,
    autoDeleteNote: String,
    items: List<ChatProofItem>,
    isAdmin: Boolean,
    draft: String,
    attachedLabel: String?,
    isRecordingAudio: Boolean,
    audioRecordSeconds: Int,
    pendingAudioFile: String?,
    pendingMediaPreview: String?,
    showGroupInviteBadge: Boolean,
    onInviteGroupCall: () -> Unit,
    onDraftChange: (String) -> Unit,
    onBack: () -> Unit,
    onGoRiderHome: () -> Unit,
    onPickMedia: () -> Unit,
    onAudioRec: () -> Unit,
    onConfirmPendingMedia: () -> Unit,
    onRejectPendingMedia: () -> Unit,
    onOnlineCall: () -> Unit,
    onSend: () -> Unit,
    onDownloadMedia: (ChatProofItem) -> Unit,
    onApprove: (ChatProofItem, Int) -> Unit,
    onFakeCancel: (ChatProofItem) -> Unit,
    onManageAccount: (ChatProofItem) -> Unit,
    onDeleteMessage: (ChatProofItem) -> Unit,
    onClearAllMessages: () -> Unit
) {
    val context = LocalContext.current
    val mediaPlayer = remember { MediaPlayer() }
    var playingAudioId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { runCatching { mediaPlayer.stop(); mediaPlayer.release() } } }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("<- Back", color = Color.White, fontSize = 11.sp) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                Text(autoDeleteNote, color = Color(0xFFCBD5E1), fontSize = 10.sp)
            }
            if (items.isNotEmpty()) TextButton(onClick = onClearAllMessages) { Text("Clear All", color = Color(0xFFFCA5A5), fontSize = 10.sp) }
            Button(onClick = onOnlineCall, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Call", fontSize = 11.sp) }
            Button(onClick = onGoRiderHome, colors = ButtonDefaults.buttonColors(containerColor = RedBtn), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("Back", fontSize = 11.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = draft, onValueChange = onDraftChange, modifier = Modifier.weight(1f), singleLine = true, placeholder = { Text(attachedLabel?.let { "Ready: $it" } ?: "Type message...", color = Color(0xFF94A3B8), fontSize = 11.sp) }, colors = whiteFieldColors())
            Button(onClick = onSend, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("Send", fontSize = 12.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = onPickMedia, modifier = Modifier.weight(1f)) { Text("Photo / Video / File", color = Color.White, fontSize = 11.sp) }
            Button(onClick = onAudioRec, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (isRecordingAudio) RedBtn else NavyPanel)) {
                Text(if (isRecordingAudio) "Stop (${audioRecordSeconds}s)" else "Audio Rec", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (showGroupInviteBadge) {
            Button(onClick = onInviteGroupCall, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) {
                Text("Invite Audio Call Active • Tap to Join / Leave", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        val previewLabel = pendingAudioFile?.let { "Audio Ready: $it" } ?: pendingMediaPreview
        if (previewLabel != null) {
            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, GoldAccent, RoundedCornerShape(8.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(previewLabel, color = GoldSoft, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Button(onClick = onConfirmPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Send", fontSize = 11.sp) }
                Button(onClick = onRejectPendingMedia, colors = ButtonDefaults.buttonColors(containerColor = RedBtn)) { Text("Reject", fontSize = 11.sp) }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { item ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (title.contains("Group") && !isAdmin) "${item.senderName} • ${item.status.name}" else "${item.senderName} (${item.phone}) • ${item.status.name}", color = GoldSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("Remove", color = Color(0xFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDeleteMessage(item) })
                    }
                    Text(item.textOrMedia, color = Color.White, fontSize = 12.sp)
                    if (item.isPhoto && item.mediaUri != null) {
                        val bmp = remember(item.mediaUri) { runCatching { context.contentResolver.openInputStream(item.mediaUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull() }
                        if (bmp != null) Image(bitmap = bmp.asImageBitmap(), contentDescription = "Sent Photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(6.dp)).background(NavyField).clickable { onDownloadMedia(item) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (item.isAudio) {
                            val isPlaying = playingAudioId == item.id
                            Text(if (isPlaying) "Stop Audio" else "Play Audio", color = Color(0xFF4ADE80), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable {
                                if (isPlaying) { runCatching { mediaPlayer.stop(); mediaPlayer.reset() }; playingAudioId = null }
                                else {
                                    val savedPath = context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE).getString("last_audio_path", null)
                                    val targetUri = item.mediaUri
                                    var played = false
                                    if (targetUri != null) runCatching { mediaPlayer.reset(); mediaPlayer.setDataSource(context, targetUri); mediaPlayer.prepare(); mediaPlayer.start(); playingAudioId = item.id; played = true }
                                    if (!played && savedPath != null && File(savedPath).exists()) runCatching { mediaPlayer.reset(); mediaPlayer.setDataSource(savedPath); mediaPlayer.prepare(); mediaPlayer.start(); playingAudioId = item.id; played = true }
                                    if (!played) Toast.makeText(context, "Audio file not found on device", Toast.LENGTH_SHORT).show()
                                }
                            })
                        }
                        if (item.isPhoto || item.isVideo || item.isAudio || item.mediaUri != null) {
                            Text("Download", color = GoldAccent, fontSize = 11.sp, modifier = Modifier.clickable { onDownloadMedia(item) })
                        }
                    }
                    if (isAdmin && item.status == ProofStatus.PENDING) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { onManageAccount(item) }, modifier = Modifier.weight(1f)) { Text("Manage Account", color = GoldSoft, fontSize = 10.sp) }
                            Button(onClick = { onApprove(item, 30) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("Approve 30d", fontSize = 10.sp) }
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
        OutlinedButton(onClick = onBack) { Text("<- Back", color = Color.White, fontSize = 12.sp) }
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(NavyPanel).border(1.5.dp, BorderGold, RoundedCornerShape(14.dp)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("REFER & EARN PROGRAM", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                RiderVehicleType.entries.take(3).forEach { v ->
                    Box(modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1D4ED8), NavyField))).border(1.dp, GoldAccent, RoundedCornerShape(10.dp)).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.DirectionsBike, contentDescription = null, tint = GoldSoft, modifier = Modifier.size(16.dp))
                            Text(v.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                CompactStat("Old Rider", "+${oldRiderDays}d", Modifier.weight(1f))
                CompactStat("New Rider", "+${newRiderDays}d", Modifier.weight(1f))
            }
            Text("Referral Code: $code • Referrals: $referralCount • Bonus: +${bonusDays}d", color = GoldSoft, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onCopyCode, modifier = Modifier.weight(1f)) { Text("COPY CODE", color = GoldSoft, fontSize = 11.sp) }
                Button(onClick = onShareWhatsApp, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GreenBtn)) { Text("WHATSAPP SHARE", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun AdminDashboardScreen(
    riders: List<RiderAccount>,
    adminOnline: Boolean,
    onToggleAdminOnline: () -> Unit,
    todayRides: Int,
    todayEarning: Int,
    allTodayEarning: Int,
    qrLabel: String,
    qrBitmap: Bitmap?,
    groupInviteCallActive: Boolean,
    onToggleGroupInviteCall: () -> Unit,
    onUploadQr: () -> Unit,
    activeNotice: String,
    noticeInput: String,
    socialLinks: List<SocialLinkItem>,
    onNoticeInputChange: (String) -> Unit,
    onPublishNotice: () -> Unit,
    onClearNotice: () -> Unit,
    onOpenUpiQr: () -> Unit,
    onOpenLinks: () -> Unit,
    onOpenRiders: (String) -> Unit,
    onOpenSocial: (String) -> Unit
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
            CompactStat("All Today Earning", "₹$allTodayEarning", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { onOpenRiders("ALL") }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("All Riders", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Button(onClick = onToggleAdminOnline, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (adminOnline) GreenBtn else RedBtn)) { Text(if (adminOnline) "Admin: ONLINE" else "Admin: OFFLINE", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onUploadQr, modifier = Modifier.weight(1f)) { Text("QR: $qrLabel", color = GoldSoft, fontSize = 10.sp, maxLines = 1) }
            OutlinedButton(onClick = onOpenUpiQr, modifier = Modifier.weight(1f)) { Text("Plans & UPI", color = GoldSoft, fontSize = 10.sp) }
            OutlinedButton(onClick = onOpenLinks, modifier = Modifier.weight(1f)) { Text("Rider View", color = GoldSoft, fontSize = 10.sp) }
        }
        Button(onClick = onToggleGroupInviteCall, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = if (groupInviteCallActive) GreenBtn else NavyPanel)) {
            Text(if (groupInviteCallActive) "Group Call Invite: ON" else "Group Call Invite: OFF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        qrBitmap?.let { bmp -> Image(bitmap = bmp.asImageBitmap(), contentDescription = "QR", modifier = Modifier.size(100.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(8.dp)).background(Color.White).padding(4.dp)) }
        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Publish Notice", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            if (activeNotice.isNotBlank()) Text("Active Notice: $activeNotice", color = GoldSoft, fontSize = 11.sp)
            OutlinedTextField(value = noticeInput, onValueChange = onNoticeInputChange, modifier = Modifier.fillMaxWidth(), colors = whiteFieldColors())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = onPublishNotice, colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = NavyBg)) { Text("PUBLISH NOTICE", fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = onClearNotice) { Text("Remove", color = Color(0xFFFCA5A5), fontSize = 10.sp) }
            }
        }
        FullNameSocialBar(socialLinks, onOpenSocial)
    }
}

@Composable
private fun AdminRidersScreen(riders: List<RiderAccount>, filterMode: String, query: String, onQueryChange: (String) -> Unit, onBack: () -> Unit, onInspect: (RiderAccount) -> Unit) {
    val context = LocalContext.current
    var localFilter by remember { mutableStateOf(filterMode) }
    val filtered = riders.filter { r ->
        val okMode = when (localFilter) { "ONLINE" -> r.isOnline; "OFFLINE" -> !r.isOnline; else -> true }
        val okQuery = query.isBlank() || r.name.contains(query, true) || r.phone.contains(query, true)
        okMode && okQuery
    }
    Column(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onBack) { Text("<- Back", color = Color.White, fontSize = 11.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            CompactPill("ALL (${riders.size})", localFilter == "ALL", Modifier.weight(1f)) { localFilter = "ALL" }
            CompactPill("ONLINE (${riders.count { it.isOnline }})", localFilter == "ONLINE", Modifier.weight(1f)) { localFilter = "ONLINE" }
            CompactPill("OFFLINE (${riders.count { !it.isOnline }})", localFilter == "OFFLINE", Modifier.weight(1f)) { localFilter = "OFFLINE" }
        }
        OutlinedTextField(value = query, onValueChange = onQueryChange, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search name or phone...", color = Color(0xFF94A3B8), fontSize = 12.sp) }, colors = whiteFieldColors())
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(filtered, key = { it.id }) { r ->
                Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).clickable { onInspect(r) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(modifier = Modifier.clickable {
                        val ok = saveMediaToGallery(context, null, android.R.drawable.ic_menu_gallery, "RiderPhoto_${r.phone}", false)
                        Toast.makeText(context, if (ok) "Rider photo downloaded" else "Download failed", Toast.LENGTH_SHORT).show()
                    }) { RiderPhotoAvatar(r.name, Modifier.size(34.dp)) }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${r.name} • ${r.phone}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("${r.vehicle.label} • ${r.validityDays}d • Ref: ${r.referralCount}", color = GoldSoft, fontSize = 11.sp)
                    }
                    Icon(Icons.Default.MoreVert, contentDescription = null, tint = Color(0xFFCBD5E1))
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
    var elapsedSec by remember { mutableStateOf(0) }
    var durationSec by remember { mutableStateOf(0) }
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
                        val curM = elapsedSec / 60; val curS = elapsedSec % 60
                        val totM = durationSec / 60; val totS = durationSec % 60
                        Text(if (durationSec > 0) String.format("Time: %02d:%02d / %02d:%02d", curM, curS, totM, totS) else String.format("Time: %02d:%02d", curM, curS), color = Color(0xFF4ADE80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Button(onClick = {
                            if (!playingNotifAudio) {
                                elapsedSec = 0
                                val regex = Regex("rec_(\\d+)s")
                                durationSec = regex.find(sel.body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                                val prefsAudio = context.getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
                                val savedPath = prefsAudio.getString("last_audio_path", null)
                                var startedReal = false
                                if (savedPath != null && File(savedPath).exists()) {
                                    runCatching {
                                        player.reset(); player.setDataSource(savedPath); player.prepare()
                                        val durMs = player.duration
                                        if (durMs > 0) durationSec = (durMs / 1000).coerceAtLeast(1)
                                        player.start(); startedReal = true
                                    }
                                }
                                if (!startedReal) Toast.makeText(context, "Playing audio stream (no local file found).", Toast.LENGTH_SHORT).show()
                                playingNotifAudio = true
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onBack) { Text("<- Back", color = Color.White, fontSize = 11.sp) }
            Text("Notifications (24h)", color = GoldAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (items.isNotEmpty()) TextButton(onClick = onClearAll) { Text("Clear All", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
        }
        if (items.isEmpty()) Text("No notifications.", color = Color(0xFFCBD5E1), fontSize = 12.sp)
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items, key = { it.id }) { n ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(NavyPanel).border(1.dp, BorderGold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).clickable {
                    selectedNotif = n; elapsedSec = 0
                    durationSec = Regex("rec_(\\d+)s").find(n.body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    playingNotifAudio = false
                }.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(n.title, color = GoldSoft, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Remove", color = Color(0xFFFCA5A5), fontSize = 10.sp, modifier = Modifier.clickable { onDelete(n.id) })
                    }
                    Text(n.body, color = Color.White, fontSize = 12.sp)
                    if (n.body.startsWith("[AUDIO]") || n.body.startsWith("[PHOTO]") || n.body.startsWith("[VIDEO]")) {
                        Text("24h Auto-Delete • Tap to preview / Remove to clear", color = GoldAccent, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}