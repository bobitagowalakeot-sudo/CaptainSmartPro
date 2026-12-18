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
    val kind: String,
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
    val online: Boolean
)

class MainActivity : ComponentActivity() {

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("captain_smart_pro_master_v5", Context.MODE_PRIVATE)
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
                sendAlertNotification("New HD $kind in Group", "$sender sent${item.contentOrTitle}")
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
            "${it.id}|${it.kind}\vert{}${it.senderName}|${it.contentOrTitle}\vert{}${it.mediaUriString}|${it.createdAtMs}\vert{}${if (it.downloadAllowedForRider) "1" else "0"}"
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
            "${it.id}|${it.pickupKm}\vert{}${it.dropKm}|${it.pickupLocation}\vert{}${it.dropLocation}|${it.amount}\vert{}${it.timestampMs}"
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
                    createdAtMs = p[6].toLongOrNull() ?: System.currentTi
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

    var isAdminMode by remember { mutableStateOf(false) }
    var showAdminLogin by remember { mutableStateOf(false) }
    var adminPass by remember { mutableStateOf("") }
    var askNewDeviceAuth by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var wifiNameInput by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }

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

    val fleetMembers = remember {
        mutableStateListOf(
            FleetRiderMember("1", "Rahul Roy", "Bike", true),
            FleetRiderMember("2", "sarathy", "Scooty", true),
            FleetRiderMember("3", "Bikash", "Bike", false),
            FleetRiderMember("4", "Dev", "Auto", true),
            FleetRiderMember("5", "Amit", "Bike", false),
            FleetRiderMember("6", "Joy", "Scooty", true)
        )
    }
    var showOnlineMembersTab by remember { mutableStateOf(true) }
    var allRidersCanChat by remember { mutableStateOf(prefs.getBoolean("all_riders_can_chat", true)) }
    var adminGroupCallLive by remember { mutableStateOf(false) }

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

    var selectedLanguage by remember {
        mutableStateOf(prefs.getString("app_language", "English") ?: "English")
    }

    var showVideoAd by remember { mutableStateOf(true) }
    var adAudioOn by remember { mutableStateOf(true) }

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

    var currentSpeedText by remember { mutableStateOf("0 KB/s") }
    var riderSendingMedia by remember { mutableStateOf(false) }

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
                                    loginError = null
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
            