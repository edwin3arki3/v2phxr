package com.v2ray.ang.ui.mobile

import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppDropdownMenuItems
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherField
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherSwitchPill
import com.v2ray.ang.ui.mobile.compose.V2pherTag
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.AppIconFetcher
import com.v2ray.ang.vm.PerAppProxyViewModel

private enum class PerAppMenuAction(@StringRes val labelRes: Int) {
    SelectAll(R.string.menu_item_select_all),
    InvertSelection(R.string.menu_item_invert_selection),
    SelectProxyApps(R.string.menu_item_select_proxy_app),
    ImportSelection(R.string.menu_item_import_proxy_app),
    ExportSelection(R.string.menu_item_export_proxy_app)
}

class PerAppProxyActivity : BaseComponentActivity() {

    private val viewModel: PerAppProxyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.loadApps()
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val blacklist by viewModel.blacklist.collectAsStateWithLifecycle()
        val perAppProxyEnabled by viewModel.perAppProxyEnabled.collectAsStateWithLifecycle()
        val bypassApps by viewModel.bypassApps.collectAsStateWithLifecycle()
        val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

        PerAppProxyScreen(
            apps = apps,
            isLoading = isLoading,
            blacklist = blacklist,
            perAppProxyEnabled = perAppProxyEnabled,
            bypassApps = bypassApps,
            searchQuery = searchQuery,
            onBackClick = { finish() },
            onPerAppProxyChanged = { viewModel.setPerAppProxyEnabled(it) },
            onBypassAppsChanged = { viewModel.setBypassAppsEnabled(it) },
            onToggleApp = { viewModel.toggle(it) },
            onSearch = { viewModel.filterApps(it) },
            onSelectAll = { viewModel.selectAll() },
            onInvertSelection = { viewModel.invertSelection() },
            onSelectProxyAuto = { viewModel.selectProxyAppAuto() },
            onImportProxyApp = { viewModel.importProxyApp() },
            onExportProxyApp = { viewModel.exportProxyApp() }
        )
    }
}

/**
 * v2pher: the Excluded apps page, drawn as the desktop app draws it: the page named in big letters, the master
 * switch as an outlined button, a field to search with, and the apps as rows parted by lines.
 *
 * Android has two ways to read the chosen apps, and the page words itself after the one in use: with
 * [bypassApps] the chosen apps go around the VPN (they are excluded); without it only the chosen apps use the VPN.
 */
@Composable
fun PerAppProxyScreen(
    apps: List<AppInfo>,
    isLoading: Boolean,
    blacklist: Set<String>,
    perAppProxyEnabled: Boolean,
    bypassApps: Boolean,
    searchQuery: String,
    onBackClick: () -> Unit,
    onPerAppProxyChanged: (Boolean) -> Unit,
    onBypassAppsChanged: (Boolean) -> Unit,
    onToggleApp: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onSelectProxyAuto: () -> Unit,
    onImportProxyApp: () -> Unit,
    onExportProxyApp: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val chosen = blacklist.size
    val chosenWord = if (bypassApps) "EXCLUDED" else "SELECTED"
    val eyebrow = when (chosen) {
        0 -> "NO APPS $chosenWord"
        1 -> "1 APP $chosenWord"
        else -> "$chosen APPS $chosenWord"
    }
    val lead = when {
        bypassApps && perAppProxyEnabled -> "These apps go around the VPN and use your real IP."
        bypassApps -> "Exclusions are off, so every app uses the VPN. Turned on, the apps chosen here go around the VPN and use your real IP."
        perAppProxyEnabled -> "Only these apps use the VPN. Every other app goes around it and uses your real IP."
        else -> "The selection is off, so every app uses the VPN. Turned on, only the apps chosen here use the VPN."
    } + " Every change is saved at once and applies the next time the VPN connects."

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = NavigationBarsBottomPadding()
        ) {
            // No package is named without a dot, so this key meets none of the apps'
            item(key = "page_header") {
                Column {
                    V2pherPageHeader(
                        eyebrow = eyebrow,
                        title = if (bypassApps) "Excluded apps" else "Apps on the VPN",
                        lead = lead,
                        onBack = onBackClick,
                    ) {
                        V2pherSwitchPill(
                            text = when {
                                bypassApps -> if (perAppProxyEnabled) "Exclusions on" else "Exclusions off"
                                else -> if (perAppProxyEnabled) "Selection on" else "Selection off"
                            },
                            checked = perAppProxyEnabled,
                            onCheckedChange = onPerAppProxyChanged
                        )
                        V2pherSwitchPill(
                            text = "Chosen apps skip the VPN",
                            checked = bypassApps,
                            onCheckedChange = onBypassAppsChanged
                        )
                        Box {
                            V2pherOutlineButton(text = "More", onClick = { showMenu = true })
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                containerColor = V2pher.SurfaceHigh
                            ) {
                                AppDropdownMenuItems(PerAppMenuAction.entries, { it.labelRes }) { action ->
                                    showMenu = false
                                    when (action) {
                                        PerAppMenuAction.SelectAll -> onSelectAll()
                                        PerAppMenuAction.InvertSelection -> onInvertSelection()
                                        PerAppMenuAction.SelectProxyApps -> onSelectProxyAuto()
                                        PerAppMenuAction.ImportSelection -> onImportProxyApp()
                                        PerAppMenuAction.ExportSelection -> onExportProxyApp()
                                    }
                                }
                            }
                        }
                        V2pherTextAction(text = "What do these mean?", onClick = { showInfoDialog = true })
                    }
                    V2pherField(
                        value = searchQuery,
                        onValueChange = onSearch,
                        placeholder = "Search the apps",
                        modifier = Modifier.padding(horizontal = V2pherPageMargin)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (isLoading) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp),
                            color = V2pher.Green,
                            trackColor = V2pher.Edge
                        )
                    } else {
                        V2pherRowDivider()
                    }
                    if (apps.isEmpty() && !isLoading) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No app has that name." else "No apps to show.",
                            modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 20.dp),
                            color = V2pher.Dim,
                            fontFamily = V2pher.Sans,
                            fontSize = 14.sp
                        )
                    }
                }
            }
            items(items = apps, key = { it.packageName }) { app ->
                PerAppRow(
                    app = app,
                    checked = blacklist.contains(app.packageName),
                    bypassApps = bypassApps,
                    onToggle = { onToggleApp(app.packageName) }
                )
                V2pherRowDivider()
            }
        }
    }

    if (showInfoDialog) {
        ConfirmDialog(
            message = stringResource(R.string.summary_pref_per_app_proxy),
            dismissText = null,
            onConfirm = {},
            onDismiss = { showInfoDialog = false },
        )
    }
}

/** One app: its icon, its name and package, whether it is chosen, and the word that changes that. */
@Composable
private fun PerAppRow(
    app: AppInfo,
    checked: Boolean,
    bypassApps: Boolean,
    onToggle: () -> Unit
) {
    val context = LocalContext.current
    val icon = remember(app.packageName) {
        ImageRequest.Builder(context)
            .data("appicon:${app.packageName}")
            .fetcherFactory(AppIconFetcher.Factory(context))
            .build()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = V2pherPageMargin, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(V2pher.Control)
                .background(V2pher.Surface)
                .border(1.dp, V2pher.Edge, V2pher.Control),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = icon,
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                contentScale = ContentScale.Fit,
                error = painterResource(R.drawable.ic_image_24dp),
                fallback = painterResource(R.drawable.ic_image_24dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.appName,
                    modifier = Modifier.weight(1f, fill = false),
                    color = V2pher.Text,
                    fontFamily = V2pher.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (checked) {
                    Spacer(modifier = Modifier.width(8.dp))
                    V2pherTag(
                        text = if (bypassApps) "EXCLUDED" else "ON THE VPN",
                        color = if (bypassApps) V2pher.Yellow else V2pher.Green
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = app.packageName,
                color = V2pher.Dim,
                fontFamily = V2pher.Mono,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        // The word says what a tap on the row does; the row is the control
        Text(
            text = when {
                checked -> "Remove"
                bypassApps -> "Exclude"
                else -> "Add"
            },
            color = if (checked) V2pher.Dim else V2pher.Text,
            fontFamily = V2pher.Sans,
            fontWeight = if (checked) FontWeight.Medium else FontWeight.SemiBold,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

