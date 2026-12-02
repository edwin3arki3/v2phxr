package com.v2ray.ang.handler

import android.net.TrafficStats
import android.os.Process
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * v2pher: what was used and not reported yet, per server name: the seconds connected and the traffic through the
 * proxy. Counted while connected, taken for a report, and put back when the report did not arrive.
 */
class UsageTally {
    data class Entry(val name: String, val location: String, val seconds: Long, val up: Long, val down: Long)

    private val entries = LinkedHashMap<String, Entry>()
    private var current: Pair<String, String>? = null
    private var since = 0L

    /** From [now] on, time and traffic count for the server [name], which comes out in [location]. */
    @Synchronized
    fun connected(name: String, location: String, now: Long) {
        mark(now)
        current = name to location
        since = now
    }

    /** Connected no longer, as of [now]. */
    @Synchronized
    fun disconnected(now: Long) {
        mark(now)
        current = null
    }

    /** The time connected up to [now] goes onto the server connected to. */
    @Synchronized
    fun mark(now: Long) {
        val (name, location) = current ?: return
        val seconds = (now - since) / 1000
        if (seconds <= 0) return
        since += seconds * 1000
        add(Entry(name, location, seconds, 0, 0))
    }

    /** [up] and [down] bytes went through the server connected to; nothing is counted while not connected. */
    @Synchronized
    fun traffic(up: Long, down: Long) {
        val (name, location) = current ?: return
        if (up <= 0 && down <= 0) return
        add(Entry(name, location, 0, maxOf(up, 0), maxOf(down, 0)))
    }

    /** What is there to report, which is then counted from nothing again. */
    @Synchronized
    fun take(): List<Entry> {
        val taken = entries.values.filter { it.seconds > 0 || it.up > 0 || it.down > 0 }
        entries.clear()
        return taken
    }

    /** [taken] was not reported after all: it counts again. */
    @Synchronized
    fun putBack(taken: List<Entry>) {
        taken.forEach { add(it) }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun add(entry: Entry) {
        val key = entry.name + "\n" + entry.location
        val before = entries[key]
        entries[key] = if (before == null) entry else before.copy(
            seconds = before.seconds + entry.seconds,
            up = before.up + entry.up,
            down = before.down + entry.down,
        )
    }
}

/**
 * v2pher: reports how the app is used to the service while signed in, as the desktop app does: every two minutes or
 * so, and when the connection ends, per server the time connected and the traffic since the last report. Servers of
 * the service go by their names; the user's own servers are counted together, unnamed. Runs where the core runs.
 */
object UsageReporter {
    /** What the user's own servers are reported as, together. */
    const val OWN_SERVERS = "Own servers"

    /** The setting the main screen writes the country the connection comes out in to, once it has found it. */
    const val PREF_EXIT_COUNTRY = "pref_v2pher_exit_country"

    /** The setting that holds the session going on, see [Session]; empty while not connected. */
    const val PREF_SESSION = "pref_v2pher_session"

    /** The settings that hold what has gone through each server, by its key, see [Usage]. */
    const val PREF_USAGE_PREFIX = "pref_v2pher_usage_"

    private const val INTERVAL_MS = 120_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tally = UsageTally()
    private var job: Job? = null

    /** The name [profile] is reported under: its own when the service gave it, else the one all own servers share. */
    fun nameOf(profile: ProfileItem): String =
        if (BuiltinFeed.isFeed(profile.subscriptionId)) profile.remarks.ifBlank { profile.server.orEmpty() } else OWN_SERVERS

    /** The proxied bytes in [stats], up and down: everything but what went out directly, was blocked, or is counted twice. */
    fun proxied(stats: List<OutboundTrafficStat>): Pair<Long, Long> {
        var up = 0L
        var down = 0L
        stats.forEach { stat ->
            if (stat.tag == AppConfig.TAG_DIRECT || stat.tag == AppConfig.TAG_BLOCKED || stat.tag == AppConfig.TAG_EXIT_NODE) return@forEach
            when (stat.direction) {
                AppConfig.UPLINK -> up += stat.value
                AppConfig.DOWNLINK -> down += stat.value
            }
        }
        return up to down
    }

    /** The JSON the service takes as a report of [entries]. */
    fun bodyOf(entries: List<UsageTally.Entry>): JsonObject {
        val servers = JsonArray()
        entries.forEach { entry ->
            servers.add(JsonObject().apply {
                addProperty("name", entry.name)
                addProperty("location", entry.location)
                addProperty("seconds", entry.seconds)
                addProperty("up", entry.up)
                addProperty("down", entry.down)
            })
        }
        return JsonObject().apply { add("servers", servers) }
    }

    /** A session as the service wrote it down when it began: since when, and the app's traffic counters then. */
    class Session(val since: Long, val up: Long, val down: Long) {
        /** The app's traffic counters now: what its own sockets sent and received, which is what the core moved. */
        fun upNow(): Long = TrafficStats.getUidTxBytes(Process.myUid())
        fun downNow(): Long = TrafficStats.getUidRxBytes(Process.myUid())
    }

    /** The session going on, as stored; null when there is none. */
    fun readSession(): Session? = parseSession(MmkvManager.decodeSettingsString(PREF_SESSION, ""))

    /** [text] as "since,up,down"; null when it is no such thing. */
    fun parseSession(text: String?): Session? {
        val parts = text?.split(',')?.mapNotNull { it.trim().toLongOrNull() } ?: return null
        if (parts.size != 3 || parts[0] <= 0) return null
        return Session(parts[0], parts[1], parts[2])
    }

    /** What has gone through a server since the app was installed: the seconds connected and the proxied bytes. */
    data class Usage(val seconds: Long, val up: Long, val down: Long)

    /** [text] as "seconds,up,down"; null when it is no such thing, or nothing at all was used. */
    fun parseUsage(text: String?): Usage? {
        val parts = text?.split(',')?.mapNotNull { it.trim().toLongOrNull() } ?: return null
        if (parts.size != 3 || parts.all { it <= 0 }) return null
        return Usage(parts[0], parts[1], parts[2])
    }

    /** What has gone through the server [guid] names, as stored; null when nothing has. */
    fun usageOf(guid: String): Usage? = parseUsage(MmkvManager.decodeSettingsString(PREF_USAGE_PREFIX + guid, ""))

    private var serverGuid = ""
    private var serverSince = 0L
    private var serverUp = 0L
    private var serverDown = 0L

    /** What the server in use moved since the last time goes onto what is stored for it. */
    @Synchronized
    private fun storeServerUsage(now: Long) {
        val guid = serverGuid
        if (guid.isEmpty()) return
        val seconds = maxOf((now - serverSince) / 1000, 0)
        if (seconds == 0L && serverUp == 0L && serverDown == 0L) return
        val before = usageOf(guid) ?: Usage(0, 0, 0)
        MmkvManager.encodeSettings(
            PREF_USAGE_PREFIX + guid,
            "${before.seconds + seconds},${before.up + serverUp},${before.down + serverDown}"
        )
        serverSince += seconds * 1000
        serverUp = 0
        serverDown = 0
    }

    @Synchronized
    private fun serverIs(guid: String, now: Long) {
        storeServerUsage(now)
        serverGuid = guid
        serverSince = now
        serverUp = 0
        serverDown = 0
    }

    @Synchronized
    private fun serverMoved(up: Long, down: Long) {
        if (serverGuid.isEmpty()) return
        serverUp += maxOf(up, 0)
        serverDown += maxOf(down, 0)
    }

    /** The core started, or started again, with [profile], which [guid] names. */
    fun started(guid: String, profile: ProfileItem) {
        try {
            serverIs(guid, System.currentTimeMillis())
            if (job?.isActive != true) {
                val now = System.currentTimeMillis()
                val uid = Process.myUid()
                MmkvManager.encodeSettings(PREF_SESSION, "$now,${TrafficStats.getUidTxBytes(uid)},${TrafficStats.getUidRxBytes(uid)}")
            }
            val location = MmkvManager.decodeSettingsString(PREF_EXIT_COUNTRY, "") ?: ""
            tally.connected(nameOf(profile), location, System.currentTimeMillis())
            if (job?.isActive != true) {
                job = scope.launch {
                    while (isActive) {
                        delay(INTERVAL_MS)
                        tick()
                    }
                }
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Usage: start", e)
        }
    }

    /** The core is about to stop: what it still counted is taken, and the last report sent. */
    fun stopping() {
        try {
            job?.cancel()
            job = null
            MmkvManager.encodeSettings(PREF_SESSION, "")
            // Counted by [counted] on its way out of the core
            CoreServiceManager.queryAllOutboundTrafficStats()
            tally.disconnected(System.currentTimeMillis())
            serverIs("", System.currentTimeMillis())
            scope.launch { send() }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Usage: stop", e)
        }
    }

    /** Every reading of the core's traffic counters passes here, whoever asked: the core counts from nothing after each. */
    fun counted(stats: List<OutboundTrafficStat>) {
        if (stats.isEmpty()) return
        val (up, down) = proxied(stats)
        tally.traffic(up, down)
        serverMoved(up, down)
    }

    private fun tick() {
        try {
            CoreServiceManager.queryAllOutboundTrafficStats()
            tally.mark(System.currentTimeMillis())
            storeServerUsage(System.currentTimeMillis())
            send()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Usage: report", e)
        }
    }

    private fun send() {
        if (!AccountManager.allowed()) {
            tally.clear()
            return
        }
        val entries = tally.take()
        if (entries.isEmpty()) return
        val status = try {
            AccountManager.sendStats(bodyOf(entries))
        } catch (e: Exception) {
            0
        }
        if (status == 200) return
        tally.putBack(entries)
        if (status == 401 || status == 403) AccountManager.check()
    }
}
