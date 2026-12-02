package com.v2ray.ang.ui.mobile.main.component

import com.v2ray.ang.handler.SiteCheck

/*
 * v2pher: the words on a server's card, which are the desktop app's (ServerCard.cs). Plain functions without
 * Android in them, so that they are tested on the JVM.
 */

/** How a server's state is coloured: fit, fit but slow, not reachable, or nothing known. */
internal enum class ServerCardTone { Good, Slow, Bad, Idle }

/** The line that says whether a server is fit to connect through: [lead], then the delay it names in [number]. */
internal data class ServerCardStatus(val lead: String, val number: String, val tone: ServerCardTone) {
    val text: String
        get() = lead + number
}

/** A server that answers the ordinary test slower than this is slow. */
internal const val SERVER_SLOW_MILLIS = 800L

/** The dot between the parts of a card's detail line. */
private const val META_SEPARATOR = "  ·  "

/**
 * What the card says of its server's state. Without a site, what the last test found, [testDelayMillis]: above
 * zero the delay, below zero no answer, zero not tested. While the site [siteHost] is checked, whether the server
 * opens it: [siteDelayMillis] is its answer, null when it has none, and [siteRunning] says whether the check goes on.
 */
internal fun serverCardStatus(
    testDelayMillis: Long,
    siteHost: String? = null,
    siteDelayMillis: Long? = null,
    siteRunning: Boolean = false,
): ServerCardStatus {
    if (siteHost != null) {
        val tone = when {
            siteDelayMillis == null -> ServerCardTone.Idle
            siteDelayMillis > SiteCheck.SLOW_MILLIS -> ServerCardTone.Slow
            siteDelayMillis > 0L -> ServerCardTone.Good
            else -> ServerCardTone.Bad
        }
        return ServerCardStatus(
            lead = SiteCheck.statusLead(siteHost, siteDelayMillis, siteRunning),
            number = SiteCheck.statusNumber(siteDelayMillis),
            tone = tone,
        )
    }
    return when {
        testDelayMillis > SERVER_SLOW_MILLIS -> ServerCardStatus("Slow: answered in ", "$testDelayMillis ms", ServerCardTone.Slow)
        testDelayMillis > 0L -> ServerCardStatus("Ready: answered in ", "$testDelayMillis ms", ServerCardTone.Good)
        testDelayMillis < 0L -> ServerCardStatus("Not reachable in the last test", "", ServerCardTone.Bad)
        else -> ServerCardStatus("Not tested yet", "", ServerCardTone.Idle)
    }
}

/**
 * What the server is, in one line: the parts of [typeDescription], the protocol and how it travels, and [where] it
 * goes to, with a dot between them.
 */
internal fun serverMetaLine(typeDescription: String, where: String): String =
    (typeDescription.split(" / ") + where)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(META_SEPARATOR)

/** How long the server was connected through, of [seconds]: "Not used yet", "12 min", "3 h 5 min". */
internal fun serverTimeText(seconds: Long): String {
    if (seconds < 60) return "Not used yet"
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return if (hours > 0) "$hours h $minutes min" else "$minutes min"
}

/** The two letters of the country whose flag [flag] is; "" when it is no flag. */
internal fun flagCountryCode(flag: String): String {
    if (flag.codePointCount(0, flag.length) != 2) return ""
    val first = flag.codePointAt(0) - 0x1F1E6
    val second = flag.codePointAt(flag.offsetByCodePoints(0, 1)) - 0x1F1E6
    if (first !in 0..25 || second !in 0..25) return ""
    return buildString {
        append('A' + first)
        append('A' + second)
    }
}
