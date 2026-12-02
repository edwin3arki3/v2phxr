package com.v2ray.ang.dto

import com.v2ray.ang.core.AetherCore
import com.v2ray.ang.dto.entities.ProfileItem

data class ConfigResult(
    var status: Boolean,
    var guid: String? = null,
    var content: String = "",
    var errorMessage: String = "",
    /** True when [errorMessage] is a localized resource string meant for the screen. */
    var localizedError: Boolean = false,
    /** The Aether core the configuration runs on, when it has an Aether outbound; the daemon starts it. */
    var aetherCore: AetherCore? = null,
    /**
     * v2pher: the profiles of the configuration that are reached through a helper program, an SSH server or a DNS
     * tunnel, see TunnelHelper; the daemon starts their helpers.
     */
    var tunnelProfiles: List<ProfileItem> = emptyList(),
    /**
     * v2pher: true when no configuration was built because a profile of it needs a helper program, which a test from
     * the list does not start: the test then says nothing of the server, rather than that it cannot be reached.
     */
    var needsTunnelHelper: Boolean = false,
)
