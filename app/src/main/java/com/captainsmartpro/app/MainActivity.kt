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
                          