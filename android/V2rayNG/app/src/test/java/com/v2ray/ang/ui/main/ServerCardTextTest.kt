package com.v2ray.ang.ui.main

import com.v2ray.ang.ui.mobile.main.component.ServerCardTone
import com.v2ray.ang.ui.mobile.main.component.flagCountryCode
import com.v2ray.ang.ui.mobile.main.component.serverCardStatus
import com.v2ray.ang.ui.mobile.main.component.serverMetaLine
import com.v2ray.ang.ui.mobile.main.component.serverTimeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ServerCardTextTest {

    @Test
    fun aServerThatAnsweredIsReadyOrSlow() {
        val ready = serverCardStatus(86L)
        assertEquals("Ready: answered in 86 ms", ready.text)
        assertEquals("86 ms", ready.number)
        assertEquals(ServerCardTone.Good, ready.tone)

        assertEquals(ServerCardTone.Good, serverCardStatus(800L).tone)
        val slow = serverCardStatus(801L)
        assertEquals("Slow: answered in 801 ms", slow.text)
        assertEquals(ServerCardTone.Slow, slow.tone)
    }

    @Test
    fun aServerThatDidNotAnswerOrWasNotTestedSaysSo() {
        val failed = serverCardStatus(-1L)
        assertEquals("Not reachable in the last test", failed.text)
        assertEquals(ServerCardTone.Bad, failed.tone)

        val untested = serverCardStatus(0L)
        assertEquals("Not tested yet", untested.text)
        assertEquals(ServerCardTone.Idle, untested.tone)
    }

    @Test
    fun whileASiteIsCheckedTheCardSaysWhetherTheServerOpensIt() {
        val opens = serverCardStatus(testDelayMillis = -1L, siteHost = "reddit.com", siteDelayMillis = 240L, siteRunning = true)
        assertEquals("Opens reddit.com: answered in 240 ms", opens.text)
        assertEquals(ServerCardTone.Good, opens.tone)

        val slowly = serverCardStatus(testDelayMillis = 50L, siteHost = "reddit.com", siteDelayMillis = 1501L)
        assertEquals("Opens reddit.com: answered in 1501 ms", slowly.text)
        assertEquals(ServerCardTone.Slow, slowly.tone)

        val closed = serverCardStatus(testDelayMillis = 50L, siteHost = "reddit.com", siteDelayMillis = -1L)
        assertEquals("Does not open reddit.com", closed.text)
        assertEquals(ServerCardTone.Bad, closed.tone)

        val asked = serverCardStatus(testDelayMillis = 50L, siteHost = "reddit.com", siteDelayMillis = null, siteRunning = true)
        assertEquals("Checking reddit.com", asked.text)
        assertEquals(ServerCardTone.Idle, asked.tone)

        val notAsked = serverCardStatus(testDelayMillis = 50L, siteHost = "reddit.com", siteDelayMillis = null, siteRunning = false)
        assertEquals("Not asked to open reddit.com", notAsked.text)
    }

    @Test
    fun theDetailLineJoinsWhatTheServerIsAndWhereItGoes() {
        assertEquals(
            "VLESS  ·  ws  ·  tls  ·  1.2.3.*** : 443",
            serverMetaLine("VLESS / ws / tls", "1.2.3.*** : 443"),
        )
        assertEquals("CUSTOM", serverMetaLine("CUSTOM", ""))
    }

    @Test
    fun theTimeConnectedIsToldInHoursAndMinutes() {
        assertEquals("Not used yet", serverTimeText(0L))
        assertEquals("Not used yet", serverTimeText(59L))
        assertEquals("1 min", serverTimeText(60L))
        assertEquals("59 min", serverTimeText(3599L))
        assertEquals("1 h 0 min", serverTimeText(3600L))
        assertEquals("3 h 5 min", serverTimeText(3 * 3600L + 5 * 60L + 7L))
    }

    @Test
    fun aFlagNamesItsCountry() {
        assertEquals("DE", flagCountryCode("🇩🇪"))
        assertEquals("", flagCountryCode(""))
        assertEquals("", flagCountryCode("DE"))
        assertEquals("", flagCountryCode("🌐"))
    }
}
