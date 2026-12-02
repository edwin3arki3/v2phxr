package com.v2ray.ang.dto

import java.io.Serializable

data class TestServiceMessage(
    val key: Int,
    val subscriptionId: String = "",
    val serverGuids: List<String> = emptyList(),
    val onlyTcp: Boolean = false,
    // v2pher: the address a site check asks the servers to open. Empty for the ordinary delay test, which
    // uses the delay-test address of the settings and stores what it finds; a site check stores nothing.
    val testUrl: String = ""
) : Serializable

