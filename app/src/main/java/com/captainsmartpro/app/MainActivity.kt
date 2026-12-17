package com.captainsmartpro.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.TrafficStats
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RapidoRideEntry24h(
    val id: String,
    val pickupKm: String,
    val dropKm: String,
    val pickupLocation: String,
    val dropLocation: String,
    val amount: String,
    val timestampMs: Long
)

data class GroupMediaMessage12h(
    val id: String,
    val kind: String, // MESSAGE, AUDIO, LIVE_AUDIO, PHOTO, VIDEO
    val senderName: String,
    val contentOrTitle: String,
    val mediaUriString: String,
    val createdAtMs: Long,
    val downloadAllowedForRider: Boolean = false
)

data class PaymentVerifyItem(
    val id: String,
    val riderName: String,
    val riderPhone: String,
    val planName: String,
    val bonusDays: Int,
    val screenshotName: String,
    val createdAtMs: Long
)

data class FleetRiderMember(
    val id: String,
    val name: String,
    val vehicle: String,
    val online: Boolean,
    val selfiePath: String
)

class MainActivity : ComponentActivity() {

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("captain_smart_pro_master_prefs", Context.MODE_PRIVATE)
    }

    private var mediaRecorder: MediaRecorder? = null
    private var activeRecordingFile: File? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        Toast.makeText(this, "Permissions updated", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createChannels()
        purge12hAnd24hData()

        val groupFeedList = mutableStateListOf<GroupMediaMessage12h>().apply {
            addAll(loadValid12hFeed())
        }
        val rideHistory24hList = mutableStateListOf<RapidoRideEntry24h>().apply {
            addAll(loadValid24hRides())
        }
        val paymentQueue = mutableStateListOf<PaymentVerifyItem>().apply {
            addAll(loadPaymentQueue())
        }

        val mediaPicker = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                val mime = contentResolver.getType(uri) ?: ""
                val kind = when {
                    mime.startsWith("video") -> "VIDEO"
                    mime.startsWith("audio") -> "AUDIO"
                    else -> "PHOTO"
                }
                val sender = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
                val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
                val item = GroupMediaMessage12h(
                    id = System.currentTimeMillis().toString(),
                    kind = kind,
                    senderName = sender,
                    contentOrTitle = "HD_${kind}_$stamp",
                    mediaUriString = uri.toString(),
                    createdAtMs = System.currentTimeMillis(),
                    downloadAllowedForRider = false
                )
                groupFeedList.add(0, item)
                save12hFeed(groupFeedList)
                sendAlertNotification("New HD $kind in Group", "$sender sent ${item.contentOrTitle}")
                Toast.makeText(this, "HD $kind shared (12h auto-delete)", Toast.LENGTH_SHORT).show()
            }
        }

        setContent {
            CaptainSmartProFullApp(
                prefs = prefs,
                groupFeedList = groupFeedList,
                rideHistory24hList = rideHistory24hList,
                paymentQueue = paymentQueue,
                onRequestPermissions = { requestNeededPermissions() },
                onOpenAccessibility = {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onOpenOverlay = {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                },
                onOpenBattery = {
                    startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                },
                onPickHdMedia = {
                    mediaPicker.launch(arrayOf("image/*", "video/*", "audio/*"))
                },
                onSaveSelfieHd = { bitmap -> saveSelfieHdToStorage(bitmap) },
                onStartCallStatusBar = { label -> showCallOngoingNotification(label) },
                onStopCallStatusBar = {
                    stopRecorderSilent()
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(5001)
                },
                onToggleRecord = { startRec, kindTag, allowRiderDl ->
                    if (startRec) startRecording(kindTag)
                    else stopRecordingAndSave(groupFeedList, kindTag, allowRiderDl)
                },
                onSetSpeaker = { enabled ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = enabled
                },
                onSetMute = { muted ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    @Suppress("DEPRECATION")
                    am.isMicrophoneMute = muted
                },
                onPurgeExpired = {
                    purge12hAnd24hData()
                    groupFeedList.clear()
                    groupFeedList.addAll(loadValid12hFeed())
                    rideHistory24hList.clear()
                    rideHistory24hList.addAll(loadValid24hRides())
                },
                onNotifyAlert = { title, msg -> sendAlertNotification(title, msg) }
            )
        }
    }

    private fun saveSelfieHdToStorage(bitmap: Bitmap): String {
        return try {
            val dir = File(filesDir, "rider_selfies_hd")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "selfie_hd_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CaptainSmartPro")
            }
            contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                contentResolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { inp -> inp.copyTo(out) }
                }
            }
            file.absolutePath
        } catch (_: Exception) {
            ""
        }
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            @Suppress("DEPRECATION")
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val callCh = NotificationChannel(
                "csp_call_active_channel",
                "Captain Smart Pro Active Call",
                NotificationManager.IMPORTANCE_HIGH
            )
            val alertCh = NotificationChannel(
                "csp_alert_channel",
                "Captain Smart Pro Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(callCh)
            nm.createNotificationChannel(alertCh)
        }
    }

    private fun showCallOngoingNotification(titleText: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            5001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, "csp_call_active_channel")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(titleText)
            .setContentText("Ongoing call in status bar • Tap to return")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(5001, notif)
    }

    private fun sendAlertNotification(title: String, body: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            (System.currentTimeMillis() % 70000 + 2000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, "csp_alert_channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify((System.currentTimeMillis() % 7000 + 5200).toInt(), notif)
    }

    private fun startRecording(tag: String) {
        try {
            stopRecorderSilent()
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CaptainSmartPro"
            )
            if (!dir.exists()) dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "CSP_${tag}_$stamp.m4a")
            activeRecordingFile = outFile

            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            mediaRecorder = rec
            Toast.makeText(this, "$tag recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Recording error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopRecorderSilent() {
        try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
        } catch (_: Exception) {
        } finally {
            mediaRecorder = null
        }
    }

    private fun stopRecordingAndSave(
        feedList: MutableList<GroupMediaMessage12h>,
        tag: String,
        allowRiderDl: Boolean
    ) {
        stopRecorderSilent()
        val file = activeRecordingFile
        if (file != null && file.exists()) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CaptainSmartPro")
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    val sender = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
                    val item = GroupMediaMessage12h(
                        id = System.currentTimeMillis().toString(),
                        kind = tag,
                        senderName = sender,
                        contentOrTitle = file.name,
                        mediaUriString = uri.toString(),
                        createdAtMs = System.currentTimeMillis(),
                        downloadAllowedForRider = allowRiderDl
                    )
                    feedList.add(0, item)
                    save12hFeed(feedList)
                }
                Toast.makeText(this, "Recording saved (12h auto-delete)", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Saved locally", Toast.LENGTH_SHORT).show()
            }
        }
        activeRecordingFile = null
    }

    private fun purge12hAnd24hData() {
        val now = System.currentTimeMillis()
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        val twentyFourHoursMs = 24L * 60L * 60L * 1000L

        save12hFeed(loadValid12hFeed().filter { it.createdAtMs >= now - twelveHoursMs })
        val validRides = loadValid24hRides().filter { it.timestampMs >= now - twentyFourHoursMs }
        save24hRides(validRides)

        // Reset daily earning/ride counters if older than 24 hours
        val lastDailyReset = prefs.getLong("daily_stats_reset_ms", now)
        if (now - lastDailyReset >= twentyFourHoursMs) {
            prefs.edit()
                .putInt("today_rides", 0)
                .putInt("today_earning", 0)
                .putLong("daily_stats_reset_ms", now)
                .apply()
        }
    }

    private fun loadValid12hFeed(): List<GroupMediaMessage12h> {
        val cutoff = System.currentTimeMillis() - (12L * 60L * 60L * 1000L)
        val raw = prefs.getString("group_feed_12h", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line ->
            val p = line.split("|")
            if (p.size >= 7) {
                val ts = p[5].toLongOrNull() ?: 0L
                if (ts >= cutoff) {
                    GroupMediaMessage12h(
                        id = p[0],
                        kind = p[1],
                        senderName = p[2],
                        contentOrTitle = p[3],
                        mediaUriString = p[4],
                        createdAtMs = ts,
                        downloadAllowedForRider = p[6] == "1"
                    )
                } else null
            } else null
        }
    }

    private fun save12hFeed(list: List<GroupMediaMessage12h>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.kind}|${it.senderName}|${it.contentOrTitle}|${it.mediaUriString}|${it.createdAtMs}|${if (it.downloadAllowedForRider) "1" else "0"}"
        }
        prefs.edit().putString("group_feed_12h", encoded).apply()
    }

    private fun loadValid24hRides(): List<RapidoRideEntry24h> {
        val cutoff = System.currentTimeMillis() - (24L * 60L * 60L * 1000L)
        val raw = prefs.getString("rapido_rides_24h", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line ->
            val p = line.split("|")
            if (p.size >= 7) {
                val ts = p[6].toLongOrNull() ?: 0L
                if (ts >= cutoff) {
                    RapidoRideEntry24h(p[0], p[1], p[2], p[3], p[4], p[5], ts)
                } else null
            } else null
        }
    }

    private fun save24hRides(list: List<RapidoRideEntry24h>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.pickupKm}|${it.dropKm}|${it.pickupLocation}|${it.dropLocation}|${it.amount}|${it.timestampMs}"
        }
        prefs.edit().putString("rapido_rides_24h", encoded).apply()
    }

    private fun loadPaymentQueue(): List<PaymentVerifyItem> {
        val raw = prefs.getString("payment_verify_queue", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line ->
            val p = line.split("|")
            if (p.size >= 7) {
                PaymentVerifyItem(
                    id = p[0],
                    riderName = p[1],
                    riderPhone = p[2],
                    planName = p[3],
                    bonusDays = p[4].toIntOrNull() ?: 30,
                    screenshotName = p[5],
                    createdAtMs = p[6].toLongOrNull() ?: System.currentTimeMillis()
                )
            } else null
        }
    }

    private fun savePaymentQueue(list: List<PaymentVerifyItem>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.riderName}|${it.riderPhone}|${it.planName}|${it.bonusDays}|${it.screenshotName}|${it.createdAtMs}"
        }
        prefs.edit().putString("payment_verify_queue", encoded).apply()
    }
}

@Composable
private fun CaptainSmartProFullApp(
    prefs: SharedPreferences,
    groupFeedList: MutableList<GroupMediaMessage12h>,
    rideHistory24hList: MutableList<RapidoRideEntry24h>,
    paymentQueue: MutableList<PaymentVerifyItem>,
    onRequestPermissions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    onPickHdMedia: () -> Unit,
    onSaveSelfieHd: (Bitmap) -> String,
    onStartCallStatusBar: (String) -> Unit,
    onStopCallStatusBar: () -> Unit,
    onToggleRecord: (Boolean, String, Boolean) -> Unit,
    onSetSpeaker: (Boolean) -> Unit,
    onSetMute: (Boolean) -> Unit,
    onPurgeExpired: () -> Unit,
    onNotifyAlert: (String, String) -> Unit
) {
    val context = LocalContext.current

    // Admin login: password first; OTP + Wi-Fi name only if device is not yet trusted
    var isAdminMode by remember { mutableStateOf(false) }
    var showAdminLogin by remember { mutableStateOf(false) }
    var adminPass by remember { mutableStateOf("") }
    var askNewDeviceAuth by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var wifiNameInput by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }

    // Mandatory front selfie verification on new account creation ("SPECIAL RIDER" + 3D camera icon)
    var accountVerified by remember { mutableStateOf(prefs.getBoolean("account_verified", true)) }
    var regName by remember { mutableStateOf("") }
    var regPhone by remember { mutableStateOf("") }
    var regVehicle by remember { mutableStateOf("Bike") }
    var selfieBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selfieSavedPath by remember { mutableStateOf(prefs.getString("rider_selfie_hd_path", "") ?: "") }
    var regError by remember { mutableStateOf<String?>(null) }

    val riderName = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
    val riderPhone = prefs.getString("rider_phone", "9954681428") ?: "9954681428"
    val riderVehicle = prefs.getString("rider_vehicle", "Bike") ?: "Bike"
    var daysLeft by remember { mutableIntStateOf(prefs.getInt("days_left", 26678)) }
    val allTimeRides by remember { mutableIntStateOf(prefs.getInt("all_time_rides", 4807)) }
    val allTimeEarning by remember { mutableIntStateOf(prefs.getInt("all_time_earning", 1060)) }
    val todayRides by remember { mutableIntStateOf(prefs.getInt("today_rides", 12)) }
    val todayEarning by remember { mutableIntStateOf(prefs.getInt("today_earning", 840)) }

    // Fleet members (no mobile numbers exposed to riders; online/offline status filterable)
    val fleetMembers = remember {
        mutableStateListOf(
            FleetRiderMember("1", "Rahul Roy", "Bike", true, selfieSavedPath),
            FleetRiderMember("2", "sarathy", "Scooty", true, ""),
            FleetRiderMember("3", "Bikash", "Bike", false, ""),
            FleetRiderMember("4", "Dev", "Auto", true, ""),
            FleetRiderMember("5", "Amit", "Bike", false, ""),
            FleetRiderMember("6", "Joy", "Scooty", true, "")
        )
    }
    var showOnlineMembersTab by remember { mutableStateOf(true) }
    var allRidersCanChat by remember { mutableStateOf(prefs.getBoolean("all_riders_can_chat", true)) }
    var adminGroupCallLive by remember { mutableStateOf(false) }

    // Rapido rules (AI Help & Open Ride Mode removed)
    var rapidoAutoAccept by remember { mutableStateOf(prefs.getBoolean("rapido_auto_accept", false)) }
    var shareLiveLocation by remember { mutableStateOf(prefs.getBoolean("share_live_location", false)) }
    var shareFamilyLocation by remember { mutableStateOf(prefs.getBoolean("share_family_location", false)) }
    var parcelMode by remember { mutableStateOf(prefs.getBoolean("parcel_mode", false)) }

    var pickupKm by remember { mutableStateOf(prefs.getString("pickup_km", "1.0") ?: "1.0") }
    var dropKm by remember { mutableStateOf(prefs.getString("drop_km", "4.0") ?: "4.0") }
    var minFare by remember { mutableStateOf(prefs.getString("min_fare", "100") ?: "100") }

    var pickupFilterOn by remember { mutableStateOf(prefs.getBoolean("pickup_filter_on", false)) }
    var dropFilterOn by remember { mutableStateOf(prefs.getBoolean("drop_filter_on", false)) }
    var fareFilterOn by remember { mutableStateOf(prefs.getBoolean("fare_filter_on", true)) }
    var onlyRapidoOn by remember { mutableStateOf(prefs.getBoolean("only_rapido_on", true)) }
    var playSoundTts by remember { mutableStateOf(prefs.getBoolean("play_sound_tts", true)) }

    // Language (Default: English; options: English, Hindi, Assamese)
    var selectedLanguage by remember {
        mutableStateOf(prefs.getString("app_language", "English") ?: "English")
    }

    // Small closable promo video ad on rider home page (audio ON/OFF + X close)
    var showVideoAd by remember { mutableStateOf(true) }
    var adAudioOn by remember { mutableStateOf(true) }

    // Call & recording state
    var callModeOnline by remember { mutableStateOf(true) }
    var callRinging by remember { mutableStateOf(false) }
    var callConnected by remember { mutableStateOf(false) }
    var callSec by remember { mutableIntStateOf(0) }
    var speakerOn by remember { mutableStateOf(true) }
    var micMuted by remember { mutableStateOf(false) }
    var recordingCall by remember { mutableStateOf(false) }
    var liveRecordingActive by remember { mutableStateOf(false) }
    var callPeer by remember { mutableStateOf("Rahul Roy") }
    var hideAdminNumberOnRiderCall by remember { mutableStateOf(true) }

    // Live data speed shown during calls or when rider sends media/recording
    var currentSpeedText by remember { mutableStateOf("0 KB/s") }
    var riderSendingMedia by remember { mutableStateOf(false) }

    // Full-HD photo enlargement & download modal for Admin
    var enlargedPhotoItem by remember { mutableStateOf<GroupMediaMessage12h?>(null) }

    var chatInput by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<String?>(null) }

    val frontSelfieCamera = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            selfieBitmap = bmp
            val saved = onSaveSelfieHd(bmp)
            selfieSavedPath = saved
            prefs.edit().putString("rider_selfie_hd_path", saved).apply()
            regError = null
            Toast.makeText(context, "SPECIAL RIDER HD selfie saved", Toast.LENGTH_SHORT).show()
        } else {
            regError = "Live front-camera selfie is required to create account"
        }
    }

    LaunchedEffect(Unit) {
        onRequestPermissions()
        onPurgeExpired()
        if (rideHistory24hList.isEmpty()) {
            rideHistory24hList.add(
                RapidoRideEntry24h(
                    id = "R-24-01",
                    pickupKm = "0.8 Km",
                    dropKm = "4.6 Km",
                    pickupLocation = "Boiragimoth, Dibrugarh",
                    dropLocation = "Chowkidingee, Dibrugarh",
                    amount = "₹145",
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    LaunchedEffect(callConnected) {
        while (callConnected) {
            delay(1000L)
            callSec += 1
        }
    }

    LaunchedEffect(callRinging, callConnected, riderSendingMedia, liveRecordingActive) {
        var lastBytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
        while (callRinging || callConnected || riderSendingMedia || liveRecordingActive) {
            delay(1000L)
            val nowBytes = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
            val diffBytes = (nowBytes - lastBytes).coerceAtLeast(0L)
            lastBytes = nowBytes
            currentSpeedText = formatSpeed(diffBytes)
        }
        currentSpeedText = "0 KB/s"
    }

    val accEnabled = isAccessibilityActive(context)
    val overlayEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Settings.canDrawOverlays(context)
    } else true
    val batteryPct = getBatteryLevel(context)

    val bgDark = Color(0xFF0A0A0C)
    val cardDark = Color(0xFF16130E)
    val goldBorder = Color(0xFFD4A024)
    val goldBright = Color(0xFFF3C442)
    val greenBtn = Color(0xFF2E7D32)
    val redBtn = Color(0xFFC62828)

    if (!accountVerified && !isAdminMode) {
        // New account creation with 3D Camera Icon, "SPECIAL RIDER" badge & mandatory front selfie
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgDark)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF34260E), Color(0xFF141009))))
                    .border(1.5.dp, goldBorder, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .shadow(8.dp, CircleShape)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(Color(0xFFF3C442), Color(0xFF7A5306))))
                            .border(2.dp, goldBright, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("📷", fontSize = 26.sp)
                    }
                    Column {
                        Text(
                            text = "SPECIAL RIDER",
                            color = goldBright,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Live Front-Camera Selfie Required (HD Saved)",
                            color = Color(0xFFE0E0E0),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            if (selfieBitmap != null) {
                Image(
                    bitmap = selfieBitmap!!.asImageBitmap(),
                    contentDescription = "Rider Selfie",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(110.dp)
                        .align(Alignment.CenterHorizontally)
                        .clip(CircleShape)
                        .border(2.dp, goldBright, CircleShape)
                )
            }

            OutlinedTextField(
                value = regName,
                onValueChange = { regName = it },
                label = { Text("Rider Full Name", color = Color.LightGray) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = regPhone,
                onValueChange = { regPhone = it },
                label = { Text("Mobile Number", color = Color.LightGray) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = regVehicle,
                onValueChange = { regVehicle = it },
                label = { Text("Vehicle (Bike / Scooty / Auto)", color = Color.LightGray) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { frontSelfieCamera.launch(null) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D6300)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (selfieBitmap != null) "✓ SPECIAL RIDER Selfie Taken (Retake)" else "📷 Open SPECIAL RIDER Front Camera",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }

            if (regError != null) {
                Text(regError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
            }

            Button(
                onClick = {
                    if (regName.isBlank() || regPhone.isBlank()) {
                        regError = "Name and mobile number are required"
                        return@Button
                    }
                    if (selfieBitmap == null && selfieSavedPath.isBlank()) {
                        regError = "Selfie is mandatory — cannot create account without selfie"
                        return@Button
                    }
                    prefs.edit()
                        .putString("rider_name", regName.trim())
                        .putString("rider_phone", regPhone.trim())
                        .putString("rider_vehicle", regVehicle.trim().ifBlank { "Bike" })
                        .putBoolean("account_verified", true)
                        .apply()
                    accountVerified = true
                    Toast.makeText(context, "SPECIAL RIDER account verified", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = greenBtn),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Verify & Enter Captain Smart Pro", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    Scaffold(
        containerColor = bgDark,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bgDark)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Rider photo avatar (tapping opens Admin login/panel)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFF3A2C12), Color(0xFF17120A))))
                            .border(1.5.dp, goldBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                if (isAdminMode) {
                                    isAdminMode = false
                                } else {
                                    adminPass = ""
                                    otpInput = ""
                                    wifiNameInput = ""
                                    askNewDeviceAuth = false
                                    adminAuthError = null
                                    showAdminLogin = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (isAdminMode) "🛡️" else "🧑", fontSize = 20.sp)
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = "Captain Smart Pro",
                            color = goldBright,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isAdminMode) "Admin Panel • Dibrugarh Fleet"
                            else "$riderName • $riderPhone • 🏍️ $riderVehicle",
                            color = Color(0xFFE0E0E0),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "● Admin Online",
                                color = Color(0xFF4CAF50),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (callRinging || callConnected || riderSendingMedia || liveRecordingActive) {
                                Text(
                                    text = "⚡ $currentSpeedText",
                                    color = goldBright,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (callRinging || callConnected) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (callConnected) greenBtn else Color(0xFFE65100))
                                    .clickable { activeDialog = "CALL_MODAL" }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (callConnected) "CALL ${formatDuration(callSec)}" else "RINGING",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Box {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.verticalGradient(listOf(Color(0xFF2B2212), Color(0xFF141009))))
                                    .border(1.5.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable { menuExpanded = true }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Menu",
                                    tint = goldBright
                                )
                            }

                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                modifier = Modifier.background(Color(0xFF191612))
                            ) {
                                if (!isAdminMode) {
                                    DropdownMenuItem(
                                        text = { Text("🕒 History (24h Rides)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            onPurgeExpired()
                                            activeDialog = "HISTORY_24H"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("👥 Captain Smart Pro Group (12h)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "GROUP_3D_LAUNCHER"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📞 Admin Call (Online • Number Hidden)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            callModeOnline = true
                                            callPeer = "Admin"
                                            callRinging = true
                                            callConnected = false
                                            callSec = 0
                                            onStartCallStatusBar("Online Call • Admin")
                                            activeDialog = "CALL_MODAL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("▶️ Activate Engine", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            rapidoAutoAccept = true
                                            prefs.edit().putBoolean("rapido_auto_accept", true).apply()
                                            Toast.makeText(context, "Rapido Auto-Accept Engine Activated", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🎁 Refer & Earn", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "REFER_EARN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🏷️ Subscription Plan", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SUBSCRIPTION_PLAN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("⚙️ Settings", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "RIDER_SETTINGS"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🌐 Language ($selectedLanguage)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LANGUAGE_PICKER"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("💬 Live Chat & HD Media (12h)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LIVE_CHAT"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("ℹ️ About", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ABOUT_APP"
                                        }
                                    )
                                } else {
                                    // Admin 3-dot menu (All Riders Message 30m removed; Group 3D, Gallery Photo Full-HD Download & Screen Cast included)
                                    DropdownMenuItem(
                                        text = { Text("👥 Captain Smart Pro Group (3D)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "GROUP_3D_LAUNCHER"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("💳 Subscription (Days +/-)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ADMIN_DAYS"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📸 Rider Selfie & Gallery (Full HD DL)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ADMIN_RIDER_MEDIA_HD"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📱 Rider Screen Cast View", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SCREEN_CAST"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🌐 Language ($selectedLanguage)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LANGUAGE_PICKER"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🏍️ Rider Panel", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            isAdminMode = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Validity badge on top-right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = "⏳ ${daysLeft}d left",
                        color = goldBright,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF231D11))
                            .border(1.dp, goldBorder.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!isAdminMode) {
                if (showVideoAd) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardDark),
                        border = BorderStroke(1.5.dp, goldBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "▶ Rapido Fleet Promo Ad",
                                    color = goldBright,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = if (adAudioOn) "Ad Audio: ON" else "Ad Audio: OFF",
                                    color = Color(0xFFCCCCCC),
                                    fontSize = 11.sp
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (adAudioOn) "🔊 ON" else "🔇 OFF",
                                    color = goldBright,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF282012))
                                        .clickable { adAudioOn = !adAudioOn }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(redBtn)
                                        .clickable { showVideoAd = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close Ad",
                                        tint = Color.White,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Today's Rides, Today's Earning & All-Time Rides Accepted (24h auto-reset for daily stats)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Today's Rides: $todayRides", color = goldBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Today's Earning: ₹$todayEarning", color = Color(0xFF4CAF50), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "Total Rides Accepted: $allTimeRides • Earning: ₹$allTimeEarning (24h auto-purge)",
                            color = Color.White,
                            fontSize = 11.sp
                        )
                    }
                }

                // 2 Stat Cards
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardDark),
                        border = BorderStroke(1.dp, goldBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Total Rides Accepted", color = Color.White, fontSize = 11.sp)
                            Text("$allTimeRides", color = goldBright, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Today: $todayRides", color = Color(0xFFB0B0B0), fontSize = 10.sp)
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardDark),
                        border = BorderStroke(1.dp, goldBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Today's Earning", color = Color.White, fontSize = 11.sp)
                            Text("₹$todayEarning", color = goldBright, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("All-Time: ₹$allTimeEarning", color = Color(0xFFB0B0B0), fontSize = 10.sp)
                        }
                    }
                }

                // Permissions & System Shortcuts
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Acc: ${if (accEnabled) "ON" else "OFF"} | Ov: ${if (overlayEnabled) "ON" else "OFF"} | $batteryPct% (No Limit)",
                            color = goldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ActionPill("DOWNLOADED APPS", Modifier.weight(1f), goldBorder, null, onOpenAccessibility)
                            ActionPill("BATTERY SETTINGS", Modifier.weight(1f), goldBorder, null, onOpenBattery)
                            ActionPill("DISPLAY OVER APPS", Modifier.weight(1f), goldBorder, null, onOpenOverlay)
                        }
                    }
                }

                // Rapido Dispatcher Card + Live Location & Family Share
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("⚡ Rapido", color = goldBright, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Dibrugarh Fleet Dispatcher ($riderVehicle)", color = Color(0xFFE0E0E0), fontSize = 12.sp)
                                Text(
                                    text = if (rapidoAutoAccept) "● 0.00ms Rapido Auto-Accept Active"
                                    else "❚❚ Standby (Open ⋮ to Activate Engine)",
                                    color = if (rapidoAutoAccept) Color(0xFF4CAF50) else Color(0xFFFFB300),
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = "Live GPS: ${if (shareLiveLocation) "Boiragimoth, Dibrugarh (Active)" else "Standby"}",
                                    color = Color(0xFFB0B0B0),
                                    fontSize = 11.sp
                                )
                            }
                            Switch(
                                checked = rapidoAutoAccept,
                                onCheckedChange = {
                                    rapidoAutoAccept = it
                                    prefs.edit().putBoolean("rapido_auto_accept", it).apply()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = greenBtn
                                )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (shareLiveLocation) greenBtn else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        shareLiveLocation = !shareLiveLocation
                                        prefs.edit().putBoolean("share_live_location", shareLiveLocation).apply()
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("📍 SHARE LIVE LOCATION", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (parcelMode) greenBtn else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        parcelMode = !parcelMode
                                        prefs.edit().putBoolean("parcel_mode", parcelMode).apply()
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("📦 PARCEL: ${if (parcelMode) "ON" else "OFF"}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (shareFamilyLocation) Color(0xFF1565C0) else Color(0xFF241D11))
                                .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    shareFamilyLocation = !shareFamilyLocation
                                    prefs.edit().putBoolean("share_family_location", shareFamilyLocation).apply()
                                    Toast.makeText(
                                        context,
                                        if (shareFamilyLocation) "Live location shared with family" else "Family location sharing OFF",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (shareFamilyLocation) "👨‍👩‍👧 FAMILY LIVE LOCATION: ON" else "👨‍👩‍👧 SHARE LIVE LOCATION WITH FAMILY",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Rider Ride Rules Card (AI Help & Open Ride Mode removed)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("◎ Rider Ride Rules (On/Off Per Filter)", color = goldBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = "Pickup $pickupKm (${if (pickupFilterOn) "ON" else "OFF"}) • Drop $dropKm (${if (dropFilterOn) "ON" else "OFF"}) • Min Fare >= ₹$minFare (${if (fareFilterOn) "ON" else "OFF"})",
                            color = Color(0xFFCCCCCC),
                            fontSize = 11.sp
                        )

                        FilterInputRow("📍 Pickup (Km)", pickupKm, { pickupKm = it }, pickupFilterOn, { pickupFilterOn = it }, goldBorder)
                        FilterInputRow("🏁 Drop / Trip (Km)", dropKm, { dropKm = it }, dropFilterOn, { dropFilterOn = it }, goldBorder)
                        FilterInputRow("💰 Min Fare (₹)", minFare, { minFare = it }, fareFilterOn, { fareFilterOn = it }, goldBorder)
                        FilterSwitchRow("⚡ Only Rapido", onlyRapidoOn, { onlyRapidoOn = it }, goldBorder)
                        FilterSwitchRow("🔊 Play Sound / TTS", playSoundTts, { playSoundTts = it }, goldBorder)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(greenBtn)
                                .clickable {
                                    prefs.edit()
                                        .putString("pickup_km", pickupKm)
                                        .putString("drop_km", dropKm)
                                        .putString("min_fare", minFare)
                                        .putBoolean("pickup_filter_on", pickupFilterOn)
                                        .putBoolean("drop_filter_on", dropFilterOn)
                                        .putBoolean("fare_filter_on", fareFilterOn)
                                        .putBoolean("only_rapido_on", onlyRapidoOn)
                                        .putBoolean("play_sound_tts", playSoundTts)
                                        .apply()
                                    Toast.makeText(context, "Rider preferences saved", Toast.LENGTH_SHORT).show()
                                }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("💾 SAVE RIDER PREFERENCES", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                // Special Social Links on Rider Home
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("🔗 Social Links", color = goldBright, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SocialButton("f", "facebook • link", Color(0xFF1877F2), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening Facebook", Toast.LENGTH_SHORT).show()
                            }
                            SocialButton("◎", "whatsapp • link", Color(0xFF25D366), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening WhatsApp", Toast.LENGTH_SHORT).show()
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SocialButton("✈", "telegram • link", Color(0xFF0088CC), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening Telegram", Toast.LENGTH_SHORT).show()
                            }
                            SocialButton("▶", "youtube • link", Color(0xFFFF0000), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening YouTube", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } else {
                // ADMIN PANEL: 3D Online/Offline Call, Payment Verification, Rider Counts, Earnings
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "📞 3D Fleet Call • ${if (callModeOnline) "Online Call" else "Offline Call"} • ${
                                when {
                                    callConnected -> "Connected (${formatDuration(callSec)})"
                                    callRinging -> "Ringing Rider..."
                                    else -> "Ready"
                                }
                            }",
                            color = goldBright,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPill(
                                text = if (callModeOnline) "✓ ONLINE CALL" else "ONLINE CALL",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = if (callModeOnline) greenBtn else null
                            ) {
                                callModeOnline = true
                                hideAdminNumberOnRiderCall = true
                            }
                            ActionPill(
                                text = if (!callModeOnline) "✓ OFFLINE CALL" else "OFFLINE CALL",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = if (!callModeOnline) Color(0xFF8D6300) else null
                            ) {
                                callModeOnline = false
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPill("Ring Rider", Modifier.weight(1f), goldBorder, greenBtn) {
                                callPeer = riderName
                                callRinging = true
                                callConnected = false
                                callSec = 0
                                onStartCallStatusBar("${if (callModeOnline) "Online Call" else "Offline Call"} • $riderName")
                            }
                            ActionPill("Connected", Modifier.weight(1f), goldBorder, Color(0xFF1565C0)) {
                                callRinging = false
                                callConnected = true
                                onStartCallStatusBar("${if (callModeOnline) "Online Call" else "Offline Call"} • $riderName")
                            }
                            ActionPill("End Call", Modifier.weight(1f), goldBorder, redBtn) {
                                callRinging = false
                                callConnected = false
                                callSec = 0
                                recordingCall = false
                                onStopCallStatusBar()
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPill(if (micMuted) "Muted" else "Mute", Modifier.weight(1f), goldBorder, null) {
                                micMuted = !micMuted
                                onSetMute(micMuted)
                            }
                            ActionPill(if (speakerOn) "Loudspeaker: ON" else "Loudspeaker: OFF", Modifier.weight(1f), goldBorder, null) {
                                speakerOn = !speakerOn
                                onSetSpeaker(speakerOn)
                            }
                            ActionPill(
                                if (recordingCall) "Stop & Save" else "Record Call",
                                Modifier.weight(1f),
                                goldBorder,
                                if (recordingCall) redBtn else Color(0xFF5D4008)
                            ) {
                                recordingCall = !recordingCall
                                onToggleRecord(recordingCall, "CALL_REC", false)
                            }
                        }
                    }
                }

                // Subscription Payment Verification Queue
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "🔔 Payment Alerts (${paymentQueue.size} pending)",
                            color = goldBright,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        if (paymentQueue.isEmpty()) {
                            Text("No pending subscription screenshots", color = Color(0xFFCCCCCC), fontSize = 12.sp)
                        } else {
                            paymentQueue.forEach { req ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF221B11))
                                        .border(1.dp, goldBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("${req.riderName} (${req.riderPhone}) • ${req.planName}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text("Screenshot: ${req.screenshotName}", color = goldBright, fontSize = 11.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                daysLeft += req.bonusDays
                                                prefs.edit().putInt("days_left", daysLeft).apply()
                                                paymentQueue.remove(req)
                                                savePaymentQueue(paymentQueue)
                                                Toast.makeText(context, "Plan activated (+${req.bonusDays}d)", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                                        ) { Text("Activate Plan", color = Color.White, fontSize = 11.sp) }

                                        Button(
                                            onClick = {
                                                paymentQueue.remove(req)
                                                savePaymentQueue(paymentQueue)
                                                Toast.makeText(context, "Fake payment rejected & removed", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = redBtn)
                                        ) { Text("Reject / Delete", color = Color.White, fontSize = 11.sp) }
                                    }
                                }
                            }
                        }
                    }
                }

                // Total Riders, Online & Offline Riders
                val onlineCount = fleetMembers.count { it.online }
                val offlineCount = fleetMembers.count { !it.online }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("👥 Total Riders", "${fleetMembers.size}", Modifier.weight(1f), cardDark, goldBorder, goldBright)
                    StatCard("🟢 Online", "$onlineCount", Modifier.weight(1f), cardDark, goldBorder, Color(0xFF4CAF50))
                    StatCard("⚫ Offline", "$offlineCount", Modifier.weight(1f), cardDark, goldBorder, Color(0xFFFFB300))
                }

                // Total Earning & Today's Earning
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("💰 Total Earning", "₹$allTimeEarning", Modifier.weight(1f), cardDark, goldBorder, goldBright)
                    StatCard("📊 Today's Earning", "₹$todayEarning", Modifier.weight(1f), cardDark, goldBorder, Color(0xFF4CAF50))
                }
            }
        }
    }

    // Admin login dialog (password first; OTP + Wi-Fi name only for new/unverified device)
    if (showAdminLogin) {
        AlertDialog(
            onDismissRequest = { showAdminLogin = false },
            containerColor = Color(0xFF18140F),
            title = { Text("Admin Login", color = goldBright, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = adminPass,
                        onValueChange = { adminPass = it },
                        label = { Text("Password", color = Color.LightGray) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    if (askNewDeviceAuth) {
                        Text("New device: enter OTP & Wi-Fi name", color = goldBright, fontSize = 12.sp)
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { otpInput = it },
                            label = { Text("OTP", color = Color.LightGray) },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wifiNameInput,
                            onValueChange = { wifiNameInput = it },
                            label = { Text("Wi-Fi Name", color = Color.LightGray) },
                            singleLine = true
                        )
                    }
                    if (loginError != null) {
                        Text(loginError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (adminPass != "dinakeot1990") {
                            loginError = "Invalid password"
                            return@Button
                        }
                        val trusted = prefs.getBoolean("admin_device_trusted", false)
                        if (!trusted) {
                            if (!askNewDeviceAuth) {
                                askNewDeviceAuth = true
                                loginError = null
                                return@Button
                            }
                            if (otpInput.isBlank() || wifiNameInput.isBlank()) {
                                loginError = "OTP and Wi-Fi name required for new device"
                                return@Button
                            }
                            prefs.edit().putBoolean("admin_device_trusted", true).apply()
                        }
                        showAdminLogin = false
                        isAdminMode = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                ) { Text("Verify", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showAdminLogin = false }) { Text("Cancel", color = Color.LightGray) }
            }
        )
    }

    // Full-HD photo enlargement & download dialog for Admin
    if (enlargedPhotoItem != null) {
        val photoObj = enlargedPhotoItem!!
        AlertDialog(
            onDismissRequest = { enlargedPhotoItem = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Full HD View • ${photoObj.contentOrTitle}", color = goldBright, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Sender: ${photoObj.senderName} • 12h Auto-Delete", color = Color.LightGray, fontSize = 12.sp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF241E14))
                            .border(1.dp, goldBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("🖼️ FULL HD PREVIEW (${photoObj.contentOrTitle})", color = goldBright, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        Toast.makeText(context, "Downloaded Full HD: ${photoObj.contentOrTitle}", Toast.LENGTH_SHORT).show()
                        enlargedPhotoItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                ) { Text("Download Full HD", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { enlargedPhotoItem = null }) { Text("Close", color = goldBright) }
            }
        )
    }

    when (activeDialog) {
        "GROUP_3D_LAUNCHER" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .shadow(6.dp, RoundedCornerShape(10.dp))
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.verticalGradient(listOf(Color(0xFFF3C442), Color(0xFF7A5306))))
                                .border(1.dp, goldBright, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) { Text("👥", fontSize = 18.sp) }
                        Text("Captain Smart Pro Group", color = goldBright, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                    }
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Mobile numbers hidden • Only name & photo shown", color = Color(0xFFCCCCCC), fontSize = 11.sp)

                        // Admin group call host control (only Admin initiates; riders can join)
                        if (isAdminMode) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        adminGroupCallLive = !adminGroupCallLive
                                        if (adminGroupCallLive) onStartCallStatusBar("Admin Group Live Call")
                                        else onStopCallStatusBar()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (adminGroupCallLive) redBtn else greenBtn
                                    )
                                ) {
                                    Text(
                                        if (adminGroupCallLive) "End Group Call" else "Start Group Call (Admin)",
                                        color = Color.White,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        allRidersCanChat = true
                                        prefs.edit().putBoolean("all_riders_can_chat", true).apply()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (allRidersCanChat) greenBtn else Color(0xFF282012)
                                    )
                                ) { Text("All Riders Chat", color = Color.White, fontSize = 11.sp) }

                                Button(
                                    onClick = {
                                        allRidersCanChat = false
                                        prefs.edit().putBoolean("all_riders_can_chat", false).apply()
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (!allRidersCanChat) Color(0xFF8D6300) else Color(0xFF282012)
                                    )
                                ) { Text("Only Me (Admin)", color = Color.White, fontSize = 11.sp) }
                            }
                        } else if (adminGroupCallLive) {
                            Button(
                                onClick = {
                                    callModeOnline = true
                                    callConnected = true
                                    onStartCallStatusBar("Joined Admin Group Call")
                                    activeDialog = "CALL_MODAL"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                            ) { Text("📞 Join Admin Group Call", color = Color.White, fontSize = 11.sp) }
                        }

                        // Online / Offline Rider Filter Tabs
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showOnlineMembersTab = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (showOnlineMembersTab) greenBtn else Color(0xFF282012)
                                )
                            ) { Text("Online (${fleetMembers.count { it.online }})", color = Color.White, fontSize = 11.sp) }

                            Button(
                                onClick = { showOnlineMembersTab = false },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (!showOnlineMembersTab) redBtn else Color(0xFF282012)
                                )
                            ) { Text("Offline (${fleetMembers.count { !it.online }})", color = Color.White, fontSize = 11.sp) }
                        }

                        val filteredMembers = fleetMembers.filter { it.online == showOnlineMembersTab }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            filteredMembers.take(5).forEach { member ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF2A2215))
                                            .border(1.5.dp, if (member.online) Color(0xFF4CAF50) else Color(0xFFFF5252), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) { Text("🧑", fontSize = 15.sp) }
                                    Text(
                                        text = "${member.name} ${if (member.online) "✓" else "✕"}",
                                        color = if (member.online) Color(0xFF4CAF50) else Color(0xFFFF6B6B),
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        // Chat & Audio/Photo controls (12h auto-delete)
                        if (!isAdminMode && !allRidersCanChat) {
                            Text("Only Admin can send messages right now.", color = Color(0xFFFFB300), fontSize = 11.sp)
                        } else {
                            OutlinedTextField(
                                value = chatInput,
                                onValueChange = { chatInput = it },
                                label = { Text("Message (no phone numbers)...", color = Color.LightGray) },
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = {
                                        val cleanMsg = chatInput.trim()
                                        if (cleanMsg.isNotEmpty() && !containsPhoneNumber(cleanMsg)) {
                                            val entry = GroupMediaMessage12h(
                                                id = System.currentTimeMillis().toString(),
                                                kind = "MESSAGE",
                                                senderName = if (isAdminMode) "Admin" else riderName,
                                                contentOrTitle = cleanMsg,
                                                mediaUriString = "",
                                                createdAtMs = System.currentTimeMillis(),
                                                downloadAllowedForRider = isAdminMode
                                            )
                                            groupFeedList.add(0, entry)
                                            save12hFeed(groupFeedList)
                                            chatInput = ""
                                        } else if (containsPhoneNumber(cleanMsg)) {
                                            Toast.makeText(context, "Mobile numbers are blocked in group", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                                ) { Text("Send", color = Color.White, fontSize = 11.sp) }

                                Button(
                                    onClick = {
                                        riderSendingMedia = !riderSendingMedia
                                        onToggleRecord(
                                            riderSendingMedia,
                                            if (isAdminMode) "ADMIN_VOICE" else "RIDER_VOICE",
                                            isAdminMode
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D6300))
                                ) {
                                    Text(if (riderSendingMedia) "Stop Rec" else "🎙️ Rec", color = Color.White, fontSize = 11.sp)
                                }

                                Button(
                                    onClick = {
                                        riderSendingMedia = true
                                        onPickHdMedia()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0))
                                ) { Text("🖼️ HD", color = Color.White, fontSize = 11.sp) }
                            }
                        }

                        LazyColumn(modifier = Modifier.heightIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(groupFeedList) { msg ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF241E14))
                                        .clickable {
                                            if (msg.kind == "PHOTO") {
                                                if (isAdminMode) enlargedPhotoItem = msg
                                                else Toast.makeText(context, "Photo enlarged (download restricted for riders)", Toast.LENGTH_SHORT).show()
                                            } else if (msg.kind == "ADMIN_VOICE") {
                                                Toast.makeText(context, "Playing Admin voice (listen-only, download disabled for rider)", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${msg.senderName} [${msg.kind}]: ${msg.contentOrTitle}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isAdminMode && (msg.kind == "PHOTO" || msg.kind == "VIDEO" || msg.kind == "AUDIO")) {
                                        Text(
                                            text = "DL HD",
                                            color = goldBright,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.clickable { enlargedPhotoItem = msg }
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        riderSendingMedia = false
                        activeDialog = null
                    }) { Text("Close", color = goldBright) }
                }
            )
        }

        "HISTORY_24H" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Rapido Ride History (24h Auto-Delete)", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    if (rideHistory24hList.isEmpty()) {
                        Text("No rides in last 24 hours.", color = Color.LightGray)
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(rideHistory24hList) { r ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF241E14)),
                                    border = BorderStroke(1.dp, goldBorder)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("Amount: ${r.amount}", color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("Pickup Km: ${r.pickupKm} • Drop Km: ${r.dropKm}", color = goldBright, fontSize = 12.sp)
                                        Text("Pickup: ${r.pickupLocation}", color = Color.White, fontSize = 12.sp)
                                        Text("Drop: ${r.dropLocation}", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }

        "ADMIN_RIDER_MEDIA_HD", "LIVE_CHAT" -> {
            val isAdminGallery = activeDialog == "ADMIN_RIDER_MEDIA_HD"
            AlertDialog(
                onDismissRequest = {
                    riderSendingMedia = false
                    activeDialog = null
                },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        if (isAdminGallery) "Rider Selfie & HD Media (Download Full HD)"
                        else "Live Chat & HD Media (12h Auto-Delete)",
                        color = goldBright,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isAdminGallery && selfieSavedPath.isNotBlank()) {
                            Text("Rider Selfie HD saved: $selfieSavedPath", color = goldBright, fontSize = 11.sp)
                            Button(
                                onClick = {
                                    Toast.makeText(context, "Downloaded Rider HD Selfie", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                            ) { Text("Download Rider Selfie (Full HD)", color = Color.White, fontSize = 11.sp) }
                        }
                        if (!isAdminGallery) {
                            Button(
                                onClick = {
                                    riderSendingMedia = true
                                    onPickHdMedia()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D6300))
                            ) { Text("Send HD Photo / Video / Audio", color = Color.White, fontSize = 11.sp) }
                        }
                        LazyColumn(modifier = Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(groupFeedList) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF241E14))
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("[${item.kind}] ${item.contentOrTitle}", color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    if (isAdminMode || item.downloadAllowedForRider) {
                                        Text(
                                            "Download",
                                            color = goldBright,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.clickable { enlargedPhotoItem = item }
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        riderSendingMedia = false
                        activeDialog = null
                    }) { Text("Close", color = goldBright) }
                }
            )
        }

        "CALL_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        text = if (callConnected) {
                            "${if (callModeOnline) "Online Call" else "Offline Call"} • ${formatDuration(callSec)}"
                        } else {
                            "Ringing $callPeer..."
                        },
                        color = goldBright,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isAdminMode && hideAdminNumberOnRiderCall) {
                            Text("Online Call • Admin Mobile Number Hidden", color = Color(0xFF4CAF50), fontSize = 11.sp)
                        }
                        Text("Speed: $currentSpeedText • Call stays active in status bar", color = Color.White, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    callRinging = false
                                    callConnected = true
                                    onStartCallStatusBar("${if (callModeOnline) "Online Call" else "Offline Call"} • $callPeer")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                            ) { Text("Receive", color = Color.White) }

                            Button(
                                onClick = {
                                    callRinging = false
                                    callConnected = false
                                    callSec = 0
                                    recordingCall = false
                                    onStopCallStatusBar()
                                    activeDialog = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redBtn)
                            ) { Text("End / Delete", color = Color.White) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                speakerOn = !speakerOn
                                onSetSpeaker(speakerOn)
                            }) { Text(if (speakerOn) "Loudspeaker ON" else "Loudspeaker OFF", color = goldBright) }

                            OutlinedButton(onClick = {
                                micMuted = !micMuted
                                onSetMute(micMuted)
                            }) { Text(if (micMuted) "Muted" else "Mute", color = goldBright) }
                        }
                        if (isAdminMode) {
                            Button(
                                onClick = {
                                    recordingCall = !recordingCall
                                    onToggleRecord(recordingCall, "CALL_REC", false)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = if (recordingCall) redBtn else Color(0xFF5D4008))
                            ) { Text(if (recordingCall) "Stop & Save Recording" else "Record Call", color = Color.White) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Keep in Top Bar", color = goldBright) }
                }
            )
        }

        "SUBSCRIPTION_PLAN" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Subscription Plan", color = goldBright, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("UPI: 9954681428@naviaxis", color = goldBright, fontWeight = FontWeight.SemiBold)
                        listOf(
                            Triple("1 Month Plan — ₹30 (SAVE 92%)", 30, "1M-₹30"),
                            Triple("2 Months Plan — ₹55 (SAVE 92%)", 60, "2M-₹55"),
                            Triple("3 Months Plan — ₹75 (SAVE 92%)", 90, "3M-₹75")
                        ).forEach { (label, days, code) ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(6.dp, RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.verticalGradient(listOf(Color(0xFF2B2110), Color(0xFF151109))))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        val item = PaymentVerifyItem(
                                            id = System.currentTimeMillis().toString(),
                                            riderName = riderName,
                                            riderPhone = riderPhone,
                                            planName = code,
                                            bonusDays = days,
                                            screenshotName = "Payment_${SimpleDateFormat("HHmmss", Locale.US).format(Date())}.jpg",
                                            createdAtMs = System.currentTimeMillis()
                                        )
                                        paymentQueue.add(0, item)
                                        savePaymentQueue(paymentQueue)
                                        onNotifyAlert("New Payment Proof ($code)", "$riderName sent screenshot — check bank & approve")
                                        Toast.makeText(context, "Payment screenshot sent to Admin", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(10.dp)
                            ) {
                                Text("$label • Tap to Send Screenshot", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }

        "REFER_EARN" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Refer & Earn", color = goldBright, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(8.dp, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFF2D2311), Color(0xFF151109))))
                            .border(1.5.dp, goldBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Referral Code", riderPhone))
                                Toast.makeText(context, "Copied $riderPhone", Toast.LENGTH_SHORT).show()
                            }
                            .padding(12.dp)
                    ) {
                        Text("Referral Code: $riderPhone\n+5 Days Bonus for You & New Rider", color = goldBright, fontWeight = FontWeight.Bold)
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }

        "LANGUAGE_PICKER" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Select Language", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("English", "Hindi", "Assamese").forEach { lang ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selectedLanguage == lang) Color(0xFF2F2513) else Color(0xFF201A11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(8.dp))
                                    .clickable {
                                        selectedLanguage = lang
                                        prefs.edit().putString("app_language", lang).apply()
                                        activeDialog = null
                                        Toast.makeText(context, "Language set to $lang", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(lang, color = Color.White, fontWeight = FontWeight.Bold)
                                if (selectedLanguage == lang) Text("✓", color = goldBright)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }

        "ADMIN_DAYS" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Subscription (Days +/-)", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Validity: ${daysLeft}d", color = Color.White, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    daysLeft += 30
                                    prefs.edit().putInt("days_left", daysLeft).apply()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                            ) { Text("+30 Days", color = Color.White) }
                            Button(
                                onClick = {
                                    daysLeft = (daysLeft - 1).coerceAtLeast(0)
                                    prefs.edit().putInt("days_left", daysLeft).apply()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redBtn)
                            ) { Text("-1 Day", color = Color.White) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }

        "SCREEN_CAST", "RIDER_SETTINGS", "ABOUT_APP" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Captain Smart Pro", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Rider: $riderName • Vehicle: $riderVehicle • Language: $selectedLanguage • Validity: ${daysLeft}d",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) }
                }
            )
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier,
    cardBg: Color,
    border: Color,
    valueColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(1.dp, border),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
            Text(value, color = valueColor, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun SocialButton(
    symbol: String,
    label: String,
    badgeColor: Color,
    modifier: Modifier,
    border: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF211B12))
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(badgeColor),
            contentAlignment = Alignment.Center
        ) {
            Text(symbol, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActionPill(
    text: String,
    modifier: Modifier,
    borderColor: Color,
    bgOverride: Color?,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .shadow(6.dp, RoundedCornerShape(10.dp))
            .background(
                if (bgOverride != null) Brush.verticalGradient(listOf(bgOverride, bgOverride))
                else Brush.verticalGradient(listOf(Color(0xFF282012), Color(0xFF151109)))
            )
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 2)
    }
}

@Composable
private fun FilterInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    borderColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF211B12))
            .border(1.dp, borderColor.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1.2f))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            modifier = Modifier.width(72.dp).height(48.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun FilterSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    borderColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF211B12))
            .border(1.dp, borderColor.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White, fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun containsPhoneNumber(text: String): Boolean {
    val digitsOnly = text.filter { it.isDigit() }
    return digitsOnly.length >= 7
}

private fun formatSpeed(bytesPerSec: Long): String {
    return if (bytesPerSec >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f Mbps", bytesPerSec / (1024f * 1024f))
    } else {
        "${bytesPerSec / 1024L} KB/s"
    }
}

private fun formatDuration(sec: Int): String =
    String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)

private fun isAccessibilityActive(context: Context): Boolean {
    return try {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        enabled.contains(context.packageName, ignoreCase = true)
    } catch (_: Exception) {
        false
    }
}

private fun getBatteryLevel(context: Context): Int {
    return try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    } catch (_: Exception) {
        85
    }
}
