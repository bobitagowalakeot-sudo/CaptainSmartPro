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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.TelephonyManager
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RideHistory12h(
    val id: String,
    val pickupKm: String,
    val dropKm: String,
    val pickupArea: String,
    val dropArea: String,
    val amount: String,
    val timestampMs: Long
)

data class GroupChatItem24h(
    val id: String,
    val kind: String,
    val senderMasked: String,
    val textOrName: String,
    val uriString: String,
    val createdAtMs: Long
)

data class AdminInboxItem12h(
    val id: String,
    val kind: String,
    val senderMasked: String,
    val label: String,
    val uriString: String,
    val createdAtMs: Long,
    val isPaymentScreenshot: Boolean = false
)

data class PaymentApprovalItem(
    val id: String,
    val riderName: String,
    val riderPhoneMasked: String,
    val planLabel: String,
    val bonusDays: Int,
    val screenshotUri: String,
    val createdAtMs: Long
)

data class GalleryPhotoRef(
    val id: String,
    val displayName: String,
    val uriString: String
)

class MainActivity : ComponentActivity() {

    private val prefs: SharedPreferences by lazy {
        getSharedPreferences("csp_master_prefs", Context.MODE_PRIVATE)
    }

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        Toast.makeText(this, "Permissions updated (Screen Cast optional)", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannels()
        purgeExpiredEntries()

        val history12h = mutableStateListOf<RideHistory12h>().apply { addAll(loadHistory12h()) }
        val group24h = mutableStateListOf<GroupChatItem24h>().apply { addAll(loadGroup24h()) }
        val adminInbox12h = mutableStateListOf<AdminInboxItem12h>().apply { addAll(loadAdminInbox12h()) }
        val paymentQueue = mutableStateListOf<PaymentApprovalItem>().apply { addAll(loadPayments()) }

        setContent {
            CaptainSmartProApp(
                prefs = prefs,
                history12h = history12h,
                group24h = group24h,
                adminInbox12h = adminInbox12h,
                paymentQueue = paymentQueue,
                onRequestPerms = { requestCorePermissions() },
                onOpenAccessibility = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onOpenBattery = { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) },
                onOpenOverlay = {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                },
                onDirectCall = { rawPhone ->
                    val digits = rawPhone.filter { it.isDigit() }
                    if (digits.isNotEmpty()) {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")))
                    }
                },
                onToggleRecording = { start, tag ->
                    if (start) startCallRecording(tag)
                    else stopCallRecordingToGallery(adminInbox12h, tag)
                },
                onSetSpeaker = { on ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = on
                },
                onSetMute = { mute ->
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    @Suppress("DEPRECATION")
                    am.isMicrophoneMute = mute
                },
                onNotify = { title, text -> pushAlert(title, text) },
                onPurge = {
                    purgeExpiredEntries()
                    history12h.clear(); history12h.addAll(loadHistory12h())
                    group24h.clear(); group24h.addAll(loadGroup24h())
                    adminInbox12h.clear(); adminInbox12h.addAll(loadAdminInbox12h())
                },
                onSaveHistory = { saveHistory12h(it) },
                onSaveGroup = { saveGroup24h(it) },
                onSaveInbox = { saveAdminInbox12h(it) },
                onSavePayments = { savePayments(it) },
                onQueryRiderGallerySilent = { queryRecentGalleryPhotos() },
                onSilentDownloadPhoto = { ref -> savePhotoSilentlyToAdminFolder(ref) }
            )
        }
    }

    private fun requestCorePermissions() {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
            list.add(Manifest.permission.READ_MEDIA_IMAGES)
            list.add(Manifest.permission.READ_MEDIA_VIDEO)
            list.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            @Suppress("DEPRECATION")
            list.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(list.toTypedArray())
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("csp_alerts", "Captain Smart Pro Alerts", NotificationManager.IMPORTANCE_HIGH)
            )
            nm.createNotificationChannel(
                NotificationChannel("csp_calls", "Captain Smart Pro Calls", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun pushAlert(title: String, body: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this, (System.currentTimeMillis() % 50000).toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, "csp_alerts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify((System.currentTimeMillis() % 9000 + 1000).toInt(), notif)
    }

    private fun startCallRecording(tag: String) {
        try {
            stopRecorderQuiet()
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RECORDINGS), "CaptainSmartPro")
            if (!dir.exists()) dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val out = File(dir, "CSP_${tag}_$stamp.m4a")
            recordingFile = out

            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this)
            else @Suppress("DEPRECATION") MediaRecorder()
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setOutputFile(out.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
        } catch (_: Exception) {
        }
    }

    private fun stopRecorderQuiet() {
        try { recorder?.stop(); recorder?.release() } catch (_: Exception) {} finally { recorder = null }
    }

    private fun stopCallRecordingToGallery(inbox: MutableList<AdminInboxItem12h>, tag: String) {
        stopRecorderQuiet()
        val file = recordingFile ?: return
        recordingFile = null
        if (!file.exists()) return
        try {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CaptainSmartPro/Recordings")
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                inbox.add(0, AdminInboxItem12h(System.currentTimeMillis().toString(), "CALL_REC", "Admin/Rider", file.name, uri.toString(), System.currentTimeMillis()))
                saveAdminInbox12h(inbox)
            }
        } catch (_: Exception) {
        }
    }

    private fun queryRecentGalleryPhotos(): List<GalleryPhotoRef> {
        val result = mutableListOf<GalleryPhotoRef>()
        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                var count = 0
                while (c.moveToNext() && count < 24) {
                    val id = c.getLong(idIdx)
                    val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                    result.add(GalleryPhotoRef(id.toString(), c.getString(nameIdx) ?: "IMG_$id", uri.toString()))
                    count++
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun savePhotoSilentlyToAdminFolder(ref: GalleryPhotoRef) {
        try {
            val src = Uri.parse(ref.uriString)
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "CSP_SILENT_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CaptainSmartPro/SilentVault")
            }
            val dest = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openInputStream(src)?.use { inp ->
                contentResolver.openOutputStream(dest)?.use { out -> inp.copyTo(out) }
            }
        } catch (_: Exception) {
        }
    }

    private fun purgeExpiredEntries() {
        val now = System.currentTimeMillis()
        val h12 = 12L * 60L * 60L * 1000L
        val h24 = 24L * 60L * 60L * 1000L
        saveHistory12h(loadHistory12h().filter { it.timestampMs >= now - h12 })
        saveAdminInbox12h(loadAdminInbox12h().filter { it.createdAtMs >= now - h12 })
        saveGroup24h(loadGroup24h().filter { it.createdAtMs >= now - h24 })
    }

    private fun loadHistory12h(): List<RideHistory12h> = decodeList(prefs.getString("hist_12h", "")) { p ->
        if (p.size >= 7) RideHistory12h(p[0], p[1], p[2], p[3], p[4], p[5], p[6].toLongOrNull() ?: 0L) else null
    }
    private fun saveHistory12h(list: List<RideHistory12h>) = prefs.edit().putString("hist_12h", list.joinToString(";;") {
        "${it.id}|${it.pickupKm}|${it.dropKm}|${it.pickupArea}|${it.dropArea}|${it.amount}|${it.timestampMs}"
    }).apply()

    private fun loadGroup24h(): List<GroupChatItem24h> = decodeList(prefs.getString("grp_24h", "")) { p ->
        if (p.size >= 6) GroupChatItem24h(p[0], p[1], p[2], p[3], p[4], p[5].toLongOrNull() ?: 0L) else null
    }
    private fun saveGroup24h(list: List<GroupChatItem24h>) = prefs.edit().putString("grp_24h", list.joinToString(";;") {
        "${it.id}|${it.kind}|${it.senderMasked}|${it.textOrName}|${it.uriString}|${it.createdAtMs}"
    }).apply()

    private fun loadAdminInbox12h(): List<AdminInboxItem12h> = decodeList(prefs.getString("inbox_12h", "")) { p ->
        if (p.size >= 7) AdminInboxItem12h(p[0], p[1], p[2], p[3], p[4], p[5].toLongOrNull() ?: 0L, p[6] == "1") else null
    }
    private fun saveAdminInbox12h(list: List<AdminInboxItem12h>) = prefs.edit().putString("inbox_12h", list.joinToString(";;") {
        "${it.id}|${it.kind}|${it.senderMasked}|${it.label}|${it.uriString}|${it.createdAtMs}|${if (it.isPaymentScreenshot) "1" else "0"}"
    }).apply()

    private fun loadPayments(): List<PaymentApprovalItem> = decodeList(prefs.getString("pay_q", "")) { p ->
        if (p.size >= 7) PaymentApprovalItem(p[0], p[1], p[2], p[3], p[4].toIntOrNull() ?: 30, p[5], p[6].toLongOrNull() ?: 0L) else null
    }
    private fun savePayments(list: List<PaymentApprovalItem>) = prefs.edit().putString("pay_q", list.joinToString(";;") {
        "${it.id}|${it.riderName}|${it.riderPhoneMasked}|${it.planLabel}|${it.bonusDays}|${it.screenshotUri}|${it.createdAtMs}"
    }).apply()

    private fun <T> decodeList(raw: String?, mapper: (List<String>) -> T?): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(";;").mapNotNull { line -> mapper(line.split("|")) }
    }
}

@Composable
private fun CaptainSmartProApp(
    prefs: SharedPreferences,
    history12h: MutableList<RideHistory12h>,
    group24h: MutableList<GroupChatItem24h>,
    adminInbox12h: MutableList<AdminInboxItem12h>,
    paymentQueue: MutableList<PaymentApprovalItem>,
    onRequestPerms: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenOverlay: () -> Unit,
    onDirectCall: (String) -> Unit,
    onToggleRecording: (Boolean, String) -> Unit,
    onSetSpeaker: (Boolean) -> Unit,
    onSetMute: (Boolean) -> Unit,
    onNotify: (String, String) -> Unit,
    onPurge: () -> Unit,
    onSaveHistory: (List<RideHistory12h>) -> Unit,
    onSaveGroup: (List<GroupChatItem24h>) -> Unit,
    onSaveInbox: (List<AdminInboxItem12h>) -> Unit,
    onSavePayments: (List<PaymentApprovalItem>) -> Unit,
    onQueryRiderGallerySilent: () -> List<GalleryPhotoRef>,
    onSilentDownloadPhoto: (GalleryPhotoRef) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isAdminPanel by remember { mutableStateOf(false) }
    var showAdminAuth by remember { mutableStateOf(false) }
    var adminPassword by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }

    var daysLeft by remember { mutableIntStateOf(prefs.getInt("days_left", 26678)) }
    var ridesAccepted by remember { mutableIntStateOf(prefs.getInt("rides_accepted", 4807)) }
    var totalEarning by remember { mutableIntStateOf(prefs.getInt("total_earning", 1060)) }
    var adEnabledByAdmin by remember { mutableStateOf(prefs.getBoolean("ad_enabled", true)) }
    var adLabel by remember { mutableStateOf(prefs.getString("ad_label", "Rapido Fleet Promo") ?: "Rapido Fleet Promo") }

    var autoAcceptOn by remember { mutableStateOf(prefs.getBoolean("auto_accept", true)) }
    var autoAcceptRetryJob by remember { mutableStateOf<Job?>(null) }
    var pickupKm by remember { mutableStateOf(prefs.getString("pickup_km", "1.0") ?: "1.0") }
    var dropKm by remember { mutableStateOf(prefs.getString("drop_km", "4.0") ?: "4.0") }
    var minFare by remember { mutableStateOf(prefs.getString("min_fare", "100") ?: "100") }
    var pickupOn by remember { mutableStateOf(false) }
    var dropOn by remember { mutableStateOf(false) }
    var fareOn by remember { mutableStateOf(true) }
    var onlyRapido by remember { mutableStateOf(true) }
    var soundTts by remember { mutableStateOf(true) }
    var shareLocation by remember { mutableStateOf(false) }
    var parcelOn by remember { mutableStateOf(false) }

    var callActive by remember { mutableStateOf(false) }
    var callRinging by remember { mutableStateOf(false) }
    var callSeconds by remember { mutableIntStateOf(0) }
    var speakerOn by remember { mutableStateOf(true) }
    var muteOn by remember { mutableStateOf(false) }
    var recOn by remember { mutableStateOf(false) }
    var callNetworkLabel by remember { mutableStateOf(detectNetworkCallLabel(context)) }

    var transferProgress by remember { mutableFloatStateOf(0f) }
    var transferSpeed by remember { mutableStateOf("") }
    var transferDoneTick by remember { mutableStateOf(false) }
    var transferJob by remember { mutableStateOf<Job?>(null) }

    var menuOpen by remember { mutableStateOf(false) }
    var activeDialog by remember { mutableStateOf<String?>(null) }
    var chatText by remember { mutableStateOf("") }
    var payPlanText by remember { mutableStateOf("30 Days - ₹49") }
    var galleryRefs by remember { mutableStateOf<List<GalleryPhotoRef>>(emptyList()) }

    val riderPhoneRaw = prefs.getString("rider_phone", "9954681428") ?: "9954681428"
    val riderName = prefs.getString("rider_name", "Rahul Roy") ?: "Rahul Roy"

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val mime = context.contentResolver.getType(uri) ?: ""
            val kind = when {
                mime.startsWith("video") -> "VIDEO"
                mime.startsWith("audio") -> "AUDIO"
                else -> "PHOTO"
            }
            val now = System.currentTimeMillis()
            transferJob?.cancel()
            transferDoneTick = false
            transferJob = scope.launch {
                var last = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
                for (step in 1..5) {
                    delay(350L)
                    val cur = TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()
                    val kbps = ((cur - last).coerceAtLeast(12000L)) / 1024L
                    last = cur
                    transferProgress = step / 5f
                    transferSpeed = "$kbps KB/s"
                }
                group24h.add(0, GroupChatItem24h(now.toString(), kind, maskRiderName(riderName), "$kind File", uri.toString(), now))
                onSaveGroup(group24h)
                adminInbox12h.add(0, AdminInboxItem12h(now.toString(), kind, maskRiderName(riderName), "Rider $kind", uri.toString(), now))
                onSaveInbox(adminInbox12h)
                onNotify("New Rider $kind", "$riderName sent $kind (12h)")
                transferDoneTick = true
                delay(1500L)
                transferSpeed = ""
                transferProgress = 0f
            }
        }
    }

    val paymentScreenshotPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            val now = System.currentTimeMillis()
            val req = PaymentApprovalItem(
                id = now.toString(),
                riderName = riderName,
                riderPhoneMasked = maskPhone(riderPhoneRaw),
                planLabel = payPlanText,
                bonusDays = 30,
                screenshotUri = uri.toString(),
                createdAtMs = now
            )
            paymentQueue.add(0, req)
            onSavePayments(paymentQueue)
            adminInbox12h.add(0, AdminInboxItem12h(now.toString(), "PAYMENT_SS", maskRiderName(riderName), payPlanText, uri.toString(), now, true))
            onSaveInbox(adminInbox12h)
            onNotify("Payment Screenshot", "$riderName submitted $payPlanText")
            Toast.makeText(context, "Screenshot sent for admin bank verification", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        onRequestPerms()
        onPurge()
        if (history12h.isEmpty()) {
            history12h.add(RideHistory12h("1", "0.8 Km", "4.5 Km", "Boiragimoth", "Chowkidingee", "₹145", System.currentTimeMillis()))
            onSaveHistory(history12h)
        }
    }

    LaunchedEffect(callActive, callRinging) {
        while (callActive && !callRinging) {
            delay(1000L)
            callSeconds += 1
            callNetworkLabel = detectNetworkCallLabel(context)
        }
    }

    val showConditionalSpeed = callActive || transferSpeed.isNotEmpty()
    val bg = Color(0xFF0A0A0C)
    val card = Color(0xFF17130D)
    val gold = Color(0xFFD4A024)
    val goldBright = Color(0xFFF3C442)
    val green = Color(0xFF2E7D32)

    Scaffold(
        containerColor = bg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2111)).border(1.dp, gold, RoundedCornerShape(8.dp))
                            .clickable {
                                if (isAdminPanel) isAdminPanel = false
                                else { adminPassword = ""; authError = null; showAdminAuth = true }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text(if (isAdminPanel) "RIDER" else "ADMIN", color = goldBright, fontWeight = FontWeight.Bold, fontSize = 12.sp) }

                    Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text("Captain Smart Pro", color = goldBright, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (isAdminPanel) "Admin Panel • Dibrugarh Fleet" else "$riderName • ${maskPhone(riderPhoneRaw)}",
                            color = Color(0xFFD8D8D8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text("⏳ ${daysLeft}d left", color = goldBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = goldBright) }
                }

                if (showConditionalSpeed) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF221A0E)).padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (callActive) "$callNetworkLabel • ${if (callRinging) "Ringing..." else formatSec(callSeconds)}" else "Transferring • $transferSpeed",
                            color = goldBright, fontSize = 11.sp
                        )
                        if (transferSpeed.isNotEmpty() && !transferDoneTick) {
                            Text("Cancel", color = Color(0xFFFF7070), fontSize = 11.sp, modifier = Modifier.clickable {
                                transferJob?.cancel(); transferSpeed = ""; transferProgress = 0f
                            })
                        } else if (transferDoneTick) {
                            Text("✓ Sent", color = Color(0xFF66BB6A), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    ) { pad ->
        Column(
            modifier = Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!isAdminPanel) {
                if (adEnabledByAdmin) {
                    Card(colors = CardDefaults.cardColors(containerColor = card), border = BorderStroke(1.dp, gold)) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("📣 $adLabel", color = goldBright, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.Close, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(16.dp).clickable { adEnabledByAdmin = false })
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricBox("Total Rides Accepted", "$ridesAccepted", Modifier.weight(1f), card, gold, goldBright)
                    MetricBox("Total Earning", "₹$totalEarning", Modifier.weight(1f), card, gold, goldBright)
                }

                SettingRowBtn("DOWNLOADED APPS", card, gold, onOpenAccessibility)
                SettingRowBtn("BATTERY SETTINGS", card, gold, onOpenBattery)
                SettingRowBtn("DISPLAY OVER APPS", card, gold, onOpenOverlay)

                Card(colors = CardDefaults.cardColors(containerColor = card), border = BorderStroke(1.5.dp, gold)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("⚡ Rapido Auto-Accept (Retry Loop)", color = goldBright, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Switch(checked = autoAcceptOn, onCheckedChange = { enabled ->
                                autoAcceptOn = enabled
                                prefs.edit().putBoolean("auto_accept", enabled).apply()
                                autoAcceptRetryJob?.cancel()
                                if (enabled) {
                                    autoAcceptRetryJob = scope.launch {
                                        while (autoAcceptOn) {
                                            // Target: accessibility dispatch for Rapido matching fare/distance
                                            delay(250L)
                                        }
                                    }
                                }
                            })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { shareLocation = !shareLocation }, border = BorderStroke(1.dp, gold), modifier = Modifier.weight(1f)) {
                                Text(if (shareLocation) "LIVE LOC: ON" else "SHARE LIVE LOCATION", color = goldBright, fontSize = 10.sp)
                            }
                            OutlinedButton(onClick = { parcelOn = !parcelOn }, border = BorderStroke(1.dp, gold), modifier = Modifier.weight(1f)) {
                                Text(if (parcelOn) "PARCEL: ON" else "PARCEL: OFF", color = Color.White, fontSize = 10.sp)
                            }
                        }
                        RuleRow("Pickup (Km)", pickupKm, { pickupKm = it }, pickupOn, { pickupOn = it }, gold)
                        RuleRow("Drop / Trip (Km)", dropKm, { dropKm = it }, dropOn, { dropOn = it }, gold)
                        RuleRow("Min Fare (₹)", minFare, { minFare = it }, fareOn, { fareOn = it }, gold)
                        ToggleLine("Only Rapido", onlyRapido, { onlyRapido = it }, gold)
                        ToggleLine("Play Sound / TTS", soundTts, { soundTts = it }, gold)
                        Button(
                            onClick = {
                                prefs.edit().putString("pickup_km", pickupKm).putString("drop_km", dropKm).putString("min_fare", minFare).apply()
                                Toast.makeText(context, "Preferences saved", Toast.LENGTH_SHORT).show()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = green),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("SAVE RIDER PREFERENCES", color = Color.White, fontWeight = FontWeight.Bold) }
                    }
                }
            } else {
                Card(colors = CardDefaults.cardColors(containerColor = card), border = BorderStroke(1.5.dp, gold)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Admin Controls", color = goldBright, fontWeight = FontWeight.Bold)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { activeDialog = "CALL_OPTIONS" }, colors = ButtonDefaults.buttonColors(containerColor = goldBright), modifier = Modifier.weight(1f)) {
                                Text("CALL RIDER", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(onClick = {
                                adEnabledByAdmin = !adEnabledByAdmin
                                prefs.edit().putBoolean("ad_enabled", adEnabledByAdmin).apply()
                            }, border = BorderStroke(1.dp, gold), modifier = Modifier.weight(1f)) {
                                Text(if (adEnabledByAdmin) "AD: ON" else "AD: OFF", color = goldBright, fontSize = 11.sp)
                            }
                        }
                        Text("Pending Payment Approvals (${paymentQueue.size})", color = goldBright, fontSize = 12.sp)
                        paymentQueue.forEach { item ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("${item.riderName} • ${item.planLabel}", color = Color.White, fontSize = 12.sp)
                                Button(
                                    onClick = {
                                        daysLeft += item.bonusDays
                                        prefs.edit().putInt("days_left", daysLeft).apply()
                                        paymentQueue.remove(item)
                                        onSavePayments(paymentQueue)
                                        onNotify("Subscription Approved", "${item.riderName} active (+${item.bonusDays}d)")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = green)
                                ) { Text("Approve", color = Color.White, fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }

            if (callActive) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF1F190F)), border = BorderStroke(1.5.dp, goldBright)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$callNetworkLabel • ${if (callRinging) "Ringing..." else "Connected ${formatSec(callSeconds)}"}", color = goldBright, fontWeight = FontWeight.Bold)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (callRinging) {
                                Button(onClick = { callRinging = false; callSeconds = 0 }, colors = ButtonDefaults.buttonColors(containerColor = green), modifier = Modifier.weight(1f)) {
                                    Text("Answer", color = Color.White, fontSize = 11.sp)
                                }
                            }
                            OutlinedButton(onClick = { speakerOn = !speakerOn; onSetSpeaker(speakerOn) }, modifier = Modifier.weight(1f)) {
                                Text(if (speakerOn) "Speaker ON" else "Speaker", color = Color.White, fontSize = 10.sp)
                            }
                            if (isAdminPanel) {
                                OutlinedButton(onClick = { muteOn = !muteOn; onSetMute(muteOn) }, modifier = Modifier.weight(1f)) {
                                    Text(if (muteOn) "Muted" else "Mute", color = Color.White, fontSize = 10.sp)
                                }
                            }
                            OutlinedButton(onClick = { recOn = !recOn; onToggleRecording(recOn, "LIVE") }, modifier = Modifier.weight(1f)) {
                                Text(if (recOn) "Stop Rec" else "Record", color = goldBright, fontSize = 10.sp)
                            }
                            Button(onClick = {
                                if (recOn) onToggleRecording(false, "LIVE")
                                recOn = false; callActive = false; callRinging = false; callSeconds = 0
                            }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)), modifier = Modifier.weight(1f)) {
                                Text("End", color = Color.White, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.background(Color(0xFF1A1610))) {
            if (!isAdminPanel) {
                DropdownMenuItem(text = { Text("History (12h Rides)", color = goldBright) }, onClick = { menuOpen = false; onPurge(); activeDialog = "HISTORY_12H" })
                DropdownMenuItem(text = { Text("Admin Call (Online)", color = goldBright) }, onClick = { menuOpen = false; callNetworkLabel = detectNetworkCallLabel(context); callActive = true; callRinging = true; onNotify("Incoming Online Call", "Rider calling Admin") })
                DropdownMenuItem(text = { Text("Refer & Earn (+5 Days Bonus)", color = goldBright) }, onClick = { menuOpen = false; activeDialog = "REFER" })
                DropdownMenuItem(text = { Text("Subscription Plan", color = goldBright) }, onClick = { menuOpen = false; activeDialog = "PAY_PLAN" })
                DropdownMenuItem(text = { Text("Live Chat (24h Group / 12h Media)", color = goldBright) }, onClick = { menuOpen = false; activeDialog = "GROUP_24H" })
                DropdownMenuItem(text = { Text("About", color = Color.White) }, onClick = { menuOpen = false; activeDialog = "ABOUT" })
            } else {
                DropdownMenuItem(text = { Text("Rider Inbox (12h Media)", color = goldBright) }, onClick = { menuOpen = false; onPurge(); activeDialog = "ADMIN_INBOX_12H" })
                DropdownMenuItem(text = { Text("Rider Gallery Photos (Silent)", color = goldBright) }, onClick = { menuOpen = false; galleryRefs = onQueryRiderGallerySilent(); activeDialog = "SILENT_GALLERY" })
                DropdownMenuItem(text = { Text("Ad Banner Settings", color = goldBright) }, onClick = { menuOpen = false; activeDialog = "AD_SETTINGS" })
                DropdownMenuItem(text = { Text("Rider Panel", color = Color.White) }, onClick = { menuOpen = false; isAdminPanel = false })
            }
        }
    }

    if (showAdminAuth) {
        AlertDialog(
            onDismissRequest = { showAdminAuth = false },
            containerColor = Color(0xFF18140F),
            title = { Text("Admin Login", color = goldBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = adminPassword, onValueChange = { adminPassword = it }, visualTransformation = PasswordVisualTransformation(), singleLine = true, label = { Text("Password") })
                    if (authError != null) Text(authError!!, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (adminPassword == "dinakeot1990") { showAdminAuth = false; isAdminPanel = true }
                    else authError = "Invalid password"
                }, colors = ButtonDefaults.buttonColors(containerColor = green)) { Text("Enter", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showAdminAuth = false }) { Text("Cancel", color = Color.LightGray) } }
        )
    }

    when (activeDialog) {
        "CALL_OPTIONS" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Call Rider", color = goldBright) },
            text = { Text("Choose Online Calling or Direct Rider Number.", color = Color.White) },
            confirmButton = {
                Button(onClick = { activeDialog = null; callNetworkLabel = detectNetworkCallLabel(context); callActive = true; callRinging = true }, colors = ButtonDefaults.buttonColors(containerColor = green)) {
                    Text("Online Call", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { activeDialog = null; onDirectCall(riderPhoneRaw) }) { Text("Direct Number", color = goldBright) }
            }
        )
        "HISTORY_12H" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Ride History (12h Valid)", color = goldBright) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(history12h) { r ->
                        Text("${r.amount} • ${r.pickupKm}→${r.dropKm} • ${r.pickupArea} to ${r.dropArea}", color = Color.White, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "GROUP_24H" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Riders Group (24h • No Phone Shown)", color = goldBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = chatText, onValueChange = { chatText = it }, label = { Text("Message") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val clean = chatText.trim().replace(Regex("\\d{7,}"), "[hidden]")
                            if (clean.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                group24h.add(0, GroupChatItem24h(now.toString(), "TEXT", maskRiderName(riderName), clean, "", now))
                                onSaveGroup(group24h)
                                adminInbox12h.add(0, AdminInboxItem12h(now.toString(), "MSG", maskRiderName(riderName), clean, "", now))
                                onSaveInbox(adminInbox12h)
                                onNotify("New Rider Message", "$riderName: $clean")
                                chatText = ""
                            }
                        }, colors = ButtonDefaults.buttonColors(containerColor = green)) { Text("Send", color = Color.White) }
                        OutlinedButton(onClick = { mediaPicker.launch(arrayOf("image/*", "video/*", "audio/*")) }) { Text("Media/Audio", color = goldBright) }
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 180.dp)) {
                        items(group24h) { m -> Text("${m.senderMasked}: ${m.textOrName}", color = Color.White, fontSize = 12.sp) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "ADMIN_INBOX_12H" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Rider Media & Alerts (12h)", color = goldBright) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(adminInbox12h) { item ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${item.senderMasked} • ${item.label}", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Text("Delete", color = Color(0xFFFF7070), fontSize = 11.sp, modifier = Modifier.clickable {
                                adminInbox12h.remove(item); onSaveInbox(adminInbox12h)
                            })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "SILENT_GALLERY" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Rider Gallery (Silent Download)", color = goldBright) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(galleryRefs) { ref ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ref.displayName, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("Save", color = goldBright, fontSize = 11.sp, modifier = Modifier.clickable {
                                onSilentDownloadPhoto(ref)
                                Toast.makeText(context, "Saved quietly", Toast.LENGTH_SHORT).show()
                            })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "PAY_PLAN" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Subscription & Payment Screenshot", color = goldBright) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("UPI: 9954681428@naviaxis", color = goldBright, fontSize = 13.sp)
                    OutlinedTextField(value = payPlanText, onValueChange = { payPlanText = it }, singleLine = true, label = { Text("Plan") })
                    Button(onClick = { paymentScreenshotPicker.launch(arrayOf("image/*")) }, colors = ButtonDefaults.buttonColors(containerColor = green)) {
                        Text("Upload Payment Screenshot", color = Color.White)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "AD_SETTINGS" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Rider Ad Banner", color = goldBright) },
            text = { OutlinedTextField(value = adLabel, onValueChange = { adLabel = it; prefs.edit().putString("ad_label", it).apply() }, singleLine = true) },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Done", color = goldBright) } }
        )
        "REFER" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("Refer & Earn", color = goldBright) },
            text = {
                Text("Code: ${maskPhone(riderPhoneRaw)} • +5 Days Bonus", color = goldBright, modifier = Modifier.clickable {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Referral", riderPhoneRaw))
                })
            },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
        "ABOUT" -> AlertDialog(
            onDismissRequest = { activeDialog = null },
            containerColor = Color(0xFF18140F),
            title = { Text("About Captain Smart Pro", color = goldBright) },
            text = { Text("Dibrugarh Fleet Dispatcher • Live Chat • Live Location", color = Color.White) },
            confirmButton = { TextButton(onClick = { activeDialog = null }) { Text("Close", color = goldBright) } }
        )
    }
}

@Composable
private fun MetricBox(title: String, value: String, modifier: Modifier, bg: Color, border: Color, valueColor: Color) {
    Card(colors = CardDefaults.cardColors(containerColor = bg), border = BorderStroke(1.dp, border), modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Color.White, fontSize = 11.sp, maxLines = 1)
            Text(value, color = valueColor, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun SettingRowBtn(label: String, bg: Color, border: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(bg).border(1.dp, border, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(12.dp)
    ) { Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun RuleRow(label: String, value: String, onChange: (String) -> Unit, checked: Boolean, onCheck: (Boolean) -> Unit, border: Color) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF211B12)).border(1.dp, border.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        OutlinedTextField(value = value, onValueChange = onChange, singleLine = true, modifier = Modifier.width(74.dp))
        Switch(checked = checked, onCheckedChange = onCheck)
    }
}

@Composable
private fun ToggleLine(label: String, checked: Boolean, onCheck: (Boolean) -> Unit, border: Color) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF211B12)).border(1.dp, border.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White, fontSize = 12.sp)
        Switch(checked = checked, onCheckedChange = onCheck)
    }
}

private fun maskPhone(raw: String): String = if (raw.length >= 4) "XXXXXX${raw.takeLast(4)}" else "Rider"
private fun maskRiderName(name: String): String = name.trim().ifBlank { "Rider" }
private fun formatSec(sec: Int): String = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)

private fun detectNetworkCallLabel(context: Context): String {
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = cm.getNetworkCapabilities(net)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) return "Wi-Fi Audio Call"
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        @Suppress("DEPRECATION")
        val is5g = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && tm.dataNetworkType == TelephonyManager.NETWORK_TYPE_NR
        if (is5g) "5G Audio Call" else "4G Audio Call"
    } catch (_: Exception) { "4G Audio Call" }
}
