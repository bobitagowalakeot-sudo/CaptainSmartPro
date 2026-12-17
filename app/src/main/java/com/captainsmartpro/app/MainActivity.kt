package com.captainsmartpro.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val database by lazy { FirebaseDatabase.getInstance(CAPTAIN_SMART_PRO_DB_URL) }

    private val prefs by lazy { getSharedPreferences("captain_smart_pro_prefs", MODE_PRIVATE) }

    private var isAdminMode: Boolean = false
    private var isAdminDeviceVerified: Boolean = false
    private var selectedPlatform: String = ACTIVE_RIDE_PLATFORM_DEFAULT
    private var selectedVehicle: VehicleType = VehicleType.BIKE

    private var riderName: String = ""
    private var riderPhone: String = ""
    private var isOnline: Boolean = false
    private var isSharingLocation: Boolean = false
    private var riderLat: Double? = null
    private var riderLng: Double? = null
    private var lastLocationUpdatedAt: Long = 0L
    private var isRemoteScreenViewEnabled: Boolean = false
    private var remoteScreenRequestedAt: Long = 0L

    private var selectedPhotoBitmap: Bitmap? = null
    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    private var recordedAudioFile: File? = null
    private var isRecordingAudio: Boolean = false
    private var recordingSeconds: Int = 0

    private lateinit var tvHeaderStatus: TextView
    private lateinit var tvRiderSummary: TextView
    private lateinit var tvLiveTelemetry: TextView
    private lateinit var tvVoiceTimer: TextView
    private lateinit var tvHistoryList: TextView
    private lateinit var ivHdPreview: ImageView
    private lateinit var adminSectionContainer: LinearLayout
    private lateinit var riderSectionContainer: LinearLayout

    private val recordingTickRunnable = object : Runnable {
        override fun run() {
            if (!isRecordingAudio) return
            recordingSeconds += 1
            val mm = recordingSeconds / 60
            val ss = recordingSeconds % 60
            tvVoiceTimer.text = String.format(Locale.US, "Voice Recorder (Max 2m): %02d:%02d", mm, ss)
            if (recordingSeconds >= 120) {
                stopVoiceRecording(autoCompleted = true)
                return
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val periodicSyncRunnable = object : Runnable {
        override fun run() {
            purgeExpired12HourRecords()
            refreshTelemetryLabels()
            mainHandler.postDelayed(this, 15_000L)
        }
    }

    private val pickHdPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        handlePickedHdPhoto(uri)
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val grantedCount = result.values.count { it }
        Toast.makeText(
            this,
            "Permissions updated ($grantedCount granted)",
            Toast.LENGTH_SHORT
        ).show()
        refreshTelemetryLabels()
    }

    companion object {
        private const val ADMIN_PASSWORD = "dinakeot1990"
        private const val SECURITY_QUESTION_PROMPT = "What is your wife name?"
        private const val EXPECTED_WIFE_ANSWER = "bobita gowala keot"
        private const val TWELVE_HOURS_MS = 12L * 60L * 60L * 1000L
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt().coerceAtLeast(0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!RiderActionHelper.isAppValidUntil2099()) {
            Toast.makeText(this, "App validity window expired", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        loadSavedState()
        ensureFirebaseAuthSession()
        buildScreenLayout()
        syncRiderProfileToFirebase(silent = true)
        purgeExpired12HourRecords()
        refreshTelemetryLabels()
    }

    override fun onStart() {
        super.onStart()
        mainHandler.removeCallbacks(periodicSyncRunnable)
        mainHandler.post(periodicSyncRunnable)
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(periodicSyncRunnable)
        if (isRecordingAudio) {
            stopVoiceRecording(autoCompleted = false)
        }
        releaseMediaPlayer()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        releaseMediaPlayer()
    }

    private fun loadSavedState() {
        riderName = prefs.getString("rider_name", "") ?: ""
        riderPhone = prefs.getString("rider_phone", "") ?: ""
        selectedPlatform = prefs.getString("active_platform", ACTIVE_RIDE_PLATFORM_DEFAULT)
            ?.takeIf { it.isNotBlank() } ?: ACTIVE_RIDE_PLATFORM_DEFAULT
        selectedVehicle = VehicleType.fromKey(prefs.getString("vehicle_type", VehicleType.BIKE.key))
            ?: VehicleType.BIKE
        isOnline = prefs.getBoolean("is_online", false)
        isSharingLocation = prefs.getBoolean("is_sharing_location", false)
        isRemoteScreenViewEnabled = prefs.getBoolean("remote_screen_enabled", false)
        remoteScreenRequestedAt = prefs.getLong("remote_screen_requested_at", 0L)
        isAdminDeviceVerified = prefs.getBoolean("admin_device_verified", false)

        val latStr = prefs.getString("rider_lat", null)
        val lngStr = prefs.getString("rider_lng", null)
        riderLat = latStr?.toDoubleOrNull()
        riderLng = lngStr?.toDoubleOrNull()
        lastLocationUpdatedAt = prefs.getLong("last_loc_updated_at", 0L)
    }

    private fun saveState() {
        prefs.edit()
            .putString("rider_name", riderName)
            .putString("rider_phone", riderPhone)
            .putString("active_platform", selectedPlatform)
            .putString("vehicle_type", selectedVehicle.key)
            .putBoolean("is_online", isOnline)
            .putBoolean("is_sharing_location", isSharingLocation)
            .putBoolean("remote_screen_enabled", isRemoteScreenViewEnabled)
            .putLong("remote_screen_requested_at", remoteScreenRequestedAt)
            .putBoolean("admin_device_verified", isAdminDeviceVerified)
            .putString("rider_lat", riderLat?.toString())
            .putString("rider_lng", riderLng?.toString())
            .putLong("last_loc_updated_at", lastLocationUpdatedAt)
            .apply()
    }

    private fun ensureFirebaseAuthSession() {
        if (auth.currentUser != null) return
        val email = prefs.getString("firebase_auth_email", "")?.trim().orEmpty()
        val password = prefs.getString("firebase_auth_password", "").orEmpty()
        if (email.isNotEmpty() && password.isNotEmpty()) {
            auth.signInWithEmailAndPassword(email, password)
                .addOnCompleteListener(this, object : OnCompleteListener<com.google.firebase.auth.AuthResult> {
                    override fun onComplete(task: Task<com.google.firebase.auth.AuthResult>) {
                        if (task.isSuccessful) {
                            refreshTelemetryLabels()
                        }
                    }
                })
        }
    }

    private fun buildScreenLayout() {
        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0D1117"))
            fillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        rootScroll.addView(container)

        val tvTitle = TextView(this).apply {
            text = "CAPTAIN SMART PRO"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
        }
        container.addView(tvTitle)

        tvHeaderStatus = TextView(this).apply {
            setTextColor(Color.parseColor("#8B949E"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(12))
        }
        container.addView(tvHeaderStatus)

        // Mode switcher row (Rider vs Admin)
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnRiderMode = createActionButton("Rider Panel", "#1F6FEB") {
            isAdminMode = false
            applyPanelVisibility()
            refreshTelemetryLabels()
        }
        val btnAdminMode = createActionButton("Admin Panel", "#9E6A03") {
            promptAdminAccess()
        }

        val lpLeft = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        }
        val lpRight = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(6)
        }
        modeRow.addView(btnRiderMode, lpLeft)
        modeRow.addView(btnAdminMode, lpRight)
        container.addView(modeRow)

        // Platform selector row (Rapido active, Ola & Uber ready)
        val tvPlatformLabel = TextView(this).apply {
            text = "Ride Platform (Rapido Active • Ola & Uber Ready):"
            setTextColor(Color.parseColor("#E6EDF3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(6))
        }
        container.addView(tvPlatformLabel)

        val platformScroll = HorizontalScrollView(this)
        val platformRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        SUPPORTED_RIDE_PLATFORMS.forEach { platformName ->
            val pBtn = createActionButton(
                label = if (platformName == "Rapido") "$platformName (Active)" else "$platformName (Ready)",
                hexColor = if (selectedPlatform == platformName) "#238636" else "#21262D"
            ) {
                selectedPlatform = platformName
                saveState()
                syncRiderProfileToFirebase(silent = true)
                refreshTelemetryLabels()
                Toast.makeText(this, "Selected platform: $platformName", Toast.LENGTH_SHORT).show()
            }
            val pLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            platformRow.addView(pBtn, pLp)
        }
        platformScroll.addView(platformRow)
        container.addView(platformScroll)

        // Summary & telemetry card
        tvRiderSummary = TextView(this).apply {
            setTextColor(Color.parseColor("#E6EDF3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
            layoutParams = lp
        }
        container.addView(tvRiderSummary)

        tvLiveTelemetry = TextView(this).apply {
            setTextColor(Color.parseColor("#79C0FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
            layoutParams = lp
        }
        container.addView(tvLiveTelemetry)

        // Rider panel section
        riderSectionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        buildRiderPanel(riderSectionContainer)
        container.addView(riderSectionContainer)

        // Admin panel section
        adminSectionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        buildAdminPanel(adminSectionContainer)
        container.addView(adminSectionContainer)

        // 12-hour history & log section
        val tvHistoryTitle = TextView(this).apply {
            text = "12-Hour Auto-Expiring Activity & Rides:"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(16), 0, dp(6))
        }
        container.addView(tvHistoryTitle)

        tvHistoryList = TextView(this).apply {
            setTextColor(Color.parseColor("#C9D1D9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        container.addView(tvHistoryList)

        applyPanelVisibility()
        setContentView(rootScroll)
    }

    private fun buildRiderPanel(target: LinearLayout) {
        val etName = EditText(this).apply {
            hint = "Rider Name"
            setText(riderName)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        target.addView(etName)

        val etPhone = EditText(this).apply {
            hint = "Rider Mobile Number"
            setText(riderPhone)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            layoutParams = lp
        }
        target.addView(etPhone)

        val btnSaveProfile = createActionButton("Save Rider & Sync Firebase (12h)", "#238636") {
            val enteredName = etName.text?.toString()?.trim().orEmpty()
            val enteredPhone = etPhone.text?.toString()?.trim().orEmpty()
            if (enteredName.isEmpty() || enteredPhone.length < 10) {
                Toast.makeText(this, "Enter valid name and 10-digit mobile", Toast.LENGTH_SHORT).show()
                return@createActionButton
            }
            riderName = enteredName
            riderPhone = enteredPhone
            isOnline = true
            saveState()
            syncRiderProfileToFirebase(silent = false)
            refreshTelemetryLabels()
        }
        target.addView(btnSaveProfile, spacingLp(top = 8))

        val rowOnlineLoc = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = spacingLp(top = 8)
        }
        val btnToggleLoc = createActionButton("Toggle Live Location", "#1F6FEB") {
            requestLocationAndAudioPermissionsIfNeeded()
            isSharingLocation = !isSharingLocation
            if (isSharingLocation) {
                if (riderLat == null) riderLat = 27.4728
                if (riderLng == null) riderLng = 94.9120
                lastLocationUpdatedAt = System.currentTimeMillis()
            }
            saveState()
            syncRiderProfileToFirebase(silent = true)
            refreshTelemetryLabels()
        }
        val btnOpenMap = createActionButton("Open Google Map", "#30363D") {
            val profile = buildCurrentRiderProfile()
            RiderActionHelper.openRiderInGoogleMap(this, profile)
        }
        rowOnlineLoc.addView(btnToggleLoc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        rowOnlineLoc.addView(btnOpenMap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        target.addView(rowOnlineLoc)

        // Voice recorder (up to 2 minutes) & Live Voice Call
        tvVoiceTimer = TextView(this).apply {
            text = "Voice Recorder (Max 2m): 00:00"
            setTextColor(Color.parseColor("#FFA657"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = spacingLp(top = 12)
        }
        target.addView(tvVoiceTimer)

        val rowVoice = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = spacingLp(top = 6)
        }
        val btnRecordVoice = createActionButton("Record Voice (2m)", "#DA3633") {
            if (!isRecordingAudio) {
                startVoiceRecording()
            } else {
                stopVoiceRecording(autoCompleted = false)
            }
        }
        val btnPlayVoice = createActionButton("Play Voice", "#30363D") {
            playRecordedVoice()
        }
        val btnLiveVoiceCall = createActionButton("Live Voice Call", "#238636") {
            RiderActionHelper.callRider(this, riderPhone.ifBlank { null })
        }
        rowVoice.addView(btnRecordVoice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        rowVoice.addView(btnPlayVoice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginHorizontalDp(4) })
        rowVoice.addView(btnLiveVoiceCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        target.addView(rowVoice)

        // HD Photo & Payment Request & 3D Refer & Earn
        ivHdPreview = ImageView(this).apply {
            setBackgroundColor(Color.parseColor("#161B22"))
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(android.R.drawable.ic_menu_gallery)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(150)
            ).apply { topMargin = dp(10) }
        }
        target.addView(ivHdPreview)

        val rowMediaPay = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = spacingLp(top = 8)
        }
        val btnPickHdPhoto = createActionButton("Pick HD Photo", "#1F6FEB") {
            pickHdPhotoLauncher.launch("image/*")
        }
        val btnPaymentRequest = createActionButton("Payment Request", "#8957E5") {
            showPaymentRequestDialog()
        }
        val btnReferEarn3D = createActionButton("3D Refer & Earn", "#9E6A03") {
            show3dReferAndEarnDialog()
        }
        rowMediaPay.addView(btnPickHdPhoto, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        rowMediaPay.addView(btnPaymentRequest, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginHorizontalDp(4) })
        rowMediaPay.addView(btnReferEarn3D, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
        target.addView(rowMediaPay)

        val btnAccessibility = createActionButton("Enable Auto-Accept Accessibility Service", "#21262D") {
            try {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Accessibility Settings manually", Toast.LENGTH_SHORT).show()
            }
        }
        target.addView(btnAccessibility, spacingLp(top = 8))
    }

    private fun buildAdminPanel(target: LinearLayout) {
        val tvAdminHeading = TextView(this).apply {
            text = "Admin Control Center (12h Auto-Expiry • Remote Screen View)"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        target.addView(tvAdminHeading)

        val rowAdminActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = spacingLp(top = 8)
        }
        val btnToggleRemoteScreen = createActionButton("Remote Screen View (12h)", "#9E6A03") {
            isRemoteScreenViewEnabled = !isRemoteScreenViewEnabled
            remoteScreenRequestedAt = if (isRemoteScreenViewEnabled) System.currentTimeMillis() else 0L
            saveState()
            syncRiderProfileToFirebase(silent = true)
            refreshTelemetryLabels()
            Toast.makeText(
                this,
                if (isRemoteScreenViewEnabled) "Remote screen view enabled (12h)" else "Remote screen view turned off",
                Toast.LENGTH_SHORT
            ).show()
        }
        val btnPurgeNow = createActionButton("Clean Expired (12h)", "#DA3633") {
            purgeExpired12HourRecords()
            refreshTelemetryLabels()
            Toast.makeText(this, "Expired 12h records cleaned", Toast.LENGTH_SHORT).show()
        }
        rowAdminActions.addView(btnToggleRemoteScreen, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        rowAdminActions.addView(btnPurgeNow, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        target.addView(rowAdminActions)
    }

    private fun applyPanelVisibility() {
        riderSectionContainer.visibility = if (isAdminMode) View.GONE else View.VISIBLE
        adminSectionContainer.visibility = if (isAdminMode) View.VISIBLE else View.GONE
    }

    private fun promptAdminAccess() {
        if (isAdminMode && isAdminDeviceVerified) {
            refreshTelemetryLabels()
            return
        }

        val inputPass = EditText(this).apply {
            hint = "Enter Admin Password"
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val inputWife = EditText(this).apply {
            hint = SECURITY_QUESTION_PROMPT
            setText(if (isAdminDeviceVerified) "Bobita Gowala Keot" else "")
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val dialogBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(inputPass)
            addView(inputWife, spacingLp(top = 8))
        }

        AlertDialog.Builder(this)
            .setTitle("Admin Verification")
            .setMessage("Password + Security Question ($SECURITY_QUESTION_PROMPT)")
            .setView(dialogBox)
            .setPositiveButton("Verify") { _, _ ->
                val passVal = inputPass.text?.toString()?.trim().orEmpty()
                val wifeVal = inputWife.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                val wifeValid = isAdminDeviceVerified || wifeVal == EXPECTED_WIFE_ANSWER

                if (passVal == ADMIN_PASSWORD && wifeValid) {
                    isAdminDeviceVerified = true
                    isAdminMode = true
                    saveState()
                    applyPanelVisibility()
                    refreshTelemetryLabels()
                    Toast.makeText(this, "Admin verified", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Invalid password or security answer", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun handlePickedHdPhoto(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val rawBytes = stream.readBytes()
                val decoded = CrashFreePhotoDialog.decodeSafeBitmap(rawBytes)
                val compressedBytes = FleetNetworkAndMediaHelper.compressBitmapForLowBandwidth(
                    bitmap = decoded,
                    maxDimPx = 1280,
                    quality = 90
                )
                val hdBitmap = compressedBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } ?: decoded
                if (hdBitmap != null) {
                    selectedPhotoBitmap = hdBitmap
                    ivHdPreview.setImageBitmap(hdBitmap)
                    recordTemporary12hEvent("HD_PHOTO", "HD photo attached (${compressedBytes?.size ?: rawBytes.size} bytes)")
                    Toast.makeText(this, "HD Photo ready (12h auto-expiry)", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to load selected photo", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startVoiceRecording() {
        requestLocationAndAudioPermissionsIfNeeded()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Microphone permission required for 2-min voice note", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val dir = File(cacheDir, "voice_12h").apply { mkdirs() }
            val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setMaxDuration(120_000)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            recordedAudioFile = outFile
            isRecordingAudio = true
            recordingSeconds = 0
            mainHandler.removeCallbacks(recordingTickRunnable)
            mainHandler.post(recordingTickRunnable)
            Toast.makeText(this, "Recording started (max 2 minutes)", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            isRecordingAudio = false
            Toast.makeText(this, "Could not start voice recorder", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopVoiceRecording(autoCompleted: Boolean) {
        mainHandler.removeCallbacks(recordingTickRunnable)
        val recorder = mediaRecorder
        mediaRecorder = null
        isRecordingAudio = false
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }

        val durationSec = recordingSeconds
        recordingSeconds = 0
        tvVoiceTimer.text = "Voice Recorder (Max 2m): 00:00"
        recordTemporary12hEvent(
            category = "VOICE_2M",
            detail = "Voice note recorded (${durationSec}s, autoCompleted=$autoCompleted)"
        )
        Toast.makeText(this, "Voice saved for 12h (${durationSec}s)", Toast.LENGTH_SHORT).show()
    }

    private fun playRecordedVoice() {
        val file = recordedAudioFile
        if (file == null || !file.exists()) {
            Toast.makeText(this, "No voice recording available", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            releaseMediaPlayer()
            mediaPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
            Toast.makeText(this, "Playing voice note", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to play voice note", Toast.LENGTH_SHORT).show()
        }
    }

    private fun releaseMediaPlayer() {
        val player = mediaPlayer
        mediaPlayer = null
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        try {
            player?.release()
        } catch (_: Exception) {
        }
    }

    private fun showPaymentRequestDialog() {
        val etAmount = EditText(this).apply {
            hint = "Amount (INR)"
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val etNote = EditText(this).apply {
            hint = "Payment note (e.g. Settlement / Subscription)"
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(etAmount)
            addView(etNote, spacingLp(top = 8))
        }

        AlertDialog.Builder(this)
            .setTitle("Payment Request (12h)")
            .setView(box)
            .setPositiveButton("Send Request") { _, _ ->
                val amountText = etAmount.text?.toString()?.trim().orEmpty()
                val noteText = etNote.text?.toString()?.trim().orEmpty().ifBlank { "Payment Request" }
                if (amountText.isEmpty()) {
                    Toast.makeText(this, "Enter amount", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                recordTemporary12hEvent("PAYMENT_REQUEST", "₹$amountText - $noteText")
                Toast.makeText(this, "Payment request logged (12h)", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun show3dReferAndEarnDialog() {
        val cleanPhone = riderPhone.filter { it.isDigit() }.ifEmpty { "9100000000" }
        val referralCode = "CSP3D-${cleanPhone.takeLast(6).uppercase(Locale.US)}"
        AlertDialog.Builder(this)
            .setTitle("3D Refer & Earn")
            .setMessage(
                "3D Referral Badge Active\n" +
                    "Referral Code: $referralCode\n" +
                    "Platform: $selectedPlatform (Ola & Uber Ready)\n" +
                    "12-Hour Auto-Cleanup Enabled"
            )
            .setPositiveButton("Share Code") { _, _ ->
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Join Captain Smart Pro with my 3D Refer Code: $referralCode")
                }
                startActivity(Intent.createChooser(shareIntent, "Share 3D Refer Code"))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun requestLocationAndAudioPermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        val perms = listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        for (p in perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                needed.add(p)
            }
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 201)
            requestPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun buildCurrentRiderProfile(): RiderProfileData {
        return RiderProfileData(
            name = riderName,
            phone = riderPhone,
            vehicleTypeKey = selectedVehicle.key,
            activePlatform = selectedPlatform,
            isOnline = isOnline,
            isSharingLocation = isSharingLocation,
            latitude = riderLat,
            longitude = riderLng,
            lastLocationUpdatedAt = lastLocationUpdatedAt,
            isRemoteScreenViewEnabled = isRemoteScreenViewEnabled,
            remoteScreenRequestedAt = remoteScreenRequestedAt,
            validUntilMs = FLEET_VALIDITY_2099_MS
        )
    }

    private fun syncRiderProfileToFirebase(silent: Boolean) {
        val key = riderPhone.filter { it.isDigit() }
        if (key.isEmpty()) {
            if (!silent) {
                Toast.makeText(this, "Enter mobile number first", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val now = System.currentTimeMillis()
        val payload = mapOf(
            "name" to riderName,
            "phone" to riderPhone,
            "vehicleTypeKey" to selectedVehicle.key,
            "activePlatform" to selectedPlatform,
            "isOnline" to isOnline,
            "isSharingLocation" to isSharingLocation,
            "latitude" to riderLat,
            "longitude" to riderLng,
            "lastLocationUpdatedAt" to lastLocationUpdatedAt,
            "isRemoteScreenViewEnabled" to isRemoteScreenViewEnabled,
            "remoteScreenRequestedAt" to remoteScreenRequestedAt,
            "updatedAt" to now,
            "expiresAt" to (now + TWELVE_HOURS_MS)
        )
        database.reference.child("riders").child(key).updateChildren(payload)
            .addOnCompleteListener(this, object : OnCompleteListener<Void> {
                override fun onComplete(task: Task<Void>) {
                    if (!silent) {
                        Toast.makeText(
                            this@MainActivity,
                            if (task.isSuccessful) "Synced with Singapore Firebase (12h)" else "Offline mode saved locally",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            })
    }

    private fun recordTemporary12hEvent(category: String, detail: String) {
        val now = System.currentTimeMillis()
        val expiresAt = now + TWELVE_HOURS_MS
        val riderKey = riderPhone.filter { it.isDigit() }.ifEmpty { "guest" }
        val entry = "$category: $detail (12h TTL)"

        val existingRaw = prefs.getString("history_12h_log", "") ?: ""
        val updatedLog = (listOf("$now|$expiresAt|$entry") + existingRaw.split("\n").filter { it.isNotBlank() })
            .take(25)
            .joinToString("\n")
        prefs.edit().putString("history_12h_log", updatedLog).apply()

        database.reference.child("activity_12h").child(riderKey).push().setValue(
            mapOf(
                "category" to category,
                "detail" to detail,
                "createdAt" to now,
                "expiresAt" to expiresAt
            )
        )
        refreshTelemetryLabels()
    }

    private fun purgeExpired12HourRecords() {
        val now = System.currentTimeMillis()

        // Clean expired local cached voice files older than 12h
        val voiceDir = File(cacheDir, "voice_12h")
        if (voiceDir.exists() && voiceDir.isDirectory) {
            voiceDir.listFiles()?.forEach { file ->
                if ((now - file.lastModified()) >= TWELVE_HOURS_MS) {
                    try {
                        file.delete()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        // Clean expired local history lines
        val raw = prefs.getString("history_12h_log", "") ?: ""
        val validLines = raw.split("\n").filter { line ->
            val parts = line.split("|")
            val expMs = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            expMs > 0L && now < expMs
        }
        prefs.edit().putString("history_12h_log", validLines.joinToString("\n")).apply()

        // Clean expired remote screen share or location past 12h
        if (isRemoteScreenViewEnabled && remoteScreenRequestedAt > 0L && (now - remoteScreenRequestedAt) >= TWELVE_HOURS_MS) {
            isRemoteScreenViewEnabled = false
            remoteScreenRequestedAt = 0L
            saveState()
        }

        val riderKey = riderPhone.filter { it.isDigit() }
        if (riderKey.isNotEmpty()) {
            database.reference.child("activity_12h").child(riderKey)
                .orderByChild("expiresAt")
                .endAt(now.toDouble())
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        for (child in snapshot.children) {
                            child.ref.removeValue()
                        }
                    }

                    override fun onCancelled(error: DatabaseError) {
                    }
                })
        }
    }

    private fun refreshTelemetryLabels() {
        val panelLabel = if (isAdminMode) "ADMIN PANEL" else "RIDER PANEL"
        val authStatus = if (auth.currentUser != null) "Auth: Ready" else "Auth: Local/Ready"
        tvHeaderStatus.text = "$panelLabel • Package: $packageName • $authStatus • Region: asia-southeast1"

        val locLabel = RiderActionHelper.locationFreshnessText(
            lat = riderLat,
            lng = riderLng,
            isSharing = isSharingLocation,
            updatedAt = lastLocationUpdatedAt
        )
        val screenLabel = RiderActionHelper.remoteScreenStatusText(
            isEnabled = isRemoteScreenViewEnabled,
            requestedAtMs = remoteScreenRequestedAt
        )
        tvRiderSummary.text =
            "Name: ${riderName.ifBlank { "Not Set" }} | Phone: ${riderPhone.ifBlank { "Not Set" }}\n" +
                "Vehicle: ${selectedVehicle.label} | Active App: $selectedPlatform (Ola & Uber Ready)\n" +
                "Online: ${if (isOnline) "YES" else "NO"} | $locLabel"

        val netSpeed = FleetNetworkAndMediaHelper.currentNetSpeedLabel(this)
        val ttlHours = TimeUnit.MILLISECONDS.toHours(TWELVE_HOURS_MS)
        tvLiveTelemetry.text = "$netSpeed • $screenLabel • Auto-Cleanup: ${ttlHours}h"

        val raw = prefs.getString("history_12h_log", "") ?: ""
        val displayItems = raw.split("\n")
            .mapNotNull { it.split("|").getOrNull(2) }
            .filter { it.isNotBlank() }
        tvHistoryList.text = if (displayItems.isEmpty()) {
            "No active 12-hour entries right now. Expired items are automatically removed after 12 hours."
        } else {
            displayItems.joinToString(separator = "\n• ", prefix = "• ")
        }
    }

    private fun createActionButton(
        label: String,
        hexColor: String,
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor(hexColor))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun spacingLp(
        left: Int = 0,
        top: Int = 0,
        right: Int = 0,
        bottom: Int = 0
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(dp(left), dp(top), dp(right), dp(bottom))
        }
    }

    private fun LinearLayout.LayoutParams.marginHorizontalDp(horizontal: Int) {
        leftMargin = dp(horizontal)
        rightMargin = dp(horizontal)
    }
}
