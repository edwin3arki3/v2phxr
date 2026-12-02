package com.v2ray.ang.ui.compose

import com.v2ray.ang.ui.mobile.main.component.GlobeMath
import com.v2ray.ang.ui.mobile.main.component.HomeGlobeData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** v2pher: the sums of the globe of Home: where a place is seen, where a country is, which way the globe turns. */
class HomeGlobeTest {
    private val close = 1e-9

    @Test
    fun thePlaceTheGlobeFacesIsInTheMiddleAndNearest() {
        val seen = GlobeMath.project(10.0, 20.0, 10.0, 20.0)
        assertEquals(0.0, seen.x, close)
        assertEquals(0.0, seen.y, close)
        assertEquals(1.0, seen.z, close)
    }

    @Test
    fun aQuarterTurnEastIsAtTheRightRimAndThePoleAtTheTop() {
        val east = GlobeMath.project(0.0, 90.0, 0.0, 0.0)
        assertEquals(1.0, east.x, close)
        assertEquals(0.0, east.y, close)
        assertEquals(0.0, east.z, close)

        val pole = GlobeMath.project(90.0, 0.0, 0.0, 0.0)
        assertEquals(0.0, pole.x, close)
        assertEquals(1.0, pole.y, close)
        assertEquals(0.0, pole.z, close)
    }

    @Test
    fun theOtherSideOfTheGlobeIsOutOfView() {
        assertEquals(-1.0, GlobeMath.project(0.0, 180.0, 0.0, 0.0).z, close)
        assertTrue(GlobeMath.project(-30.0, 150.0, 40.0, -20.0).z < 0)
    }

    @Test
    fun theGlobeTurnsTheShortWayRound() {
        assertEquals(20.0, GlobeMath.turn(170.0, -170.0), close)
        assertEquals(-20.0, GlobeMath.turn(-170.0, 170.0), close)
        assertEquals(0.0, GlobeMath.turn(10.0, 10.0), close)
        assertEquals(35.0, GlobeMath.turn(0.0, 395.0), close)
    }

    @Test
    fun theViewIsALittleFromAboveAndNeverFromAPole() {
        assertEquals(16.0, GlobeMath.viewLatitude(10.0), close)
        assertEquals(55.0, GlobeMath.viewLatitude(80.0), close)
        assertEquals(-50.0, GlobeMath.viewLatitude(-80.0), close)
    }

    @Test
    fun easingGoesFromNothingToAllOfTheWay() {
        assertEquals(0.0, GlobeMath.easeShare(0.0, 3.0), close)
        assertEquals(1.0, GlobeMath.easeShare(100.0, 3.0), 1e-6)
        assertTrue(GlobeMath.easeShare(0.1, 3.0) > 0.0)
        assertTrue(GlobeMath.easeShare(0.1, 3.0) < 1.0)
    }

    @Test
    fun aCountryIsFoundByItsTwoLettersInEitherCase() {
        val germany = GlobeMath.placeOf("DE")
        assertNotNull(germany)
        assertEquals(germany, GlobeMath.placeOf("de"))
        assertEquals(germany, GlobeMath.placeOf(" De "))
        assertTrue(germany!!.lat > 45.0 && germany.lat < 56.0)
        assertTrue(germany.lon > 5.0 && germany.lon < 16.0)
    }

    @Test
    fun whatIsNoKnownCountryHasNoPlace() {
        assertNull(GlobeMath.placeOf(null))
        assertNull(GlobeMath.placeOf(""))
        assertNull(GlobeMath.placeOf("ZZ"))
        assertNull(GlobeMath.placeOf("DEU"))
    }

    @Test
    fun theTableOfCountriesIsWholeAndOnTheGlobe() {
        val codes = GlobeMath.knownCountries()
        assertTrue(codes.size >= 60)
        for (code in codes) {
            assertTrue(code.length == 2 && code.all { it in 'A'..'Z' }, code)
            val place = GlobeMath.placeOf(code)
            assertNotNull(place, code)
            assertTrue(place!!.lat >= -90.0 && place.lat <= 90.0, code)
            assertTrue(place.lon >= -180.0 && place.lon <= 180.0, code)
        }
        for (code in listOf("US", "GB", "NL", "FR", "TR", "AE", "SG", "JP", "CA", "IR", "RU", "FI")) {
            assertNotNull(GlobeMath.placeOf(code), code)
        }
    }

    @Test
    fun theLandIsReadAsWholePairsOnTheGlobe() {
        val dots = GlobeMath.landDots(HomeGlobeData.LAND)
        assertEquals(HomeGlobeData.LAND_NUMBERS, dots.size)
        assertEquals(0, dots.size % 2)
        for (i in 0 until dots.size / 2) {
            assertTrue(dots[i * 2] >= -900 && dots[i * 2] <= 900)
            assertTrue(dots[i * 2 + 1] >= -1800 && dots[i * 2 + 1] <= 1800)
        }
    }

    @Test
    fun aNumberLeftOverOrNotANumberIsNotLand() {
        assertEquals(listOf(1, 2), GlobeMath.landDots("1,2,3").map { it.toInt() })
        assertEquals(listOf(5, -6), GlobeMath.landDots("a, 5,-6 ,7").map { it.toInt() })
        assertEquals(0, GlobeMath.landDots("").size)
    }

    @Test
    fun placesAreAsFarApartAsTheAngleBetweenThem() {
        val a = GlobeMath.Place(0.0, 0.0)
        assertEquals(0.0, GlobeMath.apart(a, a), 1e-6)
        assertEquals(Math.PI / 2, GlobeMath.apart(a, GlobeMath.Place(0.0, 90.0)), close)
        assertEquals(Math.PI, GlobeMath.apart(a, GlobeMath.Place(0.0, 180.0)), 1e-6)
    }

    @Test
    fun theRouteBetweenTwoPlacesStartsAtOneAndEndsAtTheOther() {
        val a = GlobeMath.Place(0.0, 0.0)
        val b = GlobeMath.Place(0.0, 90.0)
        val middle = GlobeMath.between(a, b, 0.5)
        assertEquals(0.0, middle.lat, 1e-6)
        assertEquals(45.0, middle.lon, 1e-6)
        val start = GlobeMath.between(a, b, 0.0)
        assertEquals(0.0, start.lat, 1e-6)
        assertEquals(0.0, start.lon, 1e-6)
        val end = GlobeMath.between(a, b, 1.0)
        assertEquals(0.0, end.lat, 1e-6)
        assertEquals(90.0, end.lon, 1e-6)
        assertEquals(a, GlobeMath.between(a, a, 0.5))
    }

    @Test
    fun theGlobeFacesTheMiddleOfTheRoute() {
        assertNull(GlobeMath.facing(null, null))

        val both = GlobeMath.facing(GlobeMath.Place(0.0, 0.0), GlobeMath.Place(0.0, 90.0))
        assertNotNull(both)
        assertEquals(6.0, both!!.lat, 1e-6)
        assertEquals(45.0, both.lon, 1e-6)
    }

    @Test
    fun withOneEndKnownTheGlobeFacesIt() {
        val exitOnly = GlobeMath.facing(GlobeMath.Place(51.2, 10.4), null)
        assertNotNull(exitOnly)
        assertEquals(55.0, exitOnly!!.lat, 1e-6)
        assertEquals(10.4, exitOnly.lon, 1e-6)

        val youOnly = GlobeMath.facing(null, GlobeMath.Place(39.0, 35.0))
        assertNotNull(youOnly)
        assertEquals(45.0, youOnly!!.lat, 1e-6)
        assertEquals(10.0, youOnly.lon, 1e-6)
    }

    @Test
    fun endsNearlyOppositeAreNotBothShown() {
        val facing = GlobeMath.facing(GlobeMath.Place(10.0, 0.0), GlobeMath.Place(-10.0, 175.0))
        assertNotNull(facing)
        assertEquals(16.0, facing!!.lat, 1e-6)
        assertEquals(0.0, facing.lon, 1e-6)
    }

    @Test
    fun aFlagTellsItsCountry() {
        assertEquals("DE", GlobeMath.codeOfFlag("🇩🇪"))
        assertEquals("JP", GlobeMath.codeOfFlag("🇯🇵"))
        assertEquals("", GlobeMath.codeOfFlag("DE"))
        assertEquals("", GlobeMath.codeOfFlag(""))
        assertEquals("", GlobeMath.codeOfFlag(null))
    }
}
