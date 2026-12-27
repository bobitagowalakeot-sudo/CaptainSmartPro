// CallForegroundService.kt के अंदर CallSessionBridge में ये फ़ील्ड/एक्शन जोड़ें:
const val ACTION_ACCEPT_CALL = "com.captainsmartpro.app.ACTION_ACCEPT_CALL"
const val EXTRA_CALL_DIRECTION = "extra_call_direction" // "OUTGOING" या "INCOMING"

@Volatile var callDirection: String = "IDLE"
@Volatile var isSpeakerOn: Boolean = true // कॉल लगाते ही लाउडस्पीकर ON

// onStartCommand के when (intent?.action) में ये दो केस जोड़ें:
CallSessionBridge.ACTION_ACCEPT_CALL -> {
    CallSessionBridge.isRinging = false
    CallSessionBridge.isCallActive = true
    CallSessionBridge.isSpeakerOn = true
    updateForegroundNotification(
        peer = CallSessionBridge.currentPeer.ifBlank { "Admin" },
        modelLabel = CallSessionBridge.currentModeLabel
    )
    return START_STICKY
}

// buildNotification(...) में नोटिफिकेशन बार के Accept और End बटन जोड़ें:
val acceptIntent = Intent(this, CallForegroundService::class.java).apply {
    action = CallSessionBridge.ACTION_ACCEPT_CALL
}
val acceptPending = PendingIntent.getService(
    this, 101, acceptIntent,
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

val endIntent = Intent(this, CallForegroundService::class.java).apply {
    action = CallSessionBridge.ACTION_STOP_CALL
}
val endPending = PendingIntent.getService(
    this, 102, endIntent,
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
)

val builder = NotificationCompat.Builder(this, channelId)
    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
    .setContentTitle("Captain Smart Pro • $modelLabel")
    .setContentText(statusText)
    .setContentIntent(pendingIntent)
    .setOngoing(true)

if (CallSessionBridge.isRinging && CallSessionBridge.callDirection == "INCOMING") {
    builder.addAction(android.R.drawable.ic_menu_call, "Accept", acceptPending)
}
builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "End", endPending)
