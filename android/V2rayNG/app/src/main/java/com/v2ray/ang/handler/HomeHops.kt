package com.v2ray.ang.handler

import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigContextBuilder
import com.v2ray.ang.dto.entities.ProfileEntry
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * v2pher: one server of the route Home shows: the only one, or a hop of the chain. A chain names its hops, as PattNG's
 * chains do, so [name] is what counts; [guid] is the profile that has the name, "" when none, or several, have it.
 */
data class HomeHop(val guid: String, val name: String)

/** v2pher: what the user does to the hops on Home. */
sealed interface HomeHopAction {
    /** Puts [hop] after the last one: it becomes the exit. */
    data class Add(val hop: HomeHop) : HomeHopAction

    data class Remove(val index: Int) : HomeHopAction

    /** Moves the hop one place towards the entry. */
    data class MoveUp(val index: Int) : HomeHopAction

    /** Moves the hop one place towards the exit. */
    data class MoveDown(val index: Int) : HomeHopAction
}

/**
 * v2pher: what is known of the profile a hop names, for telling whether a chain can run through it: its [type], null
 * when no profile has the name; whether it has a server address; and how many profiles that can be a hop have the
 * name ([sameName]), as a chain finds its hops by their names.
 */
data class HomeHopFacts(val name: String, val type: EConfigType?, val hasAddress: Boolean, val sameName: Int)

/** v2pher: the rules of the hops of Home, apart from the storage, so that they can be tested without it. */
object HomeHopsLogic {
    /** The name of the chain profile Home keeps for its hops. */
    const val CHAIN_NAME = "Home hops"

    /** The profiles a chain cannot go through: the same PattNG's chain editor leaves out. */
    private val NOT_A_HOP = setOf(EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND, EConfigType.POLICYGROUP, EConfigType.PROXYCHAIN)

    /** Whether a profile of [type] can be a hop. */
    fun canBeHop(type: EConfigType?): Boolean = type != null && type !in NOT_A_HOP

    /**
     * [hops] after [action]. An action that cannot be done leaves them as they were: an index outside them, a move
     * past either end, or taking away the only hop, which is the server in use.
     */
    fun applyAction(hops: List<HomeHop>, action: HomeHopAction): List<HomeHop> = when (action) {
        is HomeHopAction.Add -> hops + action.hop
        is HomeHopAction.Remove ->
            if (hops.size <= 1 || action.index !in hops.indices) hops
            else hops.filterIndexed { index, _ -> index != action.index }

        is HomeHopAction.MoveUp -> swapped(hops, action.index - 1, action.index)
        is HomeHopAction.MoveDown -> swapped(hops, action.index, action.index + 1)
    }

    private fun swapped(hops: List<HomeHop>, first: Int, second: Int): List<HomeHop> {
        if (first !in hops.indices || second !in hops.indices) return hops
        val moved = hops.toMutableList()
        val kept = moved[first]
        moved[first] = moved[second]
        moved[second] = kept
        return moved
    }

    /**
     * The profile to connect through for [hops]: the chain profile, [chainGuid], for two hops or more; the one server
     * for one; null, which leaves the choice as it is, for none or for a hop no profile is known for.
     */
    fun selectionFor(hops: List<HomeHop>, chainGuid: String): String? = when {
        hops.size >= 2 -> chainGuid.takeIf { it.isNotBlank() }
        hops.size == 1 -> hops[0].guid.takeIf { it.isNotBlank() }
        else -> null
    }

    /** Whether the chain profile has to be written for [hops]: a chain, or one hop that only its name is known of. */
    fun needsChain(hops: List<HomeHop>): Boolean = hops.size >= 2 || (hops.size == 1 && hops[0].guid.isBlank())

    /** The names a chain profile lists for [hops], in their order: the entry first, the exit last. */
    fun membersOf(hops: List<HomeHop>): List<String> = hops.map { it.name.trim() }.filter { it.isNotEmpty() }

    /** Why [candidate] cannot be added to [hops], in words for the user; null when it can. */
    fun addProblem(hops: List<HomeHop>, candidate: HomeHop, chainGuid: String): String? {
        val name = candidate.name.trim()
        if (name.isEmpty()) return "Choose a server to add."
        if (candidate.guid.isNotBlank() && candidate.guid == chainGuid) return "The chain cannot be a hop of itself."
        val there = hops.any { (it.guid.isNotBlank() && it.guid == candidate.guid) || it.name.trim() == name }
        if (there) return "$name is already in the chain."
        return null
    }

    /**
     * Why a chain through the hops [facts] tell of cannot run, in words for the user: the first hop that is missing,
     * cannot be a hop, shares its name, or has no address, or a second Aether server. Null when it can.
     */
    fun chainProblem(facts: List<HomeHopFacts>): String? {
        for (fact in facts) {
            val problem = when {
                fact.type == null -> "${fact.name} was not found. It was renamed or deleted."
                !canBeHop(fact.type) -> "${fact.name} cannot be a hop: it is a chain, a group or a custom configuration."
                fact.sameName > 1 -> "Several servers are named ${fact.name}. Rename one to use it as a hop."
                !fact.hasAddress -> "${fact.name} has no server address."
                else -> null
            }
            if (problem != null) return problem
        }
        // One Aether core runs at a time, see hasSecondAetherMember of the chain editor
        if (facts.count { it.type == EConfigType.AETHER } > 1) return "Only one Aether server can be in a chain."
        return null
    }
}

/** v2pher: the hops as stored, and the profile that holds them when they are a chain. */
data class HomeHopsState(val hops: List<HomeHop>, val chainGuid: String)

/**
 * v2pher: what a change of the hops came to: the [hops] now; whether they [changed]; the profile to connect through,
 * [select], null to leave the choice alone; whether the chain profile was [written], and was [created] by it; and
 * what is wrong, [problem], "" when nothing.
 */
data class HomeHopsChange(
    val hops: List<HomeHop>,
    val changed: Boolean,
    val select: String?,
    val written: Boolean,
    val created: Boolean,
    val problem: String,
)

/**
 * v2pher: the hops of Home in the storage. Home owns one proxy chain profile, named [HomeHopsLogic.CHAIN_NAME] and
 * remembered by its guid in the settings; its members are the hops. PattNG's own chain type does the connecting, see
 * CoreConfigContextBuilder.resolveProxyChainEntries: with two hops or more that profile is the server in use, with
 * one the server itself is. Everything here runs off the main thread.
 */
object HomeHops {
    /** The settings key that holds the guid of Home's chain profile. */
    const val PREF_CHAIN = "pref_v2pher_home_chain"

    private val COMPLEX = setOf(EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND, EConfigType.POLICYGROUP, EConfigType.PROXYCHAIN)

    /** The hops as they are stored now: the members of Home's chain when it is in use, else the server in use. */
    suspend fun load(): HomeHopsState = withContext(Dispatchers.IO) { read(profiles()) }

    /** The names of the servers that can be added to [hops]: every profile that can be a hop and is not one yet. */
    suspend fun candidates(hops: List<HomeHop>): List<String> = withContext(Dispatchers.IO) {
        val taken = hops.map { it.name.trim() }.toSet()
        SettingsManager.getProfileRemarks(COMPLEX).filter { it !in taken }
    }

    /** Adds the server named [name] after the last hop, see [change]. */
    suspend fun add(name: String): HomeHopsChange = changeWith { all -> HomeHopAction.Add(hopNamed(name, all)) }

    /** Does [action] to the hops and stores what comes of it. */
    suspend fun change(action: HomeHopAction): HomeHopsChange = changeWith { action }

    private suspend fun changeWith(actionFor: (List<ProfileEntry>) -> HomeHopAction): HomeHopsChange = withContext(Dispatchers.IO) {
        val all = profiles()
        val state = read(all)
        val action = actionFor(all)
        val next = HomeHopsLogic.applyAction(state.hops, action)
        val chainProblem = HomeHopsLogic.chainProblem(next.map { factsOf(it.name, all) })
        if (action is HomeHopAction.Add) {
            // A hop that cannot work is not added; taking one away or moving one is always done
            val problem = HomeHopsLogic.addProblem(state.hops, action.hop, state.chainGuid) ?: chainProblem
            if (problem != null) return@withContext unchanged(state, problem)
        }
        if (next == state.hops) return@withContext unchanged(state, "")

        var chainGuid = state.chainGuid
        var written = false
        var created = false
        if (HomeHopsLogic.needsChain(next)) {
            val stored = writeChain(chainGuid, next) ?: return@withContext unchanged(state, "The hops could not be saved.")
            created = stored != chainGuid
            chainGuid = stored
            written = true
        }
        HomeHopsChange(
            hops = next,
            changed = true,
            select = HomeHopsLogic.selectionFor(next, chainGuid),
            written = written,
            created = created,
            problem = chainProblem.orEmpty(),
        )
    }

    private fun unchanged(state: HomeHopsState, problem: String) =
        HomeHopsChange(state.hops, changed = false, select = null, written = false, created = false, problem = problem)

    /** Every stored profile, read once: a look-up by name reads them all, and a change needs several. */
    private fun profiles(): List<ProfileEntry> =
        MmkvManager.decodeAllServerList().mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { ProfileEntry(guid, it) } }

    private fun read(all: List<ProfileEntry>): HomeHopsState {
        val chainGuid = MmkvManager.decodeSettingsString(PREF_CHAIN, "").orEmpty()
        val selected = MmkvManager.getSelectServer().orEmpty()
        if (selected.isBlank()) return HomeHopsState(emptyList(), chainGuid)
        val profile = all.firstOrNull { it.guid == selected }?.profile ?: MmkvManager.decodeServerConfig(selected)
            ?: return HomeHopsState(emptyList(), chainGuid)
        if (selected == chainGuid && profile.configType == EConfigType.PROXYCHAIN) {
            val members = profile.proxyChainMembers().map { it.trim() }.filter { it.isNotEmpty() }
            if (members.isNotEmpty()) return HomeHopsState(members.map { hopNamed(it, all) }, chainGuid)
        }
        return HomeHopsState(listOf(HomeHop(selected, profile.remarks.trim())), chainGuid)
    }

    /** The profiles that can be a hop and have the name [name]. */
    private fun named(name: String, all: List<ProfileEntry>): List<ProfileEntry> {
        val wanted = name.trim()
        return all.filter { CoreConfigContextBuilder.takesAsHop(it.profile) && it.profile.remarks.trim() == wanted }
    }

    private fun hopNamed(name: String, all: List<ProfileEntry>): HomeHop {
        val found = named(name, all)
        return HomeHop(if (found.size == 1) found[0].guid else "", name.trim())
    }

    private fun factsOf(name: String, all: List<ProfileEntry>): HomeHopFacts {
        val found = named(name, all)
        if (found.isNotEmpty()) {
            val profile = found[0].profile
            return HomeHopFacts(name, profile.configType, CoreConfigContextBuilder.hasServerAddress(profile), found.size)
        }
        // Not a server; a chain, a group or a custom configuration of that name is told as what it is
        val other = all.firstOrNull { it.profile.remarks.trim() == name.trim() }?.profile
        return HomeHopFacts(name, other?.configType, hasAddress = false, sameName = 0)
    }

    /**
     * Stores [hops] as the members of Home's chain profile, as the chain editor stores a chain (ServerProxyChainViewModel
     * .save), in the profile [chainGuid] names, or a new one when it names no chain any more. Gives the guid it is
     * stored as, remembered in the settings; null, logged, when the storage refused the write.
     */
    private fun writeChain(chainGuid: String, hops: List<HomeHop>): String? {
        val stored = chainGuid.takeIf { it.isNotBlank() }
            ?.let { MmkvManager.decodeServerConfig(it) }
            ?.takeIf { it.configType == EConfigType.PROXYCHAIN }
        val members = HomeHopsLogic.membersOf(hops)
        val config = stored ?: ProfileItem.create(EConfigType.PROXYCHAIN)
        config.remarks = HomeHopsLogic.CHAIN_NAME
        config.proxyChainProfileList = members
        config.description = members.joinToString(" -> ")
        return try {
            val guid = MmkvManager.encodeServerConfig(if (stored != null) chainGuid else "", config)
            if (guid != chainGuid) MmkvManager.encodeSettings(PREF_CHAIN, guid)
            guid
        } catch (e: ProfileStorageException) {
            LogUtil.e(AppConfig.TAG, "Home hops: failed to store the chain profile", e)
            null
        }
    }
}
