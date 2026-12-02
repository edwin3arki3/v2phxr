package com.v2ray.ang.ui.mobile.server

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import com.v2ray.ang.core.TunnelHelper
import com.v2ray.ang.core.TunnelHelperManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherFormNote
import java.net.InetAddress
import java.net.ServerSocket

/**
 * v2pher: the editor of the three kinds of server v2pher adds: an SSH server, a MasterDNS tunnel and a DNSTT tunnel,
 * as the desktop app's QuickServerWindow is. One page; the kind decides which fields show and what they are called.
 * A DNS tunnel is a program that opens a local port; its profile is a SOCKS or an SSH server at that port, with the
 * tunnel's settings kept beside it, see [TunnelHelper].
 */
class ServerQuickActivity : BaseServerActivity() {

    /** What a new profile is made as until it is saved; a tunnel that leads to a SOCKS proxy is saved as a SOCKS one. */
    override val serverConfigType: EConfigType = EConfigType.SSH

    @Composable
    override fun EditorContent() {
        val initial = initialConfig
        val isNew = editGuid.isEmpty()
        val kind = remember {
            QuickServerForm.kindOf(initial, if (isNew) intent.getStringExtra(EXTRA_KIND) else null)
        }
        val tunnel = kind != QuickServerForm.KIND_SSH
        val master = kind == TunnelHelper.MASTER_DNS
        val dnstt = kind == TunnelHelper.DNSTT

        var remarks by rememberSaveable { mutableStateOf(initial.remarks) }
        var address by rememberSaveable { mutableStateOf(if (tunnel) "" else initial.server.orEmpty()) }
        var port by rememberSaveable { mutableStateOf(if (tunnel) "" else initial.serverPort.orEmpty().ifEmpty { "22" }) }
        var username by rememberSaveable { mutableStateOf(initial.username.orEmpty()) }
        var password by rememberSaveable { mutableStateOf(initial.password.orEmpty()) }
        var privateKey by rememberSaveable { mutableStateOf(initial.sshPrivateKey.orEmpty()) }
        var hostKey by rememberSaveable { mutableStateOf(initial.sshHostKey.orEmpty()) }
        var domain by rememberSaveable { mutableStateOf(initial.tunnelDomain.orEmpty()) }
        var key by rememberSaveable { mutableStateOf(initial.tunnelKey.orEmpty()) }
        var method by rememberSaveable { mutableStateOf(initial.tunnelMethod ?: "1") }
        var resolvers by rememberSaveable { mutableStateOf(initial.tunnelResolvers.orEmpty()) }
        var resolverMode by rememberSaveable { mutableStateOf(initial.tunnelResolverMode.orEmpty().ifEmpty { "doh" }) }
        var inner by rememberSaveable {
            mutableStateOf(if (!isNew && tunnel && initial.configType == EConfigType.SSH) "ssh" else "socks")
        }
        var localPort by rememberSaveable {
            mutableStateOf(
                when {
                    !tunnel -> ""
                    !isNew && TunnelHelper.portOf(initial.serverPort) != null -> initial.serverPort.orEmpty()
                    else -> freePort().toString()
                }
            )
        }
        var error by rememberSaveable { mutableStateOf("") }

        val showSsh = !tunnel || (dnstt && inner == "ssh")
        val verb = if (isNew) "New" else "Edit"
        // Said now if a program did not come with this build of the app, rather than at connect.
        val missing = remember(kind, inner) {
            val programs = buildList {
                if (tunnel) TunnelHelper.tunnelProgram(kind)?.let { add(it) }
                if (showSsh) add(TunnelHelper.Program.SSH)
            }
            programs.firstOrNull { !TunnelHelperManager.isSupported(this@ServerQuickActivity, it) }
        }

        fun save() {
            val form = QuickServerForm(
                kind = kind,
                remarks = remarks,
                address = address,
                port = port,
                username = username,
                password = password,
                privateKey = privateKey,
                hostKey = hostKey,
                domain = domain,
                key = key,
                method = method,
                resolvers = resolvers,
                resolverMode = resolverMode,
                inner = inner,
                localPort = localPort,
            )
            error = form.check()
            if (error.isNotEmpty()) {
                viewModel.toast(error)
                return
            }
            viewModel.saveServer(form.toProfile(initial))
        }

        ServerEditorScaffold(
            title = when {
                master -> "MASTERDNS, A DNS TUNNEL"
                dnstt -> "DNSTT, A DNS TUNNEL"
                else -> "SSH"
            },
            onSaveClick = { save() },
            headline = when {
                master -> "$verb MasterDNS tunnel"
                dnstt -> "$verb DNSTT tunnel"
                else -> "$verb SSH server"
            },
            lead = when {
                master -> "Traffic travels inside DNS queries to a MasterDNS server. Slow, but it works where only DNS gets out. Usable alone or as a hop of a proxy chain."
                dnstt -> "Traffic travels inside DNS queries to a DNSTT server. Slow, but it works where only DNS gets out. Usable alone or as a hop of a proxy chain."
                else -> "Traffic goes through an SSH connection to your server. An SSH connection carries TCP only."
            }
        ) {
            if (missing != null) {
                V2pherFormNote(
                    text = TunnelHelper.unavailableMessage(missing) + ". The server can be saved, but it will not connect.",
                    color = V2pher.Yellow
                )
            }
            if (error.isNotEmpty()) {
                V2pherFormNote(text = error, color = V2pher.Red)
            }

            FormTextField(
                label = "Name",
                value = remarks,
                onValueChange = { remarks = it },
                placeholder = "What to call this server"
            )

            if (tunnel) {
                FormTextField(
                    label = "Tunnel domain",
                    value = domain,
                    onValueChange = { domain = it },
                    placeholder = "t.example.com",
                    supportingText = "The domain whose DNS queries reach your server."
                )
                FormTextField(
                    label = if (master) "Encryption key" else "Server's public key",
                    value = key,
                    onValueChange = { key = it },
                    supportingText = if (master) {
                        "The key the server was set up with (ENCRYPTION_KEY in its settings)."
                    } else {
                        "The contents of the server's server.pub file: 64 letters and digits."
                    }
                )
                if (master) {
                    val methods = TunnelHelper.MASTER_DNS_METHODS
                    FormDropdownField(
                        label = "Encryption method",
                        value = methods.getOrElse(method.trim().toIntOrNull() ?: 1) { methods[1] },
                        options = methods,
                        onValueChange = { chosen -> method = methods.indexOf(chosen).coerceAtLeast(0).toString() },
                        supportingText = "The same method the server was set up with (DATA_ENCRYPTION_METHOD in its settings)."
                    )
                }
                if (dnstt) {
                    FormDropdownField(
                        label = "How to reach the resolver",
                        value = QuickServerForm.MODES.firstOrNull { it.first == resolverMode }?.second ?: QuickServerForm.MODES[0].second,
                        options = QuickServerForm.MODES.map { it.second },
                        onValueChange = { chosen ->
                            resolverMode = QuickServerForm.MODES.firstOrNull { it.second == chosen }?.first ?: "doh"
                        }
                    )
                }
                FormTextField(
                    label = if (master) "Resolvers (optional)" else "Resolver",
                    value = resolvers,
                    onValueChange = { resolvers = it },
                    supportingText = when {
                        master -> "DNS resolvers to send the queries through, one per line, for example 8.8.8.8 or 1.1.1.1:5353. Leave it empty to use the list that ships with the client."
                        resolverMode == "dot" -> "A DNS-over-TLS resolver, as host:port. Example: dns.google:853"
                        resolverMode == "udp" -> "A plain DNS resolver, as address:port. Example: 8.8.8.8:53. Plain UDP is the easiest for a network to spot."
                        else -> "A DNS-over-HTTPS resolver, as a web address. Example: https://dns.google/dns-query"
                    }
                )
                if (dnstt) {
                    FormDropdownField(
                        label = "What the tunnel leads to on the server",
                        value = QuickServerForm.INNERS.firstOrNull { it.first == inner }?.second ?: QuickServerForm.INNERS[0].second,
                        options = QuickServerForm.INNERS.map { it.second },
                        onValueChange = { chosen ->
                            inner = QuickServerForm.INNERS.firstOrNull { it.second == chosen }?.first ?: "socks"
                        },
                        supportingText = "A DNSTT server forwards the tunnel to one program. Choose the one yours forwards to. Through an SSH server only TCP is carried."
                    )
                }
                FormTextField(
                    label = "Local port",
                    value = localPort,
                    onValueChange = { localPort = it },
                    keyboardType = KeyboardType.Number,
                    supportingText = "The port on this device the tunnel opens. v2pher connects to it; a free one was chosen for you."
                )
            } else {
                FormTextField(
                    label = "Address",
                    value = address,
                    onValueChange = { address = it },
                    placeholder = "203.0.113.10 or ssh.example.com"
                )
                FormTextField(
                    label = "Port",
                    value = port,
                    onValueChange = { port = it },
                    keyboardType = KeyboardType.Number
                )
            }

            if (showSsh) {
                FormTextField(
                    label = "User name",
                    value = username,
                    onValueChange = { username = it }
                )
                FormTextField(
                    label = "Password",
                    value = password,
                    onValueChange = { password = it },
                    keyboardType = KeyboardType.Password
                )
                FormTextField(
                    label = "Private key (instead of a password)",
                    value = privateKey,
                    onValueChange = { privateKey = it },
                    placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----",
                    maxLines = 6
                )
                FormTextField(
                    label = "Server's host key (optional)",
                    value = hostKey,
                    onValueChange = { hostKey = it },
                    placeholder = "ssh-ed25519 AAAA...",
                    supportingText = "When set, v2pher connects only if the server shows this key. Leave it empty to accept the server's key as it is."
                )
            }
        }
    }

    /** A free port from 18000 up, as the desktop offers one for a new tunnel; 18000 when none is found. */
    private fun freePort(): Int {
        for (candidate in 18000..18200) {
            try {
                ServerSocket(candidate, 1, InetAddress.getByName(TunnelHelper.LOOPBACK)).use { }
                return candidate
            } catch (_: Exception) {
                // taken; the next one
            }
        }
        return 18000
    }

    companion object {
        /** For a new profile: "masterdns" or "dnstt"; absent for an SSH server. */
        const val EXTRA_KIND = "tunnelKind"
    }
}

/**
 * v2pher: what the editor of an SSH server or a DNS tunnel holds, with the checks and the profile it makes, as the
 * desktop app's QuickServerViewModel has them. No Android in it, so that it is tested on the JVM.
 */
internal data class QuickServerForm(
    /** "ssh", "masterdns" or "dnstt". */
    val kind: String,
    val remarks: String = "",
    val address: String = "",
    val port: String = "",
    val username: String = "",
    val password: String = "",
    val privateKey: String = "",
    val hostKey: String = "",
    val domain: String = "",
    val key: String = "",
    val method: String = "1",
    val resolvers: String = "",
    val resolverMode: String = "doh",
    /** What a DNSTT tunnel leads to: "socks" or "ssh". */
    val inner: String = "socks",
    val localPort: String = "",
) {
    private val tunnel: Boolean get() = kind != KIND_SSH
    private val ssh: Boolean get() = !tunnel || inner == "ssh"

    /** What is wrong with the fields, in words; empty when nothing is. */
    fun check(): String {
        if (remarks.trim().isEmpty()) return "Give the server a name."
        if (!tunnel) {
            if (address.trim().isEmpty()) return "Enter the server's address."
            if (TunnelHelper.portOf(port) == null) return "The port must be a number from 1 to 65535. SSH usually listens on 22."
        } else {
            if (domain.trim().isEmpty()) return "Enter the tunnel domain: the domain the server answers DNS queries for."
            if (TunnelHelper.portOf(localPort) == null) return "The local port must be a number from 1 to 65535."
            if (kind == TunnelHelper.DNSTT) {
                if (key.trim().isEmpty()) return "Enter the server's public key (the text in its server.pub file)."
                if (TunnelHelper.splitList(resolvers).isEmpty()) {
                    return if (resolverMode == "doh") {
                        "Enter a DNS-over-HTTPS resolver, for example https://dns.google/dns-query."
                    } else {
                        "Enter a resolver, for example 8.8.8.8:53 for UDP or dns.google:853 for DNS over TLS."
                    }
                }
            } else if (key.trim().isEmpty()) {
                return "Enter the encryption key the MasterDNS server was set up with."
            }
        }
        if (ssh && username.trim().isEmpty()) return "Enter the SSH user name."
        if (ssh && password.isEmpty() && privateKey.trim().isEmpty()) return "Enter the SSH password, or paste a private key."
        return ""
    }

    /**
     * The profile these fields make of [initial], whose other fields stay. Call it once [check] finds nothing wrong.
     * An SSH server, and a tunnel that leads to one, is an SSH profile; a tunnel that leads to a SOCKS proxy is a SOCKS
     * profile at the tunnel's local port, without a user name.
     */
    fun toProfile(initial: ProfileItem): ProfileItem = initial.copy(
        configType = if (ssh) EConfigType.SSH else EConfigType.SOCKS,
        remarks = remarks.trim(),
        server = if (tunnel) TunnelHelper.LOOPBACK else address.trim(),
        serverPort = (TunnelHelper.portOf(if (tunnel) localPort else port) ?: 0).toString(),
        username = if (ssh) username.trim() else null,
        password = if (ssh) password else null,
        sshPrivateKey = if (ssh) privateKey.trim().ifEmpty { null } else null,
        sshHostKey = if (ssh) hostKey.trim().ifEmpty { null } else null,
        tunnelKind = if (tunnel) kind else null,
        tunnelDomain = if (tunnel) domain.trim().ifEmpty { null } else null,
        tunnelKey = if (tunnel) key.trim().ifEmpty { null } else null,
        tunnelMethod = if (kind == TunnelHelper.MASTER_DNS) method.trim().ifEmpty { null } else null,
        tunnelResolvers = if (tunnel) resolvers.trim().ifEmpty { null } else null,
        tunnelResolverMode = if (kind == TunnelHelper.DNSTT) resolverMode else null,
    )

    companion object {
        const val KIND_SSH = "ssh"

        /** How a DNSTT client reaches its resolver, as the profile stores it and as the editor names it. */
        val MODES = listOf("doh" to "DNS over HTTPS", "dot" to "DNS over TLS", "udp" to "Plain UDP")

        /** What a DNSTT tunnel leads to, as the editor names it. */
        val INNERS = listOf("socks" to "A SOCKS5 proxy", "ssh" to "An SSH server")

        /** The kind the editor opens on: [asked] for a new profile, else the tunnel of [profile], else SSH. */
        fun kindOf(profile: ProfileItem, asked: String?): String = when {
            !asked.isNullOrBlank() -> asked
            !profile.tunnelKind.isNullOrBlank() -> profile.tunnelKind.orEmpty()
            else -> KIND_SSH
        }
    }
}
