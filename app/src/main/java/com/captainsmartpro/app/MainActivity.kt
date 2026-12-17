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
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RapidoRideEntry(
    val id: String,
    val pickupKm: String,
    val dropKm: String,
    val pickupLocation: String,
    val dropLocation: String,
    val amount: String,
    val timestampMs: Long
)

data class HdMediaEntry(
    val id: String,
    val mediaType: String, // PHOTO, VIDEO, AUDIO, MESSAGE
    val senderName: String,
    val titleOrMessage: String,
    val uriString: String,
    val createdAtMs: Long
)

data class SubscriptionPaymentEntry(
    val id: String,
    val riderName: String,
    val riderPhone: String,
    val planTitle: String,
    val daysToAdd: Int,
    val screenshotRef: String,
    val createdAtMs: Long
)

class MainActivity : ComponentActivity() {

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("captain_smart_pro_final_prefs", Context.MODE_PRIVATE)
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
        createNotificationChannels()
        purgeExpired12HourItems()

        val mediaList = mutableStateListOf<HdMediaEntry>().apply {
            addAll(loadValidMedia())
        }
        val rideHistoryList = mutableStateListOf<RapidoRideEntry>().apply {
            addAll(loadValidRideHistory())
        }
        val paymentList = mutableStateListOf<SubscriptionPaymentEntry>().apply {
            addAll(loadPaymentRequests())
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
                val rider = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
                val stamp = SimpleDateFormat("HHmmss", Locale.US).format(Date())
                val entry = HdMediaEntry(
                    id = System.currentTimeMillis().toString(),
                    mediaType = kind,
                    senderName = rider,
                    titleOrMessage = "HD_${kind}_$stamp",
                    uriString = uri.toString(),
                    createdAtMs = System.currentTimeMillis()
                )
                mediaList.add(0, entry)
                saveMediaList(mediaList)
                postAlertNotification("New HD $kind from $rider", entry.titleOrMessage)
                Toast.makeText(this, "HD $kind added (12h auto-delete)", Toast.LENGTH_SHORT).show()
            }
        }

        setContent {
            CaptainSmartProScreen(
                prefs = prefs,
                mediaList = mediaList,
                rideHistoryList = rideHistoryList,
                paymentList = paymentList,
                onRequestPermissions = { requestAllPermissions() },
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
                onStartCallTopBar = { peer, isAdmin ->
                    showCallNotification(peer, isAdmin)
                },
                onStopCallTopBar = {
                    stopRecorderSilent()
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(4001)
                },
                onToggleRecording = { startRec ->
                    if (startRec) startRecordingToGallery()
                    else stopRecordingAndSaveGallery(mediaList)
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
                onPurge12h = {
                    purgeExpired12HourItems()
                    mediaList.clear()
                    mediaList.addAll(loadValidMedia())
                    rideHistoryList.clear()
                    rideHistoryList.addAll(loadValidRideHistory())
                },
                onPostAlert = { title, body ->
                    postAlertNotification(title, body)
                }
            )
        }
    }

    private fun requestAllPermissions() {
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

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val callCh = NotificationChannel(
                "csp_ongoing_call",
                "Captain Smart Pro Call",
                NotificationManager.IMPORTANCE_HIGH
            )
            val alertCh = NotificationChannel(
                "csp_alerts",
                "Captain Smart Pro Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(callCh)
            nm.createNotificationChannel(alertCh)
        }
    }

    private fun showCallNotification(peer: String, isAdmin: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            4001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, "csp_ongoing_call")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(if (isAdmin) "Live Call • $peer" else "Admin Live Call Active")
            .setContentText("Ongoing call • Tap to return to Captain Smart Pro")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(4001, notif)
    }

    private fun postAlertNotification(title: String, message: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            (System.currentTimeMillis() % 80000 + 1000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, "csp_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify((System.currentTimeMillis() % 8000 + 4100).toInt(), notif)
    }

    private fun startRecordingToGallery() {
        try {
            stopRecorderSilent()
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CaptainSmartPro"
            )
            if (!dir.exists()) dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "CSP_Call_$stamp.m4a")
            activeRecordingFile = file

            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            mediaRecorder = rec
            Toast.makeText(this, "Call recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Recorder error: ${e.message}", Toast.LENGTH_SHORT).show()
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

    private fun stopRecordingAndSaveGallery(mediaList: MutableList<HdMediaEntry>) {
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
                    val rider = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
                    val item = HdMediaEntry(
                        id = System.currentTimeMillis().toString(),
                        mediaType = "AUDIO",
                        senderName = rider,
                        titleOrMessage = file.name,
                        uriString = uri.toString(),
                        createdAtMs = System.currentTimeMillis()
                    )
                    mediaList.add(0, item)
                    saveMediaList(mediaList)
                }
                Toast.makeText(this, "Recording saved to gallery", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Saved locally", Toast.LENGTH_SHORT).show()
            }
        }
        activeRecordingFile = null
    }

    private fun purgeExpired12HourItems() {
        val twelveHours = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHours
        saveMediaList(loadValidMedia().filter { it.createdAtMs >= cutoff })
        saveRideHistory(loadValidRideHistory().filter { it.timestampMs >= cutoff })
    }

    private fun loadValidMedia(): List<HdMediaEntry> {
        val twelveHours = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHours
        val raw = prefs.getString("hd_media_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { row ->
            val p = row.split("|")
            if (p.size >= 6) {
                val ts = p[5].toLongOrNull() ?: 0L
                if (ts >= cutoff) HdMediaEntry(p[0], p[1], p[2], p[3], p[4], ts) else null
            } else null
        }
    }

    private fun saveMediaList(list: List<HdMediaEntry>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.mediaType}|${it.senderName}|${it.titleOrMessage}|${it.uriString}|${it.createdAtMs}"
        }
        prefs.edit().putString("hd_media_list", encoded).apply()
    }

    private fun loadValidRideHistory(): List<RapidoRideEntry> {
        val twelveHours = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHours
        val raw = prefs.getString("rapido_rides_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { row ->
            val p = row.split("|")
            if (p.size >= 7) {
                val ts = p[6].toLongOrNull() ?: 0L
                if (ts >= cutoff) {
                    RapidoRideEntry(p[0], p[1], p[2], p[3], p[4], p[5], ts)
                } else null
            } else null
        }
    }

    private fun saveRideHistory(list: List<RapidoRideEntry>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.pickupKm}|${it.dropKm}|${it.pickupLocation}|${it.dropLocation}|${it.amount}|${it.timestampMs}"
        }
        prefs.edit().putString("rapido_rides_list", encoded).apply()
    }

    private fun loadPaymentRequests(): List<SubscriptionPaymentEntry> {
        val raw = prefs.getString("sub_payments_list", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { row ->
            val p = row.split("|")
            if (p.size >= 7) {
                SubscriptionPaymentEntry(
                    id = p[0],
                    riderName = p[1],
                    riderPhone = p[2],
                    planTitle = p[3],
                    daysToAdd = p[4].toIntOrNull() ?: 30,
                    screenshotRef = p[5],
                    createdAtMs = p[6].toLongOrNull() ?: System.currentTimeMillis()
                )
            } else null
        }
    }

    private fun savePaymentRequests(list: List<SubscriptionPaymentEntry>) {
        val encoded = list.joinToString(";;") {
            "${it.id}|${it.riderName}|${it.riderPhone}|${it.planTitle}|${it.daysToAdd}|${it.screenshotRef}|${it.createdAtMs}"
        }
        prefs.edit().putString("sub_payments_list", encoded).apply()
    }
}

@Composable
private fun CaptainSmartProScreen(
    prefs: SharedPreferences,
    mediaList: MutableList<HdMediaEntry>,
    rideHistoryList: MutableList<RapidoRideEntry>,
    paymentList: MutableList<SubscriptionPaymentEntry>,
    onRequestPermissions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    onPickHdMedia: () -> Unit,
    onStartCallTopBar: (String, Boolean) -> Unit,
    onStopCallTopBar: () -> Unit,
    onToggleRecording: (Boolean) -> Unit,
    onSetSpeaker: (Boolean) -> Unit,
    onSetMute: (Boolean) -> Unit,
    onPurge12h: () -> Unit,
    onPostAlert: (String, String) -> Unit
) {
    val context = LocalContext.current

    // Admin login: password first; OTP + Wi-Fi name only if device is not yet trusted
    var isAdminMode by remember { mutableStateOf(false) }
    var showAdminLogin by remember { mutableStateOf(false) }
    var adminPassword by remember { mutableStateOf("") }
    var needNewDeviceAuth by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var wifiInput by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }

    // Mandatory front-camera selfie check for new account registration
    var accountReady by remember { mutableStateOf(prefs.getBoolean("account_ready", true)) }
    var regName by remember { mutableStateOf("") }
    var regPhone by remember { mutableStateOf("") }
    var regVehicle by remember { mutableStateOf("Bike") }
    var selfieOk by remember { mutableStateOf(false) }
    var regError by remember { mutableStateOf<String?>(null) }

    val riderName = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"
    val riderPhone = prefs.getString("rider_phone", "9954681428") ?: "9954681428"
    val riderVehicle = prefs.getString("rider_vehicle", "Bike") ?: "Bike"
    var daysLeft by remember { mutableIntStateOf(prefs.getInt("days_left", 26678)) }
    val totalRidesAccepted by remember { mutableIntStateOf(prefs.getInt("total_rides_accepted", 4807)) }
    val todayRidesAccepted by remember { mutableIntStateOf(prefs.getInt("today_rides_accepted", 12)) }
    val totalEarning by remember { mutableIntStateOf(prefs.getInt("total_earning", 1060)) }
    val todayEarning by remember { mutableIntStateOf(prefs.getInt("today_earning", 840)) }

    // Admin fleet metrics
    val totalRiders by remember { mutableIntStateOf(prefs.getInt("total_riders", 149)) }
    val onlineRiders by remember { mutableIntStateOf(prefs.getInt("online_riders", 0)) }
    val offlineRiders = (totalRiders - onlineRiders).coerceAtLeast(0)

    // Rapido rules (AI Help & Open Ride Mode removed)
    var rapidoAutoAccept by remember { mutableStateOf(prefs.getBoolean("rapido_auto_accept", false)) }
    var shareLiveLoc by remember { mutableStateOf(prefs.getBoolean("share_live_loc", false)) }
    var parcelActive by remember { mutableStateOf(prefs.getBoolean("parcel_active", false)) }

    var pickupKm by remember { mutableStateOf(prefs.getString("pickup_km", "1.0") ?: "1.0") }
    var dropKm by remember { mutableStateOf(prefs.getString("drop_km", "4.0") ?: "4.0") }
    var minFare by remember { mutableStateOf(prefs.getString("min_fare", "100") ?: "100") }

    var pickupOn by remember { mutableStateOf(prefs.getBoolean("pickup_on", false)) }
    var dropOn by remember { mutableStateOf(prefs.getBoolean("drop_on", false)) }
    var fareOn by remember { mutableStateOf(prefs.getBoolean("fare_on", true)) }
    var onlyRapido by remember { mutableStateOf(prefs.getBoolean("only_rapido", true)) }
    var soundTts by remember { mutableStateOf(prefs.getBoolean("sound_tts", true)) }

    // Language (Default: English; options: English, Hindi, Assamese)
    var language by remember { mutableStateOf(prefs.getString("language", "English") ?: "English") }

    // Small closable promo video ad on rider home page (audio toggle + X close)
    var showPromoAd by remember { mutableStateOf(true) }
    var promoAudioOn by remember { mutableStateOf(true) }

    // Call & recording state
    var ringing by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var speakerOn by remember { mutableStateOf(true) }
    var muteOn by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var callPeerName by remember { mutableStateOf("Rahul Roy") }

    var chatInput by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<String?>(null) }

    val selfieLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            selfieOk = true
            regError = null
            Toast.makeText(context, "Live front-camera selfie captured", Toast.LENGTH_SHORT).show()
        } else {
            selfieOk = false
            regError = "Live front-camera selfie required"
        }
    }

    LaunchedEffect(Unit) {
        onRequestPermissions()
        onPurge12h()
        if (rideHistoryList.isEmpty()) {
            rideHistoryList.add(
                RapidoRideEntry(
                    id = "R-01",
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

    LaunchedEffect(connected) {
        while (connected) {
            delay(1000L)
            callSeconds += 1
        }
    }

    val accOn = checkAccessibility(context)
    val overlayOn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Settings.canDrawOverlays(context)
    } else true
    val batteryPct = readBattery(context)

    val bgColor = Color(0xFF0A0A0C)
    val cardColor = Color(0xFF16130E)
    val goldBorder = Color(0xFFD4A024)
    val goldText = Color(0xFFF3C442)
    val greenColor = Color(0xFF2E7D32)
    val redColor = Color(0xFFC62828)

    if (!accountReady && !isAdminMode) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bgColor)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("New Rider Registration", color = goldText, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            OutlinedTextField(
                value = regName,
                onValueChange = { regName = it },
                label = { Text("Rider Name", color = Color.LightGray) },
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
                onClick = { selfieLauncher.launch(null) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D6300)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (selfieOk) "✓ Live Front Selfie Captured (Retake)" else "📷 Open Live Front Camera Selfie (Required)",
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
                    if (!selfieOk) {
                        regError = "Live front-camera selfie is mandatory"
                        return@Button
                    }
                    prefs.edit()
                        .putString("rider_name", regName.trim())
                        .putString("rider_phone", regPhone.trim())
                        .putString("rider_vehicle", regVehicle.trim().ifBlank { "Bike" })
                        .putBoolean("account_ready", true)
                        .apply()
                    accountReady = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = greenColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Submit & Verify", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    Scaffold(
        containerColor = bgColor,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bgColor)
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
                                    adminPassword = ""
                                    otpInput = ""
                                    wifiInput = ""
                                    needNewDeviceAuth = false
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
                            color = goldText,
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
                        Text(
                            text = "● Admin Online",
                            color = Color(0xFF4CAF50),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (ringing || connected) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (connected) greenColor else Color(0xFFE65100))
                                    .clickable { activeDialog = "CALL_MODAL" }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (connected) "CALL ${formatClock(callSeconds)}" else "RINGING",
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
                                    tint = goldText
                                )
                            }

                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                modifier = Modifier.background(Color(0xFF191612))
                            ) {
                                if (!isAdminMode) {
                                    DropdownMenuItem(
                                        text = { Text("🕒 History (12h Rapido Rides)", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            onPurge12h()
                                            activeDialog = "HISTORY_12H"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📞 Admin Call", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            callPeerName = "Admin"
                                            ringing = true
                                            connected = false
                                            callSeconds = 0
                                            onStartCallTopBar("Admin", false)
                                            activeDialog = "CALL_MODAL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("▶️ Activate Engine", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            rapidoAutoAccept = true
                                            prefs.edit().putBoolean("rapido_auto_accept", true).apply()
                                            Toast.makeText(context, "Rapido Auto-Accept Engine Activated", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🎁 Refer & Earn", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "REFER_EARN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🏷️ Subscription Plan", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SUBSCRIPTION_PLAN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("⚙️ Settings", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SETTINGS_MODAL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🌐 Language ($language)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LANGUAGE_MODAL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("💬 Live Chat (12h HD Media)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LIVE_CHAT"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("ℹ️ About", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ABOUT_MODAL"
                                        }
                                    )
                                } else {
                                    // Admin 3-dot menu (All Riders Message 30m removed; Gallery Photo Download & Screen Cast included)
                                    DropdownMenuItem(
                                        text = { Text("💳 Subscription (Days +/-)", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ADMIN_DAYS_MODAL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🎁 Refer & Earn Settings", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "REFER_EARN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🏷️ Plan Prices, Discounts & UPI", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SUBSCRIPTION_PLAN"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📸 Rider Gallery Photos (Download)", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ADMIN_GALLERY"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("📱 Rider Screen Cast View", color = goldText) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SCREEN_CAST"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("💬 Rider Chat & Voice Listen", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LIVE_CHAT"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("🌐 Language ($language)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LANGUAGE_MODAL"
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
                        color = goldText,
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
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!isAdminMode) {
                // Small closable promo video ad on rider home page (audio ON/OFF + X close)
                if (showPromoAd) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardColor),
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
                                    color = goldText,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = if (promoAudioOn) "Ad Audio: ON" else "Ad Audio: OFF",
                                    color = Color(0xFFCCCCCC),
                                    fontSize = 11.sp
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (promoAudioOn) "🔊 ON" else "🔇 OFF",
                                    color = goldText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF282012))
                                        .clickable { promoAudioOn = !promoAudioOn }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(redColor)
                                        .clickable { showPromoAd = false },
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

                // Today's Rides, Today's Earning & All-Time Rides Accepted
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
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
                            Text("Today's Rides: $todayRidesAccepted", color = goldText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Today's Earning: ₹$todayEarning", color = Color(0xFF4CAF50), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            text = "Total Rides Accepted (All-Time): $totalRidesAccepted • Earning: ₹$totalEarning",
                            color = Color.White,
                            fontSize = 11.sp
                        )
                    }
                }

                // 2 Stat Cards
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardColor),
                        border = BorderStroke(1.dp, goldBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Total Rides Accepted", color = Color.White, fontSize = 11.sp)
                            Text("$totalRidesAccepted", color = goldText, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Today: $todayRidesAccepted", color = Color(0xFFB0B0B0), fontSize = 10.sp)
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardColor),
                        border = BorderStroke(1.dp, goldBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Today's Earning", color = Color.White, fontSize = 11.sp)
                            Text("₹$todayEarning", color = goldText, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("All-Time: ₹$totalEarning", color = Color(0xFFB0B0B0), fontSize = 10.sp)
                        }
                    }
                }

                // Permissions & System Shortcuts
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Acc: ${if (accOn) "ON" else "OFF"} | Ov: ${if (overlayOn) "ON" else "OFF"} | $batteryPct% (No Limit)",
                            color = goldText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillButton("DOWNLOADED APPS", Modifier.weight(1f), goldBorder, null, onOpenAccessibility)
                            PillButton("BATTERY SETTINGS", Modifier.weight(1f), goldBorder, null, onOpenBattery)
                            PillButton("DISPLAY OVER APPS", Modifier.weight(1f), goldBorder, null, onOpenOverlay)
                        }
                    }
                }

                // Rapido Auto-Accept Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("⚡ Rapido", color = goldText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Dibrugarh Fleet Dispatcher ($riderVehicle)", color = Color(0xFFE0E0E0), fontSize = 12.sp)
                                Text(
                                    text = if (rapidoAutoAccept) "● 0.00ms Rapido Auto-Accept Active"
                                    else "❚❚ Standby (Open ⋮ to Activate Engine)",
                                    color = if (rapidoAutoAccept) Color(0xFF4CAF50) else Color(0xFFFFB300),
                                    fontSize = 11.sp
                                )
                                Text("GPS: ${if (shareLiveLoc) "Active" else "Waiting"}", color = Color(0xFFB0B0B0), fontSize = 11.sp)
                            }
                            Switch(
                                checked = rapidoAutoAccept,
                                onCheckedChange = {
                                    rapidoAutoAccept = it
                                    prefs.edit().putBoolean("rapido_auto_accept", it).apply()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = greenColor
                                )
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (shareLiveLoc) greenColor else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        shareLiveLoc = !shareLiveLoc
                                        prefs.edit().putBoolean("share_live_loc", shareLiveLoc).apply()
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
                                    .background(if (parcelActive) greenColor else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        parcelActive = !parcelActive
                                        prefs.edit().putBoolean("parcel_active", parcelActive).apply()
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("📦 PARCEL: ${if (parcelActive) "ON" else "OFF"}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Rider Ride Rules Card (without AI Help and without Open Ride Mode)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("◎ Rider Ride Rules (On/Off Per Filter)", color = goldText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = "Pickup $pickupKm (${if (pickupOn) "ON" else "OFF"}) • Drop $dropKm (${if (dropOn) "ON" else "OFF"}) • Min Fare >= ₹$minFare (${if (fareOn) "ON" else "OFF"})",
                            color = Color(0xFFCCCCCC),
                            fontSize = 11.sp
                        )

                        RuleInputCard("📍 Pickup (Km)", pickupKm, { pickupKm = it }, pickupOn, { pickupOn = it }, goldBorder)
                        RuleInputCard("🏁 Drop / Trip (Km)", dropKm, { dropKm = it }, dropOn, { dropOn = it }, goldBorder)
                        RuleInputCard("💰 Min Fare (₹)", minFare, { minFare = it }, fareOn, { fareOn = it }, goldBorder)
                        RuleToggleCard("⚡ Only Rapido", onlyRapido, { onlyRapido = it }, goldBorder)
                        RuleToggleCard("🔊 Play Sound / TTS", soundTts, { soundTts = it }, goldBorder)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(greenColor)
                                .clickable {
                                    prefs.edit()
                                        .putString("pickup_km", pickupKm)
                                        .putString("drop_km", dropKm)
                                        .putString("min_fare", minFare)
                                        .putBoolean("pickup_on", pickupOn)
                                        .putBoolean("drop_on", dropOn)
                                        .putBoolean("fare_on", fareOn)
                                        .putBoolean("only_rapido", onlyRapido)
                                        .putBoolean("sound_tts", soundTts)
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
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("🔗 Social Links", color = goldText, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SocialChip("f", "facebook • link", Color(0xFF1877F2), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening Facebook", Toast.LENGTH_SHORT).show()
                            }
                            SocialChip("◎", "whatsapp • link", Color(0xFF25D366), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening WhatsApp", Toast.LENGTH_SHORT).show()
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SocialChip("✈", "telegram • link", Color(0xFF0088CC), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening Telegram", Toast.LENGTH_SHORT).show()
                            }
                            SocialChip("▶", "youtube • link", Color(0xFFFF0000), Modifier.weight(1f), goldBorder) {
                                Toast.makeText(context, "Opening YouTube", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            } else {
                // ADMIN PANEL HOME: Audio/Message Alerts, Payment Verification Alerts, Rider Counts, Earnings & Live Call
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "📩 Rider Audio & Message Alerts (${mediaList.size})",
                            color = goldText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        if (mediaList.isEmpty()) {
                            Text("No unread rider message, audio, or HD media alerts", color = Color(0xFFCCCCCC), fontSize = 12.sp)
                        } else {
                            mediaList.take(4).forEach { alert ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF221B11))
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "[${alert.mediaType}] ${alert.senderName}: ${alert.titleOrMessage}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2
                                    )
                                    Text(
                                        text = "Download",
                                        color = goldText,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        modifier = Modifier.clickable {
                                            Toast.makeText(context, "Downloading ${alert.titleOrMessage}", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    Text(
                                        text = "✕",
                                        color = Color(0xFFFF6B6B),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            mediaList.remove(alert)
                                            saveMediaList(mediaList)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Subscription Payment Verification Alerts (Approve -> add days & sync rider; Reject -> delete fake payment)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "🔔 Payment Alerts (${paymentList.size} pending)",
                            color = goldText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        if (paymentList.isEmpty()) {
                            Text("No pending subscription payment requests", color = Color(0xFFCCCCCC), fontSize = 12.sp)
                        } else {
                            paymentList.forEach { req ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF221B11))
                                        .border(1.dp, goldBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("${req.riderName} (${req.riderPhone}) • ${req.planTitle}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text("Payment Proof: ${req.screenshotRef}", color = goldText, fontSize = 11.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = {
                                                daysLeft += req.daysToAdd
                                                prefs.edit().putInt("days_left", daysLeft).apply()
                                                paymentList.remove(req)
                                                savePaymentRequests(paymentList)
                                                Toast.makeText(context, "Plan activated (+${req.daysToAdd}d) for rider", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = greenColor)
                                        ) {
                                            Text("Activate Plan", color = Color.White, fontSize = 11.sp)
                                        }
                                        Button(
                                            onClick = {
                                                paymentList.remove(req)
                                                savePaymentRequests(paymentList)
                                                Toast.makeText(context, "Fake payment rejected & removed", Toast.LENGTH_SHORT).show()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = redColor)
                                        ) {
                                            Text("Reject / Delete", color = Color.White, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Total Riders, Online Riders & Offline Riders
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox("👥 Total Riders", "$totalRiders", Modifier.weight(1f), cardColor, goldBorder, goldText)
                    StatBox("🟢 Online", "$onlineRiders", Modifier.weight(1f), cardColor, goldBorder, Color(0xFF4CAF50))
                    StatBox("⚫ Offline", "$offlineRiders", Modifier.weight(1f), cardColor, goldBorder, Color(0xFFFFB300))
                }

                // Total Earning & Today's Earning
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox("💰 Total Earning", "₹$totalEarning", Modifier.weight(1f), cardColor, goldBorder, goldText)
                    StatBox("📊 Today's Earning", "₹$todayEarning", Modifier.weight(1f), cardColor, goldBorder, Color(0xFF4CAF50))
                }

                // Live Call Controls (Ring -> Connected timer -> Speaker + Mute + Record to Gallery + Top bar persistence)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardColor),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "📞 Rider Live Call • ${
                                when {
                                    connected -> "Connected (${formatClock(callSeconds)})"
                                    ringing -> "Ringing Rider..."
                                    else -> "Ready"
                                }
                            }",
                            color = goldText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Ring Rider", Modifier.weight(1f), goldBorder, greenColor) {
                                callPeerName = riderName
                                ringing = true
                                connected = false
                                callSeconds = 0
                                onStartCallTopBar(riderName, true)
                            }
                            PillButton("Connected", Modifier.weight(1f), goldBorder, Color(0xFF1565C0)) {
                                ringing = false
                                connected = true
                                onStartCallTopBar(riderName, true)
                            }
                            PillButton("End Call", Modifier.weight(1f), goldBorder, redColor) {
                                ringing = false
                                connected = false
                                callSeconds = 0
                                recording = false
                                onStopCallTopBar()
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(if (speakerOn) "Speaker: ON" else "Speaker: OFF", Modifier.weight(1f), goldBorder, null) {
                                speakerOn = !speakerOn
                                onSetSpeaker(speakerOn)
                            }
                            PillButton(if (muteOn) "Muted" else "Mute", Modifier.weight(1f), goldBorder, null) {
                                muteOn = !muteOn
                                onSetMute(muteOn)
                            }
                            PillButton(
                                if (recording) "Stop & Save" else "Record Call",
                                Modifier.weight(1f),
                                goldBorder,
                                if (recording) redColor else Color(0xFF5D4008)
                            ) {
                                recording = !recording
                                onToggleRecording(recording)
                            }
                        }
                    }
                }
            }
        }
    }

    // Admin login dialog (password first; OTP + Wi-Fi name only for new/unverified device)
    if (showAdminLogin) {
        AlertDialog(
            onDismissRequest = { showAdminLogin = false },
            containerColor = Color(0xFF18140F),
            title = { Text("Admin Login", color = goldText, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = adminPassword,
                        onValueChange = { adminPassword = it },
                        label = { Text("Password", color = Color.LightGray) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    if (needNewDeviceAuth) {
                        Text("New device: enter OTP & Wi-Fi name", color = goldText, fontSize = 12.sp)
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { otpInput = it },
                            label = { Text("OTP", color = Color.LightGray) },
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = wifiInput,
                            onValueChange = { wifiInput = it },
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
                        if (adminPassword != "dinakeot1990") {
                            loginError = "Invalid password"
                            return@Button
                        }
                        val trusted = prefs.getBoolean("admin_trusted_device", false)
                        if (!trusted) {
                            if (!needNewDeviceAuth) {
                                needNewDeviceAuth = true
                                loginError = null
                                return@Button
                            }
                            if (otpInput.isBlank() || wifiInput.isBlank()) {
                                loginError = "OTP and Wi-Fi name required for new device"
                                return@Button
                            }
                            prefs.edit().putBoolean("admin_trusted_device", true).apply()
                        }
                        showAdminLogin = false
                        isAdminMode = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = greenColor)
                ) {
                    Text("Verify", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdminLogin = false }) { Text("Cancel", color = Color.LightGray) }
            }
        )
    }

    when (activeDialog) {
        "HISTORY_12H" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Rapido Ride History (12h Auto-Delete)", color = goldText, fontWeight = FontWeight.Bold) },
                text = {
                    if (rideHistoryList.isEmpty()) {
                        Text("No rides in last 12 hours.", color = Color.LightGray)
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(rideHistoryList) { ride ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF241E14)),
                                    border = BorderStroke(1.dp, goldBorder)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("Amount: ${ride.amount}", color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("Pickup Km: ${ride.pickupKm} • Drop Km: ${ride.dropKm}", color = goldText, fontSize = 12.sp)
                                        Text("Pickup: ${ride.pickupLocation}", color = Color.White, fontSize = 12.sp)
                                        Text("Drop: ${ride.dropLocation}", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "REFER_EARN" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Refer & Earn", color = goldText, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("3 Easy Steps • Share Code & Get Bonus Days", color = Color.LightGray, fontSize = 12.sp)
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
                            Text("Referral Code: $riderPhone\n+5 Days Bonus for You & New Rider", color = goldText, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { activeDialog = null }, colors = ButtonDefaults.buttonColors(containerColor = greenColor)) {
                        Text("Close", color = Color.White)
                    }
                }
            )
        }

        "SUBSCRIPTION_PLAN" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Subscription Plan", color = goldText, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("UPI: 9954681428@naviaxis", color = goldText, fontWeight = FontWeight.SemiBold)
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
                                        val req = SubscriptionPaymentEntry(
                                            id = System.currentTimeMillis().toString(),
                                            riderName = riderName,
                                            riderPhone = riderPhone,
                                            planTitle = code,
                                            daysToAdd = days,
                                            screenshotRef = "Screenshot_${SimpleDateFormat("HHmmss", Locale.US).format(Date())}.jpg",
                                            createdAtMs = System.currentTimeMillis()
                                        )
                                        paymentList.add(0, req)
                                        savePaymentRequests(paymentList)
                                        onPostAlert("New Payment Request ($code)", "$riderName submitted payment screenshot — verify & approve")
                                        Toast.makeText(context, "Payment request sent to Admin", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(10.dp)
                            ) {
                                Text("$label • Tap to Send Screenshot", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "SETTINGS_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Settings", color = goldText, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .shadow(6.dp, RoundedCornerShape(10.dp))
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFF2B2110), Color(0xFF151109))))
                            .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            "Rider: $riderName ($riderPhone)\nVehicle: $riderVehicle\nLanguage: $language\nValidity: ${daysLeft}d",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "LANGUAGE_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Language", color = goldText, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("English", "Hindi", "Assamese").forEach { lang ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (language == lang) Color(0xFF2F2513) else Color(0xFF201A11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(8.dp))
                                    .clickable {
                                        language = lang
                                        prefs.edit().putString("language", lang).apply()
                                        activeDialog = null
                                        Toast.makeText(context, "Language set to $lang", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(lang, color = Color.White, fontWeight = FontWeight.Bold)
                                if (language == lang) Text("✓", color = goldText)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "LIVE_CHAT", "ADMIN_GALLERY" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        if (activeDialog == "ADMIN_GALLERY") "Rider Gallery Photos (12h Auto-Delete)"
                        else "Live Chat & HD Media (12h Auto-Delete)",
                        color = goldText,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = chatInput,
                            onValueChange = { chatInput = it },
                            label = { Text("Message...", color = Color.LightGray) },
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (chatInput.isNotBlank()) {
                                        val msg = HdMediaEntry(
                                            id = System.currentTimeMillis().toString(),
                                            mediaType = "MESSAGE",
                                            senderName = if (isAdminMode) "Admin" else riderName,
                                            titleOrMessage = chatInput.trim(),
                                            uriString = "",
                                            createdAtMs = System.currentTimeMillis()
                                        )
                                        mediaList.add(0, msg)
                                        saveMediaList(mediaList)
                                        onPostAlert("New Message from ${msg.senderName}", msg.titleOrMessage)
                                        chatInput = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenColor)
                            ) { Text("Send", color = Color.White, fontSize = 11.sp) }

                            Button(
                                onClick = onPickHdMedia,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8D6300))
                            ) { Text("HD Photo/Video/Audio", color = Color.White, fontSize = 11.sp) }
                        }

                        if (mediaList.isEmpty()) {
                            Text("No HD photo/video/audio or messages in last 12 hours.", color = Color.LightGray, fontSize = 12.sp)
                        } else {
                            LazyColumn(modifier = Modifier.heightIn(max = 200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(mediaList) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0xFF241E14))
                                            .padding(8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "[${item.mediaType}] ${item.titleOrMessage}",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "Download",
                                            color = goldText,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            modifier = Modifier.clickable {
                                                Toast.makeText(context, "Downloaded ${item.titleOrMessage}", Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "ADMIN_DAYS_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Subscription (Days +/-)", color = goldText, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Current Validity: ${daysLeft}d", color = Color.White, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    daysLeft += 30
                                    prefs.edit().putInt("days_left", daysLeft).apply()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenColor)
                            ) { Text("+30 Days", color = Color.White) }
                            Button(
                                onClick = {
                                    daysLeft = (daysLeft - 1).coerceAtLeast(0)
                                    prefs.edit().putInt("days_left", daysLeft).apply()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redColor)
                            ) { Text("-1 Day", color = Color.White) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "SCREEN_CAST" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Rider Screen Cast", color = goldText, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "View rider screen while guiding on live call; call remains active in top status bar.",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }

        "CALL_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        if (connected) "Live Call • ${formatClock(callSeconds)}" else "Call • $callPeerName",
                        color = goldText,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Call continues in top status bar even when app is minimized.", color = Color.White, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    ringing = false
                                    connected = true
                                    onStartCallTopBar(callPeerName, isAdminMode)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenColor)
                            ) { Text("Accept", color = Color.White) }
                            Button(
                                onClick = {
                                    ringing = false
                                    connected = false
                                    callSeconds = 0
                                    recording = false
                                    onStopCallTopBar()
                                    activeDialog = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redColor)
                            ) { Text("Disconnect", color = Color.White) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                speakerOn = !speakerOn
                                onSetSpeaker(speakerOn)
                            }) { Text(if (speakerOn) "Speaker ON" else "Speaker OFF", color = goldText) }
                            OutlinedButton(onClick = {
                                muteOn = !muteOn
                                onSetMute(muteOn)
                            }) { Text(if (muteOn) "Muted" else "Mute", color = goldText) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Keep in Top Bar", color = goldText) }
                }
            )
        }

        "ABOUT_MODAL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("About Captain Smart Pro", color = goldText, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Captain Smart Pro — Rapido Riders के लिए Smart साथी। तेज़ Auto-Accept, 12h Ride History, Live Call व HD Media सपोर्ट।",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldText) }
                }
            )
        }
    }
}

@Composable
private fun StatBox(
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
private fun SocialChip(
    symbol: String,
    title: String,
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
        Text(title, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PillButton(
    text: String,
    modifier: Modifier,
    borderColor: Color,
    bgOverride: Color?,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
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
private fun RuleInputCard(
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
private fun RuleToggleCard(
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

private fun formatClock(sec: Int): String =
    String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)

private fun checkAccessibility(context: Context): Boolean {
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

private fun readBattery(context: Context): Int {
    return try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    } catch (_: Exception) {
        85
    }
}
