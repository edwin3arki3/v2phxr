package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.CoreConfigContext
import com.v2ray.ang.dto.entities.ProfileEntry
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.CoreResolvedType
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.main.component.serverProtocolDescription
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * v2pher: what the helper programs of an SSH server and of the two DNS tunnels are told, worked out from the profile
 * alone, see [TunnelHelper].
 */
class TunnelHelperTest {

    private fun ssh(block: ProfileItem.() -> Unit = {}) = ProfileItem.create(EConfigType.SSH).apply {
        remarks = "my ssh"
        server = "203.0.113.10"
        serverPort = "22"
        username = "root"
        password = "secret"
        block()
    }

    private fun tunnel(kind: String, type: EConfigType = EConfigType.SOCKS, block: ProfileItem.() -> Unit = {}) =
        ProfileItem.create(type).apply {
            remarks = "my tunnel"
            server = TunnelHelper.LOOPBACK
            serverPort = "18000"
            tunnelKind = kind
            tunnelDomain = "t.example.com"
            tunnelKey = "abcd"
            tunnelResolvers = "https://dns.google/dns-query"
            block()
        }

    @Test
    fun onlyAnSshServerOrAProfileBehindATunnelNeedsAHelper() {
        assertTrue(TunnelHelper.needsHelper(ssh()))
        assertTrue(TunnelHelper.needsHelper(tunnel(TunnelHelper.DNSTT)))
        assertTrue(TunnelHelper.needsHelper(tunnel(TunnelHelper.MASTER_DNS)))
        assertFalse(TunnelHelper.needsHelper(ProfileItem.create(EConfigType.SOCKS)))
        assertFalse(TunnelHelper.needsHelper(ProfileItem.create(EConfigType.SOCKS).apply { tunnelKind = " " }))
        assertFalse(TunnelHelper.needsHelper(ProfileItem.create(EConfigType.VLESS)))
        assertFalse(TunnelHelper.needsHelper(null))

        assertEquals(listOf(TunnelHelper.Program.SSH), TunnelHelper.programsOf(ssh()))
        assertEquals(listOf(TunnelHelper.Program.DNSTT), TunnelHelper.programsOf(tunnel(TunnelHelper.DNSTT)))
        assertEquals(listOf(TunnelHelper.Program.MASTER_DNS), TunnelHelper.programsOf(tunnel(TunnelHelper.MASTER_DNS)))
        assertEquals(
            listOf(TunnelHelper.Program.DNSTT, TunnelHelper.Program.SSH),
            TunnelHelper.programsOf(tunnel(TunnelHelper.DNSTT, EConfigType.SSH)),
        )
        assertEquals("libv2pherssh.so", TunnelHelper.Program.SSH.file)
        assertEquals("libdnstt-client.so", TunnelHelper.Program.DNSTT.file)
        assertEquals("libmasterdns-client.so", TunnelHelper.Program.MASTER_DNS.file)
    }

    @Test
    fun theKindsAreNamedAsTheDesktopNamesThem() {
        assertEquals("MasterDNS", TunnelHelper.nameOf("masterdns"))
        assertEquals("DNSTT", TunnelHelper.nameOf("dnstt"))
        assertEquals("DNS tunnel", TunnelHelper.nameOf("other"))
        assertEquals("DNS tunnel", TunnelHelper.nameOf(null))
        assertEquals("SSH", TunnelHelper.kindNameOf(ssh()))
        assertEquals("DNSTT", TunnelHelper.kindNameOf(tunnel(TunnelHelper.DNSTT, EConfigType.SSH)))
        assertNull(TunnelHelper.kindNameOf(ProfileItem.create(EConfigType.VLESS)))
        assertEquals("MasterDNS is not available in this version of v2pher for Android", TunnelHelper.unavailableMessage(TunnelHelper.Program.MASTER_DNS))
    }

    @Test
    fun aListIsSplitAtLinesCommasAndSpacesWithoutCommentsOrRepeats() {
        assertEquals(
            listOf("8.8.8.8", "1.1.1.1:5353", "9.9.9.9"),
            TunnelHelper.splitList("8.8.8.8, 1.1.1.1:5353\r\n#comment\n9.9.9.9;8.8.8.8\t"),
        )
        assertEquals(emptyList<String>(), TunnelHelper.splitList(null))
        assertEquals(emptyList<String>(), TunnelHelper.splitList("  \n "))
    }

    @Test
    fun anSshServerWithAPasswordGetsItThroughTheEnvironment() {
        val command = TunnelHelper.sshCommand(ssh(), 30000, "203.0.113.10:22", "/w", "x")

        assertEquals(TunnelHelper.Program.SSH, command.program)
        assertEquals(listOf("--listen", "127.0.0.1:30000", "--server", "203.0.113.10:22", "--user", "root"), command.arguments)
        assertEquals(mapOf("V2PHER_SSH_PASSWORD" to "secret"), command.environment)
        assertEquals(emptyList<TunnelHelper.HelperFile>(), command.files)
        assertEquals(30000, command.listenPort)
        assertFalse(command.arguments.any { it.contains("secret") })
    }

    @Test
    fun anSshServerWithAKeyGetsItInAFile() {
        val key = "-----BEGIN OPENSSH PRIVATE KEY-----\r\nabc\r\n-----END OPENSSH PRIVATE KEY-----"
        val command = TunnelHelper.sshCommand(ssh { password = ""; sshPrivateKey = key }, 30000, "203.0.113.10:22", "/w", "x")

        assertEquals(
            listOf("--listen", "127.0.0.1:30000", "--server", "203.0.113.10:22", "--user", "root", "--key-file", "/w/ssh_x.key"),
            command.arguments,
        )
        assertEquals(emptyMap<String, String>(), command.environment)
        assertEquals(
            listOf(TunnelHelper.HelperFile("/w/ssh_x.key", "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n-----END OPENSSH PRIVATE KEY-----\n")),
            command.files,
        )
        assertFalse(command.arguments.any { it.contains("BEGIN") })

        // With both, the helper gets both, as the desktop's core does.
        val both = TunnelHelper.sshCommand(ssh { sshPrivateKey = key }, 30000, "203.0.113.10:22", "/w", "x")
        assertEquals(mapOf("V2PHER_SSH_PASSWORD" to "secret"), both.environment)
        assertEquals(1, both.files.size)
    }

    @Test
    fun theHostKeysOfAnSshServerAreGivenOneByOne() {
        val command = TunnelHelper.sshCommand(
            ssh { sshHostKey = "ssh-ed25519 AAAA1\r\n\n  SHA256:abc  " },
            30000,
            "203.0.113.10:22",
            "/w",
            "x",
        )

        assertEquals(
            listOf(
                "--listen", "127.0.0.1:30000", "--server", "203.0.113.10:22", "--user", "root",
                "--host-key", "ssh-ed25519 AAAA1", "--host-key", "SHA256:abc",
            ),
            command.arguments,
        )
    }

    @Test
    fun anSshServerThatLacksWhatItNeedsIsToldInWords() {
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.sshCommand(ssh { username = " " }, 30000, "h:22", "/w", "x") }
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.sshCommand(ssh { password = null }, 30000, "h:22", "/w", "x") }
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.sshCommand(ssh { server = "" }, 30000, ":22", "/w", "x") }
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.sshCommand(ssh { serverPort = "0" }, 30000, "h:0", "/w", "x") }
    }

    @Test
    fun aPlainSshServerIsOneHelperAndItsSocksPortIsTheOutbounds() {
        val plan = TunnelHelper.plan(ssh(), socksPort = 30000, workDir = "/w", id = "x")

        assertEquals(30000, plan.outboundPort)
        assertEquals(1, plan.commands.size)
        assertEquals(TunnelHelper.Program.SSH, plan.commands[0].program)
        assertEquals(listOf("--listen", "127.0.0.1:30000", "--server", "203.0.113.10:22", "--user", "root"), plan.commands[0].arguments)

        val ipv6 = TunnelHelper.plan(ssh { server = "2001:db8::1" }, socksPort = 30000, workDir = "/w", id = "x")
        assertEquals("[2001:db8::1]:22", ipv6.commands[0].arguments[3])
    }

    @Test
    fun dnsttIsToldItsResolverByTheKindOfIt() {
        assertEquals(
            listOf("-doh", "https://dns.google/dns-query", "-pubkey", "abcd", "t.example.com", "127.0.0.1:18000"),
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT), 18000),
        )
        assertEquals(
            listOf("-doh", "https://dns.google/dns-query", "-pubkey", "abcd", "t.example.com", "127.0.0.1:18000"),
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelResolverMode = "doh" }, 18000),
        )
        // Only the first resolver is used.
        assertEquals(
            listOf("-dot", "dns.google:853", "-pubkey", "abcd", "t.example.com", "127.0.0.1:18000"),
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelResolverMode = "dot"; tunnelResolvers = "dns.google:853\n1.1.1.1:853" }, 18000),
        )
        assertEquals(
            listOf("-udp", "8.8.8.8:53", "-pubkey", "abcd", "t.example.com", "127.0.0.1:18001"),
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelResolverMode = "UDP"; tunnelResolvers = "8.8.8.8:53" }, 18001),
        )
    }

    @Test
    fun dnsttRefusesWhatItCannotRun() {
        val missing = assertThrows(TunnelHelper.Problem::class.java) {
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelKey = " " }, 18000)
        }
        assertEquals("the tunnel domain, the server's public key and a resolver are all needed.", missing.message)
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelResolvers = null }, 18000) }
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelDomain = "" }, 18000) }
        val spaced = assertThrows(TunnelHelper.Problem::class.java) {
            TunnelHelper.dnsttArguments(tunnel(TunnelHelper.DNSTT) { tunnelKey = "ab cd" }, 18000)
        }
        assertEquals("the domain, key and resolver cannot contain spaces or quotes.", spaced.message)
    }

    @Test
    fun aTunnelThatLeadsToASocksProxyIsOneHelperAtTheProfilesOwnPort() {
        val plan = TunnelHelper.plan(tunnel(TunnelHelper.DNSTT), socksPort = 0, workDir = "/w", id = "x")

        assertEquals(18000, plan.outboundPort)
        assertEquals(1, plan.commands.size)
        assertEquals(TunnelHelper.Program.DNSTT, plan.commands[0].program)
        assertEquals(18000, plan.commands[0].listenPort)
    }

    @Test
    fun aTunnelThatLeadsToAnSshServerIsTwoHelpersInARow() {
        val profile = tunnel(TunnelHelper.DNSTT, EConfigType.SSH) {
            username = "u"
            password = "p"
        }
        val plan = TunnelHelper.plan(profile, socksPort = 30001, workDir = "/w", id = "x")

        assertEquals(30001, plan.outboundPort)
        assertEquals(listOf(TunnelHelper.Program.DNSTT, TunnelHelper.Program.SSH), plan.commands.map { it.program })
        assertEquals(18000, plan.commands[0].listenPort)
        assertEquals(
            listOf("-doh", "https://dns.google/dns-query", "-pubkey", "abcd", "t.example.com", "127.0.0.1:18000"),
            plan.commands[0].arguments,
        )
        // The SSH helper connects to the tunnel's local port, and opens the SOCKS port Xray dials.
        assertEquals(listOf("--listen", "127.0.0.1:30001", "--server", "127.0.0.1:18000", "--user", "u"), plan.commands[1].arguments)
        assertEquals(mapOf("V2PHER_SSH_PASSWORD" to "p"), plan.commands[1].environment)
        assertEquals(30001, plan.commands[1].listenPort)
    }

    @Test
    fun aTunnelWhoseLocalPortIsNoPortIsRefused() {
        val problem = assertThrows(TunnelHelper.Problem::class.java) {
            TunnelHelper.plan(tunnel(TunnelHelper.DNSTT) { serverPort = "70000" }, socksPort = 0, workDir = "/w", id = "x")
        }
        assertEquals("the local port of \"my tunnel\" is not a port number.", problem.message)
        assertThrows(TunnelHelper.Problem::class.java) {
            TunnelHelper.plan(tunnel("other"), socksPort = 0, workDir = "/w", id = "x")
        }
    }

    @Test
    fun masterDnsSettingsAreWrittenFromNothingWhenItShipsNone() {
        val profile = tunnel(TunnelHelper.MASTER_DNS) {
            tunnelDomain = "a.example.com\nb.example.com"
            tunnelKey = "k\"ey"
            tunnelMethod = "2"
        }
        val text = TunnelHelper.masterDnsConfig(profile, 18001)

        assertEquals(
            listOf(
                "DOMAINS = [\"a.example.com\", \"b.example.com\"]",
                "DATA_ENCRYPTION_METHOD = 2",
                "ENCRYPTION_KEY = \"k\\\"ey\"",
                "PROTOCOL_TYPE = \"SOCKS5\"",
                "LISTEN_IP = \"127.0.0.1\"",
                "LISTEN_PORT = 18001",
                "SOCKS5_AUTH = false",
                "LOCAL_DNS_ENABLED = false",
                "INTERACTIVE_STATS_ENABLED = false",
            ),
            text.lines().filter { it.isNotEmpty() },
        )
    }

    @Test
    fun masterDnsSettingsGoOverTheOnesItShips() {
        val base = "# shipped\nDOMAINS = [\"old\"]\n  LISTEN_PORT=1\n#LISTEN_IP = \"0.0.0.0\"\nOTHER = 5\n"
        val text = TunnelHelper.masterDnsConfig(tunnel(TunnelHelper.MASTER_DNS) { tunnelDomain = "a\$1.example.com"; tunnelKey = "k" }, 18001, base)

        assertEquals(
            listOf(
                "# shipped",
                "DOMAINS = [\"a\$1.example.com\"]",
                "LISTEN_PORT = 18001",
                "#LISTEN_IP = \"0.0.0.0\"",
                "OTHER = 5",
                // No method set means XOR, as in the editor.
                "DATA_ENCRYPTION_METHOD = 1",
                "ENCRYPTION_KEY = \"k\"",
                "PROTOCOL_TYPE = \"SOCKS5\"",
                "LISTEN_IP = \"127.0.0.1\"",
                "SOCKS5_AUTH = false",
                "LOCAL_DNS_ENABLED = false",
                "INTERACTIVE_STATS_ENABLED = false",
            ),
            text.lines().filter { it.isNotEmpty() },
        )
        assertEquals("DATA_ENCRYPTION_METHOD = 3", TunnelHelper.masterDnsConfig(tunnel(TunnelHelper.MASTER_DNS) { tunnelMethod = " 3 " }, 1).lines().first { it.startsWith("DATA") })
        assertEquals("DATA_ENCRYPTION_METHOD = 1", TunnelHelper.masterDnsConfig(tunnel(TunnelHelper.MASTER_DNS) { tunnelMethod = "x" }, 1).lines().first { it.startsWith("DATA") })
        assertThrows(TunnelHelper.Problem::class.java) { TunnelHelper.masterDnsConfig(tunnel(TunnelHelper.MASTER_DNS) { tunnelDomain = " " }, 1) }
    }

    @Test
    fun masterDnsIsGivenItsSettingsFileAndTheResolversOfTheProfileOrTheOnesItShips() {
        val own = TunnelHelper.masterDnsCommand(tunnel(TunnelHelper.MASTER_DNS) { tunnelResolvers = "8.8.8.8, 1.1.1.1:5353" }, 18000, "/w", "x", shippedResolvers = "/s/r.txt")
        assertEquals(TunnelHelper.Program.MASTER_DNS, own.program)
        assertEquals(listOf("-config", "/w/masterdns_x.toml", "-resolvers", "/w/masterdns_x_resolvers.txt"), own.arguments)
        assertEquals(listOf("/w/masterdns_x.toml", "/w/masterdns_x_resolvers.txt"), own.files.map { it.path })
        assertEquals("8.8.8.8\n1.1.1.1:5353\n", own.files[1].content)
        assertEquals(18000, own.listenPort)
        // The key is in the settings file, not among the arguments.
        assertFalse(own.arguments.any { it.contains("abcd") })
        assertTrue(own.files[0].content.contains("ENCRYPTION_KEY = \"abcd\""))

        val shipped = TunnelHelper.masterDnsCommand(tunnel(TunnelHelper.MASTER_DNS) { tunnelResolvers = null }, 18000, "/w", "x", shippedResolvers = "/s/r.txt")
        assertEquals(listOf("-config", "/w/masterdns_x.toml", "-resolvers", "/s/r.txt"), shipped.arguments)
        assertEquals(1, shipped.files.size)

        val none = TunnelHelper.masterDnsCommand(tunnel(TunnelHelper.MASTER_DNS) { tunnelResolvers = null }, 18000, "/w", "x")
        assertEquals(listOf("-config", "/w/masterdns_x.toml"), none.arguments)

        val plan = TunnelHelper.plan(tunnel(TunnelHelper.MASTER_DNS) { tunnelResolvers = null }, socksPort = 0, workDir = "/w", id = "x")
        assertEquals(18000, plan.outboundPort)
        assertEquals(listOf(TunnelHelper.Program.MASTER_DNS), plan.commands.map { it.program })
    }

    @Test
    fun theSocksPortOfAnSshHelperIsChosenOnceAndKeptUntilForgotten() {
        val allocate = TunnelHelper.allocatePort
        try {
            var next = 40000
            TunnelHelper.allocatePort = { next++ }
            TunnelHelper.forgetPorts()
            val first = ssh()
            val second = ssh { server = "203.0.113.11" }

            assertEquals(40000, TunnelHelper.socksPortOf(first))
            assertEquals(40000, TunnelHelper.socksPortOf(ssh()))
            assertEquals(40001, TunnelHelper.socksPortOf(second))
            // The name of a profile is no part of what its helper runs.
            assertEquals(40000, TunnelHelper.socksPortOf(ssh { remarks = "renamed" }))

            // A tunnel that leads to a SOCKS proxy is dialled at its own local port; one that leads to SSH at the helper's.
            assertEquals(18000, TunnelHelper.outboundPortOf(tunnel(TunnelHelper.DNSTT)))
            assertEquals(40002, TunnelHelper.outboundPortOf(tunnel(TunnelHelper.DNSTT, EConfigType.SSH) { username = "u"; password = "p" }))

            TunnelHelper.forgetPorts(keep = setOf(TunnelHelper.keyOf(first)))
            assertEquals(40000, TunnelHelper.socksPortOf(first))
            assertEquals(40003, TunnelHelper.socksPortOf(second))
        } finally {
            TunnelHelper.allocatePort = allocate
            TunnelHelper.forgetPorts()
        }
    }

    @Test
    fun profilesThatDifferInWhatTheirHelpersRunHaveKeysOfTheirOwn() {
        assertEquals(TunnelHelper.keyOf(ssh()), TunnelHelper.keyOf(ssh()))
        assertNotEquals(TunnelHelper.keyOf(ssh()), TunnelHelper.keyOf(ssh { password = "other" }))
        assertNotEquals(TunnelHelper.keyOf(ssh()), TunnelHelper.keyOf(ssh { sshHostKey = "SHA256:abc" }))
        assertNotEquals(TunnelHelper.keyOf(tunnel(TunnelHelper.DNSTT)), TunnelHelper.keyOf(tunnel(TunnelHelper.MASTER_DNS)))
        // The key is a digest: it holds no secret.
        assertFalse(TunnelHelper.keyOf(ssh()).contains("secret"))
    }

    @Test
    fun theOutboundOfAnSshProfileIsSocksToItsHelperWithoutTheSshUser() {
        val outbound = CoreOutboundBuilder.toOutboundSshHelper(ssh(), port = 30000)

        assertEquals("socks", outbound?.protocol)
        assertEquals(AppConfig.LOOPBACK, outbound?.settings?.address)
        assertEquals(30000, outbound?.settings?.port)
        assertNull(outbound?.settings?.user)
        assertNull(outbound?.settings?.pass)
    }

    @Test
    fun theProfilesOfAConfigurationThatNeedHelpersAreItsOwnItsHopsAndItsMembers() {
        fun entry(profile: ProfileItem) = ProfileEntry(profile.remarks, profile)
        val vless = ProfileItem.create(EConfigType.VLESS).apply { remarks = "vless" }
        val chain = ProfileItem.create(EConfigType.PROXYCHAIN).apply { remarks = "chain" }
        val plain = ssh()
        val dnstt = tunnel(TunnelHelper.DNSTT)
        val outbounds = listOf(
            CoreConfigContext.ResolvedOutbound(AppConfig.TAG_PROXY, entry(chain), listOf(entry(vless), entry(plain)), CoreResolvedType.PROXYCHAIN),
            CoreConfigContext.ResolvedOutbound("my tunnel", entry(dnstt), listOf(entry(dnstt)), CoreResolvedType.NORMAL),
            // The same server under another name runs on the same helper.
            CoreConfigContext.ResolvedOutbound("again", entry(ssh { remarks = "again" }), listOf(entry(ssh { remarks = "again" })), CoreResolvedType.NORMAL),
        )

        assertEquals(listOf(plain, dnstt), CoreConfigManager.tunnelProfilesOf(outbounds))
        assertEquals(
            emptyList<ProfileItem>(),
            CoreConfigManager.tunnelProfilesOf(listOf(CoreConfigContext.ResolvedOutbound(AppConfig.TAG_PROXY, entry(vless), listOf(entry(vless)), CoreResolvedType.NORMAL))),
        )
    }

    @Test
    fun aRowNamesTheTunnelAfterTheTypeOfItsProfile() {
        assertEquals("SSH", serverProtocolDescription(ssh()))
        assertEquals("SOCKS / DNSTT", serverProtocolDescription(tunnel(TunnelHelper.DNSTT)))
        assertEquals("SOCKS / MasterDNS", serverProtocolDescription(tunnel(TunnelHelper.MASTER_DNS)))
        assertEquals("SSH / DNSTT", serverProtocolDescription(tunnel(TunnelHelper.DNSTT, EConfigType.SSH)))
        assertEquals("SOCKS", serverProtocolDescription(ProfileItem.create(EConfigType.SOCKS)))
    }

    @Test
    fun whatTheUserIsToldOfAHelperThatStopped() {
        assertEquals("SSH: authentication failed", TunnelHelper.stoppedAtOnceMessage(TunnelHelper.Program.SSH, "my ssh", " authentication failed "))
        // The helper's last line starts with "error: ", which the user is not shown.
        assertEquals("SSH: authentication failed", TunnelHelper.stoppedAtOnceMessage(TunnelHelper.Program.SSH, "my ssh", "error: authentication failed"))
        assertEquals("SSH: host key refused", TunnelHelper.stoppedWhileConnectedMessage(TunnelHelper.Program.SSH, "my ssh", "error: host key refused"))
        assertEquals(
            "DNSTT: its client stopped right after starting. The Logs page has what it said; the domain, key or resolvers of \"my tunnel\" are the usual cause.",
            TunnelHelper.stoppedAtOnceMessage(TunnelHelper.Program.DNSTT, "my tunnel", "some line"),
        )
        assertEquals("MasterDNS: its client could not be started (no such file).", TunnelHelper.notStartedMessage(TunnelHelper.Program.MASTER_DNS, "no such file"))
        assertEquals(
            "The MasterDNS client is still looking for a working path; the connection will come up when it finds one.",
            TunnelHelper.stillLookingMessage(TunnelHelper.Program.MASTER_DNS),
        )
    }
}
