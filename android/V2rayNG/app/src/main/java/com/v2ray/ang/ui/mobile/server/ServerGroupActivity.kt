package com.v2ray.ang.ui.mobile.server

import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.R
import com.v2ray.ang.enums.BalancerStrategyType
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.base.EditorOutcomeEffect
import com.v2ray.ang.ui.mobile.compose.DeleteConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.vm.PolicyGroupEdit
import com.v2ray.ang.vm.PolicyGroupSubscription
import com.v2ray.ang.vm.ProfileEditorRepository
import com.v2ray.ang.vm.ServerGroupViewModel
import com.v2ray.ang.vm.pick
import com.v2ray.ang.vm.policyGroupSubscriptions
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEditorPage
import com.v2ray.ang.ui.mobile.compose.V2pherFormFieldFill
import com.v2ray.ang.ui.mobile.compose.V2pherFormLabel
import com.v2ray.ang.ui.mobile.compose.V2pherFormSwitchRow
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction

class ServerGroupActivity : BaseComponentActivity() {

    private val editGuid by lazy { intent.getStringExtra("guid").orEmpty() }
    private val subscriptionId by lazy { intent.getStringExtra("subscriptionId") }

    /** PattNG: the save, which outlives this activity when it is recreated, see [ServerGroupViewModel]. */
    private val viewModel: ServerGroupViewModel by viewModels {
        viewModelFactory {
            initializer {
                ServerGroupViewModel(application, ProfileEditorRepository(), editGuid, subscriptionId, intent.getBooleanExtra("isRunning", false))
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
        // PattNG: the group, the subscriptions and the names of the profiles are read off the main thread; until they are,
        // the screen waits.
        val group = opened
        if (group == null) {
            V2pherEditorPage(
                eyebrow = EConfigType.POLICYGROUP.toString(),
                title = if (editGuid.isEmpty()) "New group" else "Edit group",
                onBack = { finish() },
                isLoading = true
            ) {}
            return
        }
        val all = stringResource(R.string.filter_config_all)
        val numbered = stringResource(R.string.label_numbered)
        val subscriptions = remember(group, all, numbered) {
            policyGroupSubscriptions(all = all, subscriptions = group.subscriptions, numbered = { name, number -> numbered.format(name, number) })
        }
        ServerGroupScreen(
            editGuid = editGuid,
            isRunning = running != false,
            subscriptions = subscriptions,
            initialRemarks = group.remarks,
            initialFilter = group.filter,
            initialType = group.type,
            // PattNG: the subscription is picked by its key: a group of a subscription gone, or a new one, starts on all.
            initialSubscriptionId = subscriptions.pick(group.pickedSubscription).id,
            initialTestOutbounds = group.testOutbounds,
            initialFallbackTag = group.fallbackTag,
            fallbackSuggestions = group.fallbackSuggestions,
            onBackClick = { finish() },
            onSave = { remarks, filter, typeIdx, subscription, testOutbounds, fallbackTag ->
                saveServer(subscriptions, remarks, filter, typeIdx, subscription, testOutbounds, fallbackTag)
            },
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

    private fun saveServer(
        subscriptions: List<PolicyGroupSubscription>,
        remarks: String,
        filter: String,
        typeIdx: Int,
        subscriptionId: String,
        testOutbounds: Boolean,
        fallbackTag: String,
    ) {
        val subscription = subscriptions.pick(subscriptionId)
        viewModel.save(
            PolicyGroupEdit(
                remarks = remarks,
                filter = filter,
                type = typeIdx,
                typeLabel = stringArrayPolicyGroupType().getOrNull(typeIdx).orEmpty(),
                subscriptionId = subscription.id,
                subscriptionLabel = subscription.label,
                testOutbounds = testOutbounds,
                fallbackTag = fallbackTag,
            )
        )
    }

    private fun stringArrayPolicyGroupType(): Array<String> =
        resources.getStringArray(R.array.policy_group_type)
}

@Composable
fun ServerGroupScreen(
    editGuid: String,
    isRunning: Boolean,
    subscriptions: List<PolicyGroupSubscription>,
    initialRemarks: String,
    initialFilter: String,
    initialType: Int,
    initialSubscriptionId: String,
    initialTestOutbounds: Boolean,
    initialFallbackTag: String,
    fallbackSuggestions: List<String>,
    onBackClick: () -> Unit,
    onSave: (String, String, Int, String, Boolean, String) -> Unit,
    onDelete: () -> Unit
) {
    val typeEntries = stringArrayResource(R.array.policy_group_type).toList()

    var remarks by rememberSaveable { mutableStateOf(initialRemarks) }
    var isRemarksError by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf(initialFilter) }
    var typeValue by rememberSaveable { mutableStateOf(typeEntries.getOrNull(initialType).orEmpty()) }
    // PattNG: the subscription picked, by its key; the list shows it by its label.
    var subscriptionId by rememberSaveable { mutableStateOf(initialSubscriptionId) }
    val pickedSubscription = subscriptions.pick(subscriptionId)
    var testOutbounds by rememberSaveable { mutableStateOf(initialTestOutbounds) }
    var fallbackTag by rememberSaveable { mutableStateOf(initialFallbackTag) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showFallbackDialog by rememberSaveable { mutableStateOf(false) }
    val showDelete = editGuid.isNotEmpty() && !isRunning
    val selectedType = typeEntries.indexOf(typeValue).coerceAtLeast(0).toString()
    val supportsObservatory = BalancerStrategyType.from(selectedType).supportsObservatory

    // v2pher: the page as the desktop app's editors are drawn: the header, the form, and under it Delete, Cancel and Save.
    V2pherEditorPage(
        eyebrow = EConfigType.POLICYGROUP.toString(),
        title = if (editGuid.isEmpty()) "New group" else "Edit group",
        onBack = onBackClick,
        lead = "A group picks one of a subscription's servers by itself, by the rule you choose.",
        onSave = {
            val remarksErr = remarks.isBlank()
            isRemarksError = remarksErr

            val hasError = remarksErr
            if (!hasError) {
                val typeIdx = typeEntries.indexOf(typeValue).coerceAtLeast(0)
                onSave(remarks, filter, typeIdx, pickedSubscription.id, testOutbounds, fallbackTag)
            }
        },
        onDelete = if (showDelete) {
            { showDeleteConfirm = true }
        } else null
    ) {
        Column {
            FormTextField(
                label = stringResource(R.string.server_lab_remarks),
                value = remarks,
                onValueChange = { remarks = it },
                isError = isRemarksError
            )
            FormDropdownField(
                label = stringResource(R.string.title_policy_group_type),
                value = typeValue,
                options = typeEntries,
                onValueChange = { typeValue = it }
            )
            FormDropdownField(
                label = stringResource(R.string.title_policy_group_subscription_id),
                value = pickedSubscription.label,
                options = subscriptions.map { it.label },
                onValueChange = { label -> subscriptions.firstOrNull { it.label == label }?.let { subscriptionId = it.id } }
            )
            FormTextField(stringResource(R.string.title_policy_group_subscription_filter), filter, { filter = it })
            if (supportsObservatory) {
                V2pherFormSwitchRow(
                    title = stringResource(R.string.title_policy_group_test_outbounds),
                    checked = testOutbounds,
                    onCheckedChange = { testOutbounds = it }
                )
                if (testOutbounds) {
                    val fallbackLabel = stringResource(R.string.title_policy_group_fallback)
                    val fallbackDisplay = fallbackTag.ifBlank { stringResource(R.string.server_proxy_chain_member_unselected) }
                    V2pherFormLabel(
                        text = fallbackLabel,
                        modifier = Modifier.padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 6.dp, bottom = 6.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = V2pherPageMargin, end = V2pherPageMargin - 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    contentDescription = fallbackLabel
                                    stateDescription = fallbackDisplay
                                }
                                .clickable(role = Role.Button) { showFallbackDialog = true },
                            shape = V2pher.Control,
                            color = V2pherFormFieldFill
                        ) {
                            Text(
                                text = fallbackDisplay,
                                color = if (fallbackTag.isBlank()) V2pher.Dim else V2pher.Text,
                                fontFamily = V2pher.Sans,
                                fontSize = 14.sp,
                                fontWeight = if (fallbackTag.isBlank()) FontWeight.Normal else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clearAndSetSemantics {}
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                        val clearFallback = "${stringResource(R.string.logcat_clear)}, $fallbackLabel"
                        V2pherTextAction(
                            text = stringResource(R.string.logcat_clear),
                            onClick = { fallbackTag = "" },
                            modifier = Modifier.semantics { contentDescription = clearFallback }
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        DeleteConfirmDialog(
            message = stringResource(R.string.confirm_delete_policy_group),
            itemName = initialRemarks,
            onConfirm = onDelete,
            onDismiss = { showDeleteConfirm = false }
        )
    }
    if (showFallbackDialog && supportsObservatory && testOutbounds) {
        ServerSelectListDialog(
            title = stringResource(R.string.title_policy_group_fallback),
            options = fallbackSuggestions,
            selectedOption = fallbackTag,
            onSelected = {
                fallbackTag = it
                showFallbackDialog = false
            },
            onDismiss = { showFallbackDialog = false }
        )
    }
}
