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

                val onlineCount = fleetMembers.count { it.online }
                val offlineCount = fleetMembers.count { !it.online }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("👥 Total Riders", "${fleetMembers.size}", Modifier.weight(1f), cardDark, goldBorder, goldBright)
                    StatCard("🟢 Online", "$onlineCount", Modifier.weight(1f), cardDark, goldBorder, Color(0xFF4CAF50))
                    StatCard("⚫ Offline", "$offlineCount", Modifier.weight(1f), cardDark, goldBorder, Color(0xFFFFB300))
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("💰 Total Earning", "₹$allTimeEarning", Modifier.weight(1f), cardDark, goldBorder, goldBright)
                    StatCard("📊 Today's Earning", "₹$todayEarning", Modifier.weight(1f), cardDark, goldBorder, Color(0xFF4CAF50))
                }
            }
        }
    }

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
