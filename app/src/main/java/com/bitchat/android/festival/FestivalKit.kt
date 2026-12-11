package com.bitchat.android.festival

import android.content.Context
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import com.bitchat.android.geohash.LiveLocationPrivacyGate
import com.bitchat.android.geohash.SystemLocationProvider
import com.bitchat.android.model.BitchatMessage
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide state for the festival kit: which festival screen is open, the
 * last location fix we took for a meet pin, and the SOS alert on receipt.
 *
 * Nothing here touches the mesh protocol. Sending goes through the normal
 * command path (/crew, /meet, /sos, /pin), so every message is a standard
 * bitchat text that iPhone bitchat already understands.
 */
object FestivalKit {
    private const val TAG = "FestivalKit"
    private const val FRESH_FIX_MS = 60_000L
    private const val FIX_TIMEOUT_MS = 8_000L

    enum class Overlay { NONE, PANEL, FINDER, BEACON }

    private val _overlay = MutableStateFlow(Overlay.NONE)
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()

    private val _myLocation = MutableStateFlow<GeoPoint?>(null)
    /** Last fix this device shared or looked up. Used to draw distance under pins. */
    val myLocation: StateFlow<GeoPoint?> = _myLocation.asStateFlow()

    /** Text shown on the spot-me screen. Empty means "use my nickname". */
    @Volatile var beaconText: String = ""

    @Volatile private var appContext: Context? = null
    @Volatile private var provider: SystemLocationProvider? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        provider = try {
            SystemLocationProvider(app)
        } catch (e: Exception) {
            Log.w(TAG, "Location provider unavailable")
            null
        }
    }

    fun show(overlay: Overlay) {
        _overlay.value = overlay
    }

    fun dismiss() {
        _overlay.value = Overlay.NONE
    }

    /** True when the user has allowed live location in bitchat's own privacy switch. */
    fun locationSharingOn(): Boolean = try {
        LiveLocationPrivacyGate.isEnabled
    } catch (_: Exception) {
        false
    }

    /**
     * Calls back once with the best fix we can get quickly, or null when location
     * is off or unavailable. Always calls back on the main thread.
     */
    fun withLocation(callback: (GeoPoint?) -> Unit) {
        val p = provider
        if (p == null || !locationSharingOn()) {
            mainHandler.post { callback(null) }
            return
        }
        val done = AtomicBoolean(false)
        val finish: (Location?) -> Unit = { loc ->
            if (done.compareAndSet(false, true)) {
                val point = loc?.toGeoPoint()
                if (point != null) _myLocation.value = point
                mainHandler.post { callback(point) }
            }
        }
        try {
            p.getLastKnownLocation { last ->
                val fresh = last != null && (System.currentTimeMillis() - last.time) in 0..FRESH_FIX_MS
                if (fresh) {
                    finish(last)
                } else {
                    mainHandler.postDelayed({ finish(last) }, FIX_TIMEOUT_MS)
                    p.requestFreshLocation { loc -> finish(loc ?: last) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Location lookup failed")
            finish(null)
        }
    }

    @Volatile private var lastQuietRefreshMs = 0L

    /** Refresh the cached fix so incoming pins can show distance. At most every 30 s. */
    fun refreshLocationQuietly() {
        val now = System.currentTimeMillis()
        if (now - lastQuietRefreshMs < 30_000L) return
        lastQuietRefreshMs = now
        withLocation { }
    }

    private fun Location.toGeoPoint(): GeoPoint? = try {
        GeoPoint(
            lat = latitude,
            lon = longitude,
            accuracyM = if (hasAccuracy()) accuracy.roundToInt().coerceAtLeast(1) else null
        )
    } catch (_: IllegalArgumentException) {
        null
    }

    /**
     * Strong vibration when someone sends an SOS line. Private SOS messages also
     * get the normal private-message notification from the app.
     */
    fun onIncomingMessage(message: BitchatMessage, myNickname: String?) {
        try {
            val signal = FestivalText.parse(message.content) ?: return
            if (signal.kind != FestivalKind.SOS) return
            if (message.sender == "system") return
            if (myNickname != null && message.sender == myNickname) return
            if (signal.point != null) refreshLocationQuietly()
            vibrateSos()
        } catch (e: Exception) {
            Log.w(TAG, "SOS alert failed")
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateSos() {
        val ctx = appContext ?: return
        val vibrator = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (!vibrator.hasVibrator()) return
        val pattern = longArrayOf(0, 700, 250, 700, 250, 1400)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            vibrator.vibrate(pattern, -1)
        }
    }
}
