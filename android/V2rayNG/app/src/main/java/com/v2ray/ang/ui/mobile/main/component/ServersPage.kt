package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.handler.SiteCheck
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherField
import com.v2ray.ang.ui.mobile.compose.V2pherFlags
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.SiteCheckUiState
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.launch

/*
 * v2pher: the Servers page, the one the desktop app has (ProfilesView.axaml), in one column: the heading and what
 * is done most, the search, the groups, the bar that checks a site across the servers, then the server cards. All
 * of it but the cards is the first item of the list, and scrolls away with it.
 */

/** What "More" holds: what is done to the servers rarely. The rest of the menu has a button of its own. */
private val ServersOverflowActions = listOf(
    MainMoreMenuAction.TestAll,
    MainMoreMenuAction.LocateSelected,
    MainMoreMenuAction.ExportAll,
    MainMoreMenuAction.DeleteDuplicate,
    MainMoreMenuAction.DeleteInvalid,
    MainMoreMenuAction.DeleteAll,
    MainMoreMenuAction.RestartService,
)

/** What the native test takes for a site that opened, which is less than the desktop app does. */
private const val SITE_RULE_NOTE =
    "A server opens the site when the site answers through it with its page (HTTP 200 or 204). " +
        "An error page or a block page, such as 403, counts as not opening."

/** The room the line that says a test is running takes at the bottom of the page. */
private val WorkingStripRoom = 68.dp

@Composable
internal fun ServersPage(
    uiState: MainUiState,
    statusText: String,
    isLoading: Boolean,
    pagerState: PagerState,
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onMoreMenuAction: (MainMoreMenuAction) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onMoreServer: (String, ProfileItem) -> Unit,
    onRemoveServer: (String, String) -> Unit,
) {
    val groups = uiState.groups
    val site = uiState.siteCheck
    val scope = rememberCoroutineScope()
    // The search as typed; the view model filters by it a moment later
    var searchText by rememberSaveable { mutableStateOf(uiState.searchQuery) }
    var siteBarOpen by rememberSaveable { mutableStateOf(false) }
    var siteAddress by rememberSaveable { mutableStateOf("") }
    var siteMessage by rememberSaveable { mutableStateOf("") }
    val working = uiState.isTesting || isLoading
    val selectedTabIndex = if (groups.isEmpty()) 0 else pagerState.currentPage.coerceIn(0, groups.lastIndex)

    val header: @Composable (GroupMapItem?) -> Unit = { group ->
        ServersPageHeader(
            group = group,
            groups = groups,
            selectedTabIndex = selectedTabIndex,
            mainViewModel = mainViewModel,
            searchText = searchText,
            onSearchTextChange = { text ->
                searchText = text
                onAction(MainAction.Search(text))
            },
            site = site,
            showSiteBar = siteBarOpen || site != null,
            siteAddress = siteAddress,
            siteMessage = siteMessage,
            onSiteAddressChange = { text ->
                siteAddress = text
                siteMessage = ""
            },
            onSiteMessage = { text -> siteMessage = text },
            onOpenSiteBar = { siteBarOpen = true },
            onCloseSiteBar = {
                siteBarOpen = false
                siteMessage = ""
                onAction(MainAction.EndSiteCheck)
            },
            onTabClick = { targetIndex ->
                scope.launch {
                    pagerState.navigateToPageOptimized(
                        targetPage = targetIndex,
                        animateAdjacentPage = true
                    )
                }
            },
            onAction = onAction,
            onNavigate = onNavigate,
            onMoreMenuAction = onMoreMenuAction,
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        if (groups.isEmpty()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                header(null)
            }
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = true,
                beyondViewportPageCount = 1,
                key = { page -> groups.getOrNull(page)?.id ?: "group-page-$page" }
            ) { page ->
                val group = groups.getOrNull(page) ?: return@HorizontalPager

                GroupPagerPage(
                    groupId = group.id,
                    mainViewModel = mainViewModel,
                    selectedGuid = uiState.selectedGuid,
                    locateTarget = uiState.locateTarget,
                    // One column: a card needs the width of the phone
                    doubleColumnDisplay = false,
                    searchQuery = uiState.searchQuery,
                    onSelectServer = { guid -> onAction(MainAction.SelectServer(guid)) },
                    onEditServer = { guid, profile -> onAction(MainAction.EditServer(guid, profile)) },
                    onShareServer = onShareServer,
                    onMoreServer = onMoreServer,
                    onRemoveServer = onRemoveServer,
                    contentPadding = PaddingValues(
                        start = 0.dp,
                        top = 0.dp,
                        end = 0.dp,
                        bottom = if (working) WorkingStripRoom + 16.dp else 16.dp
                    ),
                    onTestServer = { guid -> onAction(MainAction.TestServer(guid)) },
                    siteCheck = site,
                    header = { header(group) },
                )
            }
        }

        if (working) {
            WorkingStrip(
                text = when {
                    !uiState.isTesting -> "Working"
                    site != null && site.running -> "Checking ${site.host}: $statusText"
                    else -> statusText
                },
                showStop = uiState.isTesting,
                onStop = { onAction(MainAction.CancelTesting) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** The line at the bottom of the page while a test runs or the servers are being worked on, with a way to stop a test. */
@Composable
private fun WorkingStrip(text: String, showStop: Boolean, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .padding(horizontal = V2pherPageMargin, vertical = 10.dp)
            .fillMaxWidth()
            .clip(V2pher.Panel)
            .background(V2pher.SurfaceHigh)
            .border(1.dp, V2pher.Edge, V2pher.Panel)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 12.dp),
            color = V2pher.Text,
            fontFamily = V2pher.Mono,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (showStop) {
            V2pherTextAction(text = "Stop", onClick = onStop, color = V2pher.Text)
        } else {
            Spacer(Modifier.height(40.dp))
        }
    }
}

/**
 * Everything of the page above the cards of the group [group], null when there is no group at all: the heading
 * with the page's actions, the search, the groups, the site bar when [showSiteBar], and a note when the group has
 * no server to show.
 */
@Composable
private fun ServersPageHeader(
    group: GroupMapItem?,
    groups: List<GroupMapItem>,
    selectedTabIndex: Int,
    mainViewModel: MainViewModel,
    searchText: String,
    onSearchTextChange: (String) -> Unit,
    site: SiteCheckUiState?,
    showSiteBar: Boolean,
    siteAddress: String,
    siteMessage: String,
    onSiteAddressChange: (String) -> Unit,
    onSiteMessage: (String) -> Unit,
    onOpenSiteBar: () -> Unit,
    onCloseSiteBar: () -> Unit,
    onTabClick: (Int) -> Unit,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onMoreMenuAction: (MainMoreMenuAction) -> Unit,
) {
    val groupId = group?.id.orEmpty()
    val groupStateFlow = remember(groupId, mainViewModel) { mainViewModel.serverGroupState(groupId) }
    val groupState by groupStateFlow.collectAsStateWithLifecycle()
    val rows = groupState.rows
    // The group the site is checked across, which is this one unless the page was swiped since
    val siteGroupId = site?.groupId ?: groupId
    val siteGroupStateFlow = remember(siteGroupId, mainViewModel) { mainViewModel.serverGroupState(siteGroupId) }
    val siteGroupState by siteGroupStateFlow.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var showImportMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        V2pherPageHeader(
            eyebrow = if (rows.size == 1) "1 server in this group" else "${rows.size} servers in this group",
            title = "Servers",
            lead = "Pick the server the switch on Home connects through.",
        ) {
            Box {
                V2pherPrimaryButton(text = "Add a server", onClick = { showImportMenu = true })
                DropdownMenu(
                    expanded = showImportMenu,
                    onDismissRequest = { showImportMenu = false },
                    containerColor = V2pher.SurfaceHigh,
                ) {
                    ImportMenuContent(
                        onAction = { action ->
                            showImportMenu = false
                            onAction(action)
                        }
                    )
                }
            }
            V2pherOutlineButton(text = "Test all", onClick = { onAction(MainAction.TestRealAllServers) })
            V2pherOutlineButton(text = "Check a site", onClick = onOpenSiteBar)
            V2pherOutlineButton(
                text = "Update subscriptions",
                onClick = { onMoreMenuAction(MainMoreMenuAction.UpdateSubscriptions) },
            )
            V2pherOutlineButton(
                text = "Sort by delay",
                onClick = { onMoreMenuAction(MainMoreMenuAction.SortByTestResults) },
            )
            Box {
                V2pherTextAction(text = "More", onClick = { showMoreMenu = true })
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { showMoreMenu = false },
                    containerColor = V2pher.SurfaceHigh,
                ) {
                    ServersOverflowActions.forEach { action ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(action.labelRes),
                                    color = V2pher.Text,
                                    fontFamily = V2pher.Sans,
                                )
                            },
                            onClick = {
                                showMoreMenu = false
                                onMoreMenuAction(action)
                            },
                        )
                    }
                }
            }
        }

        // Finding a server, then which group
        Column(Modifier.padding(horizontal = V2pherPageMargin)) {
            V2pherRowDivider()
            Spacer(Modifier.height(12.dp))
            V2pherField(value = searchText, onValueChange = onSearchTextChange, placeholder = "Search")
        }
        Spacer(Modifier.height(6.dp))
        if (groups.isNotEmpty()) {
            GroupTabBar(
                groups = groups,
                selectedTabIndex = selectedTabIndex,
                mainViewModel = mainViewModel,
                onTabClick = onTabClick,
                trailing = {
                    // Groups are managed rarely: one quiet button holds it
                    V2pherTextAction(text = "Manage groups", onClick = { onNavigate(MainDestination.Subscriptions) })
                },
            )
        } else {
            Box(Modifier.padding(horizontal = V2pherPageMargin - 10.dp)) {
                V2pherTextAction(text = "Manage groups", onClick = { onNavigate(MainDestination.Subscriptions) })
            }
        }

        if (showSiteBar) {
            val siteText = if (site != null) {
                val asked = siteGroupState.rows
                val tally = SiteCheck.tally(asked.map { it.guid }, site.delays)
                val fastest = asked.firstOrNull { it.guid == tally.fastestGuid }
                val fastestName = if (fastest == null) {
                    ""
                } else {
                    V2pherFlags.withoutFlag(fastest.remarks).ifBlank { fastest.remarks }
                }
                SiteCheck.summary(site.host, tally, fastestName, site.running)
            } else {
                siteMessage.ifEmpty { SiteCheck.MESSAGE_IDLE }
            }
            SiteBar(
                address = siteAddress,
                onAddressChange = onSiteAddressChange,
                text = siteText,
                onCheck = {
                    val address = SiteCheck.normalise(siteAddress)
                    when {
                        !address.isValid -> onSiteMessage(address.error)
                        rows.isEmpty() -> onSiteMessage("There are no servers to ask in this group.")
                        else -> {
                            onSiteMessage("")
                            focusManager.clearFocus()
                            onAction(MainAction.CheckSite(siteAddress))
                        }
                    }
                },
                onDone = {
                    focusManager.clearFocus()
                    onCloseSiteBar()
                },
            )
        }

        if (rows.isEmpty()) {
            val searching = searchText.isNotBlank()
            Column(Modifier.padding(horizontal = V2pherPageMargin, vertical = 28.dp)) {
                Text(
                    text = if (searching) "No server matches the search" else "No servers yet",
                    color = V2pher.Text,
                    fontFamily = V2pher.Sans,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (searching) {
                        "Clear the search to see every server of this group."
                    } else {
                        "Copy a server link and tap Add a server, or scan its QR code."
                    },
                    color = V2pher.Dim,
                    fontFamily = V2pher.Sans,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        } else {
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** Checking a site across the servers: the address, the two buttons, and what came of it in [text]. */
@Composable
private fun SiteBar(
    address: String,
    onAddressChange: (String) -> Unit,
    text: String,
    onCheck: () -> Unit,
    onDone: () -> Unit,
) {
    Column(
        Modifier
            .padding(horizontal = V2pherPageMargin, vertical = 6.dp)
            .fillMaxWidth()
            .clip(V2pher.Panel)
            .background(V2pher.SurfaceLow)
            .border(1.dp, V2pher.Edge, V2pher.Panel)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        V2pherEyebrow("Site")
        Spacer(Modifier.height(8.dp))
        V2pherField(value = address, onValueChange = onAddressChange, placeholder = "reddit.com")
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V2pherPrimaryButton(text = "Check", onClick = onCheck)
            V2pherOutlineButton(text = "Done", onClick = onDone)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = SITE_RULE_NOTE,
            color = V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
    }
}
