package com.captainsmartpro.app

import com.google.firebase.database.FirebaseDatabase

object RiderSyncHelper {
    private const val DB_URL =
        "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"

    private val db by lazy { FirebaseDatabase.getInstance(DB_URL).reference }

    fun saveRiderRecord(
        phone: String,
        payload: Map<String, Any>,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanPhone = phone.filter { it.isDigit() }
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        db.child("riders").child(cleanPhone)
            .updateChildren(payload)
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }

    fun deleteRiderPermanently(phone: String, onDone: (Boolean) -> Unit = {}) {
        val cleanPhone = phone.filter { it.isDigit() }
        if (cleanPhone.isEmpty()) {
            onDone(false)
            return
        }
        db.child("riders").child(cleanPhone)
            .removeValue()
            .addOnCompleteListener { onDone(it.isSuccessful) }
    }
}
