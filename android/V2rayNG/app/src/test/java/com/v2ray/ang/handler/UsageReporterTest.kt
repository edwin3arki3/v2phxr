package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** v2pher: what is counted for the usage report, and how it is said to the service. */
class UsageReporterTest {

    @Test
    fun timeAndTrafficCountForTheServerConnectedTo() {
        val tally = UsageTally()
        tally.connected("One", "Germany", now = 1_000)
        tally.traffic(up = 10, down = 100)
        tally.mark(now = 61_500)
        tally.traffic(up = 5, down = 50)

        assertEquals(listOf(UsageTally.Entry("One", "Germany", 60, 15, 150)), tally.take())
        // Taken, it counts from nothing; the half second not yet counted is not lost
        assertTrue(tally.take().isEmpty())
        tally.mark(now = 62_000)
        assertEquals(listOf(UsageTally.Entry("One", "Germany", 1, 0, 0)), tally.take())
    }

    @Test
    fun nothingCountsWhileNotConnected() {
        val tally = UsageTally()
        tally.traffic(up = 10, down = 100)
        tally.mark(now = 50_000)
        tally.connected("One", "", now = 60_000)
        tally.disconnected(now = 70_000)
        tally.traffic(up = 10, down = 100)
        tally.mark(now = 500_000)

        assertEquals(listOf(UsageTally.Entry("One", "", 10, 0, 0)), tally.take())
    }

    @Test
    fun aChangeOfServerSplitsTheTime() {
        val tally = UsageTally()
        tally.connected("One", "", now = 0)
        tally.traffic(up = 1, down = 2)
        tally.connected("Two", "", now = 30_000)
        tally.traffic(up = 3, down = 4)
        tally.disconnected(now = 40_000)

        assertEquals(
            listOf(UsageTally.Entry("One", "", 30, 1, 2), UsageTally.Entry("Two", "", 10, 3, 4)),
            tally.take()
        )
    }

    @Test
    fun aReportThatDidNotArriveCountsAgain() {
        val tally = UsageTally()
        tally.connected("One", "", now = 0)
        tally.traffic(up = 1, down = 2)
        tally.mark(now = 10_000)
        val taken = tally.take()
        tally.traffic(up = 10, down = 20)
        tally.putBack(taken)

        assertEquals(listOf(UsageTally.Entry("One", "", 10, 11, 22)), tally.take())
    }

    @Test
    fun onlyProxiedTrafficIsCounted() {
        val stats = listOf(
            OutboundTrafficStat("proxy", AppConfig.UPLINK, 10),
            OutboundTrafficStat("proxy", AppConfig.DOWNLINK, 100),
            OutboundTrafficStat("proxy-2", AppConfig.DOWNLINK, 1),
            OutboundTrafficStat(AppConfig.TAG_DIRECT, AppConfig.UPLINK, 1000),
            OutboundTrafficStat(AppConfig.TAG_DIRECT, AppConfig.DOWNLINK, 1000),
            OutboundTrafficStat(AppConfig.TAG_BLOCKED, AppConfig.UPLINK, 1000),
            OutboundTrafficStat(AppConfig.TAG_EXIT_NODE, AppConfig.DOWNLINK, 1000),
        )

        assertEquals(10L to 101L, UsageReporter.proxied(stats))
    }

    @Test
    fun theServicesServersGoByNameAndOwnServersTogether() {
        val ours = ProfileItem(configType = EConfigType.VLESS, subscriptionId = BuiltinFeed.SUB_ID, remarks = "Berlin 1", server = "example.com")
        val unnamed = ProfileItem(configType = EConfigType.VLESS, subscriptionId = BuiltinFeed.SUB_ID, remarks = " ", server = "example.com")
        val own = ProfileItem(configType = EConfigType.VLESS, subscriptionId = "another", remarks = "My server", server = "mine.example")

        assertEquals("Berlin 1", UsageReporter.nameOf(ours))
        assertEquals("example.com", UsageReporter.nameOf(unnamed))
        assertEquals(UsageReporter.OWN_SERVERS, UsageReporter.nameOf(own))
    }

    @Test
    fun theReportIsTheServersWithTheirNumbers() {
        val body = UsageReporter.bodyOf(listOf(UsageTally.Entry("Berlin 1", "Germany", 120, 10, 20)))

        assertEquals(
            """{"servers":[{"name":"Berlin 1","location":"Germany","seconds":120,"up":10,"down":20}]}""",
            body.toString()
        )
    }
}
