package com.v2ray.ang.ui.mobile.server

import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.R
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.base.EditorOutcomeEffect
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.compose.reorderableDragHandle
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.util.UUID
import com.v2ray.ang.vm.ProfileEditorRepository
import com.v2ray.ang.vm.ServerProxyChainViewModel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEditorPage
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherFormBar
import com.v2ray.ang.ui.mobile.compose.V2pherFormFieldFill
import com.v2ray.ang.ui.mobile.compose.V2pherFormHeader
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherTag
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction

class ServerProxyChainActivity : BaseComponentActivity() {

    private val editGuid by lazy { intent.getStringExtra("guid").orEmpty() }
    private val subscriptionId by lazy { intent.getStringExtra("subscriptionId") }

    /** PattNG: the save, which outlives this activity when it is recreated, see [ServerProxyChainViewModel]. */
    private val viewModel: ServerProxyChainViewModel by viewModels {
        viewModelFactory {
            initializer {
                ServerProxyChainViewModel(application, ProfileEditorRepository(), editGuid, subscriptionId, intent.getBooleanExtra("isRunning", false))
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        // PattNG: read off the main thread, see ProfileEditorViewModel.isRunning; no delete is offered until it is known.
        val running by viewModel.isRunning.collectAsStateWithLifecycle()
        val opened by viewModel.opened.collectAsStateWithLifecycle()
        EditorOutcomeEffect(
            viewModel = viewModel,
            onSaved = { guid ->
                ProfileEditorResult.run {
                    finishSaved(
                        guid = guid,
                        restartService = viewModel.isRunning.value == true
                    )
                }
            },
            onDeleted = {
                ProfileEditorResult.run {
                    finishDeleted(editGuid)
                }
            }
        )
        // PattNG: the chain and the names of the profiles are read off the main thread; until they are, the screen waits.
        val chain = opened
        if (chain == null) {
            V2pherEditorPage(
                eyebrow = EConfigType.PROXYCHAIN.toString(),
                title = if (editGuid.isEmpty()) "New chain" else "Edit chain",
                onBack = { finish() },
                isLoading = true
            ) {}
            return
        }
        ProxyChainScreen(
            editGuid = editGuid,
            isRunning = running != false,
            initialRemarks = chain.remarks,
            initialMembers = chain.members,
            allRemarks = chain.profileNames,
            onBackClick = { finish() },
            onSave = { remarks, members -> viewModel.save(remarks, members) },
            onDelete = { viewModel.delete() }
        )
    }

    /**
     * PattNG: the screen closes only once the save or the delete that runs has written, telling the screen it returns
     * to what it did, see [com.v2ray.ang.vm.EditorViewModel.leaveScreen].
     */
    override fun finish() {
        if (viewModel.leaveScreen()) super.finish()
    }
}

@Composable
fun ProxyChainScreen(
    editGuid: String,
    isRunning: Boolean,
    initialRemarks: String,
    initialMembers: List<String>,
    allRemarks: List<String>,
    onBackClick: () -> Unit,
    onSave: (String, List<String>) -> Unit,
    onDelete: () -> Unit
) {
    var remarks by rememberSaveable { mutableStateOf(initialRemarks) }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var members by rememberSaveable { mutableStateOf(initialMembers) }
    var memberKeys by rememberSaveable { mutableStateOf(List(initialMembers.size) { UUID.randomUUID().toString() }) }
    var showProfileDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var memberToDeleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editingMemberKey by rememberSaveable { mutableStateOf<String?>(null) }
    val showDelete = editGuid.isNotEmpty() && !isRunning

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIndex = memberKeys.indexOf(from.key)
        val toIndex = memberKeys.indexOf(to.key)
        if (fromIndex != -1 && toIndex != -1) {
            val reordered = members.toMutableList()
            val reorderedKeys = memberKeys.toMutableList()
            if (reordered.moveItem(fromIndex, toIndex)) {
                reorderedKeys.moveItem(fromIndex, toIndex)
                members = reordered
                memberKeys = reorderedKeys
            }
        }
    }

    // v2pher: the page as the desktop app's chain builder is drawn: the header, the name, the servers of the chain as
    // rows parted by lines, and under them Delete, Cancel and Save.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScrollbar(lazyListState),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item(key = "page_header") {
                V2pherFormHeader(
                    eyebrow = EConfigType.PROXYCHAIN.toString(),
                    title = if (editGuid.isEmpty()) "New chain" else "Edit chain",
                    onBack = onBackClick,
                    lead = "Traffic goes through the servers of a chain one after another, from the top."
                )
            }

            item(key = "remarks_field") {
                FormTextField(
                    label = stringResource(R.string.server_lab_remarks),
                    value = remarks,
                    onValueChange = { remarks = it },
                    isError = isRemarksError
                )
            }

            item(key = "members_caption") {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 22.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        V2pherEyebrow(
                            text = stringResource(R.string.server_proxy_chain_members),
                            modifier = Modifier.weight(1f)
                        )
                        val addMember = stringResource(R.string.acc_add_member)
                        V2pherOutlineButton(
                            text = "Add a server",
                            onClick = {
                                members = members + ""
                                memberKeys = memberKeys + UUID.randomUUID().toString()
                            },
                            modifier = Modifier.semantics { contentDescription = addMember }
                        )
                    }
                    V2pherRowDivider()
                }
            }

            itemsIndexed(items = members, key = { index, _ -> memberKeys[index] }) { index, member ->
                val memberKey = memberKeys[index]
                ReorderableItem(reorderableState, key = memberKey) { isDragging ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isDragging) V2pher.SurfaceHigh else V2pher.Ground)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = V2pherPageMargin - 10.dp, end = V2pherPageMargin - 10.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .then(with(this@ReorderableItem) { reorderableDragHandle() })
                                    .size(40.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_menu_24dp),
                                    contentDescription = null,
                                    tint = V2pher.Dim,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            V2pherTag(
                                text = (index + 1).toString().padStart(2, '0'),
                                color = V2pher.Dim,
                                modifier = Modifier.padding(end = 10.dp)
                            )
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { editingMemberKey = memberKey },
                                shape = V2pher.Control,
                                color = V2pherFormFieldFill
                            ) {
                                Text(
                                    text = member.ifBlank { stringResource(R.string.server_proxy_chain_member_unselected) },
                                    color = if (member.isBlank()) V2pher.Dim else V2pher.Text,
                                    fontFamily = V2pher.Sans,
                                    fontSize = 14.sp,
                                    fontWeight = if (member.isBlank()) FontWeight.Normal else FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                )
                            }
                            val removeMember = stringResource(R.string.acc_remove)
                            V2pherTextAction(
                                text = "Remove",
                                onClick = {
                                    if (member.isBlank()) {
                                        val (remainingMembers, remainingKeys) = withoutProxyChainMember(members, memberKeys, memberKey)
                                        members = remainingMembers
                                        memberKeys = remainingKeys
                                    } else {
                                        memberToDeleteKey = memberKey
                                    }
                                },
                                modifier = Modifier.semantics { contentDescription = removeMember },
                                color = V2pher.Red
                            )
                        }
                        V2pherRowDivider()
                    }
                }
            }
        }
        V2pherFormBar(
            onCancel = onBackClick,
            onSave = {
                val remarksErr = remarks.isBlank()
                isRemarksError = remarksErr

                val hasError = remarksErr
                if (!hasError) {
                    onSave(remarks, members)
                }
            },
            onDelete = if (showDelete) {
                { showProfileDeleteConfirm = true }
            } else null
        )
    }

    if (showProfileDeleteConfirm) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_profile),
            itemName = initialRemarks,
            onConfirm = { showProfileDeleteConfirm = false; onDelete() },
            onDismiss = { showProfileDeleteConfirm = false }
        )
    }
    memberToDeleteKey?.let { memberKey ->
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_proxy_chain_member),
            itemName = members.getOrNull(memberKeys.indexOf(memberKey)).orEmpty(),
            onConfirm = {
                val (remainingMembers, remainingKeys) = withoutProxyChainMember(members, memberKeys, memberKey)
                members = remainingMembers
                memberKeys = remainingKeys
                memberToDeleteKey = null
            },
            onDismiss = { memberToDeleteKey = null }
        )
    }
    editingMemberKey?.let { memberKey ->
        val currentIndex = memberKeys.indexOf(memberKey)
        if (currentIndex != -1) {
            ServerSelectListDialog(
                title = stringResource(R.string.server_proxy_chain_pick_members),
                options = allRemarks,
                selectedOption = members.getOrNull(currentIndex),
                onSelected = { selectedRemark ->
                    members = members.toMutableList().also { it[currentIndex] = selectedRemark }
                    editingMemberKey = null
                },
                onDismiss = { editingMemberKey = null }
            )
        }
    }
}
