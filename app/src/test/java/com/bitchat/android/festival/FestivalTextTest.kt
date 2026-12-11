package com.bitchat.android.festival

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FestivalTextTest {

    @Test
    fun meetLineRoundTripsWithCoordinates() {
        val line = FestivalText.meet("Sound desk", GeoPoint(12.9716, 77.5946, 8))
        assertEquals("📍 MEET: Sound desk @ 12.97160,77.59460 ±8m", line)
        val parsed = FestivalText.parse(line)
        assertNotNull(parsed)
        assertEquals(FestivalKind.MEET, parsed!!.kind)
        assertEquals("Sound desk", parsed.text)
        assertEquals(12.9716, parsed.point!!.lat, 1e-6)
        assertEquals(77.5946, parsed.point!!.lon, 1e-6)
        assertEquals(8, parsed.point!!.accuracyM)
    }

    @Test
    fun meetLineWithoutCoordinatesParses() {
        val parsed = FestivalText.parse(FestivalText.meet("Main bar", null))
        assertEquals(FestivalKind.MEET, parsed!!.kind)
        assertEquals("Main bar", parsed.text)
        assertNull(parsed.point)
    }

    @Test
    fun sosDefaultsToReadableText() {
        val line = FestivalText.sos("  ", null)
        assertEquals("🆘 SOS: I need help, please come find me", line)
        assertEquals(FestivalKind.SOS, FestivalText.parse(line)!!.kind)
    }

    @Test
    fun statusNeverCarriesLocation() {
        val line = FestivalText.status("At the front")
        assertEquals("🎶 STATUS: At the front", line)
        assertNull(FestivalText.parse(line)!!.point)
    }

    @Test
    fun ordinaryChatIsNotAFestivalSignal() {
        assertNull(FestivalText.parse("hey where are you"))
        assertNull(FestivalText.parse("📍 somewhere"))
        assertNull(FestivalText.parse("🆘 MEET: wrong emoji for tag"))
    }

    @Test
    fun userTextCannotForgeCoordinates() {
        val line = FestivalText.meet("bar @ 1.00000,2.00000", GeoPoint(12.0, 77.0))
        val parsed = FestivalText.parse(line)!!
        assertEquals(12.0, parsed.point!!.lat, 1e-9)
        assertTrue(parsed.text.contains("bar at 1.00000,2.00000"))
    }

    @Test
    fun newlinesAreFlattenedAndLengthIsBounded() {
        val long = "line one\nline two " + "x".repeat(200)
        val line = FestivalText.status(long)
        assertTrue(!line.contains('\n'))
        val parsed = FestivalText.parse(line)!!
        assertTrue(parsed.text.length <= FestivalText.MAX_NOTE_CHARS)
    }

    @Test
    fun outOfRangeCoordinatesAreDropped() {
        assertNull(FestivalText.parse("📍 MEET: x @ 95.00000,77.00000")!!.point)
    }

    @Test
    fun festivalLinesStaySmallEnoughForOneFrame() {
        val line = FestivalText.sos("y".repeat(500), GeoPoint(-12.123456, -177.123456, 99999))
        assertTrue("was ${line.toByteArray().size} bytes", line.toByteArray(Charsets.UTF_8).size < 160)
    }
}

class GeoMathTest {
    private val stage = GeoPoint(12.9300, 77.5000)

    @Test
    fun distanceOfOneThousandthDegreeLatitudeIsAbout111m() {
        val d = GeoMath.distanceMeters(stage, GeoPoint(12.9310, 77.5000))
        assertEquals(111.2, d, 1.0)
    }

    @Test
    fun bearingAndCompassPoints() {
        assertEquals("N", GeoMath.compassPoint(GeoMath.bearingDegrees(stage, GeoPoint(12.931, 77.5))))
        assertEquals("E", GeoMath.compassPoint(GeoMath.bearingDegrees(stage, GeoPoint(12.93, 77.501))))
        assertEquals("SW", GeoMath.compassPoint(GeoMath.bearingDegrees(stage, GeoPoint(12.929, 77.499))))
        assertEquals("N", GeoMath.compassPoint(359.0))
        assertEquals("NW", GeoMath.compassPoint(-45.0))
    }

    @Test
    fun describeReadsLikeAPerson() {
        assertEquals("right next to you", GeoMath.describe(stage, stage))
        assertEquals("110 m N of you", GeoMath.describe(stage, GeoPoint(12.931, 77.5)))
        assertEquals("1.1 km N of you", GeoMath.formatDistance(1112.0).let { "$it N of you" })
    }
}

class ProximityTest {
    @Test
    fun bandsFollowRssi() {
        assertEquals(Proximity.Band.VERY_CLOSE, Proximity.band(-50))
        assertEquals(Proximity.Band.CLOSE, Proximity.band(-60))
        assertEquals(Proximity.Band.NEARBY, Proximity.band(-75))
        assertEquals(Proximity.Band.FAR, Proximity.band(-95))
        assertEquals(Proximity.Band.UNKNOWN, Proximity.band(null))
        assertEquals(Proximity.Band.UNKNOWN, Proximity.band(Int.MIN_VALUE))
    }

    @Test
    fun trendIgnoresJitter() {
        assertEquals(Proximity.Trend.STEADY, Proximity.trend(-70, -68))
        assertEquals(Proximity.Trend.WARMER, Proximity.trend(-70, -64))
        assertEquals(Proximity.Trend.COLDER, Proximity.trend(-60, -70))
        assertEquals(Proximity.Trend.STEADY, Proximity.trend(null, -70))
    }

    @Test
    fun smoothingMovesPartWay() {
        assertEquals(-70.0, Proximity.smooth(null, -70), 1e-9)
        assertEquals(-66.5, Proximity.smooth(-70.0, -60), 1e-9)
    }
}

class CrewTest {
    @Test
    fun onlyStarredConnectedPeersCountAsCrew() {
        val crew = Crew.reachable(
            connectedPeers = listOf("me", "a", "b", "c", "a"),
            peerFingerprints = mapOf("me" to "f0", "a" to "fa", "b" to "fb", "c" to "fc"),
            favoriteFingerprints = setOf("fa", "fc", "f0"),
            myPeerID = "me"
        )
        assertEquals(listOf("a", "c"), crew)
    }
}
