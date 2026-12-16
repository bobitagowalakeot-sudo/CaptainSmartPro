package com.captainsmartpro.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import java.util.Locale
import java.util.concurrent.TimeUnit

// Validity valid until December 31, 2099 (23:59:59 UTC)
const val FLEET_VALIDITY_2099_MS: Long = 4102444799000L
const val CAPTAIN_SMART_PRO_DB_URL: String =
    "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"
const val ACTIVE_RIDE_PLATFORM_DEFAULT: String = "Rapido"
val SUPPORTED_RIDE_PLATFORMS: List<String> = listOf("Rapido", "Ola", "Uber")

// 12-hour auto-expiration for temporary rides, messages, media, and live tracking
val RIDE_HISTORY_TTL_12H_MS: Long = TimeUnit.HOURS.toMillis(12)
val RIDE_HISTORY_TTL_4H_MS: Long = RIDE_HISTORY_TTL_12H_MS

enum class VehicleType(
    val key: String,
    val label: String,
    @DrawableRes val iconRes: Int
) {
    BIKE("bike", "Bike", android.R.drawable.ic_menu_directions),
    SCOOTY("scooty", "Scooty", android.R.drawable.ic_menu_compass),
    EV_SCOOTY("ev_scooty", "EV Scooty", android.R.drawable.ic_menu_send),
    AUTO("auto", "Auto", android.R.drawable.ic_menu_mylocation),
    ERIKSHA("eriksha", "E-Rickshaw", android.R.drawable.ic_menu_mapmode),
    TAXI("taxi", "Taxi", android.R.drawable.ic_menu_agenda),
    CAR("car", "Car", android.R.drawable.ic_menu_manage);

    companion object {
        fun fromKey(rawKey: String?): VehicleType? {
            val normalized = rawKey?.trim()
                ?.lowercase(Locale.US)
                ?.replace(" ", "_")
                ?.replace("-", "_")
            val rawLower = rawKey?.trim()?.lowercase(Locale.US)
            return entries.firstOrNull {
                it.key == normalized || it.label.lowercase(Locale.US) == rawLower
            }
        }

        fun safeLabel(rawKey: String?): String {
            return fromKey(rawKey)?.label ?: "Vehicle Not Set"
        }

        @DrawableRes
        fun safeIcon(rawKey: String?): Int {
            return fromKey(rawKey)?.iconRes ?: android.R.drawable.ic_menu_info_details
        }
    }
}

data class RiderProfileData(
    val name: String = "",
    val phone: String = "",
    val vehicleTypeKey: String? = null,
    val activePlatform: String = ACTIVE_RIDE_PLATFORM_DEFAULT,
    val isOnline: Boolean = false,
    val isSharingLocation: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val lastLocationUpdatedAt: Long = 0L,
    val isRemoteScreenViewEnabled: Boolean = false,
    val remoteScreenRequestedAt: Long = 0L,
    val photoUrl: String? = null,
    val validUntilMs: Long = FLEET_VALIDITY_2099_MS
)

data class AcceptedRideHistoryItem(
    val id: String = "",
    val platform: String = ACTIVE_RIDE_PLATFORM_DEFAULT,
    val pickupKm: String = "",
    val pickupAddress: String = "",
    val dropKm: String = "",
    val dropAddress: String = "",
    val fareRs: Int = 0,
    val acceptedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = if (expiresAtMs > 0L) expiresAtMs else (acceptedAtMs + RIDE_HISTORY_TTL_12H_MS)
        return acceptedAtMs <= 0L || nowMs >= exp
    }
}

data class TemporarySupportRecord(
    val id: String = "",
    val category: String = "SUPPORT",
    val riderPhone: String = "",
    val createdAtMs: Long = 0L,
    val expiresAtMs: Long = 0L
) {
    fun isExpired12Hours(nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = if (expiresAtMs > 0L) expiresAtMs else (createdAtMs + RIDE_HISTORY_TTL_12H_MS)
        return createdAtMs <= 0L || nowMs >= exp
    }
}

object RiderActionHelper {

    fun isAppValidUntil2099(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs <= FLEET_VALIDITY_2099_MS
    }

    fun compute12HourExpiry(nowMs: Long = System.currentTimeMillis()): Long {
        return nowMs + RIDE_HISTORY_TTL_12H_MS
    }

    fun pruneExpiredRides(
        items: List<AcceptedRideHistoryItem>,
        nowMs: Long = System.currentTimeMillis()
    ): List<AcceptedRideHistoryItem> {
        return items.filterNot { it.isExpired(nowMs) }
    }

    fun <T> pruneExpired12HourItems(
        items: List<T>,
        expiresAtSelector: (T) -> Long,
        nowMs: Long = System.currentTimeMillis()
    ): List<T> {
        return items.filter { exp ->
            val targetExp = expiresAtSelector(exp)
            targetExp > 0L && nowMs < targetExp
        }
    }

    fun locationFreshnessText(
        lat: Double?,
        lng: Double?,
        isSharing: Boolean,
        updatedAt: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (!isSharing || lat == null || lng == null || lat.isNaN() || lng.isNaN() || updatedAt <= 0L) {
            return "Loc: Not shared"
        }
        val diffMs = (nowMs - updatedAt).coerceAtLeast(0L)
        if (diffMs >= RIDE_HISTORY_TTL_12H_MS) {
            return "Loc: Expired (12h)"
        }
        val diffMinutes = diffMs / 60_000L
        return when {
            diffMinutes < 1L -> "Live Location (Just now)"
            diffMinutes < 10L -> "Location (${diffMinutes} min ago)"
            else -> "Stale Location (${diffMinutes} min ago)"
        }
    }

    fun remoteScreenStatusText(
        isEnabled: Boolean,
        requestedAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (!isEnabled || requestedAtMs <= 0L) {
            return "Screen View: Off"
        }
        if ((nowMs - requestedAtMs) >= RIDE_HISTORY_TTL_12H_MS) {
            return "Screen View: Expired (12h)"
        }
        return "Screen View: Active (Rider Approved)"
    }

    fun openRiderInGoogleMap(context: Context, rider: RiderProfileData) {
        val lat = rider.latitude
        val lng = rider.longitude
        val nowMs = System.currentTimeMillis()
        val locExpired = rider.lastLocationUpdatedAt > 0L &&
            (nowMs - rider.lastLocationUpdatedAt) >= RIDE_HISTORY_TTL_12H_MS

        if (!rider.isSharingLocation || locExpired || lat == null || lng == null || lat.isNaN() || lng.isNaN()) {
            Toast.makeText(
                context,
                "Rider location not available right now",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        try {
            val labelUri = Uri.encode("${rider.name.ifBlank { "Rider" }} (${VehicleType.safeLabel(rider.vehicleTypeKey)})")
            val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng($labelUri)")
            val mapIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                setPackage("com.google.android.apps.maps")
            }

            if (mapIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(mapIntent)
            } else {
                val browserUrl = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
                context.startActivity(Intent(Intent.ACTION_VIEW, browserUrl))
            }
        } catch (_: Exception) {
            Toast.makeText(
                context,
                "Could not open Google Map right now",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun callRider(context: Context, phone: String?) {
        val cleanNumber = phone?.trim().orEmpty()
        if (cleanNumber.isEmpty()) {
            Toast.makeText(context, "Phone number not available", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleanNumber"))
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to start call", Toast.LENGTH_SHORT).show()
        }
    }

    fun openWhatsAppRider(context: Context, phone: String?) {
        val digitsOnly = phone?.filter { it.isDigit() }.orEmpty()
        if (digitsOnly.isEmpty()) {
            Toast.makeText(context, "WhatsApp number not available", Toast.LENGTH_SHORT).show()
            return
        }
        val formattedNumber = if (digitsOnly.length == 10) "91$digitsOnly" else digitsOnly
        try {
            val uri = Uri.parse("https://wa.me/$formattedNumber")
            val intent = Intent(Intent.ACTION_VIEW, uri)
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open WhatsApp", Toast.LENGTH_SHORT).show()
        }
    }
}
