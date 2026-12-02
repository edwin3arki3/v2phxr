package com.v2ray.ang.handler

import com.v2ray.ang.fmt.VlessFmt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

/** v2pher: what the app's own feed says and how it is read; the desktop app's BuiltinFeed and FragmentToFinalmask. */
class BuiltinFeedTest {

    private val feed = """
        #profile-title: My servers
        #profile-update-interval: 0.5
        #v2pher-fragment: tlshello,100-200,10-20
        vless://uuid@example.com:443?encryption=none&security=tls&type=tcp#One
        # just a remark
    """.trimIndent()

    @Test
    fun onlyTheTwoNamesAreAsked() {
        assertEquals(listOf("https://v2phxr.chaparaty.ir", "https://v2phxr.cairnai.de"), BuiltinFeed.BASES)
        assertEquals("https://v2phxr.chaparaty.ir/api/feed", BuiltinFeed.FEED_URL)
        // A name, never an address
        BuiltinFeed.BASES.forEach { assertFalse(Regex("//[0-9.]+([:/]|$)").containsMatchIn(it), it) }
    }

    @Test
    fun aFeedNamesServersOrNone() {
        assertTrue(BuiltinFeed.hasLinks(feed))
        assertFalse(BuiltinFeed.hasLinks("#v2pher-feed: 1\n#profile-title: Mine\n\n  \n"))
        assertFalse(BuiltinFeed.hasLinks(""))
    }

    @Test
    fun directivesAreTheHashLinesByName() {
        val directives = BuiltinFeed.readDirectives(feed)

        assertEquals("My servers", directives["profile-title"])
        assertEquals("0.5", directives["profile-update-interval"])
        assertEquals("tlshello,100-200,10-20", directives["v2pher-fragment"])
        assertEquals(3, directives.size)
    }

    @Test
    fun directivesAreReadFromBase64AndWithCarriageReturns() {
        val encoded = Base64.getEncoder().encodeToString(feed.replace("\n", "\r\n").toByteArray())

        assertEquals(BuiltinFeed.readDirectives(feed), BuiltinFeed.readDirectives(encoded))
        assertEquals("X", BuiltinFeed.readDirectives("#Profile-Title:X")["profile-title"])
        assertTrue(BuiltinFeed.readDirectives("").isEmpty())
        assertTrue(BuiltinFeed.readDirectives(null).isEmpty())
    }

    @Test
    fun intervalIsHoursTurnedIntoMinutesWithinBounds() {
        assertEquals(30L, BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "0.5")))
        assertEquals(120L, BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "2")))
        // No more often than the app schedules anything, no less often than once in thirty days
        assertEquals(15L, BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "0.01")))
        assertEquals(43200L, BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "100000")))
        assertNull(BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "0")))
        assertNull(BuiltinFeed.intervalMinutes(mapOf("profile-update-interval" to "soon")))
        assertNull(BuiltinFeed.intervalMinutes(emptyMap()))
    }

    @Test
    fun titleIsAShortName() {
        assertEquals("My servers", BuiltinFeed.title(mapOf("profile-title" to "My servers")))
        assertNull(BuiltinFeed.title(mapOf("profile-title" to "")))
        assertNull(BuiltinFeed.title(mapOf("profile-title" to "x".repeat(61))))
    }

    @Test
    fun fragmentSettingIsOffAValueOrLeftAlone() {
        assertEquals("", BuiltinFeed.fragmentSetting(mapOf("v2pher-fragment" to "OFF")))
        assertEquals("tlshello,100-200,10-20", BuiltinFeed.fragmentSetting(mapOf("v2pher-fragment" to " tlshello , 100-200 ,10-20")))
        assertNull(BuiltinFeed.fragmentSetting(mapOf("v2pher-fragment" to "tlshello,100-200")))
        assertNull(BuiltinFeed.fragmentSetting(emptyMap()))
    }

    @Test
    fun fragmentBecomesAFinalmask() {
        assertEquals(
            """{"tcp":[{"type":"fragment","settings":{"packets":"tlshello","lengths":["100-200"],"delays":["10-20"],"length":"100-200","delay":"10-20"}}]}""",
            BuiltinFeed.fragmentToFinalMask("tlshello,100-200,10-20", "tls")
        )
        assertEquals(
            """{"tcp":[{"type":"fragment","settings":{"packets":"1-3","lengths":["10-20","30-40"],"delays":["5"],"length":"10-20","delay":"5"}}]}""",
            BuiltinFeed.fragmentToFinalMask("1-3, 10-20|30-40, 5", null)
        )
    }

    @Test
    fun tlshelloBecomesTheFirstPacketsWithReality() {
        val mask = BuiltinFeed.fragmentToFinalMask("tlshello,100-200,10-20", "reality")

        assertTrue(mask!!.contains(""""packets":"1-3""""), mask)
    }

    @Test
    fun whatIsNoFragmentIsNoFinalmask() {
        assertNull(BuiltinFeed.fragmentToFinalMask(null, "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("off", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("tlshello,100-200", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("tlshello,100-200,10-20,1", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("tls\"hello,100-200,10-20", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("tlshello,abc,10-20", "tls"))
        assertNull(BuiltinFeed.fragmentToFinalMask("tlshello,|,10-20", "tls"))
    }

    @Test
    fun aLinkGivesItsServerItsOwnFragment() {
        val vless = VlessFmt.parse("vless://uuid@example.com:443?encryption=none&security=tls&type=tcp&fragment=tlshello%2C100-200%2C10-20#One")
        val unencoded = VlessFmt.parse("vless://uuid@example.com:443?encryption=none&security=reality&type=tcp&fragment=tlshello,100-200,10-20#Two")
        val plain = VlessFmt.parse("vless://uuid@example.com:443?encryption=none&security=tls&type=tcp#Plain")
        val wrong = VlessFmt.parse("vless://uuid@example.com:443?encryption=none&security=tls&type=tcp&fragment=nonsense#Wrong")

        val expected = BuiltinFeed.fragmentToFinalMask("tlshello,100-200,10-20", "tls")
        assertEquals(expected, vless!!.finalMask)
        assertEquals(BuiltinFeed.fragmentToFinalMask("tlshello,100-200,10-20", "reality"), unencoded!!.finalMask)
        assertTrue(plain!!.finalMask.isNullOrEmpty())
        assertTrue(wrong!!.finalMask.isNullOrEmpty())
    }

    @Test
    fun aFinalmaskInTheLinkComesBeforeItsFragment() {
        val profile = VlessFmt.parse("vless://uuid@example.com:443?encryption=none&security=tls&type=tcp&fm=%7B%22tcp%22%3A%5B%5D%7D&fragment=tlshello,100-200,10-20#Both")

        assertEquals("""{"tcp":[]}""", profile!!.finalMask)
    }
}
