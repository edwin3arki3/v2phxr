package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** v2pher: the rules of the account that need no storage and no service; the desktop app's AccountManager. */
class AccountManagerTest {

    @Test
    fun theVersionSentIsNumbersOnly() {
        assertEquals("0.1.0", AccountManager.versionNumbers("0.1.0"))
        assertEquals("1.2.3", AccountManager.versionNumbers("v1.2.3-beta4"))
        assertEquals("0", AccountManager.versionNumbers("dev"))
        assertEquals("0", AccountManager.versionNumbers(null))
    }

    @Test
    fun aVersionIsTooOldOnlyBelowTheRequiredOne() {
        assertTrue(AccountManager.isTooOld("0.2.0", "0.1.0"))
        assertTrue(AccountManager.isTooOld("1.0", "0.9.9"))
        assertTrue(AccountManager.isTooOld("0.1.1", "0.1"))
        assertFalse(AccountManager.isTooOld("0.1.0", "0.1.0"))
        assertFalse(AccountManager.isTooOld("0.1", "0.1.0"))
        assertFalse(AccountManager.isTooOld("0.1.0", "0.10.0"))
        assertFalse(AccountManager.isTooOld("0.9.9", "1.0.0"))
    }

    @Test
    fun noRequiredVersionLocksNobodyOut() {
        assertFalse(AccountManager.isTooOld("", "0.1.0"))
        assertFalse(AccountManager.isTooOld(null, "0.1.0"))
        assertFalse(AccountManager.isTooOld("soon", "0.1.0"))
    }

    @Test
    fun theStateFollowsTheVersionThenTheKey() {
        assertEquals(AccountManager.State.SIGNED_OUT, AccountManager.stateOf("", "", "0.1.0"))
        assertEquals(AccountManager.State.SIGNED_OUT, AccountManager.stateOf(null, "0.1.0", "0.1.0"))
        assertEquals(AccountManager.State.SIGNED_IN, AccountManager.stateOf("key", "", "0.1.0"))
        assertEquals(AccountManager.State.UPDATE_REQUIRED, AccountManager.stateOf("key", "0.2.0", "0.1.0"))
        assertEquals(AccountManager.State.UPDATE_REQUIRED, AccountManager.stateOf("", "0.2.0", "0.1.0"))
    }

    @Test
    fun onlyAJsonObjectIsTheServiceAnswering() {
        val answer = AccountManager.readAnswer(403, """{"status":"pending","message":"Not approved yet."}""")

        assertNotNull(answer)
        assertEquals(403, answer!!.status)
        assertEquals("Not approved yet.", AccountManager.textOf(answer.json, "message"))
        assertEquals("", AccountManager.textOf(answer.json, "token"))
        // An error page of something in between, an error of the service's host, or no answer at all
        assertNull(AccountManager.readAnswer(200, "<html><body>Error 1020</body></html>"))
        assertNull(AccountManager.readAnswer(502, """{"error":"bad gateway"}"""))
        assertNull(AccountManager.readAnswer(200, "[1,2]"))
        assertNull(AccountManager.readAnswer(200, ""))
        assertNull(AccountManager.readAnswer(200, null))
    }

    @Test
    fun aFeedStartsWithTheServicesMark() {
        assertTrue(AccountManager.isFeedText("#v2pher-feed: 1\n#profile-title: Mine\n"))
        assertTrue(AccountManager.isFeedText("\r\n#v2pher-feed: 1"))
        assertFalse(AccountManager.isFeedText("<html>#v2pher-feed: 1</html>"))
        assertFalse(AccountManager.isFeedText("vless://uuid@example.com:443#One"))
        assertFalse(AccountManager.isFeedText(null))
    }

    @Test
    fun usernamesAndPasswordsAreCheckedBeforeTheyAreSent() {
        assertNull(AccountManager.problemWith("some.user_1-x", "12345678"))
        assertNull(AccountManager.problemWith("  abc ", "12345678"))
        assertNotNull(AccountManager.problemWith("ab", "12345678"))
        assertNotNull(AccountManager.problemWith("has space", "12345678"))
        assertNotNull(AccountManager.problemWith("x".repeat(33), "12345678"))
        assertNotNull(AccountManager.problemWith("abc", "1234567"))
    }
}
