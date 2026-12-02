package com.v2ray.ang.handler

import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** v2pher: the rules of the hops of Home: what an action makes of them, what is connected through, what is refused. */
class HomeHopsTest {
    private val london = HomeHop("g-london", "London")
    private val frankfurt = HomeHop("g-frankfurt", "Frankfurt")
    private val toronto = HomeHop("g-toronto", "Toronto")
    private val chain = "g-chain"

    @Test
    fun aHopIsAddedAfterTheLast() {
        assertEquals(listOf(london), HomeHopsLogic.applyAction(emptyList(), HomeHopAction.Add(london)))
        assertEquals(listOf(london, frankfurt), HomeHopsLogic.applyAction(listOf(london), HomeHopAction.Add(frankfurt)))
    }

    @Test
    fun aHopIsTakenOutOfAChain() {
        val hops = listOf(london, frankfurt, toronto)
        assertEquals(listOf(london, toronto), HomeHopsLogic.applyAction(hops, HomeHopAction.Remove(1)))
        assertEquals(listOf(frankfurt, toronto), HomeHopsLogic.applyAction(hops, HomeHopAction.Remove(0)))
        assertEquals(listOf(london), HomeHopsLogic.applyAction(listOf(london, frankfurt), HomeHopAction.Remove(1)))
    }

    @Test
    fun theOnlyServerAndAHopThatIsNotThereStay() {
        assertEquals(listOf(london), HomeHopsLogic.applyAction(listOf(london), HomeHopAction.Remove(0)))
        val hops = listOf(london, frankfurt)
        assertEquals(hops, HomeHopsLogic.applyAction(hops, HomeHopAction.Remove(2)))
        assertEquals(hops, HomeHopsLogic.applyAction(hops, HomeHopAction.Remove(-1)))
        assertEquals(emptyList<HomeHop>(), HomeHopsLogic.applyAction(emptyList(), HomeHopAction.Remove(0)))
    }

    @Test
    fun aHopMovesOnePlaceAndNotPastTheEnds() {
        val hops = listOf(london, frankfurt, toronto)
        assertEquals(listOf(frankfurt, london, toronto), HomeHopsLogic.applyAction(hops, HomeHopAction.MoveUp(1)))
        assertEquals(listOf(london, toronto, frankfurt), HomeHopsLogic.applyAction(hops, HomeHopAction.MoveDown(1)))
        assertEquals(listOf(frankfurt, london, toronto), HomeHopsLogic.applyAction(hops, HomeHopAction.MoveDown(0)))
        assertEquals(hops, HomeHopsLogic.applyAction(hops, HomeHopAction.MoveUp(0)))
        assertEquals(hops, HomeHopsLogic.applyAction(hops, HomeHopAction.MoveDown(2)))
        assertEquals(hops, HomeHopsLogic.applyAction(hops, HomeHopAction.MoveUp(7)))
    }

    @Test
    fun anActionLeavesTheListItWasGivenAsItWas() {
        val hops = listOf(london, frankfurt, toronto)
        HomeHopsLogic.applyAction(hops, HomeHopAction.MoveUp(1))
        HomeHopsLogic.applyAction(hops, HomeHopAction.Remove(1))
        assertEquals(listOf(london, frankfurt, toronto), hops)
    }

    @Test
    fun oneServerIsConnectedThroughItselfAndAChainThroughTheChainProfile() {
        assertNull(HomeHopsLogic.selectionFor(emptyList(), chain))
        assertEquals("g-london", HomeHopsLogic.selectionFor(listOf(london), chain))
        assertEquals(chain, HomeHopsLogic.selectionFor(listOf(london, frankfurt), chain))
        assertEquals(chain, HomeHopsLogic.selectionFor(listOf(london, frankfurt, toronto), chain))
    }

    @Test
    fun withNoProfileToChooseTheChoiceIsLeftAlone() {
        assertNull(HomeHopsLogic.selectionFor(listOf(HomeHop("", "Gone")), chain))
        assertNull(HomeHopsLogic.selectionFor(listOf(london, frankfurt), ""))
    }

    @Test
    fun theChainProfileIsWrittenForAChain() {
        assertFalse(HomeHopsLogic.needsChain(emptyList()))
        assertFalse(HomeHopsLogic.needsChain(listOf(london)))
        assertTrue(HomeHopsLogic.needsChain(listOf(london, frankfurt)))
        // One hop left that only its name is known of cannot be chosen as a server, so it stays in the chain
        assertTrue(HomeHopsLogic.needsChain(listOf(HomeHop("", "Gone"))))
    }

    @Test
    fun theChainListsItsHopsByNameInTheirOrder() {
        assertEquals(listOf("London", "Frankfurt"), HomeHopsLogic.membersOf(listOf(london, frankfurt)))
        assertEquals(listOf("London"), HomeHopsLogic.membersOf(listOf(HomeHop("a", " London "), HomeHop("b", "  "))))
    }

    @Test
    fun aServerThatIsNotInTheChainCanBeAdded() {
        assertNull(HomeHopsLogic.addProblem(listOf(london), frankfurt, chain))
        assertNull(HomeHopsLogic.addProblem(emptyList(), london, chain))
    }

    @Test
    fun aHopIsNotAddedTwice() {
        assertNotNull(HomeHopsLogic.addProblem(listOf(london, frankfurt), london, chain))
        // The chain finds its hops by their names, so the same name again is the same hop
        assertNotNull(HomeHopsLogic.addProblem(listOf(london), HomeHop("g-other", " London "), chain))
        assertNotNull(HomeHopsLogic.addProblem(listOf(HomeHop("", "London")), HomeHop("", "London"), chain))
    }

    @Test
    fun theChainIsNoHopOfItselfAndAHopHasAName() {
        assertNotNull(HomeHopsLogic.addProblem(listOf(london), HomeHop(chain, HomeHopsLogic.CHAIN_NAME), chain))
        assertNotNull(HomeHopsLogic.addProblem(listOf(london), HomeHop("g-blank", "  "), chain))
    }

    @Test
    fun onlyServersCanBeHops() {
        assertTrue(HomeHopsLogic.canBeHop(EConfigType.VLESS))
        assertTrue(HomeHopsLogic.canBeHop(EConfigType.AETHER))
        assertFalse(HomeHopsLogic.canBeHop(EConfigType.PROXYCHAIN))
        assertFalse(HomeHopsLogic.canBeHop(EConfigType.POLICYGROUP))
        assertFalse(HomeHopsLogic.canBeHop(EConfigType.CUSTOM))
        assertFalse(HomeHopsLogic.canBeHop(EConfigType.CUSTOM_OUTBOUND))
        assertFalse(HomeHopsLogic.canBeHop(null))
    }

    private fun server(name: String, type: EConfigType? = EConfigType.VLESS, hasAddress: Boolean = true, sameName: Int = 1) =
        HomeHopFacts(name, type, hasAddress, sameName)

    @Test
    fun aChainOfServersThatAreThereCanRun() {
        assertNull(HomeHopsLogic.chainProblem(listOf(server("London"), server("Frankfurt", EConfigType.TROJAN))))
        assertNull(HomeHopsLogic.chainProblem(listOf(server("London"), server("Warp", EConfigType.AETHER, hasAddress = true))))
        assertNull(HomeHopsLogic.chainProblem(emptyList()))
    }

    @Test
    fun aChainIsRefusedForAHopThatCannotWork() {
        val good = server("London")
        assertNotNull(HomeHopsLogic.chainProblem(listOf(good, server("Gone", type = null, hasAddress = false, sameName = 0))))
        assertNotNull(HomeHopsLogic.chainProblem(listOf(good, server("Group", EConfigType.POLICYGROUP, hasAddress = false, sameName = 0))))
        assertNotNull(HomeHopsLogic.chainProblem(listOf(good, server("Other chain", EConfigType.PROXYCHAIN, hasAddress = false, sameName = 0))))
        assertNotNull(HomeHopsLogic.chainProblem(listOf(good, server("Twice", sameName = 2))))
        assertNotNull(HomeHopsLogic.chainProblem(listOf(good, server("Empty", hasAddress = false))))
    }

    @Test
    fun theProblemNamesTheHopItIsAbout() {
        val problem = HomeHopsLogic.chainProblem(listOf(server("London"), server("Twice", sameName = 2), server("Gone", type = null, sameName = 0)))
        assertNotNull(problem)
        // The first hop that cannot work is the one told
        assertTrue(problem!!.contains("Twice"))
    }

    @Test
    fun oneAetherServerCanBeInAChainAndASecondCannot() {
        val aether = server("Warp", EConfigType.AETHER)
        assertNull(HomeHopsLogic.chainProblem(listOf(server("London"), aether)))
        assertNotNull(HomeHopsLogic.chainProblem(listOf(aether, server("Warp two", EConfigType.AETHER))))
    }
}
