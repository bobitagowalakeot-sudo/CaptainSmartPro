package com.captainsmartpro.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.TimeUnit

class RideAutoAcceptService : AccessibilityService() {

    private val tag = "CaptainSmartAuto"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null
    private var retryCount = 0
    private var currentRetryDelayMs = 180L
    private var lastHandledSignature = ""
    private var lastHandledAtMs = 0L
    private var lastEventPkg = "com.rapido.rider"
    private var lastAcceptedSignature = ""
    private var lastAcceptedAtMs = 0L

    private val minRetryDelayMs = 180L
    private val maxRetryDelayMs = 2000L
    private val maxRetryAttemptsPerOffer = 120
    private val duplicateOfferCooldownMs = 3500L
    private val acceptedCooldownMs = 5000L
    private val twelveHoursMs = TimeUnit.HOURS.toMillis(12L)

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private data class RideTelemetry(
        val pickupKm: Double = 0.0,
        val dropKm: Double = 0.0,
        val baseFare: Double = 0.0,
        val tipAmount: Double = 0.0,
        val totalFare: Double = 0.0,
        val pickupAddress: String = "",
        val dropAddress: String = "",
        val isParcel: Boolean = false,
        val rawSummary: String = ""
    )

    private data class ScoredNode(
        val node: AccessibilityNodeInfo,
        val score: Int,
        val matchedLabel: String
    )

    // केवल Ola, Uber और Rapido (Zomato / Swiggy हटाया गया है)
    private val supportedPlatformPackages = setOf(
        "com.rapido.rider",
        "com.rapido.captain",
        "com.olacabs.oladriver",
        "com.olacabs.driver",
        "com.ubercab.driver",
        "com.uber.driver"
    )

    private val blockedKeywords = setOf(
        "reject", "decline", "cancel", "close", "dismiss", "skip", "ignore", "no thanks",
        "not now", "later", "pass", "go offline", "offline", "end trip", "logout",
        "अस्वीकार", "रद्द", "निरस्त", "बंद करें", "छोड़ें", "मना करें", "नहीं",
        "অস্বীকার", "বাতিল", "বন্ধ কৰক", "বাদ দিয়ক", "নাকচ",
        "প্রত্যাখ্যান", "বাতিল", "বন্ধ করুন", "বাদ দিন",
        "நிராகரி", "ரத்து", "மூடு", "தவிர்", "வேண்டாம்",
        "తిరస్కరించండి", "రద్దు", "మూసివేయండి", "వదిలేయండి",
        "ನಿರಾಕರಿಸಿ", "ರದ್ದು", "ಮುಚ್ಚಿ", "ಬಿಟ್ಟುಬಿಡಿ",
        "നിരസിക്കുക", "റദ്ദാക്കുക", "അടയ്ക്കുക", "ഒഴിവാക്കുക",
        "नाकार", "रद्द", "बंद करा", "वगळा",
        "નકારો", "રદ", "બંધ કરો", "છોડો",
        "ਰੱਦ ਕਰੋ", "ਮਨਜ਼ੂਰ ਨਹੀਂ", "ਬੰਦ ਕਰੋ",
        "खारिज", "ନାକଚ", "বাতিল", "নালাগে"
    )

    private val exactAcceptKeywords = setOf(
        "accept", "confirm", "match", "claim", "book", "take", "ok", "yes",
        "स्वीकार", "स्वीकार करें", "कन्फर्म", "कन्फर्म करें", "मैच", "मिलान", "मानें",
        "स्वीकारा", "मान्य करा", "मंजूर करा", "कबूल",
        "સ્વીકાર", "પુષ્ટિ", "મેચ",
        "ਪ੍ਰਵਾਨ", "ਪੁਸ਼ਟੀ", "ਮੈਚ",
        "গ্রহণ", "নিশ্চিত", "ম্যাচ", "গ্ৰহণ", "মিল",
        "ஏற்க", "ஏற்றுக்கொள்", "உறுதி", "பொருத்தம்",
        "అంగీకరించు", "నిర్ధారించు", "సరిపోలిక",
        "ಒಪ್ಪಿಕೊಳ್ಳಿ", "ದೃಢೀಕರಿಸಿ", "ಹೊಂದಾಣಿಕೆ",
        "സ്വീകരിക്കുക", "സ്ഥിരീകരിക്കുക", "പൊരുത്തം",
        "ଗ୍ରହଣ", "ନିଶ୍ଚିତ", "ସଂଯୋଗ",
        "قبول", "تصدیق", "منظور"
    )

    private val acceptKeywords = listOf(
        "accept", "accept ride", "accept order", "accept trip", "accept request", "accept booking",
        "confirm", "confirm ride", "confirm booking", "confirm order",
        "match", "match ride", "match now", "book", "claim", "take order", "take ride",
        "go online", "got it", "start ride",
        "स्वीकार", "राइड स्वीकार", "ऑर्डर स्वीकार", "कन्फर्म", "कन्फर्म करें", "मैच", "मिलान", "मानें",
        "स्वीकारा", "मान्य करा", "पुष्टी करा", "मॅच", "मंजूर करा", "कबूल",
        "સ્વીકાર", "પુષ્ટિ", "મેચ",
        "ਪ੍ਰਵਾਨ", "ਪੁਸ਼ਟੀ", "ਮੈਚ",
        "গ্রহণ", "আসুন", "বুক", "নিশ্চিত", "ম্যাচ", "গ্ৰহণ", "নিৰ্দিষ্ট কৰক", "মিল",
        "ஏற்க", "ஏற்றுக்கொள்", "பயணத்தை ஏற்க", "உறுதி", "பொருத்தம்",
        "అంగీకరించు", "రైడ్ అంగీకరించు", "నిర్ధారించు", "సరిపోలిక",
        "ಒಪ್ಪಿಕೊಳ್ಳಿ", "ದೃಢೀಕರಿಸಿ", "ಹೊಂದಾಣಿಕೆ",
        "സ്വീകരിക്കുക", "സ്ഥിരീകരിക്കുക", "പൊരുത്തം",
        "ଗ୍ରହଣ", "ନିଶ୍ଚିତ", "ସଂଯୋଗ",
        "قبول", "تصدیق", "منظور",
        "गृह्णातु", "स्वीकरोतु"
    )

    private val parcelKeywords = setOf(
        "parcel", "package", "delivery", "courier", "box", "local parcel",
        "पार्सल", "डिलीवरी", "পার্চেল", "পার্সেল", "பார்சல்", "పార్సెల్", "ಪಾರ್ಸೆಲ್", "പാർസൽ"
    )

    private fun resolveAcceptedTtsWithAmount(lang: String, fareRupees: Int, platform: String): String {
        val hasFare = fareRupees > 0
        return when (lang.trim().lowercase(Locale.ROOT)) {
            "hindi" -> if (hasFare) "राइड एक्सेप्ट हो गई है। $platform पर $fareRupees रुपये का राइड एक्सेप्ट हुआ है।" else "राइड एक्सेप्ट हो गई है।"
            "assamese" -> if (hasFare) "ৰাইড গ্ৰহণ কৰা হ'ল। $platform ত $fareRupees টকাৰ ৰাইড একচেপ্ট হৈছে।" else "ৰাইড গ্ৰহণ কৰা হ'ল।"
            "bengali" -> if (hasFare) "রাইড গ্রহণ করা হয়েছে। $platform এ $fareRupees টাকার রাইড অ্যাকসেপ্ট হয়েছে।" else "রাইড গ্রহণ করা হয়েছে।"
            "tamil" -> if (hasFare) "பயணம் ஏற்கப்பட்டது। $platform இல் $fareRupees ரூபாய் பயணம் ஏற்கப்பட்டது।" else "பயணம் ஏற்கப்பட்டது."
            "telugu" -> if (hasFare) "రైడ్ అంగీకరించబడింది. $platform లో $fareRupees రూపాయల రైడ్ యాక్సెప్ట్ అయింది." else "రైడ్ అంగీకరించబడింది."
            "kannada" -> if (hasFare) "ರೈಡ್ ಸ್ವೀಕರಿಸಲಾಗಿದೆ. $platform ನಲ್ಲಿ $fareRupees ರೂಪಾಯಿ ರೈಡ್ ಅಕ್ಸೆಪ್ಟ್ ಆಗಿದೆ." else "ರೈಡ್ ಸ್ವೀಕರಿಸಲಾಗಿದೆ."
            "malayalam" -> if (hasFare) "യാത്ര സ്വീകരിച്ചു. $platform ൽ $fareRupees രൂപയുടെ റൈഡ് ലഭിച്ചു." else "യാത്ര സ്വീകരിച്ചു."
            "marathi" -> if (hasFare) "राइड स्वीकारली गेली आहे. $platform वर $fareRupees रुपयांची राइड आली आहे." else "राइड स्वीकारली गेली आहे."
            "gujarati" -> if (hasFare) "રાઈડ સ્વીકારવામાં આવી છે. $platform પર $fareRupees રૂપિયાની રાઈડ આવી છે." else "રાઈડ સ્વીકારવામાં આવી છે."
            "punjabi" -> if (hasFare) "ਰਾਈਡ ਸਵੀਕਾਰ ਕਰ ਲਈ ਗਈ ਹੈ। $platform ਤੇ $fareRupees ਰੁਪਏ ਦੀ ਰਾਈਡ ਮਿਲੀ ਹੈ।" else "ਰਾਈਡ ਸਵੀਕਾਰ ਕਰ ਲਈ ਗਈ ਹੈ।"
            else -> if (hasFare) "Ride accepted successfully on $platform for $fareRupees rupees." else "Ride accepted successfully on $platform."
        }
    }

    private fun initTtsIfNeeded() {
        if (tts != null) return
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
            }
        }
    }

    private fun speakAcceptedOutLoud(message: String, lang: String) {
        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
        val ttsOn = mainPrefs.getBoolean("play_sound_tts", AutoAcceptGateConfig.ttsEnabled)
        if (!ttsOn || message.isBlank()) return
        mainHandler.post {
            runCatching {
                IndianLanguagesSupport.speakWithFallback(
                    tts = tts,
                    ttsReady = ttsReady,
                    ttsEnabled = true,
                    message = message,
                    langOrName = lang,
                    utteranceId = "ride_acc_${System.currentTimeMillis()}"
                )
            }
        }
    }

    private fun isKnownRidePackage(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.ROOT)
        if (p.isBlank()) return false
        if (p in supportedPlatformPackages) return true
        return p.contains("rapido") || p.contains("ola") || p.contains("uber")
    }

    private fun isAccountBlockedOrReset(): Boolean {
        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
        val activePhone = mainPrefs.getString("rider_otp_phone", "")?.trim().orEmpty()
        if (activePhone.isNotEmpty()) {
            if (mainPrefs.getBoolean("rider_${activePhone}_deleted", false)) return true
            if (mainPrefs.getBoolean("rider_${activePhone}_blocked", false)) return true
        }
        return false
    }

    private fun isAutoAcceptPermitted(pkg: String): Boolean {
        if (isAccountBlockedOrReset()) return false

        val cspPrefs = getSharedPreferences("csp_prefs", Context.MODE_PRIVATE)
        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)

        val planExpiresAt = cspPrefs.getLong("plan_expires_at", 0L)
        if (planExpiresAt > 0L && planExpiresAt <= System.currentTimeMillis()) return false

        val autoAcceptOn = mainPrefs.getBoolean(
            "auto_accept_on",
            cspPrefs.getBoolean("auto_accept_on", AutoAcceptGateConfig.autoAcceptEnabled)
        )
        val planActive = mainPrefs.getBoolean("is_plan_active", AutoAcceptGateConfig.isPlanActive)
        if (!planActive && !autoAcceptOn) return false
        if (!autoAcceptOn) return false

        if (pkg.isNotBlank()) {
            val isRapido = pkg.contains("rapido")
            val isOlaUber = pkg.contains("ola") || pkg.contains("uber")
            val onlyRapido = mainPrefs.getBoolean(
                "only_rapido",
                cspPrefs.getBoolean("only_rapido", AutoAcceptGateConfig.onlyRapido)
            )
            val olaUberEnabled = mainPrefs.getBoolean(
                "ola_uber_enabled",
                cspPrefs.getBoolean("ola_uber_enabled", AutoAcceptGateConfig.olaUberEnabled)
            )

            if (onlyRapido && !isRapido && !olaUberEnabled) return false
            if (!onlyRapido && !olaUberEnabled && isOlaUber) return false
            if (!isKnownRidePackage(pkg) && !isRapido && !isOlaUber) return false
        }
        return true
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        initTtsIfNeeded()
        Log.d(tag, "RideAutoAcceptService connected (Ola, Uber, Rapido + 180ms+ retry + 12h History)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val pkg = (event.packageName?.toString() ?: "").lowercase(Locale.ROOT)
        if (pkg.isNotBlank()) lastEventPkg = pkg

        AutoAcceptGateConfig.syncFromPrefs(this)

        if (!isAutoAcceptPermitted(lastEventPkg)) {
            cancelPendingRetries()
            return
        }

        val root = rootInActiveWindow ?: return
        val texts = mutableListOf<String>()
        collectTexts(root, texts)
        if (texts.isEmpty()) return

        val joinedText = texts.joinToString(" | ")
        val lowerText = joinedText.lowercase(Locale.ROOT)

        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
        val parsed = parseRideTelemetry(texts, joinedText, lowerText)

        val decision = AutoAcceptGateConfig.evaluateRide(
            packageName = lastEventPkg,
            pickupKm = if (parsed.pickupKm > 0.0) parsed.pickupKm else null,
            dropKm = if (parsed.dropKm > 0.0) parsed.dropKm else null,
            fareRupees = if (parsed.totalFare > 0.0) parsed.totalFare.toInt() else null,
            isParcelRide = parsed.isParcel || AutoAcceptGateConfig.isParcelText(lowerText)
        )
        if (!decision.accepted) {
            Log.d(tag, "Skipped ride: ${decision.reason}")
            return
        }

        val targetNode = findAcceptNode(root) ?: return
        val platform = detectPlatform(lastEventPkg)
        val targetLabel = (targetNode.text?.toString() ?: targetNode.contentDescription?.toString().orEmpty()).trim()
        val signature = "${platform}_${parsed.pickupKm}_${parsed.dropKm}_${parsed.totalFare}_$targetLabel"
        val now = System.currentTimeMillis()

        if (signature == lastAcceptedSignature && (now - lastAcceptedAtMs) < acceptedCooldownMs) {
            return
        }

        if (signature != lastHandledSignature || (now - lastHandledAtMs) > duplicateOfferCooldownMs) {
            lastHandledSignature = signature
            lastHandledAtMs = now
            retryCount = 0
            currentRetryDelayMs = mainPrefs.getLong("auto_accept_retry_start_ms", minRetryDelayMs)
                .coerceIn(minRetryDelayMs, maxRetryDelayMs)
            cancelPendingRetries()
        }

        if (tryClickNodeOrGesture(targetNode)) {
            lastAcceptedSignature = signature
            lastAcceptedAtMs = System.currentTimeMillis()
            sendVerifiedAccepted(parsed, platform, AutoAcceptGateConfig.parcelOnlyMode, retryCount + 1)
            return
        }

        if (retryRunnable == null) {
            scheduleRetryLoop(parsed, platform, AutoAcceptGateConfig.parcelOnlyMode, signature)
        }
    }

    private fun detectPlatform(pkg: String): String {
        val p = pkg.lowercase(Locale.ROOT)
        return when {
            p.contains("ola") -> "Ola"
            p.contains("uber") -> "Uber"
            else -> "Rapido"
        }
    }

    private fun scheduleRetryLoop(
        parsed: RideTelemetry,
        platform: String,
        parcelMode: Boolean,
        signature: String
    ) {
        cancelPendingRetries()
        val runnable = object : Runnable {
            override fun run() {
                if (retryCount >= maxRetryAttemptsPerOffer) {
                    cancelPendingRetries()
                    return
                }
                val activePkg = (rootInActiveWindow?.packageName?.toString() ?: lastEventPkg).lowercase(Locale.ROOT)
                if (!isAutoAcceptPermitted(activePkg)) {
                    cancelPendingRetries()
                    return
                }

                val root = rootInActiveWindow
                val node = if (root != null) findAcceptNode(root) else null
                retryCount += 1

                if (node != null && tryClickNodeOrGesture(node)) {
                    lastAcceptedSignature = signature
                    lastAcceptedAtMs = System.currentTimeMillis()
                    sendVerifiedAccepted(parsed, platform, parcelMode, retryCount)
                    return
                }

                val delayMs = currentRetryDelayMs.coerceIn(minRetryDelayMs, maxRetryDelayMs)
                currentRetryDelayMs = (currentRetryDelayMs + 1L).coerceIn(minRetryDelayMs, maxRetryDelayMs)
                mainHandler.postDelayed(this, delayMs)
            }
        }
        retryRunnable = runnable
        mainHandler.postDelayed(runnable, currentRetryDelayMs.coerceIn(minRetryDelayMs, maxRetryDelayMs))
    }

    private fun cancelPendingRetries() {
        retryRunnable?.let { mainHandler.removeCallbacks(it) }
        retryRunnable = null
    }

    private fun tryClickNodeOrGesture(node: AccessibilityNodeInfo): Boolean {
        val label = (node.text?.toString() ?: node.contentDescription?.toString().orEmpty())
            .trim()
            .lowercase(Locale.ROOT)
        if (label.isNotEmpty() && blockedKeywords.any { label.contains(it.lowercase(Locale.ROOT)) }) {
            return false
        }

        if (node.isEnabled && node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        var parent = node.parent
        var depth = 0
        while (parent != null && depth < 6) {
            if (parent.isEnabled && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            parent = parent.parent
            depth++
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                val cx = rect.exactCenterX()
                val cy = rect.exactCenterY()
                val path = Path().apply { moveTo(cx, cy) }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0L, 120L))
                    .build()
                return dispatchGesture(gesture, null, null)
            }
        }
        return false
    }

    private fun findAcceptNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var best: ScoredNode? = null

        val screenHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val label = (current.text?.toString() ?: current.contentDescription?.toString().orEmpty())
                .trim()
                .lowercase(Locale.ROOT)

            if (label.isNotEmpty()) {
                val isBlocked = blockedKeywords.any { label.contains(it.lowercase(Locale.ROOT)) }
                if (!isBlocked) {
                    val exactMatch = exactAcceptKeywords.any { label == it }
                    val partialMatch = acceptKeywords.any { kw -> label == kw || label.contains(kw) } ||
                        IndianLanguagesSupport.isAcceptKeyword(label)
                    if (exactMatch || partialMatch) {
                        var score = if (exactMatch) 100 else 60
                        if (current.isClickable) score += 25
                        if (current.isEnabled) score += 10
                        val rect = Rect()
                        current.getBoundsInScreen(rect)
                        if (rect.centerY() > (screenHeight * 0.5f)) score += 20
                        if (rect.width() > 100 && rect.height() > 60) score += 10
                        if (best == null || score > best.score) {
                            best = ScoredNode(current, score, label)
                        }
                    }
                }
            }

            val count = current.childCount
            for (i in 0 until count) {
                current.getChild(i)?.let { queue.add(it) }
            }
        }
        return best?.node
    }

    private fun collectTexts(node: AccessibilityNodeInfo, out: MutableList<String>) {
        if (out.size >= 160) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        val count = node.childCount
        for (i in 0 until count) {
            node.getChild(i)?.let { collectTexts(it, out) }
        }
    }

    private fun parseRideTelemetry(texts: List<String>, joinedText: String, lowerText: String): RideTelemetry {
        val kmRegex = Regex("""(\d+(?:\.\d+)?)\s*(?:km|KM|किमी|किमी\.|कमी|kms?)""")
        val kmMatches = kmRegex.findAll(joinedText)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .toList()
        val pickupKm = kmMatches.getOrNull(0) ?: 0.0
        val dropKm = kmMatches.getOrNull(1) ?: 0.0

        val tipRegex = Regex("""(?:tip|टिप|bonus|বোনাস|টিপ|\+)\s*(?:₹|Rs\.?|INR)?\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        val tipAmount = tipRegex.find(joinedText)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0

        val fareRegex = Regex("""(?:₹|Rs\.?|INR)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        val fareMatches = fareRegex.findAll(joinedText)
            .mapNotNull { it.groupValues.getOrNull(1)?.toDoubleOrNull() }
            .toList()

        val maxFare = fareMatches.maxOrNull() ?: 0.0
        val baseFare = maxFare
        val totalFare = if (tipAmount > 0.0 && fareMatches.size >= 2) {
            (fareMatches.firstOrNull() ?: 0.0) + tipAmount
        } else {
            maxFare + if (tipAmount > 0.0 && tipAmount != maxFare) tipAmount else 0.0
        }

        val addressCandidates = texts.filter { raw ->
            val t = raw.trim()
            val l = t.lowercase(Locale.ROOT)
            t.length >= 6 &&
                !l.contains("accept") &&
                !l.contains("confirm") &&
                !l.contains("reject") &&
                !l.contains("cancel") &&
                !l.contains("स्वीकार") &&
                !l.contains("ऑर्डर") &&
                !l.contains("बाइक") &&
                !l.contains("गो टू") &&
                !l.matches(Regex("""^₹?\s*\d+(?:\.\d+)?\s*(?:km|min)?$""", RegexOption.IGNORE_CASE))
        }.distinct()

        val pickupAddress = addressCandidates.getOrNull(0) ?: "Pickup Location"
        val dropAddress = addressCandidates.getOrNull(1) ?: "Drop Location"
        val isParcel = parcelKeywords.any { lowerText.contains(it.lowercase(Locale.ROOT)) }

        return RideTelemetry(
            pickupKm = pickupKm,
            dropKm = dropKm,
            baseFare = baseFare,
            tipAmount = tipAmount,
            totalFare = totalFare,
            pickupAddress = pickupAddress.take(120),
            dropAddress = dropAddress.take(120),
            isParcel = isParcel,
            rawSummary = joinedText.take(160)
        )
    }

    private fun saveRideToHistoryAndStats(parsed: RideTelemetry, platform: String, attempts: Int) {
        val now = System.currentTimeMillis()
        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
        val fareInt = parsed.totalFare.toInt().coerceAtLeast(0)

        val oldJson = mainPrefs.getString("ride_history_json", "[]") ?: "[]"
        val updatedArray = JSONArray()

        val newEntry = JSONObject().apply {
            put("id", "${platform.lowercase(Locale.ROOT)}_$now")
            put("pickupKm", if (parsed.pickupKm > 0.0) "${parsed.pickupKm} Km" else "N/A")
            put("dropKm", if (parsed.dropKm > 0.0) "${parsed.dropKm} Km" else "N/A")
            put("amount", "₹$fareInt")
            put("pickupAddress", parsed.pickupAddress.ifBlank { "Pickup Location" })
            put("dropAddress", parsed.dropAddress.ifBlank { "Drop Location" })
            put("status", "Accepted ($platform)")
            put("createdAtMillis", now)
        }
        updatedArray.put(newEntry)

        runCatching {
            val oldArray = JSONArray(oldJson)
            for (i in 0 until oldArray.length()) {
                val obj = oldArray.optJSONObject(i) ?: continue
                val created = obj.optLong("createdAtMillis", 0L)
                if (created > 0L && (now - created) < twelveHoursMs) {
                    updatedArray.put(obj)
                }
            }
        }

        val prevTodayRides = mainPrefs.getInt("today_rides_count", 0) + 1
        val prevTotalRides = mainPrefs.getInt("total_rides_count", 0) + 1
        val prevTodayEarning = mainPrefs.getInt("today_earning_rupees", 0) + fareInt
        val prevTotalEarning = mainPrefs.getInt("total_earning_rupees", 0) + fareInt
        val prevCount = mainPrefs.getInt("auto_accepted_total_count", 0) + 1

        mainPrefs.edit()
            .putString("ride_history_json", updatedArray.toString())
            .putInt("today_rides_count", prevTodayRides)
            .putInt("total_rides_count", prevTotalRides)
            .putInt("today_earning_rupees", prevTodayEarning)
            .putInt("total_earning_rupees", prevTotalEarning)
            .putInt("auto_accepted_total_count", prevCount)
            .putLong("last_auto_accepted_at", now)
            .putInt("last_retry_attempts", attempts)
            .putString("last_accepted_fare", parsed.totalFare.toString())
            .apply()

        val phoneKey = mainPrefs.getString("rider_otp_phone", "")?.trim().orEmpty()
        if (phoneKey.isNotEmpty()) {
            runCatching {
                RiderSyncHelper.pushRiderRideStats(
                    riderKey = phoneKey,
                    todayRides = prevTodayRides,
                    totalRides = prevTotalRides,
                    earnings = prevTotalEarning
                )
            }
        }
    }

    private fun sendVerifiedAccepted(parsed: RideTelemetry, platform: String, parcelMode: Boolean, attempts: Int) {
        val mainPrefs = getSharedPreferences("captain_smart_pro_prefs", Context.MODE_PRIVATE)
        val lang = mainPrefs.getString("selected_language", "English") ?: "English"
        val fareInt = parsed.totalFare.toInt()
        val ttsMsg = resolveAcceptedTtsWithAmount(lang, fareInt, platform)

        saveRideToHistoryAndStats(parsed, platform, attempts)
        speakAcceptedOutLoud(ttsMsg, lang)

        val intent = Intent("$packageName.ACTION_RIDE_ACCEPTED").apply {
            setPackage(packageName)
            putExtra("verified_original", true)
            putExtra("platform", platform)
            putExtra("ride_id", "${platform.lowercase(Locale.ROOT)}_${System.currentTimeMillis()}")
            putExtra("pickup_km", parsed.pickupKm)
            putExtra("drop_km", parsed.dropKm)
            putExtra("pickup_address", parsed.pickupAddress)
            putExtra("drop_address", parsed.dropAddress)
            putExtra("base_fare", parsed.baseFare)
            putExtra("fare", parsed.totalFare)
            putExtra("tip", parsed.tipAmount.toInt())
            putExtra("parcel_mode", parcelMode || parsed.isParcel)
            putExtra("retry_attempts", attempts)
            putExtra("tts_message", ttsMsg)
            putExtra("raw_summary", parsed.rawSummary)
        }
        sendBroadcast(intent)
        Log.d(tag, "Ride SAVED & broadcast on $platform | Fare=₹$fareInt | Pickup=${parsed.pickupAddress} | Drop=${parsed.dropAddress}")
        cancelPendingRetries()
    }

    override fun onInterrupt() {
        cancelPendingRetries()
    }

    override fun onDestroy() {
        cancelPendingRetries()
        runCatching {
            tts?.stop()
            tts?.shutdown()
            tts = null
        }
        super.onDestroy()
    }
}