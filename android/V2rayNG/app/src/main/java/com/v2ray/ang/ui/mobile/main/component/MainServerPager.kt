package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.v2ray.ang.handler.SiteCheck
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherTag
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.main.SiteCheckUiState
import com.v2ray.ang.handler.UsageReporter
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherFlags
import com.v2ray.ang.R
import com.v2ray.ang.core.AetherCore
import com.v2ray.ang.core.TunnelHelper
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.mobile.compose.ItemDivider
import com.v2ray.ang.ui.mobile.compose.ReorderableGridItem
import com.v2ray.ang.ui.mobile.compose.ReorderableListItem
import com.v2ray.ang.ui.mobile.compose.colorConfigType
import com.v2ray.ang.ui.mobile.compose.colorPing
import com.v2ray.ang.ui.mobile.compose.colorPingRed
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState
import kotlin.math.abs

internal data class ServerRowUiModel(
    val guid: String,
    val profile: ProfileItem,
    val remarks: String,
    val statistics: String,
    val typeDescription: String,
    val testDelayMillis: Long,
    val subscriptionBadge: String,
)

internal data class ServerGroupUiState(
    val servers: List<ServersCache> = emptyList(),
    val rows: List<ServerRowUiModel> = emptyList(),
    val isFiltered: Boolean = false,
) {
    fun canReorder(groupId: String, searchQuery: String): Boolean =
        groupId.isNotEmpty() && searchQuery.isEmpty() && !isFiltered

    fun moveServer(fromGuid: String, toGuid: String): ServerGroupUiState? {
        if (isFiltered) return null
        val from = servers.indexOfFirst { it.guid == fromGuid }
        val to = servers.indexOfFirst { it.guid == toGuid }
        if (from == to || from < 0 || to < 0) return null
        return ServerGroupUiState(
            servers = servers.toMutableList().apply { moveItem(from, to) },
            rows = rows.toMutableList().apply { moveItem(from, to) }
        )
    }
}

internal fun buildServerRowUiModel(
    server: ServersCache,
    subscriptionRemarks: String,
    aetherProtocolLabel: (AetherProtocol) -> String = AetherProtocol::name,
): ServerRowUiModel {
    val profile = server.profile
    return ServerRowUiModel(
        guid = server.guid,
        profile = profile,
        remarks = profile.remarks,
        statistics = profile.description.nullIfBlank()
            ?: AngConfigManager.generateDescription(profile),
        typeDescription = serverProtocolDescription(profile, aetherProtocolLabel),
        testDelayMillis = server.testDelayMillis,
        subscriptionBadge = subscriptionRemarks.firstOrNull()?.toString().orEmpty(),
    )
}

/**
 * The type of [profile] as its row names it; an Aether profile's WARP protocol is named by [aetherProtocolLabel], as
 * the editor names it, see [aetherProtocolLabels].
 */
internal fun serverProtocolDescription(
    profile: ProfileItem,
    aetherProtocolLabel: (AetherProtocol) -> String = AetherProtocol::name,
): String {
    if (profile.configType.isComplexType()) return profile.configType.name
    val parts = mutableListOf(profile.configType.name)
    if (profile.configType == EConfigType.AETHER) {
        // The tunnel from the outside in, so a profile that runs Psiphon or Tor alone is not named after a WARP protocol it never opens.
        parts.add(AetherCore.of(profile).path(aetherProtocolLabel).joinToString(" → "))
    }
    // v2pher: a profile behind a DNS tunnel names the tunnel after its type, as the desktop's list does.
    if (TunnelHelper.isTunnel(profile)) {
        parts.add(TunnelHelper.nameOf(profile.tunnelKind))
    }
    profile.network?.let { network ->
        if (network.isNotBlank() && !network.equals("tcp", ignoreCase = true)) {
            parts.add(network)
        }
    }
    profile.security?.let { security ->
        if (security.isNotBlank()) {
            parts.add(
                if (profile.insecure == true && security.equals("tls", ignoreCase = true)) {
                    "$security insecure"
                } else {
                    security
                }
            )
        }
    }
    return parts.joinToString(" / ")
}

/**
 * The names the editor's protocol list gives the WARP protocols, [labels] beside the [values] a profile stores, as a
 * lookup for [serverProtocolDescription]; a protocol the list lacks keeps its own name.
 */
internal fun aetherProtocolLabels(labels: List<String>, values: List<String>): (AetherProtocol) -> String =
    { protocol -> labels.getOrNull(values.indexOf(protocol.type)) ?: protocol.name }

/** v2pher: the key of the list item before the servers, the page's header; no string, as a server's key is. */
private const val HEADER_ITEM_KEY = 0

/** The edge of the box that stands where a flag would, on the card of a server whose country is not known. */
private val NoFlagEdge = Color(0xFF3D3D40)

/** The line over what a card says of its server's use. */
private val CardRule = Color(0xFF1F1F21)

/**
 * The servers of the group [groupId]. v2pher: [header], when given, is drawn before the first server and scrolls
 * away with the list; while [siteCheck] checks a site across this group, the servers are listed as the check found
 * them, the ones that open the site first, and each card says what its server made of the site.
 */
@Composable
fun GroupPagerPage(
    groupId: String,
    mainViewModel: MainViewModel,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    doubleColumnDisplay: Boolean,
    searchQuery: String,
    onSelectServer: (String) -> Unit,
    onEditServer: (String, ProfileItem) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onMoreServer: (String, ProfileItem) -> Unit,
    onRemoveServer: (String, String) -> Unit,
    contentPadding: PaddingValues,
    onTestServer: (String) -> Unit = {},
    siteCheck: SiteCheckUiState? = null,
    header: (@Composable () -> Unit)? = null,
) {
    val groupStateFlow = remember(groupId) {
        mainViewModel.serverGroupState(groupId)
    }
    val groupState by groupStateFlow.collectAsStateWithLifecycle()
    val site = siteCheck?.takeIf { it.groupId == groupId }
    val siteDelays = site?.delays
    val storedRows = groupState.rows
    val rows = remember(storedRows, siteDelays) {
        if (siteDelays == null) {
            storedRows
        } else {
            val byGuid = storedRows.associateBy { it.guid }
            SiteCheck.order(storedRows.map { it.guid }, siteDelays).mapNotNull { byGuid[it] }
        }
    }
    // v2pher: the order of a site check is no stored order, so nothing is dragged in it
    val canReorder = site == null && groupState.canReorder(groupId, searchQuery)
    val groupLocateTarget = locateTarget?.takeIf { it.groupId == groupId }
    val actions = remember(
        onSelectServer,
        onEditServer,
        onShareServer,
        onMoreServer,
        onRemoveServer,
        onTestServer,
    ) {
        ServerRowActions(
            select = onSelectServer,
            edit = onEditServer,
            share = onShareServer,
            more = onMoreServer,
            remove = onRemoveServer,
            test = onTestServer,
        )
    }

    ServerListPage(
        rows = rows,
        selectedGuid = selectedGuid,
        locateTarget = groupLocateTarget,
        canReorder = canReorder,
        doubleColumnDisplay = doubleColumnDisplay,
        actions = actions,
        onLocateHandled = { groupLocateTarget?.let { mainViewModel.onAction(MainAction.LocateHandled(it)) } },
        onMoveServer = { from, to ->
            mainViewModel.onAction(MainAction.MoveServer(groupId, from, to))
        },
        contentPadding = contentPadding,
        site = site,
        header = header,
    )
}

private class ServerRowActions(
    val select: (String) -> Unit,
    val edit: (String, ProfileItem) -> Unit,
    val share: (String, ProfileItem) -> Unit,
    val more: (String, ProfileItem) -> Unit,
    val remove: (String, String) -> Unit,
    val test: (String) -> Unit,
)

@Composable
private fun ServerListPage(
    rows: List<ServerRowUiModel>,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    canReorder: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    onLocateHandled: () -> Unit,
    onMoveServer: (String, String) -> Unit,
    contentPadding: PaddingValues,
    site: SiteCheckUiState?,
    header: (@Composable () -> Unit)?,
) {
    // The header's key is no string, so a drag over it moves nothing
    fun move(from: Any?, to: Any?) {
        if (from is String && to is String) onMoveServer(from, to)
    }

    // The items that stand before the first server in the list
    val leadingItems = if (header != null) 1 else 0
    val siteHost = site?.host
    val siteRunning = site?.running == true

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    if (doubleColumnDisplay) {
        val reorderableGridState = if (canReorder) {
            rememberReorderableLazyGridState(gridState) { from, to ->
                move(from.key, to.key)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, gridState, leadingItems, onLocateHandled)

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(gridState),
            contentPadding = contentPadding
        ) {
            if (header != null) {
                item(key = HEADER_ITEM_KEY, span = { GridItemSpan(maxLineSpan) }) {
                    header()
                }
            }
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { _, row ->
                val content: @Composable () -> Unit = {
                    ServerItemColumn(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        doubleColumnDisplay = true,
                        actions = actions,
                        siteHost = siteHost,
                        siteDelayMillis = site?.delays?.get(row.guid),
                        siteRunning = siteRunning,
                    )
                }
                if (canReorder && reorderableGridState != null) {
                    ReorderableItem(
                        reorderableGridState,
                        key = row.guid
                    ) { isDragging ->
                        ReorderableGridItem(
                            scope = this,
                            isDragging = isDragging
                        ) { content() }
                    }
                } else {
                    content()
                }
            }
        }
    } else {
        val reorderableState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to ->
                move(from.key, to.key)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, listState, leadingItems, onLocateHandled)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = contentPadding
        ) {
            if (header != null) {
                item(key = HEADER_ITEM_KEY) {
                    header()
                }
            }
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { _, row ->
                if (canReorder && reorderableState != null) {
                    ReorderableItem(
                        reorderableState,
                        key = row.guid
                    ) { isDragging ->
                        ReorderableListItem(
                            scope = this,
                            isDragging = isDragging
                        ) {
                            ServerItemRow(
                                row = row,
                                isSelected = row.guid == selectedGuid,
                                actions = actions,
                                siteHost = siteHost,
                                siteDelayMillis = site?.delays?.get(row.guid),
                                siteRunning = siteRunning,
                            )
                        }
                    }
                } else {
                    ServerItemRow(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        actions = actions,
                        siteHost = siteHost,
                        siteDelayMillis = site?.delays?.get(row.guid),
                        siteRunning = siteRunning,
                    )
                }
            }
        }
    }
}

/** Brings the server [target] names into view; [leadingItems] stand before the first server in the list. */
@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyListState,
    leadingItems: Int,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        // The first server is shown with what stands before it: the list goes to its top
        if (index == 0) {
            state.scrollToItem(0, 0)
        } else {
            state.scrollToItem(index + leadingItems, -state.layoutInfo.viewportSize.height / 3)
        }
        onHandled()
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyGridState,
    leadingItems: Int,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        // The first server is shown with what stands before it: the list goes to its top
        if (index == 0) {
            state.scrollToItem(0, 0)
        } else {
            state.scrollToItem(index + leadingItems, -state.layoutInfo.viewportSize.height / 3)
        }
        onHandled()
    }
}

@Composable
private fun ServerItemRow(
    row: ServerRowUiModel,
    isSelected: Boolean,
    actions: ServerRowActions,
    siteHost: String?,
    siteDelayMillis: Long?,
    siteRunning: Boolean,
) {
    ServerListItem(
        row = row,
        isSelected = isSelected,
        doubleColumnDisplay = false,
        actions = actions,
        siteHost = siteHost,
        siteDelayMillis = siteDelayMillis,
        siteRunning = siteRunning,
    )
}

@Composable
private fun ServerItemColumn(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    siteHost: String?,
    siteDelayMillis: Long?,
    siteRunning: Boolean,
) {
    Column {
        ServerListItem(
            row = row,
            isSelected = isSelected,
            doubleColumnDisplay = doubleColumnDisplay,
            actions = actions,
            siteHost = siteHost,
            siteDelayMillis = siteDelayMillis,
            siteRunning = siteRunning,
        )
    }
}

/**
 * v2pher: a server is a card, the one the desktop app draws (ServerCard.cs): where it is, its name and what it is,
 * whether it is fit to connect through, how much went through it and for how long, and what can be done with it.
 * A tap on the card uses the server. While the site [siteHost] is checked, the card says whether its server opens
 * that site, [siteDelayMillis] being its answer, in place of what the ordinary test found.
 */
@Composable
private fun ServerListItem(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    siteHost: String?,
    siteDelayMillis: Long?,
    siteRunning: Boolean,
) {
    val selectedStateDescription = if (isSelected) stringResource(R.string.acc_selected_server) else null
    val flag = remember(row.remarks) { V2pherFlags.flagIn(row.remarks) }
    val name = remember(row.remarks) { V2pherFlags.withoutFlag(row.remarks) }
    val country = remember(flag) {
        val code = flagCountryCode(flag)
        if (code.isEmpty()) "Location not known yet" else V2pher.countryNameOf(code)
    }
    val meta = remember(row.typeDescription, row.statistics) { serverMetaLine(row.typeDescription, row.statistics) }
    val usage = remember(row.guid, isSelected) { UsageReporter.usageOf(row.guid) }
    val usedBytes = if (usage == null) 0L else usage.up + usage.down
    val status = serverCardStatus(row.testDelayMillis, siteHost, siteDelayMillis, siteRunning)
    val statusColor = when (status.tone) {
        ServerCardTone.Good -> V2pher.Green
        ServerCardTone.Slow -> V2pher.Yellow
        ServerCardTone.Bad -> V2pher.Red
        ServerCardTone.Idle -> V2pher.Dim
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (doubleColumnDisplay) 4.dp else V2pherPageMargin, vertical = 6.dp)
            .clip(V2pher.Panel)
            .background(V2pher.SurfaceLow)
            .border(1.dp, if (isSelected) V2pher.Green else V2pher.Edge, V2pher.Panel)
            .semantics {
                if (selectedStateDescription != null) {
                    stateDescription = selectedStateDescription
                }
            }
            .clickable { actions.select(row.guid) }
            .padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 14.dp),
    ) {
        // Where it is, and whether it is the one in use
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (flag.isNotEmpty()) {
                Text(flag, fontSize = 18.sp)
            } else {
                Box(
                    Modifier
                        .size(width = 26.dp, height = 18.dp)
                        .border(1.dp, NoFlagEdge, RoundedCornerShape(2.dp))
                )
            }
            Spacer(Modifier.width(9.dp))
            V2pherEyebrow(country, Modifier.weight(1f))
            if (isSelected) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .border(1.dp, V2pher.Green, RoundedCornerShape(5.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    V2pherTag("In use", V2pher.Green)
                }
            }
            IconButton(onClick = { actions.more(row.guid, row.profile) }, Modifier.size(40.dp)) {
                Icon(
                    painterResource(R.drawable.ic_more_vert_24dp),
                    stringResource(R.string.acc_more),
                    Modifier.size(20.dp),
                    tint = V2pher.Dim,
                )
            }
        }
        Column(Modifier.padding(end = 8.dp)) {
            Spacer(Modifier.height(4.dp))
            Text(
                name.ifBlank { row.remarks.ifBlank { "Server" } },
                color = V2pher.Text,
                fontFamily = V2pher.Sans,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                meta,
                color = V2pher.Dim,
                fontFamily = V2pher.Mono,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Whether it is fit to connect through
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = buildAnnotatedString {
                        append(status.lead)
                        withStyle(SpanStyle(fontFamily = V2pher.Mono)) {
                            append(status.number)
                        }
                    },
                    color = statusColor,
                    fontFamily = V2pher.Sans,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // How much it was used
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(CardRule)
            )
            Spacer(Modifier.height(10.dp))
            Row {
                Column(Modifier.weight(1f)) {
                    V2pherEyebrow("Data used")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (usedBytes > 0L) V2pher.bytesText(usedBytes) else "Nothing yet",
                        color = V2pher.Text,
                        fontFamily = V2pher.Mono,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    V2pherEyebrow("Time connected")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        serverTimeText(usage?.seconds ?: 0L),
                        color = V2pher.Text,
                        fontFamily = V2pher.Mono,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // What can be done with it; the rest is behind the dots at the top of the card
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isSelected) {
                    V2pherPrimaryButton(text = "Use this server", onClick = { actions.select(row.guid) })
                }
                V2pherOutlineButton(text = "Test", onClick = { actions.test(row.guid) })
                if (!doubleColumnDisplay) {
                    V2pherTextAction(text = "Edit", onClick = { actions.edit(row.guid, row.profile) })
                }
            }
        }
    }
}

internal suspend fun PagerState.navigateToPageOptimized(
    targetPage: Int,
    animateAdjacentPage: Boolean = true
) {
    if (pageCount <= 0) return
    val target = targetPage.coerceIn(0, pageCount - 1)
    val current = settledPage.coerceIn(0, pageCount - 1)
    if (target == current) return

    if (abs(target - current) == 1 && animateAdjacentPage) {
        animateScrollToPage(target)
    } else {
        scrollToPage(target)
    }
}
