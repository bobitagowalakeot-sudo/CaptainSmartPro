package com.captainsmartpro.app

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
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
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RideHistoryEntry(
    val id: String,
    val pickupKm: String,
    val dropKm: String,
    val pickupLocation: String,
    val dropLocation: String,
    val amount: String,
    val timestampMs: Long
)

data class MediaItemEntry(
    val id: String,
    val type: String,
    val title: String,
    val uriString: String,
    val createdAtMs: Long
)

class MainActivity : ComponentActivity() {

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
    }

    private var mediaRecorder: MediaRecorder? = null
    private var currentRecordingFile: File? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        Toast.makeText(this, "Permissions updated", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createCallNotificationChannel()
        purgeExpiredMediaAndHistory()

        val initialMediaList = mutableStateListOf<MediaItemEntry>().apply {
            addAll(loadValidMedia())
        }
        val initialHistoryList = mutableStateListOf<RideHistoryEntry>().apply {
            addAll(loadValidRideHistory())
        }

        setContent {
            CaptainSmartProApp(
                prefs = prefs,
                mediaList = initialMediaList,
                rideHistoryList = initialHistoryList,
                onRequestPermissions = { requestAllNeededPermissions() },
                onOpenAccessibility = {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onOpenOverlay = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                },
                onOpenBattery = {
                    startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                },
                onStartCallService = { targetName, isAdminSide ->
                    showOngoingCallNotification(targetName, isAdminSide)
                },
                onStopCallService = {
                    stopRecordingIfActive()
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(1001)
                },
                onToggleRecording = { startRec ->
                    if (startRec) startCallRecordingToGallery() else stopRecordingAndSaveToGallery(initialMediaList)
                },
                onSetSpeaker = { enabled ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    am.isSpeakerphoneOn = enabled
                },
                onSetMute = { muted ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.isMicrophoneMute = muted
                },
                onPurgeExpired = {
                    purgeExpiredMediaAndHistory()
                    mediaListClearAndReload(initialMediaList)
                    historyClearAndReload(initialHistoryList)
                }
            )
        }
    }

    private fun mediaListClearAndReload(target: MutableList<MediaItemEntry>) {
        target.clear()
        target.addAll(loadValidMedia())
    }

    private fun historyClearAndReload(target: MutableList<RideHistoryEntry>) {
        target.clear()
        target.addAll(loadValidRideHistory())
    }

    private fun requestAllNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun createCallNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "csp_live_call_channel",
                "Captain Smart Pro Live Call",
                NotificationManager.IMPORTANCE_HIGH
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun showOngoingCallNotification(targetLabel: String, isAdminSide: Boolean) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            1001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (isAdminSide) "Live Call Active • $targetLabel" else "Admin Live Call Active"
        val notification = NotificationCompat.Builder(this, "csp_live_call_channel")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(title)
            .setContentText("Tap to return to Captain Smart Pro")
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(1001, notification)
    }

    private fun startCallRecordingToGallery() {
        try {
            stopRecordingIfActive()
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "CaptainSmartPro"
            )
            if (!dir.exists()) dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(dir, "CSP_Call_$stamp.m4a")
            currentRecordingFile = outFile

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setOutputFile(outFile.absolutePath)
            recorder.prepare()
            recorder.start()
            mediaRecorder = recorder
            Toast.makeText(this, "Recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Recording error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopRecordingIfActive() {
        try {
            mediaRecorder?.stop()
            mediaRecorder?.release()
        } catch (_: Exception) {
        } finally {
            mediaRecorder = null
        }
    }

    private fun stopRecordingAndSaveToGallery(mediaList: MutableList<MediaItemEntry>) {
        stopRecordingIfActive()
        val file = currentRecordingFile
        if (file != null && file.exists()) {
            try {
                val values = android.content.ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CaptainSmartPro")
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    val entry = MediaItemEntry(
                        id = System.currentTimeMillis().toString(),
                        type = "AUDIO",
                        title = file.name,
                        uriString = uri.toString(),
                        createdAtMs = System.currentTimeMillis()
                    )
                    mediaList.add(0, entry)
                    saveMediaList(mediaList)
                }
                Toast.makeText(this, "Call saved to gallery", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "Saved locally", Toast.LENGTH_SHORT).show()
            }
        }
        currentRecordingFile = null
    }

    private fun purgeExpiredMediaAndHistory() {
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHoursMs

        val validMedia = loadValidMedia().filter { it.createdAtMs >= cutoff }
        saveMediaList(validMedia)

        val validHistory = loadValidRideHistory().filter { it.timestampMs >= cutoff }
        saveRideHistory(validHistory)
    }

    private fun loadValidMedia(): List<MediaItemEntry> {
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHoursMs
        val raw = prefs.getString("media_items_v1", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size >= 4) {
                val ts = parts[3].toLongOrNull() ?: 0L
                if (ts >= cutoff) {
                    MediaItemEntry(
                        id = parts[0],
                        type = parts[1],
                        title = parts[2],
                        uriString = if (parts.size >= 5) parts[4] else "",
                        createdAtMs = ts
                    )
                } else null
            } else null
        }
    }

    private fun saveMediaList(items: List<MediaItemEntry>) {
        val encoded = items.joinToString(";;") {
            "${it.id}|${it.type}|${it.title}|${it.createdAtMs}|${it.uriString}"
        }
        prefs.edit().putString("media_items_v1", encoded).apply()
    }

    private fun loadValidRideHistory(): List<RideHistoryEntry> {
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        val cutoff = System.currentTimeMillis() - twelveHoursMs
        val raw = prefs.getString("ride_history_v1", "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size >= 7) {
                val ts = parts[6].toLongOrNull() ?: 0L
                if (ts >= cutoff) {
                    RideHistoryEntry(
                        id = parts[0],
                        pickupKm = parts[1],
                        dropKm = parts[2],
                        pickupLocation = parts[3],
                        dropLocation = parts[4],
                        amount = parts[5],
                        timestampMs = ts
                    )
                } else null
            } else null
        }
    }

    private fun saveRideHistory(items: List<RideHistoryEntry>) {
        val encoded = items.joinToString(";;") {
            "${it.id}|${it.pickupKm}|${it.dropKm}|${it.pickupLocation}|${it.dropLocation}|${it.amount}|${it.timestampMs}"
        }
        prefs.edit().putString("ride_history_v1", encoded).apply()
    }
}

@Composable
private fun CaptainSmartProApp(
    prefs: SharedPreferences,
    mediaList: MutableList<MediaItemEntry>,
    rideHistoryList: MutableList<RideHistoryEntry>,
    onRequestPermissions: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenBattery: () -> Unit,
    onStartCallService: (String, Boolean) -> Unit,
    onStopCallService: () -> Unit,
    onToggleRecording: (Boolean) -> Unit,
    onSetSpeaker: (Boolean) -> Unit,
    onSetMute: (Boolean) -> Unit,
    onPurgeExpired: () -> Unit
) {
    val context = LocalContext.current

    var isAdminMode by remember { mutableStateOf(false) }
    var showAdminLoginDialog by remember { mutableStateOf(false) }
    var adminPasswordInput by remember { mutableStateOf("") }
    var needsNewDeviceVerify by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var wifiNameInput by remember { mutableStateOf("") }
    var loginError by remember { mutableStateOf<String?>(null) }

    var riderName by remember {
        mutableStateOf(prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy")
    }
    var riderPhone by remember {
        mutableStateOf(prefs.getString("rider_phone", "9954681428") ?: "9954681428")
    }
    var riderVehicle by remember {
        mutableStateOf(prefs.getString("rider_vehicle", "Bike") ?: "Bike")
    }
    var daysLeft by remember { mutableIntStateOf(prefs.getInt("days_left", 26678)) }
    var ridesAccepted by remember { mutableIntStateOf(prefs.getInt("rides_accepted", 4807)) }
    var totalEarning by remember { mutableIntStateOf(prefs.getInt("total_earning", 1060)) }

    var autoAcceptOn by remember { mutableStateOf(prefs.getBoolean("auto_accept_on", false)) }
    var liveLocationOn by remember { mutableStateOf(prefs.getBoolean("live_location_on", false)) }
    var parcelOn by remember { mutableStateOf(prefs.getBoolean("parcel_on", false)) }

    var pickupKm by remember { mutableStateOf(prefs.getString("pickup_km", "1.0") ?: "1.0") }
    var dropKm by remember { mutableStateOf(prefs.getString("drop_km", "4.0") ?: "4.0") }
    var minFare by remember { mutableStateOf(prefs.getString("min_fare", "100") ?: "100") }

    var pickupFilterOn by remember { mutableStateOf(prefs.getBoolean("pickup_filter_on", false)) }
    var dropFilterOn by remember { mutableStateOf(prefs.getBoolean("drop_filter_on", false)) }
    var fareFilterOn by remember { mutableStateOf(prefs.getBoolean("fare_filter_on", true)) }
    var aiHelpOn by remember { mutableStateOf(prefs.getBoolean("ai_help_on", true)) }
    var onlyRapidoOn by remember { mutableStateOf(prefs.getBoolean("only_rapido_on", true)) }
    var ttsOn by remember { mutableStateOf(prefs.getBoolean("tts_on", true)) }

    // Rider small video ad widget state
    var showVideoAd by remember { mutableStateOf(true) }
    var adAudioEnabled by remember { mutableStateOf(true) }

    // Call & recording state
    var callRinging by remember { mutableStateOf(false) }
    var callConnected by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var speakerOn by remember { mutableStateOf(true) }
    var muteOn by remember { mutableStateOf(false) }
    var recordingOn by remember { mutableStateOf(false) }
    var activeCallPeer by remember { mutableStateOf("Rahul Roy") }

    // Menus & 3D / feature dialogs
    var menuExpanded by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<String?>(null) }

    // Sample initial 12h ride entry if empty
    LaunchedEffect(Unit) {
        onRequestPermissions()
        onPurgeExpired()
        if (rideHistoryList.isEmpty()) {
            val sample = RideHistoryEntry(
                id = "R-101",
                pickupKm = "0.8 Km",
                dropKm = "4.6 Km",
                pickupLocation = "Boiragimoth, Dibrugarh",
                dropLocation = "Chowkidingee, Dibrugarh",
                amount = "₹145",
                timestampMs = System.currentTimeMillis()
            )
            rideHistoryList.add(sample)
        }
    }

    LaunchedEffect(callConnected) {
        if (callConnected) {
            while (callConnected) {
                kotlinx.coroutines.delay(1000L)
                callSeconds += 1
            }
        }
    }

    val accEnabled = isAccessibilityEnabled(context)
    val ovEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        Settings.canDrawOverlays(context)
    } else true
    val batteryPct = getBatteryPercent(context)

    val bgDark = Color(0xFF0A0A0C)
    val cardDark = Color(0xFF16130E)
    val goldBorder = Color(0xFFD4A024)
    val goldBright = Color(0xFFF3C442)
    val greenBtn = Color(0xFF2E7D32)
    val redBtn = Color(0xFFC62828)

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
                    // Left ADMIN button
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Brush.verticalGradient(listOf(Color(0xFF2B2212), Color(0xFF141009))))
                            .border(1.5.dp, goldBorder, RoundedCornerShape(10.dp))
                            .clickable {
                                if (isAdminMode) {
                                    isAdminMode = false
                                } else {
                                    adminPasswordInput = ""
                                    otpInput = ""
                                    wifiNameInput = ""
                                    needsNewDeviceVerify = false
                                    loginError = null
                                    showAdminLoginDialog = true
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (isAdminMode) "RIDER" else "ADMIN",
                            color = goldBright,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }

                    // Center Brand & Status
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
                            else "$riderName • $riderPhone • $riderVehicle",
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

                    // Top-right Call chip (when active/ringing) + Three-dot menu
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (callRinging || callConnected) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (callConnected) greenBtn else Color(0xFFE65100))
                                    .clickable { activeDialog = "CALL_CONTROL" }
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (callConnected) "CALL ${formatDuration(callSeconds)}" else "RINGING",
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
                                        text = { Text("History (12h Rides)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            onPurgeExpired()
                                            activeDialog = "RIDER_HISTORY_12H"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Admin Call", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeCallPeer = "Admin"
                                            callRinging = true
                                            callConnected = false
                                            callSeconds = 0
                                            onStartCallService("Admin", false)
                                            activeDialog = "CALL_CONTROL"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Refer & Earn (3D)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "REFER_EARN_3D"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Subscription Plan (3D)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SUBSCRIPTION_3D"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Live Chat (12h Media)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LIVE_CHAT"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Screen Cast Share", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SCREEN_CAST"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("About", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ABOUT"
                                        }
                                    )
                                } else {
                                    // Admin 3-dot menu (All Riders Message 30m removed; Gallery Photo & Screen Cast added)
                                    DropdownMenuItem(
                                        text = { Text("Rider Gallery Photos (Download)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "ADMIN_GALLERY"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rider Screen Cast View", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SCREEN_CAST"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Subscription (Days +/-) (3D)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "SUBSCRIPTION_3D"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Refer & Earn Settings (3D)", color = goldBright) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "REFER_EARN_3D"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rider Chat & HD Media (12h)", color = Color.White) },
                                        onClick = {
                                            menuExpanded = false
                                            activeDialog = "LIVE_CHAT"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Rider Panel", color = Color.White) },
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

                // Days badge row on right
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
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!isAdminMode) {
                // RIDER HOME PAGE (Kept faithful to Rider screenshots + small closable video ad)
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
                                    text = "▶ Fleet Promo Video Ad",
                                    color = goldBright,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = if (adAudioEnabled) "Audio: ON • Tap to mute/unmute" else "Audio: OFF • Tap to unmute",
                                    color = Color(0xFFCCCCCC),
                                    fontSize = 11.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (adAudioEnabled) "🔊 ON" else "🔇 OFF",
                                    color = goldBright,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF282012))
                                        .clickable { adAudioEnabled = !adAudioEnabled }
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

                // Summary strip
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Rides Accepted: $ridesAccepted", color = goldBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text("| Total Earning: ₹$totalEarning |", color = Color.White, fontSize = 11.sp)
                        Text("Target: ₹2000", color = Color(0xFF4CAF50), fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
                            Text("$ridesAccepted", color = goldBright, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Your Rides", color = Color(0xFFB0B0B0), fontSize = 10.sp)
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
                            Text("Total Earning", color = Color.White, fontSize = 11.sp)
                            Text("₹$totalEarning", color = goldBright, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Text("Your Income", color = Color(0xFFB0B0B0), fontSize = 10.sp)
                        }
                    }
                }

                // Permissions status & 3 shortcut buttons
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
                            text = "Acc: ${if (accEnabled) "ON" else "OFF"} | Ov: ${if (ovEnabled) "ON" else "OFF"} | $batteryPct% (No Limit)",
                            color = goldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ActionPillButton(
                                text = "DOWNLOADED APPS",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                onClick = onOpenAccessibility
                            )
                            ActionPillButton(
                                text = "BATTERY SETTINGS",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                onClick = onOpenBattery
                            )
                            ActionPillButton(
                                text = "DISPLAY OVER APPS",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                onClick = onOpenOverlay
                            )
                        }
                    }
                }

                // Rapido Dispatcher Card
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
                                    text = if (autoAcceptOn) "● 0.00ms Auto-Accept Active" else "❚❚ Standby (Open ⋮ to Activate Engine)",
                                    color = if (autoAcceptOn) Color(0xFF4CAF50) else Color(0xFFFFB300),
                                    fontSize = 11.sp
                                )
                                Text("GPS: ${if (liveLocationOn) "Active" else "Waiting"}", color = Color(0xFFB0B0B0), fontSize = 11.sp)
                            }
                            Switch(
                                checked = autoAcceptOn,
                                onCheckedChange = {
                                    autoAcceptOn = it
                                    prefs.edit().putBoolean("auto_accept_on", it).apply()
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
                                    .background(if (liveLocationOn) greenBtn else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        liveLocationOn = !liveLocationOn
                                        prefs.edit().putBoolean("live_location_on", liveLocationOn).apply()
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "📍 SHARE LIVE LOCATION",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (parcelOn) greenBtn else Color(0xFF241D11))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        parcelOn = !parcelOn
                                        prefs.edit().putBoolean("parcel_on", parcelOn).apply()
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "📦 PARCEL: ${if (parcelOn) "ON" else "OFF"}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Rider Ride Rules Card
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

                        RuleInputRow("📍 Pickup (Km)", pickupKm, { pickupKm = it }, pickupFilterOn, { pickupFilterOn = it }, goldBorder)
                        RuleInputRow("🏁 Drop / Trip (Km)", dropKm, { dropKm = it }, dropFilterOn, { dropFilterOn = it }, goldBorder)
                        RuleInputRow("💰 Min Fare (₹)", minFare, { minFare = it }, fareFilterOn, { fareFilterOn = it }, goldBorder)
                        RuleToggleRow("🤖 AI Help", aiHelpOn, { aiHelpOn = it }, goldBorder)
                        RuleToggleRow("⚡ Only Rapido", onlyRapidoOn, { onlyRapidoOn = it }, goldBorder)
                        RuleToggleRow("🔊 Play Sound / TTS", ttsOn, { ttsOn = it }, goldBorder)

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
                                        .putBoolean("ai_help_on", aiHelpOn)
                                        .putBoolean("only_rapido_on", onlyRapidoOn)
                                        .putBoolean("tts_on", ttsOn)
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
            } else {
                // ADMIN HOME PAGE (Faithful to Admin screenshots, without All Riders Message 30m)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("🔔 Payment Alerts: No pending payment requests", color = goldBright, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Total Earning: ₹$totalEarning • Total Rides: $ridesAccepted", color = Color.White, fontSize = 12.sp)
                    }
                }

                // Live Call & Controls Card (Ring -> Accept -> Timer + Loudspeaker + Mute + Record to Gallery)
                Card(
                    colors = CardDefaults.cardColors(containerColor = cardDark),
                    border = BorderStroke(1.5.dp, goldBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "📞 Rider Live Call • ${
                                when {
                                    callConnected -> "Connected (${formatDuration(callSeconds)})"
                                    callRinging -> "Ringing Rider..."
                                    else -> "Ready"
                                }
                            }",
                            color = goldBright,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPillButton(
                                text = "Ring Rider",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = greenBtn,
                                onClick = {
                                    activeCallPeer = riderName
                                    callRinging = true
                                    callConnected = false
                                    callSeconds = 0
                                    onStartCallService(riderName, true)
                                }
                            )
                            ActionPillButton(
                                text = "Connected",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = Color(0xFF1565C0),
                                onClick = {
                                    callRinging = false
                                    callConnected = true
                                    onStartCallService(riderName, true)
                                }
                            )
                            ActionPillButton(
                                text = "End Call",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = redBtn,
                                onClick = {
                                    callRinging = false
                                    callConnected = false
                                    callSeconds = 0
                                    onStopCallService()
                                }
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionPillButton(
                                text = if (speakerOn) "Speaker: ON" else "Speaker: OFF",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                onClick = {
                                    speakerOn = !speakerOn
                                    onSetSpeaker(speakerOn)
                                }
                            )
                            ActionPillButton(
                                text = if (muteOn) "Muted" else "Mute",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                onClick = {
                                    muteOn = !muteOn
                                    onSetMute(muteOn)
                                }
                            )
                            ActionPillButton(
                                text = if (recordingOn) "Stop & Save" else "Record Call",
                                modifier = Modifier.weight(1f),
                                borderColor = goldBorder,
                                bgOverride = if (recordingOn) redBtn else Color(0xFF5D4008),
                                onClick = {
                                    recordingOn = !recordingOn
                                    onToggleRecording(recordingOn)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Admin Login Dialog (Password first; OTP + Wi-Fi name only for new/unverified device)
    if (showAdminLoginDialog) {
        AlertDialog(
            onDismissRequest = { showAdminLoginDialog = false },
            containerColor = Color(0xFF18140F),
            title = { Text("Admin Login", color = goldBright, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = adminPasswordInput,
                        onValueChange = { adminPasswordInput = it },
                        label = { Text("Password", color = Color.LightGray) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    if (needsNewDeviceVerify) {
                        Text(
                            text = "New device detected: enter OTP & Wi-Fi name",
                            color = goldBright,
                            fontSize = 12.sp
                        )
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
                        Text(text = loginError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (adminPasswordInput != "dinakeot1990") {
                            loginError = "Invalid admin password"
                            return@Button
                        }
                        val deviceTrusted = prefs.getBoolean("admin_device_trusted", false)
                        if (!deviceTrusted) {
                            if (!needsNewDeviceVerify) {
                                needsNewDeviceVerify = true
                                loginError = null
                                return@Button
                            }
                            if (otpInput.isBlank() || wifiNameInput.isBlank()) {
                                loginError = "OTP and Wi-Fi name are required for new device"
                                return@Button
                            }
                            prefs.edit().putBoolean("admin_device_trusted", true).apply()
                        }
                        showAdminLoginDialog = false
                        isAdminMode = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                ) {
                    Text("Verify & Open", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdminLoginDialog = false }) {
                    Text("Cancel", color = Color.LightGray)
                }
            }
        )
    }

    // Active Feature Dialogs
    when (activeDialog) {
        "RIDER_HISTORY_12H" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Accepted Rides (12h Auto-Delete)", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    if (rideHistoryList.isEmpty()) {
                        Text("No accepted rides in the last 12 hours.", color = Color.LightGray)
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(rideHistoryList) { item ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color(0xFF241E14)),
                                    border = BorderStroke(1.dp, goldBorder)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("Amount: ${item.amount}", color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text("Pickup Km: ${item.pickupKm} • Drop Km: ${item.dropKm}", color = goldBright, fontSize = 12.sp)
                                        Text("From: ${item.pickupLocation}", color = Color.White, fontSize = 12.sp)
                                        Text("To: ${item.dropLocation}", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Close", color = goldBright)
                    }
                }
            )
        }

        "REFER_EARN_3D" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("🎁 REFER & EARN PROGRAM", color = goldBright, fontWeight = FontWeight.ExtraBold) },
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
                                .padding(12.dp)
                        ) {
                            Text("Referral Code: $riderPhone\n+5 Days Bonus for You & New Rider", color = goldBright, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { activeDialog = null },
                        colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                    ) {
                        Text("Close", color = Color.White)
                    }
                }
            )
        }

        "SUBSCRIPTION_3D" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("🏷️ Subscription Plan", color = goldBright, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("UPI: 9954681428@naviaxis", color = goldBright, fontWeight = FontWeight.SemiBold)
                        listOf(
                            "1 Month Plan — ₹30 (SAVE 92%)",
                            "2 Months Plan — ₹55 (SAVE 92%)",
                            "3 Months Plan — ₹75 (SAVE 92%)"
                        ).forEach { plan ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .shadow(6.dp, RoundedCornerShape(10.dp))
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.verticalGradient(listOf(Color(0xFF2B2110), Color(0xFF151109))))
                                    .border(1.dp, goldBorder, RoundedCornerShape(10.dp))
                                    .padding(10.dp)
                            ) {
                                Text(plan, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Close", color = goldBright)
                    }
                }
            )
        }

        "ADMIN_GALLERY", "LIVE_CHAT" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        if (activeDialog == "ADMIN_GALLERY") "Rider Gallery Photos (12h Auto-Purge)" else "Live Chat & HD Media (12h)",
                        color = goldBright,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    if (mediaList.isEmpty()) {
                        Text("No HD photo/video/audio items in the last 12 hours.", color = Color.LightGray)
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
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
                                    Text("[${item.type}] ${item.title}", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    Text(
                                        text = "Download",
                                        color = goldBright,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.clickable {
                                            Toast.makeText(context, "Downloading ${item.title}", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Close", color = goldBright)
                    }
                }
            )
        }

        "SCREEN_CAST" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("Rider Screen Cast", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "View rider screen while guiding on live call. Keep call active in top notification bar when switching screens.",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Close", color = goldBright)
                    }
                }
            )
        }

        "CALL_CONTROL" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = {
                    Text(
                        if (callConnected) "Live Call • ${formatDuration(callSeconds)}" else "Incoming / Outgoing Call",
                        color = goldBright,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Peer: $activeCallPeer • Stays active in top status bar", color = Color.White, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    callRinging = false
                                    callConnected = true
                                    onStartCallService(activeCallPeer, isAdminMode)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = greenBtn)
                            ) { Text("Accept", color = Color.White) }
                            Button(
                                onClick = {
                                    callRinging = false
                                    callConnected = false
                                    callSeconds = 0
                                    onStopCallService()
                                    activeDialog = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = redBtn)
                            ) { Text("Disconnect", color = Color.White) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                speakerOn = !speakerOn
                                onSetSpeaker(speakerOn)
                            }) { Text(if (speakerOn) "Speaker ON" else "Speaker OFF", color = goldBright) }
                            OutlinedButton(onClick = {
                                muteOn = !muteOn
                                onSetMute(muteOn)
                            }) { Text(if (muteOn) "Muted" else "Mute", color = goldBright) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Keep in Top Bar", color = goldBright)
                    }
                }
            )
        }

        "ABOUT" -> {
            AlertDialog(
                onDismissRequest = { activeDialog = null },
                containerColor = Color(0xFF18140F),
                title = { Text("About Captain Smart Pro", color = goldBright, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        "Captain Smart Pro — Riders के लिए Smart साथी। तेज़ Auto-Accept, 12h Ride History, Live Call व Media सपोर्ट।",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text("Close", color = goldBright)
                    }
                }
            )
        }
    }
}

@Composable
private fun ActionPillButton(
    text: String,
    modifier: Modifier = Modifier,
    borderColor: Color,
    bgOverride: Color? = null,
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
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2
        )
    }
}

@Composable
private fun RuleInputRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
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
            modifier = Modifier
                .width(72.dp)
                .height(48.dp)
        )
        Switch(checked = enabled, onCheckedChange = onEnabledChange)
    }
}

@Composable
private fun RuleToggleRow(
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

private fun formatDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

private fun isAccessibilityEnabled(context: Context): Boolean {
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

private fun getBatteryPercent(context: Context): Int {
    return try {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    } catch (_: Exception) {
        85
    }
}
