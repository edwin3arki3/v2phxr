package com.v2ray.ang.ui.server

import com.v2ray.ang.core.TunnelHelper
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.server.QuickServerForm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** v2pher: the checks of the editor of an SSH server or a DNS tunnel and the profile it saves, as the desktop's are. */
class QuickServerFormTest {

    private val ssh = QuickServerForm(
        kind = QuickServerForm.KIND_SSH,
        remarks = " my ssh ",
        address = " ssh.example.com ",
        port = " 22 ",
        username = " root ",
        password = "secret",
    )

    private val dnstt = QuickServerForm(
        kind = TunnelHelper.DNSTT,
        remarks = "my tunnel",
        domain = "t.example.com",
        key = "abcd",
        resolvers = "https://dns.google/dns-query",
        localPort = "18000",
    )

    private val master = QuickServerForm(
        kind = TunnelHelper.MASTER_DNS,
        remarks = "my tunnel",
        domain = "t.example.com",
        key = "k",
        method = "3",
        localPort = "18000",
    )

    @Test
    fun anSshServerIsCheckedFieldByField() {
        assertEquals("", ssh.check())
        assertEquals("Give the server a name.", ssh.copy(remarks = " ").check())
        assertEquals("Enter the server's address.", ssh.copy(address = "").check())
        assertEquals("The port must be a number from 1 to 65535. SSH usually listens on 22.", ssh.copy(port = "70000").check())
        assertEquals("Enter the SSH user name.", ssh.copy(username = " ").check())
        assertEquals("Enter the SSH password, or paste a private key.", ssh.copy(password = "").check())
        assertEquals("", ssh.copy(password = "", privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----").check())
    }

    @Test
    fun aTunnelIsCheckedFieldByField() {
        assertEquals("", dnstt.check())
        assertEquals("", master.check())
        assertEquals("Enter the tunnel domain: the domain the server answers DNS queries for.", dnstt.copy(domain = "").check())
        assertEquals("The local port must be a number from 1 to 65535.", dnstt.copy(localPort = "x").check())
        assertEquals("Enter the server's public key (the text in its server.pub file).", dnstt.copy(key = "").check())
        assertEquals("Enter a DNS-over-HTTPS resolver, for example https://dns.google/dns-query.", dnstt.copy(resolvers = "").check())
        assertEquals(
            "Enter a resolver, for example 8.8.8.8:53 for UDP or dns.google:853 for DNS over TLS.",
            dnstt.copy(resolvers = "", resolverMode = "udp").check(),
        )
        assertEquals("Enter the encryption key the MasterDNS server was set up with.", master.copy(key = "").check())
        // A tunnel that leads to an SSH server needs the SSH sign-in as well.
        assertEquals("Enter the SSH user name.", dnstt.copy(inner = "ssh").check())
        assertEquals("", dnstt.copy(inner = "ssh", username = "u", password = "p").check())
    }

    @Test
    fun anSshServerIsSavedAsAnSshProfile() {
        val profile = ssh.copy(hostKey = " ssh-ed25519 AAAA ").toProfile(ProfileItem.create(EConfigType.SSH).apply { subscriptionId = "sub" })

        assertEquals(EConfigType.SSH, profile.configType)
        assertEquals("my ssh", profile.remarks)
        assertEquals("ssh.example.com", profile.server)
        assertEquals("22", profile.serverPort)
        assertEquals("root", profile.username)
        assertEquals("secret", profile.password)
        assertNull(profile.sshPrivateKey)
        assertEquals("ssh-ed25519 AAAA", profile.sshHostKey)
        assertNull(profile.tunnelKind)
        assertNull(profile.tunnelDomain)
        assertEquals("sub", profile.subscriptionId)
    }

    @Test
    fun aTunnelIsSavedAsASocksOrAnSshProfileAtItsLocalPort() {
        val socks = dnstt.copy(resolverMode = "dot", username = "left over").toProfile(ProfileItem.create(EConfigType.SSH))
        assertEquals(EConfigType.SOCKS, socks.configType)
        assertEquals(TunnelHelper.LOOPBACK, socks.server)
        assertEquals("18000", socks.serverPort)
        assertEquals(TunnelHelper.DNSTT, socks.tunnelKind)
        assertEquals("t.example.com", socks.tunnelDomain)
        assertEquals("abcd", socks.tunnelKey)
        assertEquals("https://dns.google/dns-query", socks.tunnelResolvers)
        assertEquals("dot", socks.tunnelResolverMode)
        assertNull(socks.tunnelMethod)
        assertNull(socks.username)
        assertNull(socks.password)
        assertNull(socks.sshPrivateKey)

        val overSsh = dnstt.copy(inner = "ssh", username = "u", password = "p").toProfile(ProfileItem.create(EConfigType.SOCKS))
        assertEquals(EConfigType.SSH, overSsh.configType)
        assertEquals(TunnelHelper.LOOPBACK, overSsh.server)
        assertEquals("u", overSsh.username)
        assertEquals("p", overSsh.password)
        assertEquals(TunnelHelper.DNSTT, overSsh.tunnelKind)

        val masterDns = master.toProfile(ProfileItem.create(EConfigType.SSH))
        assertEquals(EConfigType.SOCKS, masterDns.configType)
        assertEquals(TunnelHelper.MASTER_DNS, masterDns.tunnelKind)
        assertEquals("3", masterDns.tunnelMethod)
        assertNull(masterDns.tunnelResolvers)
        assertNull(masterDns.tunnelResolverMode)
    }

    @Test
    fun theEditorOpensOnTheKindAskedForOrTheOneOfTheProfile() {
        val plain = ProfileItem.create(EConfigType.SSH)
        val tunnel = ProfileItem.create(EConfigType.SOCKS).apply { tunnelKind = TunnelHelper.MASTER_DNS }

        assertEquals(QuickServerForm.KIND_SSH, QuickServerForm.kindOf(plain, null))
        assertEquals(TunnelHelper.DNSTT, QuickServerForm.kindOf(plain, TunnelHelper.DNSTT))
        assertEquals(TunnelHelper.MASTER_DNS, QuickServerForm.kindOf(tunnel, null))
    }
}
