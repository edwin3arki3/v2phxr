package com.v2ray.ang.ui.compose

import com.v2ray.ang.ui.mobile.main.component.HomeCheck
import com.v2ray.ang.ui.mobile.main.component.HomeChecksLogic
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** v2pher: the four checks of Home, as far as the phone can know them. */
class HomeChecksTest {
    private val waiting = HomeCheck.WAITING
    private val runs = HomeCheck.RUNNING
    private val passed = HomeCheck.PASSED
    private val failed = HomeCheck.FAILED

    @Test
    fun thereAreFourChecksWithTheirNames() {
        assertEquals(listOf("01 CORE", "02 SERVER", "03 HANDSHAKE", "04 INTERNET"), HomeChecksLogic.NAMES)
        assertEquals(4, HomeChecksLogic.of(running = false, connecting = false, tested = false, delayMs = -1).steps.size)
    }

    @Test
    fun notConnectedNothingHasRun() {
        val checks = HomeChecksLogic.of(running = false, connecting = false, tested = false, delayMs = -1)
        assertEquals(listOf(waiting, waiting, waiting, waiting), checks.steps)
        assertEquals("NOT CONNECTED", checks.word)
        assertEquals("4 checks run on every connect.", checks.line)
    }

    @Test
    fun aTestAnswerLeftFromBeforeDoesNotCountWhenNotConnected() {
        val checks = HomeChecksLogic.of(running = false, connecting = false, tested = true, delayMs = 86)
        assertEquals(listOf(waiting, waiting, waiting, waiting), checks.steps)
    }

    @Test
    fun whileStartingTheCoreIsTheCheckThatRuns() {
        val checks = HomeChecksLogic.of(running = false, connecting = true, tested = false, delayMs = -1)
        assertEquals(listOf(runs, waiting, waiting, waiting), checks.steps)
        assertEquals("CONNECTING", checks.word)
    }

    @Test
    fun whileTheTunnelComesUpTheCoreHasPassedAndTheServiceSaysWhatItDoes() {
        val checks = HomeChecksLogic.of(running = true, connecting = true, tested = false, delayMs = -1, message = "Scanning endpoints")
        assertEquals(listOf(passed, runs, waiting, waiting), checks.steps)
        assertEquals("CONNECTING", checks.word)
        assertEquals("Scanning endpoints", checks.line)
    }

    @Test
    fun connectedAndNotYetTestedOnlyTheCoreIsKnown() {
        val checks = HomeChecksLogic.of(running = true, connecting = false, tested = false, delayMs = -1)
        assertEquals(listOf(passed, runs, waiting, waiting), checks.steps)
        assertEquals("CONNECTED", checks.word)
    }

    @Test
    fun aRequestThatGotThroughPassesAllFour() {
        val checks = HomeChecksLogic.of(running = true, connecting = false, tested = true, delayMs = 86)
        assertEquals(listOf(passed, passed, passed, passed), checks.steps)
        assertEquals("All 4 checks passed. Delay 86 ms.", checks.line)
        assertEquals("CONNECTED", checks.word)
    }

    @Test
    fun aRequestThatFailedTellsOnlyThatTheLastCheckFailed() {
        val checks = HomeChecksLogic.of(running = true, connecting = false, tested = true, delayMs = -1)
        assertEquals(listOf(passed, waiting, waiting, failed), checks.steps)
        assertTrue(checks.line.contains("failed"))
    }
}
