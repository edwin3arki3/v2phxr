package com.v2ray.ang.ui.mobile.server

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.R
import com.v2ray.ang.core.AetherExitNode
import com.v2ray.ang.core.AetherKeys
import com.v2ray.ang.core.AetherKeysSettings
import com.v2ray.ang.enums.AetherFingerprint
import com.v2ray.ang.enums.AetherKeyKind
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.FormDropdownField
import com.v2ray.ang.ui.mobile.compose.FormTextField
import kotlinx.coroutines.launch
import com.v2ray.ang.vm.AetherKeysNotice
import com.v2ray.ang.vm.AetherKeysRepository
import com.v2ray.ang.vm.AetherKeysViewModel
import com.v2ray.ang.vm.AetherSession
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherEditorPage
import com.v2ray.ang.ui.mobile.compose.V2pherFormNote
import com.v2ray.ang.ui.mobile.compose.V2pherFormSection
import com.v2ray.ang.ui.mobile.compose.V2pherFormSwitchRow
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction

/**
 * The page that gets new WARP keys, opened from the Aether editor. Its settings are its own: no profile's settings
 * reach them, and they reach no profile. Each key in use stays until its new key is ready to take its place.
 */
class ServerAetherKeysActivity : BaseComponentActivity() {

    private val viewModel: AetherKeysViewModel by viewModels {
        viewModelFactory {
            initializer { AetherKeysViewModel(application, AetherKeysRepository(application)) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A session can start or stop while this page is away, e.g. from the notification.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.refreshSession()
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val isCoreAvailable by viewModel.isCoreAvailable.collectAsStateWithLifecycle()
        val isRenewing by viewModel.isRenewing.collectAsStateWithLifecycle()
        val session by viewModel.session.collectAsStateWithLifecycle()
        val log by viewModel.log.collectAsStateWithLifecycle()
        val notice by viewModel.notice.collectAsStateWithLifecycle()
        val exitNodes by viewModel.exitNodes.collectAsStateWithLifecycle()
        val settings = viewModel.settings
        val scrollState = rememberScrollState()

        LaunchedEffect(notice) {
            when (val shown = notice) {
                AetherKeysNotice.Renewed -> toastSuccess(R.string.aether_log_key_renewed)
                is AetherKeysNotice.Invalid ->
                    if (shown.args.isEmpty()) toastError(shown.message) else toastError(getString(shown.message, *shown.args.toTypedArray()))
                null -> return@LaunchedEffect
            }
            viewModel.onNoticeShown()
        }

        // v2pher: a page of its own actions, with no Save: the header, the form and the log.
        V2pherEditorPage(
            eyebrow = "Aether",
            title = stringResource(R.string.aether_action_get_keys),
            onBack = { finish() },
            lead = "The WARP keys every Aether server shares.",
            isLoading = isRenewing,
            scrollState = scrollState,
            showBar = false
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Shown once the settings are read, so that nothing typed before is overwritten by them.
                if (settings != null) {
                    KeysForm(settings, exitNodes, isCoreAvailable, isRenewing, session)
                }
                AetherLogPanel(entries = log, emptyText = R.string.aether_keys_log_empty)
            }
        }
    }

    @Composable
    private fun KeysForm(
        settings: AetherKeysSettings,
        exitNodes: List<AetherExitNode>?,
        isCoreAvailable: Boolean,
        isRenewing: Boolean,
        session: AetherSession?,
    ) {
        val enabled = !isRenewing
        V2pherFormSection(caption = stringResource(R.string.aether_keys_lab_kind))
        // The protocols by the names the editor gives them, matched by the word the core takes for each.
        val all = stringResource(R.string.aether_keys_kind_all)
        val protocolLabels = stringArrayResource(R.array.aether_protocol_entries)
        val protocolValues = stringArrayResource(R.array.aether_protocol_values)
        Column(modifier = Modifier.selectableGroup()) {
            AetherKeyKind.entries.forEach { kind ->
                val selected = settings.kind == kind
                // One node per row: the row selects, the button only shows.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = { viewModel.setKind(kind) })
                        .padding(horizontal = V2pherPageMargin, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = null,
                        enabled = enabled,
                        colors = RadioButtonDefaults.colors(selectedColor = V2pher.Green, unselectedColor = V2pher.Dim)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = if (kind == AetherKeyKind.ALL) all else protocolLabels.getOrElse(protocolValues.indexOf(kind.type)) { kind.type },
                        color = if (enabled) V2pher.Text else V2pher.Dim,
                        fontFamily = V2pher.Sans,
                        fontSize = 14.sp
                    )
                }
            }
        }
        // Where the calls to the WARP API go, the server name of their ClientHello and their HTTP host: each left blank
        // follows the next, as the core has them, the address the server name and the server name the host. Each is
        // written, or picked: default, which blanks it as the default of a preset field does, or one of the two names of
        // the API. Under a blank one shows default, as under a blank preset field; the host's hint follows it.
        val apiNames = stringArrayResource(R.array.aether_api_name_options).toList()
        val defaultName = stringResource(R.string.preset_default)
        FormDropdownField(
            label = stringResource(R.string.aether_keys_lab_enroll_address),
            value = settings.enrollAddress,
            options = apiNames,
            onValueChange = viewModel::setEnrollAddress,
            editable = true,
            enabled = enabled,
            placeholder = stringResource(R.string.aether_keys_hint_enroll_address),
            supportingText = defaultName.takeIf { settings.enrollAddress.isBlank() },
            keyboardType = KeyboardType.Uri,
            defaultOption = defaultName
        )
        FormDropdownField(
            label = stringResource(R.string.aether_keys_lab_api_sni),
            value = settings.apiSni,
            options = apiNames,
            onValueChange = viewModel::setApiSni,
            editable = true,
            enabled = enabled,
            placeholder = stringResource(R.string.aether_keys_hint_api_sni),
            supportingText = defaultName.takeIf { settings.apiSni.isBlank() },
            keyboardType = KeyboardType.Uri,
            defaultOption = defaultName
        )
        FormDropdownField(
            label = stringResource(R.string.aether_keys_lab_api_host),
            value = settings.apiHost,
            options = apiNames,
            onValueChange = viewModel::setApiHost,
            editable = true,
            enabled = enabled,
            supportingText = listOfNotNull(
                defaultName.takeIf { settings.apiHost.isBlank() },
                stringResource(R.string.aether_keys_hint_api_host)
            ).joinToString("\n"),
            keyboardType = KeyboardType.Uri,
            defaultOption = defaultName
        )
        // --fragment, which in a run that only registers keys sends the ClientHello of the calls to the WARP API in
        // pieces, as the editor's fragmenting of MASQUE over HTTP/2 does for those calls and the handshake.
        V2pherFormSwitchRow(
            title = stringResource(R.string.aether_lab_fragment),
            summary = stringResource(R.string.aether_keys_hint_fragment),
            checked = settings.fragment,
            onCheckedChange = viewModel::setFragment,
            enabled = enabled
        )
        if (settings.fragment) {
            FormTextField(
                stringResource(R.string.aether_lab_fragment_size),
                settings.fragmentSize,
                viewModel::setFragmentSize,
                enabled = enabled,
                placeholder = stringResource(R.string.aether_hint_fragment_size)
            )
            FormTextField(
                stringResource(R.string.aether_lab_fragment_delay),
                settings.fragmentDelay,
                viewModel::setFragmentDelay,
                enabled = enabled,
                placeholder = stringResource(R.string.aether_hint_fragment_delay)
            )
        }
        V2pherFormSwitchRow(
            title = stringResource(R.string.aether_lab_ech),
            summary = stringResource(R.string.aether_keys_hint_ech),
            checked = settings.ech,
            onCheckedChange = viewModel::setEch,
            enabled = enabled
        )
        // Where the key comes from: the HTTPS record of the ECH domain, asked of the ECH DNS. Lists to pick from, as in
        // the Aether editor, which take any other value the core does as well.
        if (settings.ech) {
            FormDropdownField(
                label = stringResource(R.string.aether_lab_ech_dns),
                value = settings.echDns,
                options = stringArrayResource(R.array.aether_ech_dns_options).toList(),
                onValueChange = viewModel::setEchDns,
                editable = true,
                enabled = enabled,
                keyboardType = KeyboardType.Uri
            )
            FormDropdownField(
                label = stringResource(R.string.aether_lab_ech_domain),
                value = settings.echDomain,
                options = stringArrayResource(R.array.aether_ech_domain_options).toList(),
                onValueChange = viewModel::setEchDomain,
                editable = true,
                enabled = enabled,
                keyboardType = KeyboardType.Uri
            )
        }
        val fingerprintLabels = stringArrayResource(R.array.aether_fingerprint_entries)
        FormDropdownField(
            label = stringResource(R.string.aether_lab_fingerprint),
            value = fingerprintLabels.getOrElse(settings.fingerprint.ordinal) { settings.fingerprint.type },
            options = fingerprintLabels.toList(),
            onValueChange = { picked -> AetherFingerprint.entries.getOrNull(fingerprintLabels.indexOf(picked))?.let(viewModel::setFingerprint) },
            enabled = enabled
        )
        // The exit-node, the Xray outbound by which what the core sends leaves, as the editor sets a profile's: freedom,
        // with the finalMask and the dialMode below, or a profile's own outbound, which leaves those out of use.
        ExitNodeField(
            value = settings.exitNode,
            nodes = exitNodes,
            onValueChange = viewModel::setExitNode,
            enabled = enabled
        )
        val freedom = settings.exitNode.isBlank()
        FinalMaskField(
            stringResource(R.string.aether_lab_exit_final_mask),
            settings.finalMask,
            viewModel::setFinalMask,
            enabled = enabled && freedom
        )
        DialModeField(
            stringResource(R.string.aether_lab_exit_dial_mode),
            settings.dialMode,
            viewModel::setDialMode,
            enabled = enabled && freedom
        )
        // A session keeps the keys it uses; the keys of the other protocols can change under it.
        val blocked = AetherKeys.kindOf(AetherKeys.runArguments(settings))?.let { session?.usesKeysOf(it) } == true
        Row(
            modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isRenewing) {
                ProgressMark()
            }
            V2pherPrimaryButton(
                text = stringResource(if (isRenewing) R.string.aether_action_renewing_key else R.string.aether_action_get_keys),
                onClick = viewModel::getKeys,
                enabled = isCoreAvailable && !isRenewing && !blocked
            )
            if (isRenewing) {
                V2pherTextAction(text = stringResource(R.string.action_cancel), onClick = viewModel::cancel)
            }
        }
        if (blocked) {
            V2pherFormNote(text = stringResource(R.string.aether_renew_blocked))
        }
        if (!isCoreAvailable) {
            V2pherFormNote(text = stringResource(R.string.aether_unsupported_abi), color = V2pher.Yellow)
        }
        // The command the core is started with, built from the settings above and open to a hand that needs an
        // option the page has no field for.
        val builtCommand = AetherKeys.builtCommand(settings)
        val customCommand = AetherKeys.isCustom(settings)
        FormTextField(
            stringResource(R.string.aether_lab_command),
            settings.command.ifBlank { builtCommand },
            viewModel::setCommand,
            enabled = enabled,
            maxLines = 8,
            supportingText = if (customCommand) stringResource(R.string.aether_command_custom) else null
        )
        if (customCommand) {
            V2pherTextAction(
                text = stringResource(R.string.aether_action_use_settings),
                onClick = viewModel::useSettings,
                modifier = Modifier.padding(horizontal = V2pherPageMargin - 10.dp),
                color = V2pher.Text,
                enabled = enabled
            )
        }
    }
}
