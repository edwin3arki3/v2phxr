package com.v2ray.ang.ui.compose

import com.v2ray.ang.handler.UsageReporter
import com.v2ray.ang.ui.mobile.compose.V2pherFlags
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** v2pher: what a server's card reads from its name, and from what was stored about its use. */
class V2pherFlagsTest {
    private val germany = "🇩🇪"
    private val japan = "🇯🇵"

    @Test
    fun aFlagWrittenInTheNameIsTheFlag() {
        assertEquals(germany, V2pherFlags.flagIn("$germany Frankfurt 2"))
        assertEquals(japan, V2pherFlags.flagIn("Tokyo $japan fast"))
        assertEquals(germany, V2pherFlags.flagIn("$germany$japan relay"))
    }

    @Test
    fun aCountryCodeStandingAloneIsTheFlag() {
        assertEquals(germany, V2pherFlags.flagIn("DE Frankfurt 2"))
        assertEquals(japan, V2pherFlags.flagIn("fast-JP-01"))
        // Not a country's code, part of a word, or small letters
        assertEquals("", V2pherFlags.flagIn("XX relay"))
        assertEquals("", V2pherFlags.flagIn("DEMO server"))
        assertEquals("", V2pherFlags.flagIn("de frankfurt"))
        assertEquals("", V2pherFlags.flagIn(""))
        assertEquals("", V2pherFlags.flagIn(null))
    }

    @Test
    fun theNameIsShownWithoutItsFlag() {
        assertEquals("Frankfurt 2", V2pherFlags.withoutFlag("$germany Frankfurt 2"))
        assertEquals("Frankfurt 2", V2pherFlags.withoutFlag("$germany | Frankfurt 2"))
        assertEquals("Tokyo  fast", V2pherFlags.withoutFlag("Tokyo $japan fast"))
        assertEquals("DE Frankfurt 2", V2pherFlags.withoutFlag("DE Frankfurt 2"))
        assertEquals("", V2pherFlags.withoutFlag(germany))
    }

    @Test
    fun whatWasStoredAboutAServersUseIsReadBack() {
        assertEquals(UsageReporter.Usage(120, 10, 20), UsageReporter.parseUsage("120,10,20"))
        assertNull(UsageReporter.parseUsage("0,0,0"))
        assertNull(UsageReporter.parseUsage(""))
        assertNull(UsageReporter.parseUsage("1,2"))
        assertNull(UsageReporter.parseUsage(null))
    }

    @Test
    fun aSessionIsReadBack() {
        val session = UsageReporter.parseSession("1700000000000,10,20")

        assertEquals(1700000000000L, session!!.since)
        assertEquals(10L, session.up)
        assertEquals(20L, session.down)
        assertNull(UsageReporter.parseSession(""))
        assertNull(UsageReporter.parseSession("0,1,2"))
        assertNull(UsageReporter.parseSession("soon"))
    }
}
