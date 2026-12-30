package com.captainsmartpro.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase

/**
 * Captain Smart Pro — Background Notification Service
 * Listens for new Admin <-> Rider messages from Firebase and shows
 * high-priority heads-up notifications even when the app is closed.
 */
class NotificationService : Service() {

    private val channelId = "csp_messages_high_v1"
    private val serviceNotifId = 5102
    private val dbUrl = "https://captain-smart-pro-default-rtdb.asia-southeast1.firebasedatabase.app"
    private val dbRef by lazy {
        runCatching { FirebaseDatabase.getInstance(dbUrl).reference }
            .getOrElse { FirebaseDatabase.getInstance().reference }
    }

    private var groupListener: ChildEventListener? = null
    private var startedAtMillis: Long = 0L

    override fun onCreate() {
        super.onCreate()
        startedAtMillis = System.currentTimeMillis()
        createNotificationChannel()
        startForeground(serviceNotifId, buildSilentServiceNotification())
        attachFirebaseMessageListeners()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun attachFirebaseMessageListeners() {
        val groupRef = dbRef.child("group_chat")
        groupListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val createdAt = snapshot.child("createdAtMillis").getValue(Long::class.java) ?: 0L
                if (createdAt < startedAtMillis - 5000L) return

                val sender = snapshot.child("senderName").getValue(String::class.java) ?: "Captain Smart Pro"
                val text = snapshot.child("textOrMedia").getValue(String::class.java) ?: "New message"
                val displayBody = when {
                    text.startsWith("[PHOTO]") -> "Photo: ${text.removePrefix("[PHOTO]").trim()}"
                    text.startsWith("[VIDEO]") -> "Video: ${text.removePrefix("[VIDEO]").trim()}"
                    text.startsWith("[AUDIO]") -> "Audio: ${text.removePrefix("[AUDIO]").trim()}"
                    else -> text
                }

                showHeadsUpAlert(
                    id = (System.currentTimeMillis() % 100000L).toInt(),
                    title = "Captain Smart Pro • $sender",
                    body = displayBody
                )
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onChildRemoved(snapshot: DataSnapshot) = Unit
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit
            override fun onCancelled(error: DatabaseError) = Unit
        }
        groupRef.addChildEventListener(groupListener!!)
    }

    private fun showHeadsUpAlert(id: Int, title: String, body: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(Notification.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id, notification)
    }

    private fun buildSilentServiceNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Captain Smart Pro")
            .setContentText("Listening for live messages & alerts")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "Captain Smart Pro Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Instant heads-up alerts for Rider and Admin messages"
                enableVibration(true)
                setShowBadge(true)
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        groupListener?.let {
            runCatching { dbRef.child("group_chat").removeEventListener(it) }
        }
        super.onDestroy()
    }
}