package com.v2ray.ang.handler

import java.net.URI

/** v2pher: the address of a site check as typed, made into one to ask for; [error] is empty when it is one. */
data class SiteAddress(
    val url: String = "",
    val host: String = "",
    val error: String = "",
) {
    val isValid: Boolean
        get() = error.isEmpty()
}

/**
 * v2pher: what the servers asked made of a site, counted: of [total], [open] opened it and [closed] did not; the
 * rest have not answered. [fastestGuid] names the server it answered through soonest, in [fastestMillis]; null
 * when none opened it.
 */
data class SiteTally(
    val total: Int = 0,
    val open: Int = 0,
    val closed: Int = 0,
    val fastestGuid: String? = null,
    val fastestMillis: Long = 0L,
) {
    val waiting: Int
        get() = total - open - closed
}

/**
 * v2pher: "Check a site", the parts that need no Android: the address the user typed, the order of the servers
 * while a site is checked, and the words that say what came of it, which are the desktop app's. Plain functions, so
 * that they are tested on the JVM.
 *
 * A server's answer is the delay the test measured through it: above zero, the site answered in that many
 * milliseconds; zero or below, it did not; no answer yet, the server is still being asked.
 */
object SiteCheck {
    const val MESSAGE_EMPTY = "Type the site's address, for example reddit.com."
    const val MESSAGE_INVALID = "That is not a site address. Try something like reddit.com."
    const val MESSAGE_IDLE =
        "Every server in this group is asked to open the site. The ones that can are listed first, fastest on top."

    /** A site that answers slower than this through a server opens, but slowly. */
    const val SLOW_MILLIS = 1500L

    // A name of labels with a dot between them, as "youtube.com" or "1.1.1.1"
    private val hostName = Regex("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)+$")

    /**
     * The address to ask for, from what the user typed: "example.com", "example.com/path", "http://..." and
     * "https://..." are taken, and an address without a scheme is asked for over https.
     */
    fun normalise(input: String?): SiteAddress {
        val text = input.orEmpty().trim()
        if (text.isEmpty()) return SiteAddress(error = MESSAGE_EMPTY)
        if (text.any { it.isWhitespace() }) return SiteAddress(error = MESSAGE_INVALID)

        val full = if (text.contains("://")) text else "https://$text"
        val uri = try {
            URI(full)
        } catch (_: Exception) {
            return SiteAddress(error = MESSAGE_INVALID)
        }
        val scheme = uri.scheme.orEmpty().lowercase()
        if (scheme != "http" && scheme != "https") return SiteAddress(error = MESSAGE_INVALID)
        // A name before an "@" is not part of a site's address, and would be sent to the site
        if (uri.userInfo != null) return SiteAddress(error = MESSAGE_INVALID)
        val host = uri.host.orEmpty()
        if (host.isEmpty()) return SiteAddress(error = MESSAGE_INVALID)
        // An IPv6 address comes in brackets; anything else has to look like a name with a dot in it
        val isIpv6 = host.startsWith("[") && host.endsWith("]") && host.length > 2
        if (!isIpv6 && !hostName.matches(host)) return SiteAddress(error = MESSAGE_INVALID)
        return SiteAddress(url = full, host = host)
    }

    // The servers the site answered through come first, then the ones still asked, then the ones it did not
    private fun rank(delayMillis: Long?): Int = when {
        delayMillis == null -> 1
        delayMillis > 0L -> 0
        else -> 2
    }

    /**
     * The servers [guids] names in the order a site check shows them: the ones the site answered through first,
     * fastest on top, then the ones still being asked, then the ones it did not answer through. Equal ones stay in
     * the order they came in.
     */
    fun order(guids: List<String>, delays: Map<String, Long>): List<String> = guids.sortedWith(
        compareBy<String> { rank(delays[it]) }
            .thenBy { guid -> delays[guid]?.takeIf { it > 0L } ?: 0L }
    )

    /** What the servers [guids] names made of the site, counted; an answer of a server not among them is left out. */
    fun tally(guids: List<String>, delays: Map<String, Long>): SiteTally {
        var open = 0
        var closed = 0
        var fastestGuid: String? = null
        var fastestMillis = 0L
        guids.forEach { guid ->
            val delayMillis = delays[guid] ?: return@forEach
            if (delayMillis > 0L) {
                open++
                if (fastestGuid == null || delayMillis < fastestMillis) {
                    fastestGuid = guid
                    fastestMillis = delayMillis
                }
            } else {
                closed++
            }
        }
        return SiteTally(guids.size, open, closed, fastestGuid, fastestMillis)
    }

    /**
     * The line over the list: how many servers open [host] and which is fastest, named [fastestName]. While the
     * check is [running] the servers without an answer are still being asked; after it they were never asked, which
     * a check that was stopped leaves behind.
     */
    fun summary(host: String, tally: SiteTally, fastestName: String, running: Boolean): String {
        if (tally.total == 0) return "There are no servers to ask."
        val waiting = tally.waiting
        if (running && waiting > 0) {
            return "${tally.open} of ${tally.total} open $host so far, $waiting still being asked."
        }
        val notAsked = when (waiting) {
            0 -> ""
            1 -> " 1 server was not asked."
            else -> " $waiting servers were not asked."
        }
        return if (tally.open == 0) {
            if (waiting == 0) {
                "None of the ${tally.total} servers opens $host."
            } else {
                "None of the ${tally.total - waiting} servers asked opens $host.$notAsked"
            }
        } else {
            "${tally.open} of ${tally.total} open $host. Fastest: $fastestName, ${tally.fastestMillis} ms. " +
                "Tap its card to use it.$notAsked"
        }
    }

    /**
     * What a server's card says while [host] is checked, before the delay it names, if it names one: see
     * [statusNumber]. [delayMillis] is the server's answer, null when it has none; [running] says whether the
     * check still goes on.
     */
    fun statusLead(host: String, delayMillis: Long?, running: Boolean): String = when {
        delayMillis == null -> if (running) "Checking $host" else "Not asked to open $host"
        delayMillis > 0L -> "Opens $host: answered in "
        else -> "Does not open $host"
    }

    /** The delay a server's card names while a site is checked, as "86 ms"; empty when the site did not answer. */
    fun statusNumber(delayMillis: Long?): String =
        if (delayMillis != null && delayMillis > 0L) "$delayMillis ms" else ""
}
