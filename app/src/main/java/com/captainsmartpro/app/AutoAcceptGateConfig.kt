package com.captainsmartpro.app

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/**
 * Captain Smart Pro — Strict Dynamic Auto-Accept Gate & Filter Configuration
 *
 * नियम (Strict Rules):
 * 1. अगर Plan Active नहीं है या Auto Accept OFF है -> कभी राइड एक्सेप्ट नहीं होगी।
 * 2. जो भी फ़िल्टर बटन (Toggle) ON रहेगा, ठीक उसी पर नियम लागू होगा।
 * 3. जो भी फ़िल्टर बटन OFF रहेगा, उसकी लिमिट को पूरी तरह नज़रअंदाज़ (ignore) किया जाएगा।
 * 4. कोई भी नंबर हार्डकोड नहीं है — राइडर ऐप में जो भी नंबर लिखेगा, वही सटीक लिमिट लागू होगी।
 * 5. अगर सभी फ़िल्टर बटन OFF हैं और Auto Accept ON है -> आने वाली राइड सीधे एक्सेप्ट होगी।
 */
object AutoAcceptGateConfig {

    private const val PREF_NAME = "captain_smart_pro_prefs"

    // Master Gates
    @Volatile var isPlanActive: Boolean = false
    @Volatile var autoAcceptEnabled: Boolean = false
    @Volatile var matchButtonEnabled: Boolean = true
    @Volatile var ttsEnabled: Boolean = true

    // Filter Toggles (ON / OFF) — केवल ON बटन ही लागू होंगे
    @Volatile var pickupCapEnabled: Boolean = false
    @Volatile var dropCapEnabled: Boolean = false
    @Volatile var minFareEnabled: Boolean = false
    @Volatile var parcelOnlyMode: Boolean = false

    // Dynamic Filter Limits — राइडर द्वारा सेट किए गए वास्तविक मान
    @Volatile var maxPickupKm: Double = 0.0
    @Volatile var maxDropKm: Double = 0.0
    @Volatile var minFareRupees: Int = 0

    // Platform Selection Toggles
    @Volatile var onlyRapido: Boolean = true
    @Volatile var olaUberEnabled: Boolean = false

    // Non-Stop Progressive Retry Timing (180ms -> 181ms -> 182ms...)
    @Volatile var retryStartMs: Long = 180L
    @Volatile var retryStepMs: Long = 1L
    @Volatile var progressiveRetryEnabled: Boolean = true
    @Volatile var languageAgnosticAccept: Boolean = true

    /**
     * Loads the latest saved settings from SharedPreferences into memory.
     * RideAutoAcceptService हर इवेंट पर इसे कॉल करता है ताकि बैकग्राउंड में भी सही नियम लागू रहें।
     */
    fun syncFromPrefs(context: Context) {
        val prefs: SharedPreferences =
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        // Master States (persisted across app restart/background)
        isPlanActive = prefs.getBoolean("is_plan_active", isPlanActive)
        autoAcceptEnabled = prefs.getBoolean("auto_accept_on", autoAcceptEnabled)
        matchButtonEnabled = prefs.getBoolean("match_button_enabled", matchButtonEnabled)
        ttsEnabled = prefs.getBoolean("play_sound_tts", ttsEnabled)

        // Individual Filter Switches
        pickupCapEnabled = prefs.getBoolean("pickup_cap_enabled", pickupCapEnabled)
        dropCapEnabled = prefs.getBoolean("drop_cap_enabled", dropCapEnabled)
        minFareEnabled = prefs.getBoolean("min_fare_enabled", minFareEnabled)
        parcelOnlyMode = prefs.getBoolean("parcel_only_on", parcelOnlyMode)

        // Dynamic Limits (no hardcoded override; blank/invalid safely treated as 0)
        maxPickupKm = prefs.getString("pickup_max", "")?.trim()?.toDoubleOrNull() ?: 0.0
        maxDropKm = prefs.getString("drop_max", "")?.trim()?.toDoubleOrNull() ?: 0.0
        minFareRupees = prefs.getString("min_fare_tip", "")?.trim()?.toIntOrNull() ?: 0

        // App Selection Switches
        onlyRapido = prefs.getBoolean("only_rapido", onlyRapido)
        olaUberEnabled = prefs.getBoolean("ola_uber_enabled", olaUberEnabled)

        // Retry Parameters
        retryStartMs = prefs.getLong("auto_accept_retry_start_ms", 180L).coerceAtLeast(100L)
        retryStepMs = prefs.getLong("auto_accept_retry_step_ms", 1L).coerceAtLeast(1L)
        progressiveRetryEnabled = prefs.getBoolean("auto_accept_progressive_retry", true)
        languageAgnosticAccept = prefs.getBoolean("language_agnostic_accept", true)
    }

    data class GateDecision(
        val accepted: Boolean,
        val reason: String,
        val checkedRules: List<String> = emptyList()
    )

    /**
     * Evaluates a ride strictly against ONLY the toggles that are currently ON.
     */
    fun evaluateRide(
        packageName: String,
        pickupKm: Double?,
        dropKm: Double?,
        fareRupees: Int?,
        isParcelRide: Boolean
    ): GateDecision {
        val checked = mutableListOf<String>()

        // 1. Master Gate
        if (!isPlanActive) {
            return GateDecision(false, "Plan inactive / waiting Admin approval", checked)
        }
        if (!autoAcceptEnabled) {
            return GateDecision(false, "Auto Accept switch is OFF", checked)
        }

        // 2. App / Platform Gate (Rapido / Ola / Uber)
        val pkg = packageName.lowercase(Locale.ROOT)
        val isRapido = pkg.contains("rapido")
        val isOla = pkg.contains("olacabs") || pkg.contains("ola.")
        val isUber = pkg.contains("ubercab") || pkg.contains("uber.")

        if (isRapido && !onlyRapido && !olaUberEnabled) {
            return GateDecision(false, "Skipped: Rapido toggle is OFF", checked)
        }
        if ((isOla || isUber) && !olaUberEnabled) {
            return GateDecision(false, "Skipped: Ola/Uber toggle is OFF", checked)
        }

        // 3. Direct Accept if ALL ride filter switches are OFF
        val anyFilterOn = pickupCapEnabled || dropCapEnabled || minFareEnabled || parcelOnlyMode
        if (!anyFilterOn) {
            checked.add("ALL_FILTERS_OFF -> DIRECT_ACCEPT")
            return GateDecision(true, "Direct Accept (all filters OFF)", checked)
        }

        // 4. Parcel Only Mode — ONLY enforced if parcelOnlyMode is ON
        if (parcelOnlyMode) {
            checked.add("PARCEL_ONLY=ON")
            if (!isParcelRide) {
                return GateDecision(false, "Skipped: Parcel Only mode is ON (ride is not parcel)", checked)
            }
        }

        // 5. Pickup Max Distance — ONLY enforced if pickupCapEnabled is ON and limit > 0
        if (pickupCapEnabled && maxPickupKm > 0.0) {
            checked.add("PICKUP_MAX<=${maxPickupKm}km")
            if (pickupKm != null && pickupKm > maxPickupKm) {
                return GateDecision(
                    false,
                    "Skipped: Pickup ${pickupKm}km exceeds rider limit ${maxPickupKm}km",
                    checked
                )
            }
        }

        // 6. Drop Max Distance — ONLY enforced if dropCapEnabled is ON and limit > 0
        if (dropCapEnabled && maxDropKm > 0.0) {
            checked.add("DROP_MAX<=${maxDropKm}km")
            if (dropKm != null && dropKm > maxDropKm) {
                return GateDecision(
                    false,
                    "Skipped: Drop ${dropKm}km exceeds rider limit ${maxDropKm}km",
                    checked
                )
            }
        }

        // 7. Minimum Fare + Tip — ONLY enforced if minFareEnabled is ON and limit > 0
        // Example: If rider sets ₹18 -> ₹17 is REJECTED, ₹18 or more is ACCEPTED
        if (minFareEnabled && minFareRupees > 0) {
            checked.add("MIN_FARE>=₹$minFareRupees")
            if (fareRupees != null && fareRupees < minFareRupees) {
                return GateDecision(
                    false,
                    "Skipped: Fare ₹$fareRupees is below rider minimum ₹$minFareRupees",
                    checked
                )
            }
        }

        return GateDecision(true, "Accepted: All ON filters matched", checked)
    }

    fun shouldAcceptRide(
        packageName: String,
        pickupKm: Double?,
        dropKm: Double?,
        fareRupees: Int?,
        isParcelRide: Boolean
    ): Boolean = evaluateRide(packageName, pickupKm, dropKm, fareRupees, isParcelRide).accepted

    fun isParcelText(screenText: String?): Boolean {
        if (screenText.isNullOrBlank()) return false
        val lower = screenText.lowercase(Locale.ROOT)
        return lower.contains("parcel") ||
            lower.contains("delivery") ||
            lower.contains("package") ||
            lower.contains("courier") ||
            lower.contains("पार्सल") ||
            lower.contains("পাৰ্চেল") ||
            lower.contains("পার্সেল") ||
            lower.contains("பார்சல்") ||
            lower.contains("పార్సెల్") ||
            lower.contains("പാഴ്സൽ") ||
            lower.contains("ಪಾರ್ಸೆಲ್")
    }
}