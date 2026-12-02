package com.v2ray.ang.ui.mobile

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherAlertDialog
import com.v2ray.ang.ui.mobile.compose.V2pherDialogButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherProgressLine
import com.v2ray.ang.ui.mobile.compose.VersionInfoBlock
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.CheckUpdateViewModel

class CheckUpdateActivity : BaseComponentActivity() {

    private val viewModel: CheckUpdateViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            viewModel.checkForUpdates()
        }
    }

    @Composable
    override fun ScreenContent() {
        CheckUpdateScreen(viewModel = viewModel, onBackClick = { finish() })
    }
}

/**
 * v2pher: the Updates page, drawn as the desktop app draws its pages: the page named in big letters, the check as
 * its one button, the choice of pre-releases as a row with the app's switch, and the version in the mono font.
 */
@Composable
fun CheckUpdateScreen(
    viewModel: CheckUpdateViewModel,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current

    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val checkPreRelease by viewModel.checkPreRelease.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val updateResult by viewModel.updateResult.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            V2pherPageHeader(
                eyebrow = if (isLoading) "CHECKING" else "NEW VERSIONS",
                title = "Updates",
                lead = "Ask whether a newer version of the app has been released. When there is one, you are shown " +
                    "what is new in it and where to get it.",
                onBack = onBackClick,
            ) {
                V2pherPrimaryButton(
                    text = stringResource(R.string.update_check_for_update),
                    onClick = { viewModel.checkForUpdates() }
                )
            }
            V2pherProgressLine(loading = isLoading)
            SettingsSwitchItem(
                title = stringResource(R.string.update_check_pre_release),
                checked = checkPreRelease,
                onCheckedChange = { viewModel.toggleCheckPreRelease(it) }
            )
            VersionInfoBlock(versionText = viewModel.versionText)
            NavigationBarsSpacer()
        }
    }

    if (showUpdateDialog && updateResult != null) {
        val result = updateResult!!
        V2pherAlertDialog(
            onDismissRequest = { viewModel.dismissUpdateDialog() },
            title = stringResource(R.string.update_new_version_found, result.latestVersion ?: ""),
            text = {
                val scrollState = rememberScrollState()
                Text(
                    text = result.releaseNotes.orEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .verticalScrollbar(scrollState),
                    color = V2pher.Dim,
                    fontFamily = V2pher.Sans,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                V2pherDialogButton(
                    text = stringResource(R.string.update_now),
                    onClick = {
                        viewModel.dismissUpdateDialog()
                        result.downloadUrl?.let { Utils.openUri(context, it) }
                    },
                    primary = true
                )
            },
            dismissButton = {
                V2pherDialogButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { viewModel.dismissUpdateDialog() }
                )
            }
        )
    }
}
