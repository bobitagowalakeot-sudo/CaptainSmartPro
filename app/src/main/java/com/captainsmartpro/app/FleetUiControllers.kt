package com.captainsmartpro.app

import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.TrafficStats
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit

object FleetNetworkAndMediaHelper {

    // Validity valid until December 31, 2099 (23:59:59 UTC)
    const val VALIDITY_DEADLINE_MS: Long = 4102444799000L
    val TWELVE_HOURS_TTL_MS: Long = TimeUnit.HOURS.toMillis(12)

    private var lastSampleTimeMs = 0L
    private var lastUidRxBytes = -1L
    private var lastUidTxBytes = -1L

    fun isWithinValidity2099(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs <= VALIDITY_DEADLINE_MS
    }

    fun isExpiredAfter12Hours(
        createdAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (createdAtMs <= 0L) return true
        return (nowMs - createdAtMs) >= TWELVE_HOURS_TTL_MS
    }

    fun currentNetSpeedLabel(ctx: Context): String {
        return try {
            val uid = Process.myUid()
            val rxNow = TrafficStats.getUidRxBytes(uid)
            val txNow = TrafficStats.getUidTxBytes(uid)
            val now = System.currentTimeMillis()

            if (rxNow < 0L && txNow < 0L) {
                return "Net: Low-Data Ready"
            }

            if (lastSampleTimeMs <= 0L || (lastUidRxBytes < 0L && lastUidTxBytes < 0L)) {
                lastSampleTimeMs = now
                lastUidRxBytes = rxNow.coerceAtLeast(0L)
                lastUidTxBytes = txNow.coerceAtLeast(0L)
                return "Net: 0.0 KB/s (Lite)"
            }

            val elapsedMs = (now - lastSampleTimeMs).coerceAtLeast(250L)
            val rxDelta = (rxNow.coerceAtLeast(0L) - lastUidRxBytes).coerceAtLeast(0L)
            val txDelta = (txNow.coerceAtLeast(0L) - lastUidTxBytes).coerceAtLeast(0L)
            val totalBytesPerSec = ((rxDelta + txDelta) * 1000.0) / elapsedMs.toDouble()

            lastSampleTimeMs = now
            lastUidRxBytes = rxNow.coerceAtLeast(0L)
            lastUidTxBytes = txNow.coerceAtLeast(0L)

            formatSpeedBytesPerSec(totalBytesPerSec)
        } catch (_: Exception) {
            ctx.hashCode()
            "Net: Low-Data Ready"
        }
    }

    fun formatSpeedBytesPerSec(bytesPerSec: Double): String {
        val safeBps = if (bytesPerSec.isNaN() || bytesPerSec.isInfinite()) 0.0 else bytesPerSec.coerceAtLeast(0.0)
        return if (safeBps >= 1024.0 * 1024.0) {
            val mbps = safeBps / (1024.0 * 1024.0)
            String.format(Locale.US, "%.2f MB/s", mbps)
        } else {
            val kbps = safeBps / 1024.0
            String.format(Locale.US, "%.1f KB/s", kbps)
        }
    }

    fun compressBitmapForLowBandwidth(bitmap: Bitmap?, maxDimPx: Int = 1080, quality: Int = 88): ByteArray? {
        if (bitmap == null || bitmap.isRecycled) return null
        return try {
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val scale = minOf(maxDimPx.toFloat() / w, maxDimPx.toFloat() / h, 1f)
            val targetW = (w * scale).toInt().coerceAtLeast(1)
            val targetH = (h * scale).toInt().coerceAtLeast(1)
            val working = if (targetW != w || targetH != h) {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            } else {
                bitmap
            }
            val out = ByteArrayOutputStream()
            val ok = working.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(45, 96), out)
            if (working !== bitmap && !working.isRecycled) {
                try {
                    working.recycle()
                } catch (_: Exception) {
                }
            }
            if (!ok) null else out.toByteArray()
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }
}

class VehicleSelectorController(
    private val rootView: View,
    private val onRiderProfileReady: (name: String, phone: String, vehicle: VehicleType) -> Unit
) {
    private val etName: EditText? = findEditTextByName(rootView, "etRiderName")
    private val etPhone: EditText? = findEditTextByName(rootView, "etRiderPhone")
    private val tvStatus: TextView? = findTextViewByName(rootView, "tvSelectedVehicleStatus")
    private val btnSave: Button? = findButtonByName(rootView, "btnCreateRiderId")

    private val optionMap: Map<VehicleType, View?> = mapOf(
        VehicleType.BIKE to findViewByName(rootView, "btnVehicleBike"),
        VehicleType.SCOOTY to findViewByName(rootView, "btnVehicleScooty"),
        VehicleType.EV_SCOOTY to findViewById<View>(rootView.resources.getIdentifier("btnVehicleEvScooty", "id", rootView.context.packageName)),
        VehicleType.AUTO to rootView.findViewById<View>(rootView.resources.getIdentifier("btnVehicleAuto", "id", rootView.context.packageName)),
        VehicleType.ERIKSHA to rootView.findViewById<View>(rootView.resources.getIdentifier("btnVehicleEriksha", "id", rootView.context.packageName)),
        VehicleType.TAXI to rootView.findViewById<View>(rootView.resources.getIdentifier("btnVehicleTaxi", "id", rootView.context.packageName)),
        VehicleType.CAR to rootView.findViewById<View>(rootView.resources.getIdentifier("btnVehicleCar", "id", rootView.context.packageName))
    )

    private var selectedVehicle: VehicleType? = null

    init {
        optionMap.forEach { (type, view) ->
            view?.setOnClickListener {
                selectVehicle(type)
            }
        }

        btnSave?.setOnClickListener {
            if (!FleetNetworkAndMediaHelper.isWithinValidity2099()) {
                Toast.makeText(rootView.context, "Validity check expired", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val name = etName?.text?.toString()?.trim().orEmpty()
            val phone = etPhone?.text?.toString()?.trim().orEmpty()
            val chosenVehicle = selectedVehicle

            if (name.isEmpty()) {
                etName?.error = "Enter name"
                Toast.makeText(rootView.context, "Please enter rider name", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (phone.length < 10) {
                etPhone?.error = "Enter valid mobile number"
                Toast.makeText(rootView.context, "Please enter valid mobile number", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (chosenVehicle == null) {
                Toast.makeText(
                    rootView.context,
                    "Please tap a vehicle icon (Bike, Scooty, EV Scooty, Auto, E-Rickshaw, Taxi, or Car)",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            onRiderProfileReady(name, phone, chosenVehicle)
        }
    }

    fun selectVehicle(type: VehicleType) {
        selectedVehicle = type
        optionMap.forEach { (vehicleType, view) ->
            view?.alpha = if (vehicleType == type) 1.0f else 0.55f
            view?.scaleX = if (vehicleType == type) 1.04f else 1.0f
            view?.scaleY = if (vehicleType == type) 1.04f else 1.0f
        }
        val netSpeed = FleetNetworkAndMediaHelper.currentNetSpeedLabel(rootView.context)
        tvStatus?.text = "Selected Vehicle: ${type.label} • $ACTIVE_RIDE_PLATFORM_DEFAULT Ready (Ola/Uber) • $netSpeed"
    }

    private fun findViewByName(parent: View, idName: String): View? {
        val id = parent.resources.getIdentifier(idName, "id", parent.context.packageName)
        return if (id != 0) parent.findViewById(id) else null
    }

    private fun findEditTextByName(parent: View, idName: String): EditText? {
        return findViewByName(parent, idName) as? EditText
    }

    private fun findTextViewByName(parent: View, idName: String): TextView? {
        return findViewByName(parent, idName) as? TextView
    }

    private fun findButtonByName(parent: View, idName: String): Button? {
        return findViewByName(parent, idName) as? Button
    }
}

object CrashFreePhotoDialog {

    fun show(
        context: Context,
        riderName: String?,
        riderPhone: String?,
        bitmap: Bitmap?
    ) {
        try {
            val safeName = riderName?.trim().takeUnless { it.isNullOrEmpty() } ?: "Rider"
            val safePhone = riderPhone?.trim().takeUnless { it.isNullOrEmpty() } ?: ""
            val speedText = FleetNetworkAndMediaHelper.currentNetSpeedLabel(context)
            val titleText = if (safePhone.isNotEmpty()) {
                "Photo from $safeName ($safePhone) • $speedText"
            } else {
                "Photo from $safeName • $speedText"
            }

            val layoutResId = context.resources.getIdentifier(
                "dialog_rider_photo_safe",
                "layout",
                context.packageName
            )

            if (layoutResId != 0) {
                val inflater = LayoutInflater.from(context)
                val inflatedView = inflater.inflate(layoutResId, null, false)

                val tvTitleId = context.resources.getIdentifier("tvPhotoTitle", "id", context.packageName)
                val ivPhotoId = context.resources.getIdentifier("ivRiderPhotoPreview", "id", context.packageName)
                val btnDownloadId = context.resources.getIdentifier("btnDownloadPhoto", "id", context.packageName)
                val btnCloseId = context.resources.getIdentifier("btnClosePhoto", "id", context.packageName)

                val tvTitle = if (tvTitleId != 0) inflatedView.findViewById(tvTitleId) as? TextView else null
                val ivPhoto = if (ivPhotoId != 0) inflatedView.findViewById(ivPhotoId) as? ImageView else null
                val btnDownload = if (btnDownloadId != 0) inflatedView.findViewById(btnDownloadId) as? Button else null
                val btnClose = if (btnCloseId != 0) inflatedView.findViewById(btnCloseId) as? Button else null

                tvTitle?.text = titleText
                if (bitmap != null && !bitmap.isRecycled) {
                    ivPhoto?.setImageBitmap(bitmap)
                } else {
                    ivPhoto?.setImageResource(android.R.drawable.ic_menu_gallery)
                }

                val alertBuilder = AlertDialog.Builder(context)
                alertBuilder.setView(inflatedView)
                alertBuilder.setCancelable(true)
                val dialog = alertBuilder.create()

                btnDownload?.setOnClickListener {
                    downloadPhotoWithToast(context, bitmap)
                }

                btnClose?.setOnClickListener {
                    try {
                        if (dialog.isShowing) {
                            dialog.dismiss()
                        }
                    } catch (_: Exception) {
                    }
                }

                dialog.show()
                return
            }

            showFallbackDialog(context, titleText, bitmap)
        } catch (_: Exception) {
            Toast.makeText(context, "Unable to open photo right now", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFallbackDialog(context: Context, titleText: String, bitmap: Bitmap?) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#161B22"))
            setPadding(28, 28, 28, 28)
        }

        val tvTitle = TextView(context).apply {
            text = titleText
            setTextColor(Color.WHITE)
        }
        box.addView(tvTitle)

        val ivPhoto = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                420
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (bitmap != null && !bitmap.isRecycled) {
                setImageBitmap(bitmap)
            } else {
                setImageResource(android.R.drawable.ic_menu_gallery)
            }
        }
        box.addView(ivPhoto)

        val btnDownload = Button(context).apply {
            text = "Download HD Photo"
            setOnClickListener { downloadPhotoWithToast(context, bitmap) }
        }
        box.addView(btnDownload)

        val alertBuilder = AlertDialog.Builder(context)
        alertBuilder.setView(box)
        alertBuilder.setCancelable(true)
        val dialog = alertBuilder.create()

        val btnClose = Button(context).apply {
            text = "Close"
            setOnClickListener {
                try {
                    if (dialog.isShowing) {
                        dialog.dismiss()
                    }
                } catch (_: Exception) {
                }
            }
        }
        box.addView(btnClose)

        dialog.show()
    }

    private fun downloadPhotoWithToast(context: Context, bitmap: Bitmap?) {
        if (bitmap == null || bitmap.isRecycled) {
            Toast.makeText(context, "No photo available to download", Toast.LENGTH_SHORT).show()
            return
        }
        val dlSpeed = FleetNetworkAndMediaHelper.currentNetSpeedLabel(context)
        val saved = saveBitmapToGallery(
            context,
            bitmap,
            "CaptainSmartPro_Photo_${System.currentTimeMillis()}.jpg"
        )
        Toast.makeText(
            context,
            if (saved) "HD Photo saved to gallery ($dlSpeed)" else "Could not save photo",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun decodeSafeBitmap(bytes: ByteArray?): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxSide / sample > 1280) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Boolean {
        return try {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CaptainSmartPro")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues) ?: return false

            val outputStream: OutputStream? = resolver.openOutputStream(uri)
            outputStream.use { stream ->
                if (stream == null) return false
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream)) return false
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}

fun bindAdminRiderCard(
    cardView: View,
    rider: RiderProfileData
) {
    val ctx = cardView.context
    val pkg = ctx.packageName

    fun v(name: String): View? {
        val id = ctx.resources.getIdentifier(name, "id", pkg)
        return if (id != 0) cardView.findViewById(id) else null
    }

    val ivVehicle = v("ivAdminRiderVehicleIcon") as? ImageView
    val tvNamePhone = v("tvAdminRiderNamePhone") as? TextView
    val tvVehicleLabel = v("tvAdminRiderVehicleLabel") as? TextView
    val tvStatusLoc = v("tvAdminRiderStatusAndLoc") as? TextView
    val btnMap = v("btnOpenGoogleMap") as? Button
    val btnCall = v("btnQuickCall") as? Button
    val btnWhatsApp = v("btnQuickWhatsApp") as? Button

    val safeName = rider.name.trim().ifEmpty { "Unknown Rider" }
    val safePhone = rider.phone.trim().ifEmpty { "No Number" }
    val vehicleLabel = VehicleType.safeLabel(rider.vehicleTypeKey)
    val vehicleIcon = VehicleType.safeIcon(rider.vehicleTypeKey)
    val onlineText = if (rider.isOnline) "ONLINE" else "OFFLINE"
    val platformLabel = rider.activePlatform.ifBlank { ACTIVE_RIDE_PLATFORM_DEFAULT }
    val locText = RiderActionHelper.locationFreshnessText(
        lat = rider.latitude,
        lng = rider.longitude,
        isSharing = rider.isSharingLocation,
        updatedAt = rider.lastLocationUpdatedAt
    )
    val screenText = RiderActionHelper.remoteScreenStatusText(
        isEnabled = rider.isRemoteScreenViewEnabled,
        requestedAtMs = rider.remoteScreenRequestedAt
    )
    val netSpeed = FleetNetworkAndMediaHelper.currentNetSpeedLabel(ctx)

    ivVehicle?.setImageResource(vehicleIcon)
    tvNamePhone?.text = "$safeName ($safePhone)"
    tvVehicleLabel?.text = "Vehicle: $vehicleLabel • App: $platformLabel"
    tvStatusLoc?.text = "Status: $onlineText • $locText • $screenText • $netSpeed"

    btnMap?.setOnClickListener {
        RiderActionHelper.openRiderInGoogleMap(ctx, rider)
    }

    btnCall?.setOnClickListener {
        RiderActionHelper.callRider(ctx, rider.phone)
    }

    btnWhatsApp?.setOnClickListener {
        RiderActionHelper.openWhatsAppRider(ctx, rider.phone)
    }
}
