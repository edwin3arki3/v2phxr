package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SiteCheckTest {

    @Test
    fun aBareNameIsAskedForOverHttps() {
        val address = SiteCheck.normalise("reddit.com")
        assertTrue(address.isValid)
        assertEquals("https://reddit.com", address.url)
        assertEquals("reddit.com", address.host)
    }

    @Test
    fun spacesAroundTheAddressAreDropped() {
        val address = SiteCheck.normalise("  example.com/path  ")
        assertTrue(address.isValid)
        assertEquals("https://example.com/path", address.url)
        assertEquals("example.com", address.host)
    }

    @Test
    fun aSchemeThatWasTypedIsKept() {
        assertEquals("http://example.com", SiteCheck.normalise("http://example.com").url)
        assertEquals("https://example.com/a?b=1", SiteCheck.normalise("https://example.com/a?b=1").url)
    }

    @Test
    fun aPortIsNotPartOfTheHost() {
        val address = SiteCheck.normalise("example.com:8443/x")
        assertTrue(address.isValid)
        assertEquals("https://example.com:8443/x", address.url)
        assertEquals("example.com", address.host)
    }

    @Test
    fun nothingTypedIsRefused() {
        assertEquals(SiteCheck.MESSAGE_EMPTY, SiteCheck.normalise("").error)
        assertEquals(SiteCheck.MESSAGE_EMPTY, SiteCheck.normalise("   ").error)
        assertEquals(SiteCheck.MESSAGE_EMPTY, SiteCheck.normalise(null).error)
    }

    @Test
    fun whatIsNoSiteAddressIsRefused() {
        listOf("not a site", "ftp://example.com", "https://", "youtube", "exa_mple.com", "user@example.com").forEach {
            val address = SiteCheck.normalise(it)
            assertFalse(address.isValid, it)
            assertEquals(SiteCheck.MESSAGE_INVALID, address.error, it)
            assertEquals("", address.url, it)
        }
    }

    @Test
    fun serversThatOpenTheSiteComeFirstFastestOnTopAndTheOnesThatDoNotLast() {
        val guids = listOf("f2", "w2", "p1", "f1", "w1")
        val delays = mapOf("f2" to -1L, "w2" to 900L, "f1" to -1L, "w1" to 80L)
        assertEquals(listOf("w1", "w2", "p1", "f2", "f1"), SiteCheck.order(guids, delays))
    }

    @Test
    fun equalServersStayInTheOrderTheyCameIn() {
        val guids = listOf("c", "a", "b")
        assertEquals(guids, SiteCheck.order(guids, emptyMap()))
        assertEquals(guids, SiteCheck.order(guids, mapOf("a" to 100L, "b" to 100L, "c" to 100L)))
        assertEquals(guids, SiteCheck.order(guids, mapOf("a" to -1L, "b" to 0L, "c" to -1L)))
    }

    @Test
    fun theTallyCountsTheAnswersOfTheServersShownOnly() {
        val tally = SiteCheck.tally(
            listOf("a", "b", "c", "d"),
            mapOf("a" to 300L, "b" to -1L, "c" to 120L, "gone" to 5L),
        )
        assertEquals(4, tally.total)
        assertEquals(2, tally.open)
        assertEquals(1, tally.closed)
        assertEquals(1, tally.waiting)
        assertEquals("c", tally.fastestGuid)
        assertEquals(120L, tally.fastestMillis)
    }

    @Test
    fun aTallyWithoutAnOpenServerNamesNoFastest() {
        val tally = SiteCheck.tally(listOf("a", "b"), mapOf("a" to -1L))
        assertEquals(0, tally.open)
        assertNull(tally.fastestGuid)
        assertEquals(SiteTally(), SiteCheck.tally(emptyList(), mapOf("a" to 5L)))
    }

    @Test
    fun theLineSaysHowFarTheCheckIsWhileItRuns() {
        val tally = SiteTally(total = 5, open = 2, closed = 1, fastestGuid = "a", fastestMillis = 90L)
        assertEquals(
            "2 of 5 open reddit.com so far, 2 still being asked.",
            SiteCheck.summary("reddit.com", tally, "Frankfurt", running = true),
        )
    }

    @Test
    fun theLineNamesTheFastestServerWhenTheCheckIsOver() {
        val tally = SiteTally(total = 3, open = 2, closed = 1, fastestGuid = "a", fastestMillis = 90L)
        val expected = "2 of 3 open reddit.com. Fastest: Frankfurt, 90 ms. Tap its card to use it."
        assertEquals(expected, SiteCheck.summary("reddit.com", tally, "Frankfurt", running = false))
        // Every server has answered, though the check has not said that it is over
        assertEquals(expected, SiteCheck.summary("reddit.com", tally, "Frankfurt", running = true))
    }

    @Test
    fun theLineSaysSoWhenNoServerOpensTheSite() {
        val tally = SiteTally(total = 3, open = 0, closed = 3)
        assertEquals("None of the 3 servers opens reddit.com.",SiteCheck.summary("reddit.com", tally, "", running = false))
    }

    @Test
    fun aCheckThatWasStoppedSaysHowManyServersWereNotAsked() {
        assertEquals(
            "1 of 4 open reddit.com. Fastest: Oslo, 70 ms. Tap its card to use it. 2 servers were not asked.",
            SiteCheck.summary("reddit.com", SiteTally(4, 1, 1, "a", 70L), "Oslo", running = false),
        )
        assertEquals(
            "None of the 2 servers asked opens reddit.com. 1 server was not asked.",
            SiteCheck.summary("reddit.com", SiteTally(total = 3, open = 0, closed = 2), "", running = false),
        )
    }

    @Test
    fun theLineSaysSoWhenThereIsNoServer() {
        assertEquals("There are no servers to ask.", SiteCheck.summary("reddit.com", SiteTally(), "", running = true))
    }

    @Test
    fun aCardSaysWhetherItsServerOpensTheSite() {
        assertEquals("Opens reddit.com: answered in ", SiteCheck.statusLead("reddit.com", 86L, running = true))
        assertEquals("86 ms", SiteCheck.statusNumber(86L))
        assertEquals("Does not open reddit.com", SiteCheck.statusLead("reddit.com", -1L, running = false))
        assertEquals("", SiteCheck.statusNumber(-1L))
        assertEquals("Checking reddit.com", SiteCheck.statusLead("reddit.com", null, running = true))
        assertEquals("Not asked to open reddit.com", SiteCheck.statusLead("reddit.com", null, running = false))
        assertEquals("", SiteCheck.statusNumber(null))
    }
}
