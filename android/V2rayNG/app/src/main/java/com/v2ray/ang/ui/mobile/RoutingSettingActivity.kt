package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.enums.RoutingType
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppDropdownMenuItems
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.ReorderableListItem
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPanel
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherSelectField
import com.v2ray.ang.ui.mobile.compose.V2pherSwitch
import com.v2ray.ang.ui.mobile.compose.V2pherTag
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.vm.RoutingSettingsViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.v2ray.ang.vm.RoutingEditRepository

private enum class RoutingMenuAction(@StringRes val labelRes: Int) {
    ImportPredefined(R.string.routing_settings_import_predefined_rulesets),
    ImportClipboard(R.string.routing_settings_import_rulesets_from_clipboard),
    ImportQRCode(R.string.routing_settings_import_rulesets_from_qrcode),
    ExportClipboard(R.string.routing_settings_export_rulesets_to_clipboard)
}

private enum class RoutingPreset(val type: RoutingType, @StringRes val labelRes: Int) {
    ChinaWhitelist(RoutingType.WHITE, R.string.routing_preset_china_whitelist),
    ChinaBlacklist(RoutingType.BLACK, R.string.routing_preset_china_blacklist),
    Global(RoutingType.GLOBAL, R.string.routing_preset_global),
    IranWhitelist(RoutingType.WHITE_IRAN, R.string.routing_preset_iran_whitelist),
    RussiaWhitelist(RoutingType.WHITE_RUSSIA, R.string.routing_preset_russia_whitelist)
}

class RoutingSettingActivity : HelperBaseComponentActivity() {
    private val viewModel: RoutingSettingsViewModel by viewModels {
        viewModelFactory {
            initializer { RoutingSettingsViewModel(application, RoutingEditRepository()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        RoutingSettingScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onAddRule = { startActivity(Intent(this, RoutingEditActivity::class.java)) },
            onEditRule = { position, id ->
                // PattNG: with the rule's id, by which the editor finds it, the list's order having maybe changed since.
                startActivity(Intent(this, RoutingEditActivity::class.java).putExtra("position", position).putExtra(EXTRA_RULE_ID, id))
            },
            onDomainStrategySelected = { value -> viewModel.setDomainStrategy(value) },
            onImportPredefined = { type -> viewModel.importPredefined(type) },
            onImportClipboard = { viewModel.importFromClipboard() },
            onImportQRcode = { importQRcode() },
            onExportClipboard = { viewModel.exportToClipboard() }
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.reload()
    }

    private fun importQRcode() {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                viewModel.importRulesets(scanResult)
            }
        }
    }
}

/**
 * v2pher: the Routing page, drawn as the desktop app draws it: the page named in big letters, its actions as
 * buttons, the domain strategy on a panel, and the rules as rows parted by lines.
 */
@Composable
fun RoutingSettingScreen(
    viewModel: RoutingSettingsViewModel,
    onBackClick: () -> Unit,
    onAddRule: () -> Unit,
    onEditRule: (position: Int, id: String) -> Unit,
    onDomainStrategySelected: (String) -> Unit,
    onImportPredefined: (RoutingType) -> Unit,
    onImportClipboard: () -> Unit,
    onImportQRcode: () -> Unit,
    onExportClipboard: () -> Unit
) {
    val rulesets by viewModel.rulesetsFlow.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val domainStrategy by viewModel.domainStrategy.collectAsStateWithLifecycle()
    var showMenu by remember { mutableStateOf(false) }
    var showPresetDialog by remember { mutableStateOf(false) }
    var showStrategyDialog by remember { mutableStateOf(false) }

    val domainStrategies = stringArrayResource(R.array.routing_domain_strategy).toList()
    // The strategy shown is the one stored, or the first when what is stored is none of them
    val shownStrategy = domainStrategies.find { it == domainStrategy } ?: domainStrategies.firstOrNull()
    val menuActions = remember { RoutingMenuAction.entries.filter { it != RoutingMenuAction.ImportPredefined } }
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        // Lazy list indices include the preceding non-rule content, so resolve the stable rule keys.
        // PattNG: by the ids, which the view model finds in the list it holds.
        viewModel.move(from.key as? String ?: return@rememberReorderableLazyListState, to.key as? String ?: return@rememberReorderableLazyListState)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(lazyListState),
            contentPadding = NavigationBarsBottomPadding()
        ) {
            item(key = "page_header") {
                V2pherPageHeader(
                    eyebrow = when (rulesets.size) {
                        0 -> "NO RULES"
                        1 -> "1 RULE"
                        else -> "${rulesets.size} RULES"
                    },
                    title = "Routing",
                    lead = "A rule decides which sites go through the VPN, which connect directly and which are blocked. " +
                        "The first rule that matches wins.",
                    onBack = onBackClick,
                ) {
                    V2pherPrimaryButton(text = "New rule", onClick = onAddRule)
                    V2pherOutlineButton(text = "Import the built-in rules", onClick = { showPresetDialog = true })
                    Box {
                        V2pherOutlineButton(text = "More", onClick = { showMenu = true })
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            containerColor = V2pher.SurfaceHigh
                        ) {
                            AppDropdownMenuItems(menuActions, { it.labelRes }) { action ->
                                showMenu = false
                                when (action) {
                                    RoutingMenuAction.ImportPredefined -> showPresetDialog = true
                                    RoutingMenuAction.ImportClipboard -> onImportClipboard()
                                    RoutingMenuAction.ImportQRCode -> onImportQRcode()
                                    RoutingMenuAction.ExportClipboard -> onExportClipboard()
                                }
                            }
                        }
                    }
                }
            }
            item(key = "domain_strategy") {
                V2pherPanel(
                    caption = "DOMAIN STRATEGY",
                    modifier = Modifier.padding(horizontal = V2pherPageMargin)
                ) {
                    Text(
                        text = "How a domain name is matched against rules that are written for IP addresses.",
                        color = V2pher.Dim,
                        fontFamily = V2pher.Sans,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    V2pherSelectField(value = shownStrategy.orEmpty(), onClick = { showStrategyDialog = true })
                }
            }
            item(key = "rules_caption") {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 28.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        V2pherEyebrow(text = "RULES, READ FROM THE TOP", modifier = Modifier.weight(1f))
                        V2pherEyebrow(text = "HOLD TO MOVE")
                    }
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
                }
            }

            itemsIndexed(
                items = rulesets,
                key = { _, ruleset -> ruleset.id }
            ) { index, ruleset ->
                ReorderableItem(reorderableState, key = ruleset.id) { isDragging ->
                    ReorderableListItem(
                        scope = this,
                        isDragging = isDragging
                    ) {
                        RoutingRulesetItem(
                            ruleset = ruleset,
                            onEdit = { onEditRule(index, ruleset.id) },
                            onEnabledChange = { checked ->
                                viewModel.update(ruleset.copy(enabled = checked))
                            }
                        )
                    }
                    V2pherRowDivider()
                }
            }
        }
    }

    if (showStrategyDialog) {
        SelectListDialog(
            title = stringResource(R.string.routing_settings_domain_strategy),
            options = domainStrategies,
            optionText = { it },
            selectedOption = shownStrategy,
            onSelected = { value ->
                showStrategyDialog = false
                onDomainStrategySelected(value)
            },
            onDismiss = { showStrategyDialog = false },
            showRadio = true
        )
    }

    if (showPresetDialog) {
        SelectListDialog(
            title = stringResource(R.string.routing_settings_import_predefined_rulesets),
            options = RoutingPreset.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { preset ->
                showPresetDialog = false
                onImportPredefined(preset.type)
            },
            onDismiss = { showPresetDialog = false }
        )
    }
}

/** One rule: its name, what it matches, where it sends that, and its switch. */
@Composable
private fun RoutingRulesetItem(
    ruleset: RulesetItem,
    onEdit: () -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    val enabled = ruleset.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ruleset.remarks ?: "",
                    modifier = Modifier.weight(1f, fill = false),
                    color = if (enabled) V2pher.Text else V2pher.Dim,
                    fontFamily = V2pher.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (ruleset.locked == true) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_lock_24dp),
                        contentDescription = stringResource(R.string.acc_locked),
                        modifier = Modifier.size(14.dp),
                        tint = V2pher.Dim
                    )
                }
            }
            // What the rule matches: its domains, or else its addresses, its apps, its ports
            val matches = ruleset.domain?.joinToString(", ")
                ?: ruleset.ip?.joinToString(", ")
                ?: ruleset.process?.joinToString(", ")
                ?: ruleset.port
                ?: ""
            if (matches.isNotEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = matches,
                    color = V2pher.Dim,
                    fontFamily = V2pher.Mono,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (ruleset.outboundTag.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                V2pherTag(
                    text = ruleset.outboundTag,
                    color = when {
                        !enabled -> V2pher.Dim
                        ruleset.outboundTag == AppConfig.TAG_PROXY -> V2pher.Green
                        ruleset.outboundTag == AppConfig.TAG_DIRECT -> V2pher.Dim
                        ruleset.outboundTag == AppConfig.TAG_BLOCKED -> V2pher.Red
                        else -> V2pher.Text
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))
        V2pherTextAction(text = stringResource(R.string.acc_edit), onClick = onEdit)
        V2pherSwitch(checked = enabled, onCheckedChange = onEnabledChange)
    }
}

