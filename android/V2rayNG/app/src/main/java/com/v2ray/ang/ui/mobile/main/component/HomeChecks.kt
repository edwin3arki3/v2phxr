package com.v2ray.ang.ui.mobile.main.component

/** v2pher: how one of the four checks of a connection stands. */
enum class HomeCheck { WAITING, RUNNING, PASSED, FAILED }

/**
 * v2pher: the four checks of Home, core, server, handshake and internet, in that order, with the sentence under
 * them and the word of the status line above.
 */
data class HomeChecks(val steps: List<HomeCheck>, val line: String, val word: String)

/**
 * v2pher: the checks as the phone can know them. The desktop app runs the four one by one; here the service only tells
 * that the core runs, that the profile is still bringing its tunnel up, and what a request sent through the
 * connection came to. So the checks say no more than that: a request that got through proves all four, one that did
 * not tells only that the last failed.
 */
object HomeChecksLogic {
    val NAMES = listOf("01 CORE", "02 SERVER", "03 HANDSHAKE", "04 INTERNET")

    /**
     * [running]: the service runs. [connecting]: it is starting, or its profile is still bringing the tunnel up, with
     * [message] as the service words it. [tested]: a request was sent through the connection and its answer is in:
     * [delayMs], below 0 when it failed.
     */
    fun of(running: Boolean, connecting: Boolean, tested: Boolean, delayMs: Long, message: String = ""): HomeChecks {
        val w = HomeCheck.WAITING
        val r = HomeCheck.RUNNING
        val p = HomeCheck.PASSED
        val f = HomeCheck.FAILED
        return when {
            connecting && !running ->
                HomeChecks(listOf(r, w, w, w), message.ifBlank { "Step 1 of 4. Starting the core." }, "CONNECTING")

            connecting ->
                HomeChecks(listOf(p, r, w, w), message.ifBlank { "Step 2 of 4. Reaching the server." }, "CONNECTING")

            !running ->
                HomeChecks(listOf(w, w, w, w), "4 checks run on every connect.", "NOT CONNECTED")

            !tested ->
                HomeChecks(listOf(p, r, w, w), "The core runs. Checking that traffic gets through.", "CONNECTED")

            delayMs >= 0 ->
                HomeChecks(listOf(p, p, p, p), "All 4 checks passed. Delay $delayMs ms.", "CONNECTED")

            else ->
                HomeChecks(listOf(p, w, w, f), "Step 4 of 4 failed: internet. Nothing came back through the server.", "CONNECTED, NO INTERNET")
        }
    }
}
