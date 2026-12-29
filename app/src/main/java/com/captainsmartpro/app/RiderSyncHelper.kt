package com.captainsmartpro.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.util.LinkedHashMap

object RiderSyncHelper {
    private const val DB_URL =
        "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"
    private const val ONLINE_WINDOW_MS = 3L * 60L * 1000L

    private val db by lazy {
        runCatching { FirebaseDatabase.getInstance(DB_URL).reference }
            .getOrElse { FirebaseDatabase.getInstance().reference }
    }

    private val rootRef by lazy { db }

    val defaultSocialLinks: Map<String, String> = mapOf(
        "facebook" to "https://facebook.com",
        "whatsapp" to "https://whatsapp.com",
        "instagram" to "https://instagram.com",
        "youtube" to "https://youtube.com",
        "telegram" to "https://t.me",
        "twitter" to "https://x.com"
    )

    data class RiderRow(
        val key: String,
        val phone: String,
        val name: String = "",
        val vehicle: String = "Bike",
        val photoUrl: String = "",
        val validityDays: Int = 0,
        val referralCount: Int = 0,
        val isBlocked: Boolean = false,
        val isOnline: Boolean = false,
        val lat: Double? = null,
        val lng: Double? = null,
        val gpsUpdatedAt: Long = 0L,
        val movementState: String = "Stationary"
    )

    fun normalizePhone(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun saveRiderAccount(
        phone: String,
        name: String,
        vehicle: String,
        validityDays: Int,
        permissions: Map<String, Boolean>,
        otpVerified: Boolean,
        retryStartMs: Int = 180,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanPhone = normalizePhone(phone)
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        val now = System.currentTimeMillis()
        val payload = mapOf<String, Any>(
            "phone" to cleanPhone,
            "name" to name.trim(),
            "vehicle" to vehicle.trim(),
            "validityDays" to validityDays,
            "otpVerified" to otpVerified,
            "retryStartMs" to retryStartMs,
            "permissions" to permissions,
            "socialLinks" to defaultSocialLinks,
            "updatedAt" to now,
            "lastActiveAt" to now
        )
        rootRef.child("riders").child(cleanPhone).updateChildren(payload)
        rootRef.child("captain_smart_pro").child("riders").child(cleanPhone)
            .updateChildren(payload)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun applyAdminSync(
        phone: String,
        updates: Map<String, Any>,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanPhone = normalizePhone(phone)
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        val merged = updates.toMutableMap().apply {
            put("syncedAt", System.currentTimeMillis())
        }
        rootRef.child("riders").child(cleanPhone).updateChildren(merged)
        rootRef.child("captain_smart_pro").child("riders").child(cleanPhone)
            .updateChildren(merged)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun observeRiderSync(
        phone: String,
        onUpdate: (Map<String, Any?>?) -> Unit
    ): ValueEventListener {
        val cleanPhone = normalizePhone(phone)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    onUpdate(null)
                    return
                }
                val map = mutableMapOf<String, Any?>()
                snapshot.children.forEach { child ->
                    child.key?.let { key -> map[key] = child.value }
                }
                onUpdate(map)
            }

            override fun onCancelled(error: DatabaseError) {
                onUpdate(null)
            }
        }
        if (cleanPhone.isNotEmpty()) {
            rootRef.child("riders").child(cleanPhone).addValueEventListener(listener)
        }
        return listener
    }

    fun removeRiderListener(phone: String, listener: ValueEventListener) {
        val cleanPhone = normalizePhone(phone)
        if (cleanPhone.isNotEmpty()) {
            runCatching { rootRef.child("riders").child(cleanPhone).removeEventListener(listener) }
        }
    }

    fun listenAllRiders(onResult: (List<RiderRow>) -> Unit): ValueEventListener {
        val rootRidersRef = db.child("riders")
        val legacyRidersRef = db.child("captain_smart_pro").child("riders")

        var rootSnapshot: DataSnapshot? = null
        var legacySnapshot: DataSnapshot? = null

        fun emitMerged() {
            val now = System.currentTimeMillis()
            val mapByPhone = LinkedHashMap<String, RiderRow>()

            fun ingest(snap: DataSnapshot?, preferOverExisting: Boolean) {
                if (snap == null) return
                for (child in snap.children) {
                    val isDeleted = child.child("isDeleted").getValue(Boolean::class.java)
                        ?: child.child("deleted").getValue(Boolean::class.java)
                        ?: false
                    if (isDeleted) continue

                    val rawKey = child.key.orEmpty().trim()
                    val rawPhone = child.child("mobile").getValue(String::class.java)
                        ?: child.child("phone").getValue(String::class.java)
                        ?: child.child("riderId").getValue(String::class.java)
                        ?: rawKey
                    val phone = normalizePhone(rawPhone)
                    if (phone.isEmpty()) continue

                    val name = child.child("fullName").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: child.child("name").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: child.child("riderName").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: phone

                    val vehicle = child.child("vehicleType").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: child.child("vehicle").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: child.child("vehicleLabel").getValue(String::class.java)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Bike"

                    val photoUrl = child.child("photoUrl").getValue(String::class.java)?.trim().orEmpty()
                        .ifEmpty { child.child("avatarUrl").getValue(String::class.java)?.trim().orEmpty() }
                        .ifEmpty { child.child("photoB64").getValue(String::class.java)?.trim().orEmpty() }

                    val explicitValidity = readIntFlexible(child, "validityDays", "validity", "days")
                    val validity = if (explicitValidity > 0) {
                        explicitValidity.coerceIn(0, 365)
                    } else {
                        val trialStart = readLongFlexible(child, "trialStart", "trialStartedAt")
                        if (trialStart > 0L) {
                            val elapsedDays = ((now - trialStart) / (24L * 60L * 60L * 1000L)).toInt()
                            (7 - elapsedDays).coerceIn(0, 365)
                        } else 0
                    }

                    val referralCount = readIntFlexible(child, "referralCount", "referrals").coerceAtLeast(0)
                    val isBlocked = child.child("isBlocked").getValue(Boolean::class.java)
                        ?: child.child("blocked").getValue(Boolean::class.java)
                        ?: false

                    val rawOnline = child.child("isOnline").getValue(Boolean::class.java)
                        ?: child.child("online").getValue(Boolean::class.java)
                        ?: false

                    val lastActive = readLongFlexible(
                        child,
                        "lastActiveAt", "lastSeenAt", "lastSeen", "locationUpdatedAt", "heartbeatAt", "updatedAt"
                    )
                    val realOnline = !isBlocked && when {
                        lastActive > 0L -> rawOnline && (now - lastActive) <= ONLINE_WINDOW_MS
                        else -> rawOnline
                    }

                    val lat = child.child("lat").getValue(Double::class.java)
                    val lng = child.child("lng").getValue(Double::class.java)
                    val gpsUpdatedAt = readLongFlexible(child, "gpsUpdatedAt", "locationUpdatedAt")
                    val movementState = if (realOnline && lat != null && lng != null) "Live GPS" else "Stationary"

                    val row = RiderRow(
                        key = rawKey.ifEmpty { phone },
                        phone = phone,
                        name = name,
                        vehicle = vehicle,
                        photoUrl = photoUrl,
                        validityDays = validity,
                        referralCount = referralCount,
                        isBlocked = isBlocked,
                        isOnline = realOnline,
                        lat = lat,
                        lng = lng,
                        gpsUpdatedAt = gpsUpdatedAt,
                        movementState = movementState
                    )

                    val existing = mapByPhone[phone]
                    if (existing == null || preferOverExisting || (existing.name == existing.phone && name != phone)) {
                        mapByPhone[phone] = row
                    }
                }
            }

            ingest(legacySnapshot, preferOverExisting = false)
            ingest(rootSnapshot, preferOverExisting = true)
            onResult(mapByPhone.values.toList())
        }

        val rootListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                rootSnapshot = snapshot
                emitMerged()
            }

            override fun onCancelled(error: DatabaseError) = emitMerged()
        }

        val legacyListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                legacySnapshot = snapshot
                emitMerged()
            }

            override fun onCancelled(error: DatabaseError) = emitMerged()
        }

        rootRidersRef.addValueEventListener(rootListener)
        legacyRidersRef.addValueEventListener(legacyListener)
        return rootListener
    }

    fun pushRiderHeartbeat(riderKey: String, isOnline: Boolean, lat: Double? = null, lng: Double? = null) {
        val cleanKey = normalizePhone(riderKey).ifEmpty { riderKey.trim() }
        if (cleanKey.isEmpty()) return
        val now = System.currentTimeMillis()
        val updates = mutableMapOf<String, Any>(
            "isOnline" to isOnline,
            "online" to isOnline,
            "lastActiveAt" to now,
            "lastSeen" to now
        )
        if (lat != null && lng != null) {
            updates["lat"] = lat
            updates["lng"] = lng
            updates["gpsUpdatedAt"] = now
        }
        db.child("riders").child(cleanKey).updateChildren(updates)
        db.child("captain_smart_pro").child("riders").child(cleanKey).updateChildren(updates)
    }

    fun filterRiders(all: List<RiderRow>, query: String): List<RiderRow> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return all
        val normQ = normalizePhone(q)
        return all.filter { row ->
            row.name.lowercase().contains(q) ||
                row.phone.contains(q) ||
                (normQ.isNotEmpty() && row.phone.contains(normQ))
        }
    }

    fun selectRiders(all: List<RiderRow>, selectedPhones: Set<String>): List<RiderRow> {
        val normalizedSet = selectedPhones.map { normalizePhone(it) }.toSet()
        return all.filter { normalizePhone(it.phone) in normalizedSet }
    }

    fun setExactValidityDays(
        riderKey: String,
        exactDays: Int,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanKey = normalizePhone(riderKey).ifEmpty { riderKey.trim() }
        if (cleanKey.isEmpty()) {
            onDone(false)
            return
        }
        val safeDays = exactDays.coerceIn(0, 365)
        val now = System.currentTimeMillis()
        val updates = mapOf<String, Any>(
            "validityDays" to safeDays,
            "validity" to safeDays,
            "validityLockedAt" to now
        )
        db.child("riders").child(cleanKey).updateChildren(updates)
        db.child("captain_smart_pro").child("riders").child(cleanKey)
            .updateChildren(updates)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun setRiderBlocked(riderKey: String, blocked: Boolean, onDone: (Boolean) -> Unit = {}) {
        val cleanKey = normalizePhone(riderKey).ifEmpty { riderKey.trim() }
        if (cleanKey.isEmpty()) {
            onDone(false)
            return
        }
        val now = System.currentTimeMillis()
        val updates = mapOf<String, Any>(
            "isBlocked" to blocked,
            "blocked" to blocked,
            "isOnline" to !blocked,
            "online" to !blocked,
            "updatedAt" to now
        )
        db.child("riders").child(cleanKey).updateChildren(updates)
        db.child("captain_smart_pro").child("riders").child(cleanKey)
            .updateChildren(updates)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun deleteRiderPermanently(
        riderKey: String,
        phone: String,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanKey = normalizePhone(riderKey).ifEmpty { riderKey.trim() }
        val normPhone = normalizePhone(phone)
        val now = System.currentTimeMillis()
        if (normPhone.isNotEmpty()) {
            val marker = mapOf<String, Any>(
                "deletedAt" to now,
                "freshTrialEligible" to true
            )
            db.child("captain_smart_pro").child("deleted_riders").child(normPhone).setValue(marker)
            db.child("deleted_riders").child(normPhone).setValue(marker)
        }
        if (cleanKey.isNotEmpty()) {
            db.child("riders").child(cleanKey).removeValue()
            db.child("captain_smart_pro").child("riders").child(cleanKey)
                .removeValue()
                .addOnCompleteListener { onDone(it.isSuccessful) }
        } else {
            onDone(normPhone.isNotEmpty())
        }
    }

    fun permanentDeleteRider(phone: String, onDone: (Boolean) -> Unit = {}) {
        deleteRiderPermanently(phone, phone, onDone)
    }

    fun permanentDeleteAdmin(adminId: String, onDone: (Boolean) -> Unit = {}) {
        val cleanId = adminId.trim()
        if (cleanId.isEmpty()) {
            onDone(false)
            return
        }
        rootRef.child("admins").child(cleanId)
            .removeValue()
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun saveRiderNote(phone: String, noteText: String, onDone: (Boolean) -> Unit = {}) {
        val cleanPhone = normalizePhone(phone)
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        val now = System.currentTimeMillis()
        val notePayload = mapOf<String, Any>(
            "text" to noteText,
            "updatedAt" to now,
            "expiresAt" to (now + 24L * 60L * 60L * 1000L)
        )
        rootRef.child("notes").child(cleanPhone).push()
            .setValue(notePayload)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun listenSocialLinks(onResult: (Map<String, String>) -> Unit): ValueEventListener {
        val ref = db.child("config")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                fun pick(vararg keys: String): String {
                    for (k in keys) {
                        val v = snapshot.child(k).getValue(String::class.java)?.trim().orEmpty()
                        if (v.isNotEmpty()) return v
                    }
                    return ""
                }
                val links = mapOf(
                    "facebook" to pick("facebook", "facebookUrl"),
                    "whatsapp" to pick("whatsapp", "whatsappUrl"),
                    "youtube" to pick("youtube", "youtubeUrl"),
                    "telegram" to pick("telegram", "telegramUrl"),
                    "instagram" to pick("instagram", "instagramUrl"),
                    "twitter" to pick("twitter", "twitterUrl")
                )
                onResult(links)
            }

            override fun onCancelled(error: DatabaseError) {
                onResult(emptyMap())
            }
        }
        ref.addValueEventListener(listener)
        return listener
    }

    fun saveSocialLinks(
        links: Map<String, String>,
        onDone: (Boolean) -> Unit = {}
    ) {
        fun clean(key: String): String = links[key]?.trim().orEmpty()
        val fb = clean("facebook")
        val wa = clean("whatsapp")
        val yt = clean("youtube")
        val tg = clean("telegram")
        val ig = clean("instagram")
        val tw = clean("twitter")

        val updates = mapOf<String, Any>(
            "facebook" to fb, "facebookUrl" to fb,
            "whatsapp" to wa, "whatsappUrl" to wa,
            "youtube" to yt, "youtubeUrl" to yt,
            "telegram" to tg, "telegramUrl" to tg,
            "instagram" to ig, "instagramUrl" to ig,
            "twitter" to tw, "twitterUrl" to tw
        )
        db.child("config").updateChildren(updates)
        db.child("captain_smart_pro").child("config")
            .updateChildren(updates)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun clearGroupChatInDb(onDone: (Boolean) -> Unit = {}) {
        db.child("group_chat").removeValue()
        db.child("captain_smart_pro").child("group_chat")
            .removeValue()
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun openSocialLink(context: Context, rawUrl: String) {
        var url = rawUrl.trim()
        if (url.isEmpty()) return
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://$url"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(browserIntent) }
        }
    }

    private fun readIntFlexible(snap: DataSnapshot, vararg keys: String): Int {
        for (k in keys) {
            val v = snap.child(k).value
            when (v) {
                is Long -> return v.toInt()
                is Int -> return v
                is String -> v.toIntOrNull()?.let { return it }
            }
        }
        return 0
    }

    private fun readLongFlexible(snap: DataSnapshot, vararg keys: String): Long {
        for (k in keys) {
            val v = snap.child(k).value
            when (v) {
                is Long -> return v
                is Int -> return v.toLong()
                is String -> v.toLongOrNull()?.let { return it }
            }
        }
        return 0L
    }
}
