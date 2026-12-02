package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.util.LogUtil
import java.util.Base64

/**
 * v2pher: the app's own source of servers, as the desktop app has it (ServiceLib/BuiltinFeed.cs): the servers the
 * service means for the signed-in user. What is put there reaches that user at the next update, and what is taken
 * off disappears; signed out, the app has none of them.
 *
 * The service answers like any subscription: server links one per line, after the line "#v2pher-feed: 1" that marks
 * the answer as its own. Lines that start with '#' are instructions to the app rather than servers:
 *   #profile-update-interval: 2                 how often the app asks again, in hours (0.5 is half an hour)
 *   #profile-title: My servers                  the name the group has in the app
 *   #v2pher-fragment: tlshello,100-200,10-20    TLS fragmenting for every server: packets, length, delay
 *   #v2pher-fragment: off                       no fragmenting
 * One server gets its own fragment from its link: ...&fragment=tlshello,100-200,10-20#name
 */
object BuiltinFeed {
    /** The fixed id of the feed among the subscriptions. */
    const val SUB_ID = "v2pher-feed"

    const val NAME = "v2pher"

    /**
     * The addresses of the service, the same service on each. The first is asked first; the next when it does not
     * answer. Only names belong here: the addresses of the servers behind them never do.
     */
    val BASES = listOf(
        "https://v2phxr.chaparaty.ir",
        "https://v2phxr.cairnai.de",
    )

    /** What the feed has as its link among the subscriptions; it is fetched by [update], with the account's key. */
    val FEED_URL = BASES[0] + "/api/feed"

    /** Minutes between updates until the feed itself says otherwise. */
    const val DEFAULT_INTERVAL_MINUTES = 60L

    /** The setting that holds the fragment the feed asked for, as "packets,length,delay"; empty for none. */
    const val PREF_FEED_FRAGMENT = "pref_v2pher_feed_fragment"

    private const val MAX_INTERVAL_MINUTES = 60L * 24 * 30

    private val PACKETS = Regex("^[A-Za-z0-9-]{1,20}$")
    private val RANGES = Regex("^[0-9|-]{1,40}$")
    private val BASE64_TEXT = Regex("^[A-Za-z0-9+/=_\\-\\s]+$")
    private val UDP_NETWORKS = setOf("kcp", "quic", "hysteria")

    fun isFeed(subId: String?): Boolean = subId == SUB_ID

    /**
     * Makes sure the feed is among the subscriptions, listed first, on, updating by itself and pointing at the links
     * of this build. True when it was added just now.
     */
    fun ensure(): Boolean {
        val stored = MmkvManager.decodeSubscription(SUB_ID)
        if (stored == null) {
            val added = MmkvManager.tryEncodeSubscription(
                SUB_ID,
                SubscriptionItem(
                    remarks = NAME,
                    url = FEED_URL,
                    enabled = true,
                    autoUpdate = true,
                    updateInterval = DEFAULT_INTERVAL_MINUTES,
                ),
                listFirst = true,
            )
            return added != null
        }
        val wrong = stored.url != FEED_URL || !stored.enabled || !stored.autoUpdate || stored.updateInterval <= 0 ||
                stored.remarks.isBlank() || !stored.filter.isNullOrEmpty() ||
                stored.overrideAddress != null || stored.overridePort != null
        if (wrong) {
            stored.url = FEED_URL
            stored.enabled = true
            stored.autoUpdate = true
            if (stored.updateInterval <= 0) stored.updateInterval = DEFAULT_INTERVAL_MINUTES
            if (stored.remarks.isBlank()) stored.remarks = NAME
            stored.filter = null
            stored.overrideAddress = null
            stored.overridePort = null
            MmkvManager.tryEncodeSubscription(SUB_ID, stored)
        }
        return false
    }

    /** The instructions in what a subscription answered: the '#' lines, by name in lower case. */
    fun readDirectives(body: String?): Map<String, String> {
        if (body.isNullOrBlank()) return emptyMap()
        val found = LinkedHashMap<String, String>()
        for (raw in plainText(body).split('\n')) {
            var line = raw.trim()
            if (!line.startsWith("#")) continue
            line = line.trimStart('#').trim()
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            found[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return found
    }

    /** [body] itself, or what it says once read as base64, which a subscription may answer in. */
    private fun plainText(body: String): String {
        val text = body.trim()
        if (text.contains('#') || text.contains("://") || !BASE64_TEXT.matches(text)) return body
        return try {
            val compact = text.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/').trimEnd('=')
            String(Base64.getDecoder().decode(compact), Charsets.UTF_8)
        } catch (e: IllegalArgumentException) {
            body
        }
    }

    /** The minutes between updates "profile-update-interval" asks for in [directives], in hours there; null for none. */
    fun intervalMinutes(directives: Map<String, String>): Long? {
        val hours = directives["profile-update-interval"]?.toDoubleOrNull() ?: return null
        if (hours.isNaN() || hours <= 0) return null
        return Math.round(hours * 60).coerceIn(AppConfig.SUBSCRIPTION_MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)
    }

    /** The name "profile-title" gives the feed in [directives]; null for none, or one that is no name. */
    fun title(directives: Map<String, String>): String? =
        directives["profile-title"]?.takeIf { it.isNotEmpty() && it.length <= 60 }

    /**
     * What "v2pher-fragment" in [directives] sets the app-wide fragment to: "" for off, the value as
     * "packets,length,delay" when it is one, and null when there is no such line or it cannot be read, which leaves
     * the setting as it is.
     */
    fun fragmentSetting(directives: Map<String, String>): String? {
        val value = directives["v2pher-fragment"]?.trim() ?: return null
        if (value.equals("off", ignoreCase = true)) return ""
        val parts = value.split(',').map { it.trim() }
        if (parts.size < 3 || parts.any { it.isEmpty() || it.length > 40 }) return null
        return parts.take(3).joinToString(",")
    }

    /**
     * The finalmask that fragments as "packets,length,delay" says, several lengths or delays separated by '|', or
     * null when [value] is not such a value. As FragmentToFinalmask of the desktop app.
     */
    fun fragmentToFinalMask(value: String?, security: String?): String? {
        if (value.isNullOrBlank()) return null
        val parts = value.split(',').map { it.trim() }
        if (parts.size != 3 || !PACKETS.matches(parts[0]) || !RANGES.matches(parts[1]) || !RANGES.matches(parts[2])) {
            return null
        }
        // Xray's tlshello fragment does not work with REALITY
        val packets = if (security == AppConfig.REALITY && parts[0] == "tlshello") "1-3" else parts[0]
        val lengths = parts[1].split('|').filter { it.isNotEmpty() }
        val delays = parts[2].split('|').filter { it.isNotEmpty() }
        if (lengths.isEmpty() || delays.isEmpty()) return null
        val q = '"'
        fun array(values: List<String>) = values.joinToString(",", "[", "]") { "$q$it$q" }
        return "{${q}tcp$q:[{${q}type$q:${q}fragment$q,${q}settings$q:{" +
                "${q}packets$q:$q$packets$q,${q}lengths$q:${array(lengths)},${q}delays$q:${array(delays)}," +
                "${q}length$q:$q${lengths[0]}$q,${q}delay$q:$q${delays[0]}$q}}]}"
    }

    /**
     * The finalmask of the app-wide fragment the feed set, for a server with [security] over [network] that has none
     * of its own; null when the feed set none, or the server is not one a TLS fragment is for.
     */
    fun appWideFinalMask(security: String?, network: String?): String? {
        if (security != AppConfig.TLS && security != AppConfig.REALITY) return null
        if (network in UDP_NETWORKS) return null
        val setting = MmkvManager.decodeSettingsString(PREF_FEED_FRAGMENT, "")
        return fragmentToFinalMask(setting, security)
    }

    /** Whether [text] names a server: a line that is not blank and no instruction. */
    fun hasLinks(text: String): Boolean =
        text.lineSequence().map { it.trim() }.any { it.isNotEmpty() && !it.startsWith("#") }

    /**
     * Fetches the feed of the signed-in user and stores its servers in place of the ones it had. Signed out, or told
     * by the service that the account is no longer taken, the feed has no servers. A feed that names no server
     * removes them all; one that cannot be fetched, or read, leaves them as they are.
     */
    fun update(): SubscriptionUpdateResult {
        if (!AccountManager.allowed()) {
            clearServers()
            return SubscriptionUpdateResult(skipCount = 1)
        }
        val (status, text) = AccountManager.fetchFeed()
        if (status == 401 || status == 403) {
            // The account itself is asked, which signs out and removes the servers when it is refused there too
            AccountManager.check()
            return SubscriptionUpdateResult(failureCount = 1)
        }
        if (text == null) return SubscriptionUpdateResult(failureCount = 1)
        try {
            applyDirectives(SUB_ID, text)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Feed directives", e)
        }
        if (!hasLinks(text)) {
            clearServers()
            MmkvManager.finishSubscriptionUpdate(SUB_ID, System.currentTimeMillis(), null)
            return SubscriptionUpdateResult(successCount = 1)
        }
        val count = AngConfigManager.importFeed(text, SUB_ID)
        if (count <= 0) return SubscriptionUpdateResult(failureCount = 1)
        MmkvManager.finishSubscriptionUpdate(SUB_ID, System.currentTimeMillis(), null)
        return SubscriptionUpdateResult(configCount = count, successCount = 1)
    }

    private fun clearServers() {
        if (MmkvManager.tryClearSubscriptionServers(SUB_ID)) SettingsChangeManager.makeSetupGroupTab()
    }

    /**
     * Follows the instructions the subscription [subId] names sent along with its servers in [body]. How often to
     * update is taken from any subscription; the name and the fragment only from the app's own feed, which is the only
     * one trusted to change how the app behaves.
     */
    fun applyDirectives(subId: String, body: String?) {
        val directives = readDirectives(body)
        if (directives.isEmpty()) return
        val minutes = intervalMinutes(directives)
        val title = if (isFeed(subId)) title(directives) else null
        if (minutes != null || title != null) {
            val intervalChanged = MmkvManager.trySetSubscriptionDirectives(subId, minutes, title)
            if (intervalChanged) SubscriptionUpdater.syncOne(subId = subId)
        }
        if (isFeed(subId)) {
            val fragment = fragmentSetting(directives) ?: return
            if (MmkvManager.decodeSettingsString(PREF_FEED_FRAGMENT, "") != fragment) {
                MmkvManager.encodeSettings(PREF_FEED_FRAGMENT, fragment)
                LogUtil.i(
                    AppConfig.TAG,
                    "The feed set fragmenting to: ${fragment.ifEmpty { "off" }}. It applies from the next connection."
                )
            }
        }
    }
}
