package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.R
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.QRCodeDialog
import com.v2ray.ang.ui.mobile.compose.ReorderableListItem
import com.v2ray.ang.ui.mobile.compose.SelectListDialog
import com.v2ray.ang.ui.mobile.compose.SubscriptionUpdateDialog
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.SubscriptionsViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.v2ray.ang.vm.SubEditRepository
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.v2ray.ang.handler.BuiltinFeed
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherSwitch
import com.v2ray.ang.ui.mobile.compose.V2pherTag
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction

private enum class SubscriptionShareAction(@StringRes val labelRes: Int) {
    QRCode(R.string.share_subscription_qrcode),
    Clipboard(R.string.share_subscription_clipboard)
}

private data class SubscriptionDeleteTarget(val guid: String, val name: String)

class SubSettingActivity : BaseComponentActivity() {
    /** PattNG: the list, read and changed off the main thread, see [SubscriptionsViewModel]. */
    private val viewModel: SubscriptionsViewModel by viewModels {
        viewModelFactory {
            initializer { SubscriptionsViewModel(application, SubEditRepository()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        // PattNG: a change the storage refused is told once, each refusal by its number, so that one set again right
        // after the last was told is told too; the list shows the subscriptions as stored.
        val refusal = viewModel.refused.collectAsStateWithLifecycle().value
        val failureText = stringResource(R.string.toast_failure)
        LaunchedEffect(refusal) {
            if (refusal != null) {
                toastError(failureText)
                viewModel.onRefusalShown(refusal)
            }
        }
        SubSettingScreen(
            viewModel = viewModel,
            isLoading = isLoading,
            onBackClick = { finish() },
            onAddClick = { startActivity(Intent(this, SubEditActivity::class.java)) },
            onSubUpdate = { viewModel.updateSubscriptions() },
            onSingleSubUpdate = { subId -> viewModel.updateSubscriptions(subId) },
            onEditSub = { subId ->
                startActivity(Intent(this, SubEditActivity::class.java).putExtra("subId", subId))
            },
            onRemoveSub = { subId -> removeSub(subId) },
            onShareQRCode = viewModel::shareQRCode,
            onShareClipboard = { url -> viewModel.shareClipboard(url) }
        )
    }

    override fun onResume() {
        super.onResume()
        viewModel.onScreenShown()
        viewModel.reload()
    }

    /**
     * PattNG: what the list stores while out of sight is told to the main screen, see
     * [SubscriptionsViewModel.onScreenHidden]: this runs before the main screen gets the list's result, whether the list
     * finishes itself or the system closes it, as when the notification brings the main screen up.
     */
    override fun onPause() {
        viewModel.onScreenHidden()
        super.onPause()
    }

    private fun removeSub(subId: String) {
        viewModel.remove(subId)
    }
}

@Composable
fun SubSettingScreen(
    viewModel: SubscriptionsViewModel,
    isLoading: Boolean,
    onBackClick: () -> Unit,
    onAddClick: () -> Unit,
    onSubUpdate: () -> Unit,
    onSingleSubUpdate: (String) -> Unit,
    onEditSub: (String) -> Unit,
    onRemoveSub: (String) -> Unit,
    onShareQRCode: (String) -> Unit,
    onShareClipboard: (String) -> Unit
) {
    val subscriptions by viewModel.subsFlow.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }
    var pendingUpdateSubId by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<SubscriptionDeleteTarget?>(null) }
    // PattNG: read off the main thread with the subscriptions, see SubscriptionsViewModel.reload.
    val confirmRemove by viewModel.confirmRemove.collectAsStateWithLifecycle()

    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    val qrCodeBitmap by viewModel.qrCode.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        // PattNG: by the keys of the subscriptions, which the rows are keyed by, not by their positions.
        viewModel.move(from.key as? String ?: return@rememberReorderableLazyListState, to.key as? String ?: return@rememberReorderableLazyListState)
    }

    // v2pher: the Subscriptions page, drawn as the desktop app draws its lists: the page named in big letters, its
    // actions as buttons, and the subscriptions as rows parted by lines.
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
                Column {
                    V2pherPageHeader(
                        eyebrow = when (subscriptions.size) {
                            0 -> "NO SUBSCRIPTIONS"
                            1 -> "1 SUBSCRIPTION"
                            else -> "${subscriptions.size} SUBSCRIPTIONS"
                        },
                        title = stringResource(R.string.title_sub_setting),
                        lead = "A subscription is a web address that hands out servers. v2pher reads it again to keep them up to date.",
                        onBack = onBackClick,
                    ) {
                        val addLabel = stringResource(R.string.acc_add_subscription)
                        val updateLabel = stringResource(R.string.acc_update_subscriptions)
                        V2pherPrimaryButton(
                            text = "New subscription",
                            onClick = onAddClick,
                            modifier = Modifier.semantics { contentDescription = addLabel }
                        )
                        V2pherOutlineButton(
                            text = "Update all",
                            onClick = {
                                pendingUpdateSubId = null
                                showUpdateDialog = true
                            },
                            modifier = Modifier.semantics { contentDescription = updateLabel }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 8.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        V2pherEyebrow(text = "SUBSCRIPTIONS", modifier = Modifier.weight(1f))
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
                items = subscriptions,
                key = { _, item -> item.guid }
            ) { _, subCache ->
                ReorderableItem(reorderableState, key = subCache.guid) { isDragging ->
                    ReorderableListItem(
                        scope = this,
                        isDragging = isDragging
                    ) {
                        SubscriptionRow(
                            name = subCache.subscription.remarks,
                            url = subCache.subscription.url,
                            enabled = subCache.subscription.enabled,
                            // The app's own feed comes with the account: it is not edited, removed or switched off here.
                            builtin = subCache.guid == BuiltinFeed.SUB_ID,
                            usage = subCache.subscription.usageInfo?.let { usageInfo ->
                                val totalText = if (usageInfo.total > 0L) {
                                    usageInfo.total.toTrafficString()
                                } else {
                                    stringResource(R.string.sub_info_unlimited)
                                }
                                stringResource(R.string.sub_info_traffic, usageInfo.used.toTrafficString(), totalText)
                            },
                            updated = Utils.formatTimestamp(subCache.subscription.lastUpdated),
                            onUpdate = {
                                pendingUpdateSubId = subCache.guid
                                showUpdateDialog = true
                            },
                            onShare = { shareTarget = Pair(subCache.guid, subCache.subscription.url) },
                            onEdit = { onEditSub(subCache.guid) },
                            onRemove = {
                                if (confirmRemove) removeTarget = SubscriptionDeleteTarget(subCache.guid, subCache.subscription.remarks)
                                else onRemoveSub(subCache.guid)
                            },
                            onEnabledChange = { checked -> viewModel.setEnabled(subCache.guid, checked) }
                        )
                    }
                    V2pherRowDivider()
                }
            }
        }
    }

    if (shareTarget != null) {
        val (_, url) = shareTarget!!
        SelectListDialog(
            options = SubscriptionShareAction.entries,
            optionText = { stringResource(it.labelRes) },
            onSelected = { action ->
                shareTarget = null
                when (action) {
                    SubscriptionShareAction.QRCode -> onShareQRCode(url)
                    SubscriptionShareAction.Clipboard -> onShareClipboard(url)
                }
            },
            onDismiss = { shareTarget = null }
        )
    }

    // QR Code Dialog
    if (qrCodeBitmap != null) {
        QRCodeDialog(
            bitmap = qrCodeBitmap,
            onDismiss = viewModel::dismissQRCode
        )
    }

    removeTarget?.let { target ->
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_subscription_group),
            itemName = target.name,
            onConfirm = {
                removeTarget = null
                onRemoveSub(target.guid)
            },
            onDismiss = { removeTarget = null }
        )
    }

    if (showUpdateDialog) {
        SubscriptionUpdateDialog(
            subId = pendingUpdateSubId,
            onLoadingStateChanged = { loading -> viewModel.setLoading(loading) },
            onUpdated = { viewModel.reload() },
            storedSubscriptions = viewModel::storedSubscriptions,
            onDismiss = { showUpdateDialog = false }
        )
    }
}

/**
 * One subscription: its name, its address, what it has used and when it was last read, its switch, and its actions as
 * words. The app's own feed, [builtin], shows none of those but a tag that says where it comes from.
 */
@Composable
private fun SubscriptionRow(
    name: String,
    url: String,
    enabled: Boolean,
    builtin: Boolean,
    usage: String?,
    updated: String,
    onUpdate: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = if (builtin) 14.dp else 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = V2pherPageMargin, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = if (enabled || builtin) V2pher.Text else V2pher.Dim,
                    fontFamily = V2pher.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (url.isNotEmpty() && !builtin) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = url,
                        color = V2pher.Dim,
                        fontFamily = V2pher.Mono,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (usage != null) {
                        Text(
                            text = usage,
                            color = V2pher.Dim,
                            fontFamily = V2pher.Mono,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }
                    Text(
                        text = updated,
                        color = V2pher.Dim,
                        fontFamily = V2pher.Mono,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                if (builtin) {
                    Spacer(modifier = Modifier.height(8.dp))
                    V2pherTag(text = "FROM YOUR ACCOUNT", color = V2pher.Green)
                }
            }
            if (builtin) {
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                Spacer(modifier = Modifier.width(8.dp))
                V2pherSwitch(checked = enabled, onCheckedChange = onEnabledChange)
            }
        }
        if (!builtin) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = V2pherPageMargin - 10.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (url.isNotEmpty()) {
                    val updateLabel = stringResource(R.string.title_sub_update)
                    val shareLabel = stringResource(R.string.acc_share_subscription)
                    V2pherTextAction(
                        text = "Update",
                        onClick = onUpdate,
                        modifier = Modifier.semantics { contentDescription = updateLabel }
                    )
                    V2pherTextAction(
                        text = "Share",
                        onClick = onShare,
                        modifier = Modifier.semantics { contentDescription = shareLabel }
                    )
                }
                V2pherTextAction(text = stringResource(R.string.acc_edit), onClick = onEdit)
                V2pherTextAction(text = "Remove", onClick = onRemove, color = V2pher.Red)
            }
        }
    }
}
