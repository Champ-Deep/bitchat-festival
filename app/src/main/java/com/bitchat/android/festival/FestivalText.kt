package com.bitchat.android.festival

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Festival kit wire format.
 *
 * Everything the festival kit sends is an ordinary bitchat text message (public mesh
 * message or Noise private message). Nothing new goes on the wire, so iPhone bitchat
 * and stock Android bitchat show these as readable lines and relay them like any other
 * message. Festival builds additionally recognise the line and draw distance and
 * direction under it.
 *
 * Line shape (kept short so it fits one BLE frame without fragmentation):
 *   "📍 MEET: Sound desk @ 12.97160,77.59460 ±8m"
 *   "🆘 SOS: lost near the bar @ 12.97160,77.59460"
 *   "🎶 STATUS: at the front"
 */
enum class FestivalKind(val emoji: String, val tag: String) {
    MEET("📍", "MEET"),
    SOS("🆘", "SOS"),
    STATUS("🎶", "STATUS");

    companion object {
        fun fromTag(tag: String): FestivalKind? = values().firstOrNull { it.tag == tag }
    }
}

data class GeoPoint(val lat: Double, val lon: Double, val accuracyM: Int? = null) {
    init {
        require(lat in -90.0..90.0) { "latitude out of range" }
        require(lon in -180.0..180.0) { "longitude out of range" }
    }
}

data class FestivalSignal(
    val kind: FestivalKind,
    val text: String,
    val point: GeoPoint?
)

object FestivalText {
    /** Keeps a festival line well inside one unfragmented BLE packet. */
    const val MAX_NOTE_CHARS = 80

    private val LINE = Regex(
        "^(📍|🆘|🎶) (MEET|SOS|STATUS): (.*?)" +
            "(?: @ (-?\\d{1,2}\\.\\d{3,7}),(-?\\d{1,3}\\.\\d{3,7})(?: ±(\\d{1,5})m)?)?$"
    )

    fun meet(place: String, point: GeoPoint?): String = build(FestivalKind.MEET, place, point)

    fun sos(note: String, point: GeoPoint?): String =
        build(FestivalKind.SOS, note.ifBlank { "I need help, please come find me" }, point)

    fun status(text: String): String = build(FestivalKind.STATUS, text, null)

    fun build(kind: FestivalKind, text: String, point: GeoPoint?): String {
        val clean = sanitize(text)
        val body = if (clean.isEmpty()) kind.tag.lowercase(Locale.ROOT) else clean
        val geo = point?.let { " @ " + formatPoint(it) } ?: ""
        return "${kind.emoji} ${kind.tag}: $body$geo"
    }

    fun formatPoint(point: GeoPoint): String {
        val coords = String.format(Locale.US, "%.5f,%.5f", point.lat, point.lon)
        val acc = point.accuracyM?.takeIf { it in 1..99_999 }?.let { " ±${it}m" } ?: ""
        return coords + acc
    }

    fun parse(content: String): FestivalSignal? {
        val match = LINE.matchEntire(content.trim()) ?: return null
        val (emoji, tag, text, lat, lon, acc) = match.destructured
        val kind = FestivalKind.fromTag(tag) ?: return null
        if (kind.emoji != emoji) return null
        val point = if (lat.isNotEmpty() && lon.isNotEmpty()) {
            val la = lat.toDoubleOrNull()
            val lo = lon.toDoubleOrNull()
            if (la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0) null
            else GeoPoint(la, lo, acc.toIntOrNull())
        } else null
        return FestivalSignal(kind, text.trim(), point)
    }

    /** One line, no wire-format look-alikes, bounded length. */
    fun sanitize(text: String): String {
        val oneLine = text.replace(Regex("[\\r\\n\\t]+"), " ").replace(Regex(" {2,}"), " ").trim()
        val noGeo = oneLine.replace(" @ ", " at ")
        return if (noGeo.length <= MAX_NOTE_CHARS) noGeo else noGeo.take(MAX_NOTE_CHARS).trimEnd()
    }
}

object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Initial bearing from a to b, degrees clockwise from true north, 0 until 360. */
    fun bearingDegrees(a: GeoPoint, b: GeoPoint): Double {
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun compassPoint(bearing: Double): String {
        val normalized = ((bearing % 360.0) + 360.0) % 360.0
        val index = ((normalized + 22.5) / 45.0).toInt() % 8
        return POINTS[index]
    }

    fun formatDistance(meters: Double): String = when {
        meters < 10 -> "right here"
        meters < 1000 -> "${(meters / 5).roundToInt() * 5} m"
        else -> String.format(Locale.US, "%.1f km", meters / 1000.0)
    }

    /** e.g. "120 m NE of you" */
    fun describe(from: GeoPoint, to: GeoPoint): String {
        val d = distanceMeters(from, to)
        if (d < 10) return "right next to you"
        return "${formatDistance(d)} ${compassPoint(bearingDegrees(from, to))} of you"
    }
}

/** Bluetooth signal strength as a crowd-friendly hot and cold hint. */
object Proximity {
    enum class Band(val label: String, val bars: Int) {
        VERY_CLOSE("very close, look around", 4),
        CLOSE("close, a few metres", 3),
        NEARBY("nearby", 2),
        FAR("far or behind a crowd", 1),
        UNKNOWN("no signal reading yet", 0)
    }

    enum class Trend(val label: String) { WARMER("warmer"), COLDER("colder"), STEADY("steady") }

    fun band(rssi: Int?): Band = when {
        rssi == null || rssi == Int.MIN_VALUE || rssi >= 0 -> Band.UNKNOWN
        rssi >= -55 -> Band.VERY_CLOSE
        rssi >= -67 -> Band.CLOSE
        rssi >= -80 -> Band.NEARBY
        else -> Band.FAR
    }

    /** 3 dB hysteresis so normal radio jitter reads as steady. */
    fun trend(previous: Int?, current: Int?, hysteresisDb: Int = 3): Trend {
        if (previous == null || current == null) return Trend.STEADY
        if (previous == Int.MIN_VALUE || current == Int.MIN_VALUE) return Trend.STEADY
        val delta = current - previous
        return when {
            delta >= hysteresisDb -> Trend.WARMER
            delta <= -hysteresisDb -> Trend.COLDER
            else -> Trend.STEADY
        }
    }

    /** Exponential smoothing, because single RSSI samples jump by 10 dB in a crowd. */
    fun smooth(previous: Double?, sample: Int, alpha: Double = 0.35): Double =
        if (previous == null) sample.toDouble() else previous + alpha * (sample - previous)
}

/** Crew = people you starred. Pure helper so the rule is testable. */
object Crew {
    fun reachable(
        connectedPeers: List<String>,
        peerFingerprints: Map<String, String>,
        favoriteFingerprints: Set<String>,
        myPeerID: String
    ): List<String> = connectedPeers
        .asSequence()
        .filter { it != myPeerID }
        .filter { peer -> peerFingerprints[peer]?.let { it in favoriteFingerprints } == true }
        .distinct()
        .toList()
}

/** Presets for NICE Grounds style open-air shows. Plain words so anyone can read them. */
object FestivalPresets {
    val meetSpots = listOf(
        "Sound desk",
        "Front left of stage",
        "Front right of stage",
        "Main bar",
        "Food court",
        "Washrooms",
        "Water point",
        "Entry gate",
        "Exit gate"
    )

    val statuses = listOf(
        "At the front",
        "Getting water",
        "At the bar",
        "Heading out",
        "Phone battery low",
        "Staying put, come to me"
    )
}
