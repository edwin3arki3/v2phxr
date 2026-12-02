package com.v2ray.ang.core

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import java.net.ServerSocket
import java.security.MessageDigest

/**
 * v2pher: what the three kinds of server the app reaches through a helper program need, worked out from the profile
 * alone: an SSH server, and the two DNS tunnels, DNSTT and MasterDNS. The desktop app's TunnelHelperManager is the
 * model: a DNS tunnel is a program of its own that opens a port on this device, and the profile that uses one is an
 * ordinary SOCKS or SSH server at that port. Xray does not speak SSH, so here an SSH server goes through a helper as
 * well, which opens a SOCKS port; the outbound Xray gets for any of them is a SOCKS one on the loopback address.
 *
 * Plain functions without Android in them, so that they are tested on the JVM. [TunnelHelperManager] runs what they
 * describe.
 */
object TunnelHelper {
    const val MASTER_DNS = "masterdns"
    const val DNSTT = "dnstt"

    /** What the "add a server" menu passes for a new tunnel, beside the values of EConfigType for the other types. */
    const val CREATE_DNSTT = 5011
    const val CREATE_MASTER_DNS = 5012

    const val LOOPBACK = "127.0.0.1"

    const val ENV_SSH_PASSWORD = "V2PHER_SSH_PASSWORD"
    const val ENV_SSH_KEY_PASSPHRASE = "V2PHER_SSH_KEY_PASSPHRASE"

    /** MasterDNS's DATA_ENCRYPTION_METHOD values, as its settings file lists them; the index is the value. */
    val MASTER_DNS_METHODS = listOf(
        "0  None",
        "1  XOR",
        "2  ChaCha20",
        "3  AES-128-GCM",
        "4  AES-192-GCM",
        "5  AES-256-GCM",
    )

    /** The helper programs, by the names their files have in the app's native library folder. */
    enum class Program(val file: String, val label: String) {
        SSH("libv2pherssh.so", "SSH"),
        DNSTT("libdnstt-client.so", "DNSTT"),
        MASTER_DNS("libmasterdns-client.so", "MasterDNS"),
    }

    /** A file a helper reads, written before it starts and deleted when it stops. */
    data class HelperFile(val path: String, val content: String)

    /**
     * One helper to run: its [program], its [arguments], what goes into its [environment] (secrets go there or into
     * [files], never among the arguments), the loopback port it listens on, and the files it reads.
     */
    data class Command(
        val program: Program,
        val arguments: List<String>,
        val listenPort: Int,
        val environment: Map<String, String> = emptyMap(),
        val files: List<HelperFile> = emptyList(),
    )

    /** The helpers of one profile, in the order they start, and the loopback port Xray's SOCKS outbound dials. */
    data class Plan(val commands: List<Command>, val outboundPort: Int)

    /** What is wrong with a profile, in words for the main screen, after the kind's name. */
    class Problem(message: String) : IllegalArgumentException(message)

    fun isTunnel(profile: ProfileItem?): Boolean = !profile?.tunnelKind.isNullOrBlank()

    fun isSsh(profile: ProfileItem?): Boolean = profile?.configType == EConfigType.SSH

    /** Whether [profile] is reached through a helper program: an SSH server, or anything behind a DNS tunnel. */
    fun needsHelper(profile: ProfileItem?): Boolean = isTunnel(profile) || isSsh(profile)

    /** Whether Xray reaches [profile] on a SOCKS port the SSH helper opens, which is chosen as the session starts. */
    fun usesSshHelper(profile: ProfileItem?): Boolean = isSsh(profile)

    fun nameOf(kind: String?): String = when (kind?.trim()?.lowercase()) {
        MASTER_DNS -> "MasterDNS"
        DNSTT -> "DNSTT"
        else -> "DNS tunnel"
    }

    /** The name the profile's kind goes by: of its tunnel when it has one, else SSH; null when it needs no helper. */
    fun kindNameOf(profile: ProfileItem?): String? = when {
        isTunnel(profile) -> nameOf(profile?.tunnelKind)
        isSsh(profile) -> "SSH"
        else -> null
    }

    /** The program of the tunnel [kind]; null for a kind this app does not know. */
    fun tunnelProgram(kind: String?): Program? = when (kind?.trim()?.lowercase()) {
        MASTER_DNS -> Program.MASTER_DNS
        DNSTT -> Program.DNSTT
        else -> null
    }

    /** The programs [profile] needs, in the order they start. */
    fun programsOf(profile: ProfileItem): List<Program> = buildList {
        if (isTunnel(profile)) tunnelProgram(profile.tunnelKind)?.let { add(it) }
        if (isSsh(profile)) add(Program.SSH)
    }

    /** A list typed one per line, or with commas or spaces between; a line that starts with # is left out. */
    fun splitList(text: String?): List<String> =
        (text ?: "")
            .split('\r', '\n', ',', ';', ' ', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('#') }
            .distinct()

    /** The host keys of an SSH profile, one per line as the desktop reads them. */
    fun hostKeys(text: String?): List<String> =
        (text ?: "")
            .split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun portOf(text: String?): Int? = text?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }

    /**
     * What tells the helpers of one profile from those of another: every field that goes into what they run. Two
     * profiles alike in all of them share their helpers. A digest, as the fields hold secrets.
     */
    fun keyOf(profile: ProfileItem): String {
        val fields = listOf(
            profile.configType.name,
            profile.server,
            profile.serverPort,
            profile.username,
            profile.password,
            profile.sshPrivateKey,
            profile.sshHostKey,
            profile.tunnelKind,
            profile.tunnelDomain,
            profile.tunnelKey,
            profile.tunnelMethod,
            profile.tunnelResolvers,
            profile.tunnelResolverMode,
        )
        val digest = MessageDigest.getInstance("SHA-256")
        fields.forEach { field ->
            digest.update((field ?: "\u0001").toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(16)
    }

    // region the SOCKS ports of the SSH helpers

    /** Finds a free loopback port; a test puts its own in. */
    @Volatile
    internal var allocatePort: () -> Int = { ServerSocket(0).use { it.localPort } }

    private val socksPorts = HashMap<String, Int>()

    /**
     * The loopback port the SSH helper of [profile] opens its SOCKS proxy on: a free one, chosen when first asked
     * for and kept until [forgetPorts], so that the configuration Xray gets and the helper started for it agree.
     */
    fun socksPortOf(profile: ProfileItem): Int = synchronized(socksPorts) {
        socksPorts.getOrPut(keyOf(profile)) { allocatePort() }
    }

    /** Forgets the ports chosen, but for those of [keep], the keys of the profiles whose helpers stay. */
    fun forgetPorts(keep: Set<String> = emptySet()) = synchronized(socksPorts) {
        socksPorts.keys.retainAll(keep)
    }

    /** The loopback port Xray's SOCKS outbound for [profile] dials. */
    fun outboundPortOf(profile: ProfileItem): Int? =
        if (usesSshHelper(profile)) socksPortOf(profile) else portOf(profile.serverPort)

    // endregion

    // region what to run

    /**
     * The helpers of [profile] and the port its outbound dials. [socksPort] is the port the SSH helper listens on,
     * when the profile is an SSH server; [workDir] is where the files of the helpers go, named with [id];
     * [masterDnsBase] is the settings file MasterDNS ships, the base of the one written here, and
     * [shippedResolvers] the path of the resolver list it ships, used when the profile names none.
     *
     * @throws Problem with what is wrong with the profile.
     */
    fun plan(
        profile: ProfileItem,
        socksPort: Int,
        workDir: String,
        id: String,
        masterDnsBase: String = "",
        shippedResolvers: String? = null,
    ): Plan {
        val commands = mutableListOf<Command>()
        var sshTarget = "${hostOf(profile.server.orEmpty().trim())}:${profile.serverPort.orEmpty().trim()}"

        if (isTunnel(profile)) {
            val port = portOf(profile.serverPort)
                ?: throw Problem("the local port of \"${profile.remarks}\" is not a port number.")
            commands += when (tunnelProgram(profile.tunnelKind)) {
                Program.MASTER_DNS -> masterDnsCommand(profile, port, workDir, id, masterDnsBase, shippedResolvers)
                Program.DNSTT -> Command(Program.DNSTT, dnsttArguments(profile, port), port)
                else -> throw Problem("\"${profile.tunnelKind}\" is not a kind of tunnel this version knows.")
            }
            if (!isSsh(profile)) return Plan(commands, port)
            sshTarget = "$LOOPBACK:$port"
        }

        if (!isSsh(profile)) throw Problem("\"${profile.remarks}\" needs no helper program.")
        commands += sshCommand(profile, socksPort, sshTarget, workDir, id)
        return Plan(commands, socksPort)
    }

    /**
     * libv2pherssh.so --listen 127.0.0.1:PORT --server HOST:PORT --user NAME [--key-file PATH] [--host-key KEY]...
     * The password goes into the environment, the private key into a file.
     */
    fun sshCommand(profile: ProfileItem, socksPort: Int, server: String, workDir: String, id: String): Command {
        val user = profile.username.orEmpty().trim()
        val password = profile.password.orEmpty()
        val key = profile.sshPrivateKey.orEmpty().trim()
        if (!isTunnel(profile)) {
            if (profile.server.isNullOrBlank()) throw Problem("the server's address is missing.")
            if (portOf(profile.serverPort) == null) throw Problem("the port of \"${profile.remarks}\" is not a port number.")
        }
        if (user.isEmpty()) throw Problem("the SSH user name is missing.")
        if (password.isEmpty() && key.isEmpty()) throw Problem("it needs the SSH password, or a private key.")

        val arguments = mutableListOf("--listen", "$LOOPBACK:$socksPort", "--server", server, "--user", user)
        val files = mutableListOf<HelperFile>()
        if (key.isNotEmpty()) {
            val keyFile = "$workDir/ssh_$id.key"
            // A key pasted from a Windows file keeps its line ends otherwise, which a key parser may refuse.
            files += HelperFile(keyFile, key.replace("\r\n", "\n").replace('\r', '\n') + "\n")
            arguments += listOf("--key-file", keyFile)
        }
        hostKeys(profile.sshHostKey).forEach { arguments += listOf("--host-key", it) }
        val environment = if (password.isNotEmpty()) mapOf(ENV_SSH_PASSWORD to password) else emptyMap()
        return Command(Program.SSH, arguments, socksPort, environment, files)
    }

    /** dnstt-client [-doh URL | -dot ADDRESS | -udp ADDRESS] -pubkey KEY DOMAIN 127.0.0.1:PORT */
    fun dnsttArguments(profile: ProfileItem, port: Int): List<String> {
        val domain = profile.tunnelDomain.orEmpty().trim()
        val key = profile.tunnelKey.orEmpty().trim()
        val resolver = splitList(profile.tunnelResolvers).firstOrNull().orEmpty()
        if (domain.isEmpty() || key.isEmpty() || resolver.isEmpty()) {
            throw Problem("the tunnel domain, the server's public key and a resolver are all needed.")
        }
        for (value in listOf(domain, key, resolver)) {
            if (value.any { it.isWhitespace() || it == '"' }) {
                throw Problem("the domain, key and resolver cannot contain spaces or quotes.")
            }
        }
        val how = when (profile.tunnelResolverMode.orEmpty().lowercase()) {
            "dot" -> "-dot"
            "udp" -> "-udp"
            else -> "-doh"
        }
        return listOf(how, resolver, "-pubkey", key, domain, "$LOOPBACK:$port")
    }

    /**
     * MasterDNS reads a settings file: [base], the one it ships, with the lines of this profile (domain, key, where to
     * listen) put over it. -config FILE [-resolvers FILE]: the profile's own resolvers, else [shippedResolvers].
     */
    fun masterDnsCommand(
        profile: ProfileItem,
        port: Int,
        workDir: String,
        id: String,
        base: String = "",
        shippedResolvers: String? = null,
    ): Command {
        val configFile = "$workDir/masterdns_$id.toml"
        val files = mutableListOf(HelperFile(configFile, masterDnsConfig(profile, port, base)))
        val resolvers = splitList(profile.tunnelResolvers)
        val resolversFile = if (resolvers.isNotEmpty()) {
            "$workDir/masterdns_${id}_resolvers.txt".also { files += HelperFile(it, resolvers.joinToString("\n", postfix = "\n")) }
        } else {
            shippedResolvers
        }
        val arguments = if (resolversFile == null) {
            listOf("-config", configFile)
        } else {
            listOf("-config", configFile, "-resolvers", resolversFile)
        }
        return Command(Program.MASTER_DNS, arguments, port, files = files)
    }

    /** The settings file of the MasterDNS client for [profile], listening on [port]; see [masterDnsCommand]. */
    fun masterDnsConfig(profile: ProfileItem, port: Int, base: String = ""): String {
        val domains = splitList(profile.tunnelDomain)
        if (domains.isEmpty()) throw Problem("no tunnel domain is set.")
        val method = profile.tunnelMethod?.trim()?.toIntOrNull() ?: 1
        var text = base
        text = setTomlLine(text, "DOMAINS", "[" + domains.joinToString(", ") { tomlString(it) } + "]")
        text = setTomlLine(text, "DATA_ENCRYPTION_METHOD", method.toString())
        text = setTomlLine(text, "ENCRYPTION_KEY", tomlString(profile.tunnelKey.orEmpty().trim()))
        text = setTomlLine(text, "PROTOCOL_TYPE", tomlString("SOCKS5"))
        text = setTomlLine(text, "LISTEN_IP", tomlString(LOOPBACK))
        text = setTomlLine(text, "LISTEN_PORT", port.toString())
        text = setTomlLine(text, "SOCKS5_AUTH", "false")
        text = setTomlLine(text, "LOCAL_DNS_ENABLED", "false")
        text = setTomlLine(text, "INTERACTIVE_STATS_ENABLED", "false")
        return text
    }

    internal fun tomlString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    /** Sets the line of [key] in [text] to [value]: over the first line that sets it, or at the end. */
    internal fun setTomlLine(text: String, key: String, value: String): String {
        val line = "$key = $value"
        val pattern = Regex("^[ \\t]*" + Regex.escape(key) + "[ \\t]*=.*$", RegexOption.MULTILINE)
        val found = pattern.find(text)
        if (found != null) {
            // By its place, so that a "$" in a key or domain is not read as a group of the pattern
            return text.substring(0, found.range.first) + line + text.substring(found.range.last + 1)
        }
        return text.trimEnd() + "\n" + line + "\n"
    }

    /** An IPv6 address in the brackets host:port needs. */
    internal fun hostOf(address: String): String =
        if (address.contains(':') && !address.startsWith("[")) "[$address]" else address

    // endregion

    // region what the user is told

    fun unavailableMessage(program: Program): String =
        "${program.label} is not available in this version of v2pher for Android"

    /** The last line of the SSH helper as the user is shown it: it starts with "error: ", which is left out. */
    internal fun lastWords(lastLine: String?): String =
        lastLine.orEmpty().trim().removePrefix("error:").trim()

    fun stoppedAtOnceMessage(program: Program, remarks: String, lastLine: String?): String = when {
        // The SSH helper ends with a line that says why: a wrong password, a host key that changed.
        program == Program.SSH && lastWords(lastLine).isNotEmpty() -> "SSH: ${lastWords(lastLine)}"
        program == Program.SSH -> "SSH: its helper stopped right after starting. The Logs page has what it said; the address, user name or password of \"$remarks\" are the usual cause."
        else -> "${program.label}: its client stopped right after starting. The Logs page has what it said; the domain, key or resolvers of \"$remarks\" are the usual cause."
    }

    fun notStartedMessage(program: Program, reason: String?): String =
        "${program.label}: its client could not be started (${reason.orEmpty()})."

    fun stillLookingMessage(program: Program): String =
        "The ${program.label} client is still looking for a working path; the connection will come up when it finds one."

    fun stoppedWhileConnectedMessage(program: Program, remarks: String, lastLine: String?): String =
        if (lastWords(lastLine).isNotEmpty()) {
            "${program.label}: ${lastWords(lastLine)}"
        } else {
            "${program.label}: the helper of \"$remarks\" stopped. The Logs page has what it said."
        }

    /** MasterDNS cannot run without a list of resolvers: the profile's own, or the one the app ships. */
    const val NO_RESOLVERS = "MasterDNS: no resolvers are set for it, and this version of v2pher ships no list. Enter resolvers in the server's settings."

    /** What a test of a server says in the log where it does not run the helpers such a server needs. */
    const val NOT_TESTED = "A server that goes through SSH or a DNS tunnel is tested once connected, not from the list."

    // endregion
}
