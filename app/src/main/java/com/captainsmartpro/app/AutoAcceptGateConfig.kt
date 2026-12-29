package com.captainsmartpro.app

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/**
 * Captain Smart Pro — Strict Auto-Accept Gate & Filter Configuration
 *
 * Rules enforced in shouldAcceptRide():
 * 1. If Plan is expired/inactive OR Auto Accept is OFF -> NEVER accept.
 * 2. If a filter toggle is ON -> Strictly enforce its limit:
 *    - Pickup Max (e.g., 1.0 km): accept ONLY if pickupKm <= 1.0
 *    - Drop Max (e.g., 4.0 km): accept ONLY if dropKm <= 4.0
 *    - Min Fare (e.g., ₹50): accept ONLY if fareRupees >= 50
 *    - Parcel Only Mode: accept ONLY if ride is a parcel/delivery order
 *      (and STILL enforce Pickup, Drop, Min Fare limits if those toggles are ON)
 * 3. If ALL filter toggles are OFF and Auto Accept is ON -> Directly accept the ride!
 */
object AutoAcceptGateConfig {

    private const val PREF_NAME = "captain_smart_pro_prefs"

    // Master Gates
    @Volatile var isPlanActive: Boolean = false
    @Volatile var autoAcceptEnabled: Boolean = false
    @Volatile var matchButtonEnabled: Boolean = true
    @Volatile var ttsEnabled: Boolean = true

    // Filter Toggles (ON / OFF)
    @Volatile var pickupCapEnabled: Boolean = true
    @Volatile var dropCapEnabled: Boolean = true
    @Volatile var minFareEnabled: Boolean = true
    @Volatile var parcelOnlyMode: Boolean = false

    // Filter Limits
    @Volatile var maxPickupKm: Double = 50.0
    @Volatile var maxDropKm: Double = 100.0
    @Volatile var minFareRupees: Int = 50

    // App Selection Toggles
    @Volatile var onlyRapido: Boolean = true
    @Volatile var olaUberEnabled: Boolean = false

    // Retry Timing (Non-stop progressive retry: 180ms -> 181ms -> 182ms...)
    @Volatile var retryStartMs: Long = 180L
    @Volatile var retryStepMs: Long = 1L
    @Volatile var progressiveRetryEnabled: Boolean = true
    @Volatile var languageAgnosticAccept: Boolean = true

    /**
     * Loads the latest saved settings from SharedPreferences into memory.
     * Call this inside RideAutoAcceptService before evaluating any ride!
     */
    fun syncFromPrefs(context: Context) {
        val prefs: SharedPreferences =
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

        autoAcceptEnabled = prefs.getBoolean("auto_accept_on", autoAcceptEnabled)
        matchButtonEnabled = prefs.getBoolean("match_button_enabled", matchButtonEnabled)
        ttsEnabled = prefs.getBoolean("play_sound_tts", ttsEnabled)

        pickupCapEnabled = prefs.getBoolean("pickup_cap_enabled", pickupCapEnabled)
        dropCapEnabled = prefs.getBoolean("drop_cap_enabled", dropCapEnabled)
        minFareEnabled = prefs.getBoolean("min_fare_enabled", minFareEnabled)
        parcelOnlyMode = prefs.getBoolean("parcel_only_on", parcelOnlyMode)

        maxPickupKm = prefs.getString("pickup_max", "50")?.trim()?.toDoubleOrNull() ?: maxPickupKm
        maxDropKm = prefs.getString("drop_max", "100")?.trim()?.toDoubleOrNull() ?: maxDropKm
        minFareRupees = prefs.getString("min_fare_tip", "50")?.trim()?.toIntOrNull() ?: minFareRupees

        onlyRapido = prefs.getBoolean("only_rapido", onlyRapido)
        olaUberEnabled = prefs.getBoolean("ola_uber_enabled", olaUberEnabled)

        retryStartMs = prefs.getLong("auto_accept_retry_start_ms", 180L).coerceAtLeast(100L)
        retryStepMs = prefs.getLong("auto_accept_retry_step_ms", 1L).coerceAtLeast(1L)
        progressiveRetryEnabled = prefs.getBoolean("auto_accept_progressive_retry", true)
        languageAgnosticAccept = prefs.getBoolean("language_agnostic_accept", true)
    }

    /**
     * Result object explaining why a ride was accepted or skipped.
     */
    data class GateDecision(
        val accepted: Boolean,
        val reason: String
    )

    /**
     * Checks whether the current ride matches the rider's exact saved rules.
     *
     * @param packageName Package name of the ride app (Rapido, Ola, Uber)
     * @param pickupKm Parsed pickup distance in km (null if unreadable on screen)
     * @param dropKm Parsed drop distance in km (null if unreadable on screen)
     * @param fareRupees Parsed fare + tip in ₹ (null if unreadable on screen)
     * @param isParcelRide True if the ride card indicates Parcel / Delivery / Package
     */
    fun evaluateRide(
        packageName: String,
        pickupKm: Double?,
        dropKm: Double?,
        fareRupees: Int?,
        isParcelRide: Boolean
    ): GateDecision {
        // 1. Master Gate
        if (!isPlanActive) {
            return GateDecision(false, "Plan expired / waiting Admin approval")
        }
        if (!autoAcceptEnabled) {
            return GateDecision(false, "Auto Accept is OFF")
        }

        // 2. App Filter Gate (Rapido / Ola / Uber)
        val pkg = packageName.lowercase(Locale.ROOT)
        val isRapido = pkg.contains("rapido")
        val isOla = pkg.contains("olacabs") || pkg.contains("ola.")
        val isUber = pkg.contains("ubercab") || pkg.contains("uber.")

        if (onlyRapido && !olaUberEnabled && (isOla || isUber)) {
            return GateDecision(false, "Skipped: Only Rapido mode is ON")
        }
        if (!onlyRapido && !olaUberEnabled && isRapido) {
            return GateDecision(false, "Skipped: Rapido disabled")
        }
        if (!olaUberEnabled && (isOla || isUber)) {
            return GateDecision(false, "Skipped: Ola/Uber toggle is OFF")
        }

        // 3. If ALL ride filters are OFF -> Direct Accept!
        val anyFilterOn = pickupCapEnabled || dropCapEnabled || minFareEnabled || parcelOnlyMode
        if (!anyFilterOn) {
            return GateDecision(true, "Direct Accept (all filters OFF)")
        }

        // 4. Parcel Only Mode Check (when ON, non-parcel rides are rejected)
        if (parcelOnlyMode && !isParcelRide) {
            return GateDecision(false, "Skipped: Parcel Only mode is ON")
        }

        // 5. Pickup Max Check (strict: pickupKm <= maxPickupKm)
        if (pickupCapEnabled) {
            if (pickupKm != null && pickupKm > maxPickupKm) {
                return GateDecision(false, "Skipped: Pickup ${pickupKm}km > Max ${maxPickupKm}km")
            }
        }

        // 6. Drop Max Check (strict: dropKm <= maxDropKm)
        if (dropCapEnabled) {
            if (dropKm != null && dropKm > maxDropKm) {
                return GateDecision(false, "Skipped: Drop ${dropKm}km > Max ${maxDropKm}km")
            }
        }

        // 7. Minimum Fare + Tip Check (strict: fareRupees >= minFareRupees)
        if (minFareEnabled) {
            if (fareRupees != null && fareRupees < minFareRupees) {
                return GateDecision(false, "Skipped: Fare ₹$fareRupees < Min ₹$minFareRupees")
            }
        }

        // All active filters passed!
        return GateDecision(true, "All active filters matched")
    }

    /**
     * Convenience boolean helper for RideAutoAcceptService.kt
     */
    fun shouldAcceptRide(
        packageName: String,
        pickupKm: Double?,
        dropKm: Double?,
        fareRupees: Int?,
        isParcelRide: Boolean
    ): Boolean = evaluateRide(packageName, pickupKm, dropKm, fareRupees, isParcelRide).accepted

    /**
     * Helper to detect whether screen text belongs to a Parcel / Delivery ride.
     */
    fun isParcelText(screenText: String?): Boolean {
        if (screenText.isNullOrBlank()) return false
        val lower = screenText.lowercase(Locale.ROOT)
        return lower.contains("parcel") ||
            lower.contains("delivery") ||
            lower.contains("package") ||
            lower.contains("पार्सल") ||
            lower.contains("পাৰ্চেল") ||
            lower.contains("পার্সেল") ||
            lower.contains("பார்சல்") ||
            lower.contains("పార్సెల్") ||
            lower.contains("പാഴ്സൽ") ||
            lower.contains("ಪಾರ್ಸೆಲ್")
    }
}