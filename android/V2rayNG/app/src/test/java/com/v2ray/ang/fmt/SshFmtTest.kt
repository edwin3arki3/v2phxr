package com.v2ray.ang.fmt

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** v2pher: ssh://user:password@host:port#name, as the desktop app's SshFmt reads and writes it. */
class SshFmtTest {

    @Test
    fun aLinkGivesTheServerTheUserAndThePassword() {
        val profile = SshFmt.parse("ssh://user:p%40ss@example.com:2222#My%20server")!!

        assertEquals(EConfigType.SSH, profile.configType)
        assertEquals("example.com", profile.server)
        assertEquals("2222", profile.serverPort)
        assertEquals("user", profile.username)
        assertEquals("p@ss", profile.password)
        assertEquals("My server", profile.remarks)
        assertNull(profile.sshPrivateKey)
        assertNull(profile.tunnelKind)
    }

    @Test
    fun aLinkWithoutAPortMeans22AndOneWithoutAPasswordHasNone() {
        val profile = SshFmt.parse("ssh://root@example.com")!!

        assertEquals("22", profile.serverPort)
        assertEquals("root", profile.username)
        assertNull(profile.password)
    }

    @Test
    fun aColonInsideTheUserNameIsReadAfterTheSplit() {
        val profile = SshFmt.parse("ssh://a%3Ab:c%3Ad@example.com:22#n")!!

        assertEquals("a:b", profile.username)
        assertEquals("c:d", profile.password)
    }

    @Test
    fun aLinkWithoutAUserOrAHostIsNoServer() {
        assertNull(SshFmt.parse("ssh://example.com:22"))
        assertNull(SshFmt.parse("ssh://:secret@example.com:22"))
    }

    @Test
    fun aProfileIsWrittenAsTheLinkThatReadsBackTheSame() {
        val profile = ProfileItem.create(EConfigType.SSH).apply {
            remarks = "My server"
            server = "example.com"
            serverPort = "2222"
            username = "a:b"
            password = "p@ss w"
            sshPrivateKey = "-----BEGIN OPENSSH PRIVATE KEY-----"
            sshHostKey = "ssh-ed25519 AAAA"
        }
        val uri = SshFmt.toUri(profile)

        assertEquals("a%3Ab:p%40ss%20w@example.com:2222#My%20server", uri)
        // Neither key is ever put in a link.
        assertFalse(uri.contains("BEGIN"))
        assertFalse(uri.contains("AAAA"))

        val back = SshFmt.parse(AppConfig.SSH + uri)!!
        assertEquals("example.com", back.server)
        assertEquals("2222", back.serverPort)
        assertEquals("a:b", back.username)
        assertEquals("p@ss w", back.password)
        assertEquals("My server", back.remarks)
    }

    @Test
    fun aProfileWithoutAPasswordIsWrittenWithoutOne() {
        val profile = ProfileItem.create(EConfigType.SSH).apply {
            remarks = "s"
            server = "example.com"
            serverPort = "22"
            username = "root"
        }

        assertEquals("root@example.com:22#s", SshFmt.toUri(profile))
    }
}
