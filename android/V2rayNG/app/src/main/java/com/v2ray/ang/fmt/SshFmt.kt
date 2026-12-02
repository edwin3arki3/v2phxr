package com.v2ray.ang.fmt

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.idnHost
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.Utils
import java.net.URI

/**
 * v2pher: SSH servers as links, as the desktop app's SshFmt reads and writes them: ssh://user:password@host:port#name.
 * A private key is never put in a link, and neither is the host key.
 */
object SshFmt : FmtBase() {

    const val DEFAULT_PORT = 22

    /**
     * Parses an ssh:// link into a profile; null when it names no host or no user. A link without a port means 22.
     */
    fun parse(str: String): ProfileItem? {
        val uri = URI(Utils.fixIllegalUrl(str.trim()))
        if (uri.idnHost.isEmpty()) return null

        val config = ProfileItem.create(EConfigType.SSH)
        config.remarks = Utils.decodeURIComponent(uri.rawFragment.orEmpty()).ifEmpty { "none" }
        config.server = uri.idnHost
        config.serverPort = (if (uri.port == -1) DEFAULT_PORT else uri.port).toString()

        // Split before decoding: the writer percent-encodes a ':' inside the user name or the password.
        val rawUserInfo = uri.rawUserInfo.orEmpty()
        if (rawUserInfo.contains(':')) {
            val parts = rawUserInfo.split(":", limit = 2)
            config.username = Utils.decodeURIComponent(parts[0])
            config.password = Utils.decodeURIComponent(parts[1])
        } else {
            config.username = Utils.decodeURIComponent(rawUserInfo)
        }
        if (config.username.isNullOrEmpty()) return null
        return config
    }

    /**
     * The link of [config] without its scheme, which the caller puts in front as for every other type:
     * user[:password]@host:port[#name].
     */
    fun toUri(config: ProfileItem): String {
        val user = Utils.encodeURIComponent(config.username.orEmpty())
        val userInfo = if (config.password.isNullOrEmpty()) {
            user
        } else {
            user + ":" + Utils.encodeURIComponent(config.password.orEmpty())
        }
        val remark = if (config.remarks.isNotEmpty()) "#" + Utils.encodeURIComponent(config.remarks) else ""
        val host = Utils.getIpv6Address(HttpUtil.toIdnDomain(config.server.orEmpty()))
        return "$userInfo@$host:${config.serverPort.orEmpty().ifEmpty { DEFAULT_PORT.toString() }}$remark"
    }
}
