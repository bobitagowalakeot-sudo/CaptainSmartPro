package com.captainsmartpro.app

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

object RiderSyncHelper {
    private const val DB_URL =
        "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"

    private val rootRef by lazy { FirebaseDatabase.getInstance(DB_URL).reference }

    val defaultSocialLinks: Map<String, String> = mapOf(
        "facebook" to "https://facebook.com",
        "whatsapp" to "https://whatsapp.com",
        "instagram" to "https://instagram.com",
        "youtube" to "https://youtube.com",
        "telegram" to "https://t.me",
        "twitter" to "https://x.com"
    )

    fun normalizePhone(phone: String): String = phone.filter { it.isDigit() }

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
            "updatedAt" to now
        )
        rootRef.child("riders").child(cleanPhone)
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
        rootRef.child("riders").child(cleanPhone)
            .updateChildren(merged)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun observeRiderSync(
        phone: String,
        onUpdate: (Map<String, Any>?) -> Unit
    ): ValueEventListener {
        val cleanPhone = normalizePhone(phone)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    onUpdate(null)
                    return
                }
                val map = mutableMapOf<String, Any>()
                snapshot.children.forEach { child ->
                    child.key?.let { key ->
                        child.value?.let { value -> map[key] = value }
                    }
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
            rootRef.child("riders").child(cleanPhone).removeEventListener(listener)
        }
    }

    fun permanentDeleteRider(phone: String, onDone: (Boolean) -> Unit = {}) {
        val cleanPhone = normalizePhone(phone)
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        rootRef.child("riders").child(cleanPhone)
            .removeValue()
            .addOnCompleteListener { onDone(it.isSuccessful) }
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
        val notePayload = mapOf(
            "text" to noteText,
            "updatedAt" to now,
            "expiresAt" to (now + 24L * 60L * 60L * 1000L)
        )
        rootRef.child("notes").child(cleanPhone).push()
            .setValue(notePayload)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }
}
