package com.captainsmartpro.app

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val database by lazy { FirebaseDatabase.getInstance(CAPTAIN_SMART_PRO_DB_URL) }
    private val prefs by lazy { getSharedPreferences("captain_smart_pro_prefs", MODE_PRIVATE) }
    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

    private var ttsEngine: TextToSpeech? = null
    private var ttsReady = false

    // Default language is strictly English ("en")
    private var appLanguage: String = "en"

    // Panel & registration state
    private var isAdminMode: Boolean = false
    private var isAdminDeviceVerified: Boolean = false
    private var isRiderRegistered: Boolean = false
    private var permissionsGateCompleted: Boolean = false

    // Rider & vehicle state
    private var riderName: String = ""
    private var riderPhone: String = ""
    private var referralCodeInput: String = ""
    private var selectedVehicle: String = "Bike"
    private var selectedPlatform: String = "Rapido"
    private var isOnline: Boolean = false
    private var isSharingLocation: Boolean = false
    private var isParcelMode: Boolean = false
    private var autoAcceptEnabled: Boolean = false
    private var openRideMode: Boolean = false
    private var onlyRapido: Boolean = true
    private var playSoundTts: Boolean = true
    private var pickupFilterKm: String = "1.0"
    private var dropFilterKm: String = "4.0"
    private var minFareFilter: String = "100"
    private var ridesAcceptedCount: Int = 0
    private var totalEarningAmount: Int = 0
    private val dailyTargetAmount: Int = 2000

    // Call & recording state (Online / Offline, Ringing, Timer, Mute, Speaker, Recording)
    private var callModeOnline: Boolean = true
    private var isRinging: Boolean = false
    private var isCallConnected: Boolean = false
    private var isMuted: Boolean = false
    private var isSpeakerOn: Boolean = false
    private var isCallRecording: Boolean = false
    private var callSeconds: Int = 0
    private var activeRingtone: Ringtone? = null
    private var callRecorder: MediaRecorder? = null
    private var lastCallRecordingFile: File? = null

    // Chat voice recorder (max 2:00 = 120s) & media state
    private var chatRecorder: MediaRecorder? = null
    private var chatAudioPlayer: MediaPlayer? = null
    private var lastChatAudioFile: File? = null
    private var isChatRecording: Boolean = false
    private var chatRecordSeconds: Int = 0
    private var attachedPhotoBitmap: Bitmap? = null

    // UI references
    private lateinit var tvTopSpeed: TextView
    private lateinit var tvSummaryCard: TextView
    private lateinit var tvStatsCard: TextView
    private lateinit var tvCallStatus: TextView
    private lateinit var tvChatTimer: TextView
    private lateinit var ivProfilePreview: ImageView
    private lateinit var ivChatPhotoPreview: ImageView
    private lateinit var registrationBox: LinearLayout
    private lateinit var riderDashboardBox: LinearLayout
    private lateinit var adminDashboardBox: LinearLayout

    private val ringRunnable = object : Runnable {
        override fun run() {
            if (!isRinging || isCallConnected) return
            try {
                if (activeRingtone?.isPlaying != true) {
                    activeRingtone?.play()
                }
            } catch (_: Exception) {
            }
            mainHandler.postDelayed(this, 1800L)
        }
    }

    private val callTimerRunnable = object : Runnable {
        override fun run() {
            if (!isCallConnected) return
            callSeconds += 1
            updateCallStatusLabel()
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val chatTimerRunnable = object : Runnable {
        override fun run() {
            if (!isChatRecording) return
            chatRecordSeconds += 1
            val mm = chatRecordSeconds / 60
            val ss = chatRecordSeconds % 60
            tvChatTimer.text = String.format(Locale.US, "Audio Note (Max 02:00): %02d:%02d", mm, ss)
            if (chatRecordSeconds >= 120) {
                stopChatAudioRecording(autoStop = true)
                return
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val housekeepingRunnable = object : Runnable {
        override fun run() {
            purgeExpired12HourRideHistory()
            tvTopSpeed.text = FleetNetworkAndMediaHelper.currentNetSpeedLabel(this@MainActivity)
            mainHandler.postDelayed(this, 10_000L)
        }
    }

    private val pickProfilePhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        loadPhotoUri(uri, isProfile = true)
    }

    private val pickChatPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        loadPhotoUri(uri, isProfile = false)
    }

    private val pickAdminMediaLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        saveMediaUriToCaptainSmartProGallery(uri)
    }

    private val requiredPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        permissionsGateCompleted = hasAllMandatoryPermissions()
        prefs.edit().putBoolean("permissions_gate_done", permissionsGateCompleted).apply()
        if (permissionsGateCompleted) {
            Toast.makeText(this, "All required permissions granted", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Please grant all permissions to continue", Toast.LENGTH_SHORT).show()
        }
        refreshSectionsVisibility()
        refreshDashboardTexts()
    }

    companion object {
        private const val ADMIN_PASSWORD = "dinakeot1990"
        private const val SECURITY_QUESTION = "What is your wife name?"
        private const val EXPECTED_WIFE_ANSWER = "bobita gowala keot"
        private const val TWELVE_HOURS_MS = 12L * 60L * 60L * 1000L
        private val VEHICLE_OPTIONS = listOf(
            "Bike", "Auto", "Cab", "E-Rickshaw", "EV Scooty", "Scooty", "Go-Go"
        )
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

        // Default language English ("en"); never forced into any cracked/bypassed state
        appLanguage = prefs.getString("app_language", "en")?.ifBlank { "en" } ?: "en"
        applyLocale(appLanguage)

        if (!FleetNetworkAndMediaHelper.isWithinValidity2099()) {
            Toast.makeText(this, "Validity expired", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        ttsEngine = TextToSpeech(this, this)
        loadSavedState()
        ensureFirebaseAuthIfConfigured()
        buildUi()
        purgeExpired12HourRideHistory()
        refreshSectionsVisibility()
        refreshDashboardTexts()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            ttsEngine?.language = if (appLanguage == "hi") Locale("hi", "IN") else Locale.ENGLISH
        }
    }

    override fun onStart() {
        super.onStart()
        mainHandler.removeCallbacks(housekeepingRunnable)
        mainHandler.post(housekeepingRunnable)
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(housekeepingRunnable)
        stopRingtoneLoop()
        if (isChatRecording) stopChatAudioRecording(autoStop = false)
        if (isCallRecording) stopCallAudioRecording()
        stopChatPlayer()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        stopRingtoneLoop()
        stopChatPlayer()
        try {
            ttsEngine?.stop()
            ttsEngine?.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun applyLocale(langCode: String) {
        val locale = when (langCode) {
            "hi" -> Locale("hi", "IN")
            "as" -> Locale("as", "IN")
            else -> Locale.ENGLISH
        }
        Locale.setDefault(locale)
        val config = resources.configuration
        config.setLocale(locale)
        resources.updateConfiguration(config, resources.displayMetrics)
    }

    private fun loadSavedState() {
        permissionsGateCompleted = prefs.getBoolean("permissions_gate_done", false) && hasAllMandatoryPermissions()
        isRiderRegistered = prefs.getBoolean("rider_registered", false)
        isAdminDeviceVerified = prefs.getBoolean("admin_device_verified", false)

        riderName = prefs.getString("rider_name", "") ?: ""
        riderPhone = prefs.getString("rider_phone", "") ?: ""
        referralCodeInput = prefs.getString("referral_code", "") ?: ""
        selectedVehicle = prefs.getString("vehicle_option", "Bike") ?: "Bike"
        selectedPlatform = prefs.getString("platform_option", "Rapido") ?: "Rapido"

        isOnline = prefs.getBoolean("is_online", false)
        isSharingLocation = prefs.getBoolean("is_sharing_location", false)
        isParcelMode = prefs.getBoolean("is_parcel_mode", false)
        autoAcceptEnabled = prefs.getBoolean("auto_accept_enabled", false)
        openRideMode = prefs.getBoolean("open_ride_mode", false)
        onlyRapido = prefs.getBoolean("only_rapido", true)
        playSoundTts = prefs.getBoolean("play_sound_tts", true)
        pickupFilterKm = prefs.getString("pickup_filter_km", "1.0") ?: "1.0"
        dropFilterKm = prefs.getString("drop_filter_km", "4.0") ?: "4.0"
        minFareFilter = prefs.getString("min_fare_filter", "100") ?: "100"

        ridesAcceptedCount = prefs.getInt("rides_accepted_count", 0)
        totalEarningAmount = prefs.getInt("total_earning_amount", 0)
        callModeOnline = prefs.getBoolean("call_mode_online", true)
    }

    private fun saveState() {
        prefs.edit()
            .putString("app_language", appLanguage)
            .putBoolean("permissions_gate_done", permissionsGateCompleted)
            .putBoolean("rider_registered", isRiderRegistered)
            .putBoolean("admin_device_verified", isAdminDeviceVerified)
            .putString("rider_name", riderName)
            .putString("rider_phone", riderPhone)
            .putString("referral_code", referralCodeInput)
            .putString("vehicle_option", selectedVehicle)
            .putString("platform_option", selectedPlatform)
            .putBoolean("is_online", isOnline)
            .putBoolean("is_sharing_location", isSharingLocation)
            .putBoolean("is_parcel_mode", isParcelMode)
            .putBoolean("auto_accept_enabled", autoAcceptEnabled)
            .putBoolean("open_ride_mode", openRideMode)
            .putBoolean("only_rapido", onlyRapido)
            .putBoolean("play_sound_tts", playSoundTts)
            .putString("pickup_filter_km", pickupFilterKm)
            .putString("drop_filter_km", dropFilterKm)
            .putString("min_fare_filter", minFareFilter)
            .putInt("rides_accepted_count", ridesAcceptedCount)
            .putInt("total_earning_amount", totalEarningAmount)
            .putBoolean("call_mode_online", callModeOnline)
            .apply()
    }

    private fun ensureFirebaseAuthIfConfigured() {
        if (auth.currentUser != null) return
        val email = prefs.getString("auth_email", "")?.trim().orEmpty()
        val pass = prefs.getString("auth_password", "").orEmpty()
        if (email.isNotEmpty() && pass.isNotEmpty()) {
            auth.signInWithEmailAndPassword(email, pass)
        }
    }

    private fun hasAllMandatoryPermissions(): Boolean {
        val needed = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val runtimeOk = needed.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
        return runtimeOk && overlayOk
    }

    private fun enforceMandatoryPermissions() {
        val runtimeList = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runtimeList.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missingRuntime = runtimeList.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missingRuntime.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missingRuntime.toTypedArray(), 301)
            requiredPermissionsLauncher.launch(missingRuntime.toTypedArray())
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Enable Display over other apps permission", Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
            }
            return
        }
        permissionsGateCompleted = true
        saveState()
        refreshSectionsVisibility()
        refreshDashboardTexts()
    }

    private fun buildUi() {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D10"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(36), dp(14), dp(28))
        }
        scrollView.addView(root)

        // Top Bar: ADMIN badge + Captain Smart Pro + Live KB/s + Three-Dot Menu
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnAdminBadge = Button(this).apply {
            text = "ADMIN"
            setTextColor(Color.parseColor("#0B0D10"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = goldFillDrawable(6f)
            setOnClickListener { openAdminLoginDialog() }
        }

        val tvBrand = TextView(this).apply {
            text = "Captain Smart Pro"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        tvTopSpeed = TextView(this).apply {
            text = "0.0 KB/s"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, dp(6), 0)
        }

        val btnThreeDots = Button(this).apply {
            text = "⋮"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                if (isAdminMode) showAdminThreeDotMenu() else showRiderThreeDotMenu()
            }
        }

        topBar.addView(btnAdminBadge)
        topBar.addView(tvBrand)
        topBar.addView(tvTopSpeed)
        topBar.addView(btnThreeDots)
        root.addView(topBar)

        // Mandatory Permission Gate Box (blocks app usage until all required permissions are granted)
        val permissionGateBox = createGoldCard().apply {
            id = View.generateViewId()
            tag = "PERMISSION_GATE_BOX"
        }
        val tvPermTitle = TextView(this).apply {
            text = "Required Permissions Gate"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val tvPermDesc = TextView(this).apply {
            text = "All permissions (Location, Microphone, Notifications & Display Over Other Apps) are required to start the app."
            setTextColor(Color.parseColor("#E6EDF3"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, dp(10))
        }
        val btnGrantAllPerms = createSolidButton("Grant All Required Permissions", "#2E7D32") {
            enforceMandatoryPermissions()
        }
        permissionGateBox.addView(tvPermTitle)
        permissionGateBox.addView(tvPermDesc)
        permissionGateBox.addView(btnGrantAllPerms)
        root.addView(permissionGateBox, lpTop(10))

        // 1. Fresh Rider Registration Screen
        registrationBox = createGoldCard()
        buildRiderRegistrationSection(registrationBox)
        root.addView(registrationBox, lpTop(10))

        // 2. Rider Dashboard Screen
        riderDashboardBox = createGoldCard()
        buildRiderDashboardSection(riderDashboardBox)
        root.addView(riderDashboardBox, lpTop(10))

        // 3. Admin Panel Screen (Dibrugarh Fleet)
        adminDashboardBox = createGoldCard()
        buildAdminDashboardSection(adminDashboardBox)
        root.addView(adminDashboardBox, lpTop(10))

        setContentView(scrollView)
    }

    private fun buildRiderRegistrationSection(box: LinearLayout) {
        val tvTitle = TextView(this).apply {
            text = "Fresh Rider Account (Name, Mobile & Vehicle)"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(tvTitle)

        val etFullName = createDarkInput("Full Name", riderName)
        val etMobile = createDarkInput("Mobile Number (Rider ID)", riderPhone)
        box.addView(etFullName, lpTop(8))
        box.addView(etMobile, lpTop(8))

        val tvVehHint = TextView(this).apply {
            text = "Tap Your Vehicle Icon:"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(tvVehHint, lpTop(10))

        val tvVehSelected = TextView(this).apply {
            text = "Selected Vehicle: $selectedVehicle"
            setTextColor(Color.parseColor("#66BB6A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        val hScroll = HorizontalScrollView(this)
        val vehRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        VEHICLE_OPTIONS.forEach { vName ->
            val vBtn = createSolidButton(vName, if (selectedVehicle == vName) "#B8860B" else "#1C2128") {
                selectedVehicle = vName
                tvVehSelected.text = "Selected Vehicle: $selectedVehicle"
            }
            vehRow.addView(
                vBtn,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(6)
                }
            )
        }
        hScroll.addView(vehRow)
        box.addView(hScroll, lpTop(6))
        box.addView(tvVehSelected, lpTop(6))

        ivProfilePreview = ImageView(this).apply {
            setBackgroundColor(Color.parseColor("#161B22"))
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = if (attachedPhotoBitmap != null) View.VISIBLE else View.GONE
            if (attachedPhotoBitmap != null) setImageBitmap(attachedPhotoBitmap)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)).apply {
                topMargin = dp(8)
            }
        }
        box.addView(ivProfilePreview)

        val btnChoosePhoto = createSolidButton("Choose Profile Photo", "#1C2128") {
            pickProfilePhotoLauncher.launch("image/*")
        }
        val etReferral = createDarkInput("Referral Code (Optional)", referralCodeInput)
        val btnStart = createSolidButton("▶ START", "#2E7D32") {
            if (!hasAllMandatoryPermissions()) {
                enforceMandatoryPermissions()
                return@createSolidButton
            }
            val nameVal = etFullName.text?.toString()?.trim().orEmpty()
            val phoneVal = etMobile.text?.toString()?.trim().orEmpty()
            if (nameVal.isEmpty() || phoneVal.length < 10) {
                Toast.makeText(this, "Enter Full Name and valid 10-digit Mobile Number", Toast.LENGTH_SHORT).show()
                return@createSolidButton
            }
            riderName = nameVal
            riderPhone = phoneVal
            referralCodeInput = etReferral.text?.toString()?.trim().orEmpty()
            isRiderRegistered = true
            isOnline = true
            saveState()
            syncRiderToFirebase()
            refreshSectionsVisibility()
            refreshDashboardTexts()
            Toast.makeText(this, "Rider account started", Toast.LENGTH_SHORT).show()
        }

        box.addView(btnChoosePhoto, lpTop(8))
        box.addView(etReferral, lpTop(8))
        box.addView(btnStart, lpTop(10))
    }

    private fun buildRiderDashboardSection(box: LinearLayout) {
        tvSummaryCard = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setBackgroundColor(Color.parseColor("#14181F"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        box.addView(tvSummaryCard)

        tvStatsCard = TextView(this).apply {
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setBackgroundColor(Color.parseColor("#14181F"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        box.addView(tvStatsCard, lpTop(8))

        // Quick shortcut buttons
        val shortcutRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnAcc = createSolidButton("DOWNLOADED APPS", "#1C2128") {
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
        }
        val btnBat = createSolidButton("BATTERY SETTINGS", "#1C2128") {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
        }
        val btnOv = createSolidButton("DISPLAY OVER APPS", "#1C2128") {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (_: Exception) {
            }
        }
        shortcutRow.addView(btnAcc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        shortcutRow.addView(btnBat, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        shortcutRow.addView(btnOv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(shortcutRow, lpTop(8))

        // Rapido Dispatcher Card
        val rapidoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#151921"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = goldCardDrawable()
        }
        val tvRapidoTitle = TextView(this).apply {
            text = "Rapido • Dibrugarh Fleet Dispatcher"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        val swAutoAccept = Switch(this).apply {
            text = "AUTO ACCEPT"
            setTextColor(Color.WHITE)
            isChecked = autoAcceptEnabled
            setOnCheckedChangeListener { _, checked ->
                autoAcceptEnabled = checked
                saveState()
                syncRiderToFirebase()
                if (checked && playSoundTts && ttsReady) {
                    ttsEngine?.speak("Auto accept enabled", TextToSpeech.QUEUE_FLUSH, null, "aa_on")
                }
            }
        }
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnShareLoc = createSolidButton("SHARE LIVE LOCATION", "#2E7D32") {
            isSharingLocation = !isSharingLocation
            saveState()
            syncRiderToFirebase()
            refreshDashboardTexts()
            Toast.makeText(
                this,
                if (isSharingLocation) "Live location sharing ON" else "Live location sharing OFF",
                Toast.LENGTH_SHORT
            ).show()
        }
        val btnParcel = createSolidButton("PARCEL", if (isParcelMode) "#2E7D32" else "#1C2128") {
            isParcelMode = !isParcelMode
            saveState()
            refreshDashboardTexts()
        }
        actionRow.addView(btnShareLoc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        actionRow.addView(btnParcel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        rapidoCard.addView(tvRapidoTitle)
        rapidoCard.addView(swAutoAccept, lpTop(6))
        rapidoCard.addView(actionRow, lpTop(8))
        box.addView(rapidoCard, lpTop(10))

        // Rider Ride Rules
        val tvRulesTitle = TextView(this).apply {
            text = "Rider Ride Rules (On/Off Per Filter)"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(tvRulesTitle, lpTop(10))

        val swOpenRide = Switch(this).apply {
            text = "Open Ride Mode"
            setTextColor(Color.WHITE)
            isChecked = openRideMode
            setOnCheckedChangeListener { _, c -> openRideMode = c }
        }
        val swOnlyRapido = Switch(this).apply {
            text = "Only Rapido"
            setTextColor(Color.WHITE)
            isChecked = onlyRapido
            setOnCheckedChangeListener { _, c -> onlyRapido = c }
        }
        val swSoundTts = Switch(this).apply {
            text = "Play Sound / TTS"
            setTextColor(Color.WHITE)
            isChecked = playSoundTts
            setOnCheckedChangeListener { _, c -> playSoundTts = c }
        }

        val etPickup = createDarkInput("Pickup (Km)", pickupFilterKm)
        val etDrop = createDarkInput("Drop / Trip (Km)", dropFilterKm)
        val etMinFare = createDarkInput("Min Fare (₹)", minFareFilter)

        val btnSaveRules = createSolidButton("SAVE RIDER PREFERENCES", "#2E7D32") {
            pickupFilterKm = etPickup.text?.toString()?.trim().orEmpty().ifBlank { "1.0" }
            dropFilterKm = etDrop.text?.toString()?.trim().orEmpty().ifBlank { "4.0" }
            minFareFilter = etMinFare.text?.toString()?.trim().orEmpty().ifBlank { "100" }
            saveState()
            syncRiderToFirebase()
            Toast.makeText(this, "Rider preferences saved", Toast.LENGTH_SHORT).show()
        }

        box.addView(swOpenRide, lpTop(6))
        box.addView(swOnlyRapido, lpTop(4))
        box.addView(swSoundTts, lpTop(4))
        box.addView(etPickup, lpTop(8))
        box.addView(etDrop, lpTop(6))
        box.addView(etMinFare, lpTop(6))
        box.addView(btnSaveRules, lpTop(8))

        // Incoming Admin Call Controls on Rider Panel (Accept / Reject / Loudspeaker)
        val riderCallBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#151921"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val btnRiderAcceptCall = createSolidButton("Accept Call", "#2E7D32") {
            acceptIncomingCall()
        }
        val btnRiderRejectCall = createSolidButton("Reject Call", "#C62828") {
            rejectOrEndCall()
        }
        val btnRiderSpeaker = createSolidButton("Loudspeaker", "#1C2128") {
            toggleSpeakerphone()
        }
        riderCallBox.addView(btnRiderAcceptCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        riderCallBox.addView(btnRiderRejectCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        riderCallBox.addView(btnRiderSpeaker, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(riderCallBox, lpTop(10))

        // Social Links Row
        val socialRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "facebook" to "https://facebook.com",
            "whatsapp" to "https://whatsapp.com",
            "telegram" to "https://t.me",
            "youtube" to "https://youtube.com"
        ).forEach { (label, url) ->
            val sBtn = createSolidButton(label, "#1C2128") {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (_: Exception) {
                }
            }
            socialRow.addView(
                sBtn,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (label != "youtube") dp(4) else 0
                }
            )
        }
        box.addView(socialRow, lpTop(10))
    }

    private fun buildAdminDashboardSection(box: LinearLayout) {
        val tvAdminHeader = TextView(this).apply {
            text = "Admin Panel • Dibrugarh Fleet"
            setTextColor(Color.parseColor("#FFD54F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(tvAdminHeader)

        val tvFleetStats = TextView(this).apply {
            text = "Total Riders: 1 • Online Riders: ${if (isOnline) 1 else 0} • Offline Riders: ${if (isOnline) 0 else 1}\nTotal Earning: ₹$totalEarningAmount • Total Rides: $ridesAcceptedCount"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setBackgroundColor(Color.parseColor("#14181F"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        box.addView(tvFleetStats, lpTop(8))

        // Online / Offline call mode toggle + Ring & Timer + Loudspeaker + Mute + Record to Gallery
        val callModeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnModeOnline = createSolidButton("Online Call", if (callModeOnline) "#2E7D32" else "#1C2128") {
            callModeOnline = true
            saveState()
            updateCallStatusLabel()
        }
        val btnModeOffline = createSolidButton("Offline", if (!callModeOnline) "#B8860B" else "#1C2128") {
            callModeOnline = false
            saveState()
            updateCallStatusLabel()
        }
        callModeRow.addView(btnModeOnline, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        callModeRow.addView(btnModeOffline, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(callModeRow, lpTop(8))

        tvCallStatus = TextView(this).apply {
            text = "Call Status: Idle | Timer: 00:00"
            setTextColor(Color.parseColor("#66BB6A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }
        box.addView(tvCallStatus, lpTop(6))

        val callActionsRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnStartRingCall = createSolidButton("Ring Rider", "#2E7D32") {
            if (!callModeOnline) {
                Toast.makeText(this, "Switch to Online Call first", Toast.LENGTH_SHORT).show()
                return@createSolidButton
            }
            startRingingRiderCall()
        }
        val btnConnectCall = createSolidButton("Connected", "#1F6FEB") {
            acceptIncomingCall()
        }
        val btnEndCall = createSolidButton("End Call", "#C62828") {
            rejectOrEndCall()
        }
        callActionsRow1.addView(btnStartRingCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        callActionsRow1.addView(btnConnectCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        callActionsRow1.addView(btnEndCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(callActionsRow1, lpTop(6))

        val callActionsRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnAdminSpeaker = createSolidButton("Loudspeaker", "#1C2128") {
            toggleSpeakerphone()
        }
        val btnMute = createSolidButton("Mute", "#1C2128") {
            toggleMuteMic()
        }
        val btnRecordCall = createSolidButton("Record Call", "#B8860B") {
            if (!isCallRecording) startCallAudioRecording() else stopCallAudioRecording()
        }
        callActionsRow2.addView(btnAdminSpeaker, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        callActionsRow2.addView(btnMute, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        callActionsRow2.addView(btnRecordCall, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(callActionsRow2, lpTop(6))

        val btnBackToRider = createSolidButton("Back to Rider Panel", "#1C2128") {
            isAdminMode = false
            refreshSectionsVisibility()
            refreshDashboardTexts()
        }
        box.addView(btnBackToRider, lpTop(10))
    }

    private fun showRiderThreeDotMenu() {
        val options = arrayOf(
            "History (12h Auto-Delete)",
            "Live Chat (2:00 Voice & Photo)",
            "Subscription Plan",
            "Refer & Earn",
            "Language (Default: English)",
            "About",
            "Admin Panel"
        )
        AlertDialog.Builder(this)
            .setTitle("Captain Smart Pro Menu")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showTwelveHourHistoryDialog()
                    1 -> showLiveChatDialog()
                    2 -> showSubscriptionPlanDialog()
                    3 -> showReferEarnDialog()
                    4 -> showLanguageDialog()
                    5 -> showAboutDialog()
                    6 -> openAdminLoginDialog()
                }
            }
            .show()
    }

    private fun showAdminThreeDotMenu() {
        val options = arrayOf(
            "Rider Gallery Photo / Video (Silent View & Download)",
            "Rider Ride History (12h)",
            "Language (Default: English)",
            "Rider Panel"
        )
        AlertDialog.Builder(this)
            .setTitle("Admin Menu")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> openSilentRiderGalleryPicker()
                    1 -> showTwelveHourHistoryDialog()
                    2 -> showLanguageDialog()
                    3 -> {
                        isAdminMode = false
                        refreshSectionsVisibility()
                        refreshDashboardTexts()
                    }
                }
            }
            .show()
    }

    private fun openSilentRiderGalleryPicker() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            enforceMandatoryPermissions()
            return
        }
        // Opens rider's gallery photo/video without notifying rider
        pickAdminMediaLauncher.launch(arrayOf("image/*", "video/*"))
    }

    private fun saveMediaUriToCaptainSmartProGallery(uri: Uri) {
        try {
            val mime = contentResolver.getType(uri) ?: "image/jpeg"
            val isVideo = mime.startsWith("video/")
            val ext = if (isVideo) "mp4" else "jpg"
            val fileName = "CSP_Admin_${if (isVideo) "VID" else "IMG"}_${System.currentTimeMillis()}.$ext"

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDir/CaptainSmartPro")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val outUri = contentResolver.insert(
                if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            )
            if (outUri != null) {
                contentResolver.openInputStream(uri)?.use { input ->
                    contentResolver.openOutputStream(outUri)?.use { output ->
                        input.copyTo(output)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    contentResolver.update(outUri, values, null, null)
                }
                Toast.makeText(this, "Saved silently to CaptainSmartPro gallery", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to save media", Toast.LENGTH_SHORT).show()
        }
    }

    // 12-Hour Ride History (One-by-One List: Fare, Pickup Km, Drop Km, Pickup Place, Drop Place)
    private fun showTwelveHourHistoryDialog() {
        purgeExpired12HourRideHistory()
        val list = getActiveTwelveHourRides()
        if (list.isEmpty()) {
            // Seed sample or prompt adding/accepting ride so list view is immediately verifiable
            AlertDialog.Builder(this)
                .setTitle("12-Hour Ride History")
                .setMessage("No accepted rides in the last 12 hours. Entries automatically delete after 12 hours.")
                .setPositiveButton("Add Sample Ride") { _, _ ->
                    addAcceptedRideTo12hHistory(
                        fareRs = 145,
                        pickupKm = 0.8,
                        dropKm = 4.2,
                        pickupPlace = "Boiragimoth, Dibrugarh",
                        dropPlace = "Chowkidingee, Dibrugarh"
                    )
                    showTwelveHourHistoryDialog()
                }
                .setNegativeButton("Close", null)
                .show()
            return
        }

        val formattedItems = list.mapIndexed { idx, item ->
            val fare = item.optInt("fareRs", 0)
            val pKm = item.optDouble("pickupKm", 0.0)
            val dKm = item.optDouble("dropKm", 0.0)
            val pPlace = item.optString("pickupPlace", "-")
            val dPlace = item.optString("dropPlace", "-")
            "#${idx + 1} • Fare: ₹$fare\nPickup: $pPlace ($pKm Km)\nDrop: $dPlace ($dKm Km)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("12-Hour Accepted Rides (${list.size})")
            .setItems(formattedItems) { _, which ->
                val chosen = list[which]
                AlertDialog.Builder(this)
                    .setTitle("Ride #${which + 1} Details")
                    .setMessage(
                        "Fare Amount: ₹${chosen.optInt("fareRs", 0)}\n" +
                            "Pickup Distance: ${chosen.optDouble("pickupKm", 0.0)} Km\n" +
                            "Drop Distance: ${chosen.optDouble("dropKm", 0.0)} Km\n" +
                            "Pickup Location: ${chosen.optString("pickupPlace", "-")}\n" +
                            "Drop Location: ${chosen.optString("dropPlace", "-")}\n" +
                            "Auto-deletes after 12 hours"
                    )
                    .setPositiveButton("OK", null)
                    .show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun addAcceptedRideTo12hHistory(
        fareRs: Int,
        pickupKm: Double,
        dropKm: Double,
        pickupPlace: String,
        dropPlace: String
    ) {
        val now = System.currentTimeMillis()
        val expiresAt = now + TWELVE_HOURS_MS
        val arr = getRawHistoryArray()
        val obj = JSONObject().apply {
            put("fareRs", fareRs)
            put("pickupKm", pickupKm)
            put("dropKm", dropKm)
            put("pickupPlace", pickupPlace)
            put("dropPlace", dropPlace)
            put("acceptedAt", now)
            put("expiresAt", expiresAt)
        }
        arr.put(obj)
        prefs.edit().putString("rides_12h_json", arr.toString()).apply()

        ridesAcceptedCount += 1
        totalEarningAmount += fareRs
        saveState()
        refreshDashboardTexts()

        val key = riderPhone.filter { it.isDigit() }
        if (key.isNotEmpty()) {
            database.reference.child("ride_history_12h").child(key).push().setValue(
                mapOf(
                    "amount" to fareRs,
                    "pickupKm" to pickupKm,
                    "dropKm" to dropKm,
                    "pickupPlace" to pickupPlace,
                    "dropPlace" to dropPlace,
                    "acceptedAt" to now,
                    "expiresAt" to expiresAt
                )
            )
        }
    }

    private fun purgeExpired12HourRideHistory() {
        val now = System.currentTimeMillis()
        val arr = getRawHistoryArray()
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val exp = item.optLong("expiresAt", 0L)
            if (exp > now) {
                kept.put(item)
            }
        }
        prefs.edit().putString("rides_12h_json", kept.toString()).apply()

        val key = riderPhone.filter { it.isDigit() }
        if (key.isNotEmpty()) {
            database.reference.child("ride_history_12h").child(key)
                .orderByChild("expiresAt")
                .endAt(now.toDouble())
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        for (child in snapshot.children) child.ref.removeValue()
                    }
                    override fun onCancelled(error: DatabaseError) {}
                })
        }
    }

    private fun getRawHistoryArray(): JSONArray {
        val raw = prefs.getString("rides_12h_json", "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun getActiveTwelveHourRides(): List<JSONObject> {
        val now = System.currentTimeMillis()
        val arr = getRawHistoryArray()
        val result = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optLong("expiresAt", 0L) > now) {
                result.add(item)
            }
        }
        return result
    }

    // Call Ringing, Timer, Mute, Loudspeaker & Gallery Call Recording
    private fun startRingingRiderCall() {
        if (!hasAllMandatoryPermissions()) {
            enforceMandatoryPermissions()
            return
        }
        stopRingtoneLoop()
        isRinging = true
        isCallConnected = false
        callSeconds = 0
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            activeRingtone = RingtoneManager.getRingtone(this, uri)
            activeRingtone?.play()
        } catch (_: Exception) {
        }
        mainHandler.removeCallbacks(ringRunnable)
        mainHandler.post(ringRunnable)
        updateCallStatusLabel()
    }

    private fun acceptIncomingCall() {
        stopRingtoneLoop()
        isRinging = false
        isCallConnected = true
        callSeconds = 0
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        mainHandler.removeCallbacks(callTimerRunnable)
        mainHandler.post(callTimerRunnable)
        updateCallStatusLabel()
        Toast.makeText(this, "Call connected", Toast.LENGTH_SHORT).show()
    }

    private fun rejectOrEndCall() {
        stopRingtoneLoop()
        if (isCallRecording) stopCallAudioRecording()
        mainHandler.removeCallbacks(callTimerRunnable)
        isRinging = false
        isCallConnected = false
        isMuted = false
        audioManager.isMicrophoneMute = false
        audioManager.mode = AudioManager.MODE_NORMAL
        updateCallStatusLabel()
    }

    private fun stopRingtoneLoop() {
        mainHandler.removeCallbacks(ringRunnable)
        try {
            activeRingtone?.stop()
        } catch (_: Exception) {
        }
        activeRingtone = null
    }

    private fun toggleSpeakerphone() {
        isSpeakerOn = !isSpeakerOn
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = isSpeakerOn
        updateCallStatusLabel()
        Toast.makeText(
            this,
            if (isSpeakerOn) "Loudspeaker ON" else "Loudspeaker OFF",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleMuteMic() {
        isMuted = !isMuted
        audioManager.isMicrophoneMute = isMuted
        updateCallStatusLabel()
        Toast.makeText(this, if (isMuted) "Mic Muted" else "Mic Unmuted", Toast.LENGTH_SHORT).show()
    }

    private fun startCallAudioRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            enforceMandatoryPermissions()
            return
        }
        try {
            val outFile = File(cacheDir, "call_rec_${System.currentTimeMillis()}.m4a")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            callRecorder = rec
            lastCallRecordingFile = outFile
            isCallRecording = true
            updateCallStatusLabel()
            Toast.makeText(this, "Call recording started", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            isCallRecording = false
            Toast.makeText(this, "Could not record call", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopCallAudioRecording() {
        val rec = callRecorder
        callRecorder = null
        isCallRecording = false
        try { rec?.stop() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}

        val src = lastCallRecordingFile
        if (src != null && src.exists()) {
            saveAudioFileToGallery(src, "CSP_Call_${System.currentTimeMillis()}.m4a")
            Toast.makeText(this, "Call recording saved to gallery", Toast.LENGTH_SHORT).show()
        }
        updateCallStatusLabel()
    }

    private fun saveAudioFileToGallery(sourceFile: File, displayName: String) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/CaptainSmartPro")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return
            contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            }
        } catch (_: Exception) {
        }
    }

    private fun updateCallStatusLabel() {
        if (!::tvCallStatus.isInitialized) return
        val modeTxt = if (callModeOnline) "Online" else "Offline"
        val stateTxt = when {
            isCallConnected -> "Connected"
            isRinging -> "Ringing..."
            else -> "Idle"
        }
        val mm = callSeconds / 60
        val ss = callSeconds % 60
        val timerTxt = String.format(Locale.US, "%02d:%02d", mm, ss)
        val flags = listOfNotNull(
            if (isSpeakerOn) "Speaker" else null,
            if (isMuted) "Muted" else null,
            if (isCallRecording) "REC" else null
        ).joinToString(" • ")
        tvCallStatus.text = "Call ($modeTxt): $stateTxt | Timer: $timerTxt" + if (flags.isNotEmpty()) " | $flags" else ""
    }

    // Live Chat (2:00 max audio recording + attach photo)
    private fun showLiveChatDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        tvChatTimer = TextView(this).apply {
            text = "Audio Note (Max 02:00): 00:00"
            setTextColor(Color.parseColor("#FFD54F"))
        }
        val btnRec = createSolidButton("Record Voice (Max 2:00)", "#2E7D32") {
            if (!isChatRecording) startChatAudioRecording() else stopChatAudioRecording(autoStop = false)
        }
        val btnPlay = createSolidButton("Play Voice", "#1C2128") {
            playChatAudio()
        }
        val btnPhoto = createSolidButton("Attach Photo", "#1C2128") {
            pickChatPhotoLauncher.launch("image/*")
        }
        ivChatPhotoPreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = if (attachedPhotoBitmap != null) View.VISIBLE else View.GONE
            if (attachedPhotoBitmap != null) setImageBitmap(attachedPhotoBitmap)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)).apply {
                topMargin = dp(8)
            }
        }
        box.addView(tvChatTimer)
        box.addView(btnRec, lpTop(8))
        box.addView(btnPlay, lpTop(6))
        box.addView(btnPhoto, lpTop(6))
        box.addView(ivChatPhotoPreview)

        AlertDialog.Builder(this)
            .setTitle("Live Chat")
            .setView(box)
            .setPositiveButton("Close") { _, _ ->
                if (isChatRecording) stopChatAudioRecording(autoStop = false)
            }
            .show()
    }

    private fun startChatAudioRecording() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            enforceMandatoryPermissions()
            return
        }
        try {
            val file = File(cacheDir, "chat_voice_${System.currentTimeMillis()}.m4a")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setMaxDuration(120_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            chatRecorder = rec
            lastChatAudioFile = file
            isChatRecording = true
            chatRecordSeconds = 0
            mainHandler.removeCallbacks(chatTimerRunnable)
            mainHandler.post(chatTimerRunnable)
        } catch (_: Exception) {
            isChatRecording = false
            Toast.makeText(this, "Unable to record audio note", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopChatAudioRecording(autoStop: Boolean) {
        mainHandler.removeCallbacks(chatTimerRunnable)
        val rec = chatRecorder
        chatRecorder = null
        isChatRecording = false
        try { rec?.stop() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}
        chatRecordSeconds = 0
        if (::tvChatTimer.isInitialized) {
            tvChatTimer.text = "Audio Note (Max 02:00): 00:00"
        }
        Toast.makeText(
            this,
            if (autoStop) "Reached 02:00 limit, voice saved" else "Voice note saved",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun playChatAudio() {
        val f = lastChatAudioFile
        if (f == null || !f.exists()) {
            Toast.makeText(this, "No voice note recorded yet", Toast.LENGTH_SHORT).show()
            return
        }
        stopChatPlayer()
        try {
            chatAudioPlayer = MediaPlayer().apply {
                setDataSource(f.absolutePath)
                prepare()
                start()
            }
        } catch (_: Exception) {
        }
    }

    private fun stopChatPlayer() {
        try { chatAudioPlayer?.stop() } catch (_: Exception) {}
        try { chatAudioPlayer?.release() } catch (_: Exception) {}
        chatAudioPlayer = null
    }

    private fun loadPhotoUri(uri: Uri, isProfile: Boolean) {
        try {
            contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                val bmp = CrashFreePhotoDialog.decodeSafeBitmap(bytes) ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    attachedPhotoBitmap = bmp
                    if (isProfile && ::ivProfilePreview.isInitialized) {
                        ivProfilePreview.visibility = View.VISIBLE
                        ivProfilePreview.setImageBitmap(bmp)
                        Toast.makeText(this, "Profile photo uploaded", Toast.LENGTH_SHORT).show()
                    } else if (!isProfile && ::ivChatPhotoPreview.isInitialized) {
                        ivChatPhotoPreview.visibility = View.VISIBLE
                        ivChatPhotoPreview.setImageBitmap(bmp)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun showSubscriptionPlanDialog() {
        AlertDialog.Builder(this)
            .setTitle("Subscription Plan")
            .setMessage("• 1 Month Plan: ₹30\n• 2 Months Plan: ₹55\n• 3 Months Plan: ₹75")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showReferEarnDialog() {
        val code = "CSP-${riderPhone.filter { it.isDigit() }.takeLast(5).ifEmpty { "RIDER" }}"
        AlertDialog.Builder(this)
            .setTitle("Refer & Earn")
            .setMessage("Your Referral Code: $code\nShare with fellow riders to earn rewards.")
            .setPositiveButton("Share") { _, _ ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Use my Captain Smart Pro referral code: $code")
                }
                startActivity(Intent.createChooser(intent, "Share Referral Code"))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showLanguageDialog() {
        val langs = arrayOf("English (Default)", "Hindi (हिन्दी)", "Assamese (অসমীয়া)")
        val codes = arrayOf("en", "hi", "as")
        val currentIdx = codes.indexOf(appLanguage).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Select Language")
            .setSingleChoiceItems(langs, currentIdx) { dialog, which ->
                appLanguage = codes[which]
                saveState()
                applyLocale(appLanguage)
                if (ttsReady) {
                    ttsEngine?.language = if (appLanguage == "hi") Locale("hi", "IN") else Locale.ENGLISH
                }
                refreshDashboardTexts()
                dialog.dismiss()
                Toast.makeText(this, "Language set to ${langs[which]}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("About Captain Smart Pro")
            .setMessage("Captain Smart Pro rider & fleet dispatch console for Dibrugarh riders. Default language: English.")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun openAdminLoginDialog() {
        val etPass = createDarkInput("Admin Password", "")
        val etWife = createDarkInput(SECURITY_QUESTION, "")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(etPass)
            addView(etWife, lpTop(8))
        }

        AlertDialog.Builder(this)
            .setTitle("Admin Login & Security Check")
            .setMessage("Enter password and answer: $SECURITY_QUESTION")
            .setView(box)
            .setPositiveButton("Login") { _, _ ->
                val pass = etPass.text?.toString()?.trim().orEmpty()
                val wife = etWife.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()
                if (pass == ADMIN_PASSWORD && wife == EXPECTED_WIFE_ANSWER) {
                    isAdminDeviceVerified = true
                    isAdminMode = true
                    saveState()
                    refreshSectionsVisibility()
                    refreshDashboardTexts()
                } else {
                    Toast.makeText(this, "Verification failed", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun syncRiderToFirebase() {
        val key = riderPhone.filter { it.isDigit() }
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        database.reference.child("riders").child(key).updateChildren(
            mapOf(
                "name" to riderName,
                "phone" to riderPhone,
                "vehicle" to selectedVehicle,
                "platform" to selectedPlatform,
                "isOnline" to isOnline,
                "isSharingLocation" to isSharingLocation,
                "isParcelMode" to isParcelMode,
                "autoAccept" to autoAcceptEnabled,
                "openRideMode" to openRideMode,
                "onlyRapido" to onlyRapido,
                "playSoundTts" to playSoundTts,
                "pickupFilterKm" to pickupFilterKm,
                "dropFilterKm" to dropFilterKm,
                "minFareFilter" to minFareFilter,
                "updatedAt" to now
            )
        )
    }

    private fun refreshSectionsVisibility() {
        val gateBox = findViewById<View>(
            window.decorView.findViewWithTag<View>("PERMISSION_GATE_BOX")?.id ?: View.NO_ID
        ) ?: window.decorView.findViewWithTag<View>("PERMISSION_GATE_BOX")

        permissionsGateCompleted = hasAllMandatoryPermissions()
        gateBox?.visibility = if (!permissionsGateCompleted) View.VISIBLE else View.GONE

        if (!permissionsGateCompleted) {
            registrationBox.visibility = View.GONE
            riderDashboardBox.visibility = View.GONE
            adminDashboardBox.visibility = View.GONE
            return
        }

        if (isAdminMode) {
            registrationBox.visibility = View.GONE
            riderDashboardBox.visibility = View.GONE
            adminDashboardBox.visibility = View.VISIBLE
        } else {
            adminDashboardBox.visibility = View.GONE
            registrationBox.visibility = if (isRiderRegistered) View.GONE else View.VISIBLE
            riderDashboardBox.visibility = if (isRiderRegistered) View.VISIBLE else View.GONE
        }
    }

    private fun refreshDashboardTexts() {
        if (::tvTopSpeed.isInitialized) {
            tvTopSpeed.text = FleetNetworkAndMediaHelper.currentNetSpeedLabel(this)
        }
        if (::tvSummaryCard.isInitialized) {
            val langLabel = when (appLanguage) {
                "hi" -> "Hindi"
                "as" -> "Assamese"
                else -> "English"
            }
            tvSummaryCard.text =
                "Rider: ${riderName.ifBlank { "Rider" }} (${riderPhone.ifBlank { "-" }})\n" +
                    "Vehicle: $selectedVehicle | Admin Online | Lang: $langLabel\n" +
                    "Location: ${if (isSharingLocation) "Sharing ON" else "OFF"} | Parcel: ${if (isParcelMode) "ON" else "OFF"}"
        }
        if (::tvStatsCard.isInitialized) {
            tvStatsCard.text =
                "Rides Accepted: $ridesAcceptedCount • Total Earning: ₹$totalEarningAmount • Target: ₹$dailyTargetAmount"
        }
        updateCallStatusLabel()
    }

    private fun createGoldCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = goldCardDrawable()
        }
    }

    private fun goldCardDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor("#11151C"))
            setStroke(dp(1), Color.parseColor("#D4A017"))
        }
    }

    private fun goldFillDrawable(radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(Color.parseColor("#FFD54F"))
        }
    }

    private fun createDarkInput(hintText: String, initialValue: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setText(initialValue)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#8B949E"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#161B22"))
                setStroke(dp(1), Color.parseColor("#30363D"))
            }
        }
    }

    private fun createSolidButton(label: String, bgHex: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun lpTop(topDp: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(topDp)
        }
    }
}
