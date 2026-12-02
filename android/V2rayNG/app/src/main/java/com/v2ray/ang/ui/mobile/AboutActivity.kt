package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.R
import com.v2ray.ang.ui.TranslatorsActivity
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherAlertDialog
import com.v2ray.ang.ui.mobile.compose.V2pherDialogButton
import com.v2ray.ang.ui.mobile.compose.V2pherEyebrow
import com.v2ray.ang.ui.mobile.compose.V2pherNavRow
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.vm.AboutViewModel

class AboutActivity : BaseComponentActivity() {

    private val viewModel: AboutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        AboutScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onTranslatorsClick = {
                startActivity(Intent(this, TranslatorsActivity::class.java))
            }
        )
    }
}

/**
 * v2pher: the About page, drawn as the desktop app draws its pages: the page named in big letters, the version in
 * the mono font, where the app comes from and under which licence, and the links as rows parted by lines.
 */
@Composable
fun AboutScreen(
    viewModel: AboutViewModel,
    onBackClick: () -> Unit,
    onTranslatorsClick: () -> Unit
) {
    val context = LocalContext.current
    var showOssDialog by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(scrollState)
                .verticalScroll(scrollState)
        ) {
            V2pherPageHeader(
                eyebrow = "V2PHER FOR ANDROID",
                title = "About",
                lead = "A VPN client that is free software: anyone may read its source code, change it and pass it on.",
                onBack = onBackClick,
            )

            // The version and the id of the app, in the mono font
            AboutCaption(text = "VERSION")
            Column(modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 14.dp)) {
                Text(text = viewModel.versionText, color = V2pher.Text, fontFamily = V2pher.Mono, fontSize = 14.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(text = viewModel.appIdText, color = V2pher.Dim, fontFamily = V2pher.Mono, fontSize = 12.sp)
            }

            // Where the app comes from: this is a GPL fork, and the credit stays where it is read
            AboutCaption(text = "WHERE IT COMES FROM")
            Text(
                text = "v2pher for Android is a fork of PattNG, which is a fork of v2rayNG by 2dust. " +
                    "It is released under the GNU General Public License, version 3, the same as PattNG and v2rayNG, " +
                    "and its source code is open to everyone.",
                modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 14.dp),
                color = V2pher.Dim,
                fontFamily = V2pher.Sans,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
            V2pherRowDivider()
            V2pherNavRow(
                title = stringResource(R.string.title_source_code),
                detail = "The code of this app, under the GPL-3.0 licence",
                onClick = { viewModel.openSourceCodeUrl(context) }
            )
            V2pherNavRow(
                title = stringResource(R.string.title_oss_license),
                detail = "The licences of the libraries the app is built with",
                onClick = { showOssDialog = true }
            )
            // The Aether binary is not a Gradle dependency, so the generated license report
            // cannot list it; its AGPL-3.0 notice and source link live here instead.
            V2pherNavRow(
                title = stringResource(R.string.title_aether_core),
                detail = stringResource(R.string.summary_aether_core),
                onClick = { viewModel.openAetherCoreUrl(context) }
            )
            V2pherNavRow(
                title = stringResource(R.string.title_translators),
                onClick = onTranslatorsClick
            )

            AboutCaption(text = "HELP AND PRIVACY")
            V2pherNavRow(
                title = stringResource(R.string.title_pref_feedback),
                onClick = { viewModel.openIssuesUrl(context) }
            )
            // PattNG: the Telegram channel is in the main drawer, in the place of upstream's Promotion.
            V2pherNavRow(
                title = stringResource(R.string.title_privacy_policy),
                onClick = { viewModel.openPrivacyPolicyUrl(context) }
            )
            Spacer(modifier = Modifier.height(24.dp))
            NavigationBarsSpacer()
        }
    }

    if (showOssDialog) {
        V2pherAlertDialog(
            onDismissRequest = { showOssDialog = false },
            title = stringResource(R.string.title_oss_license),
            text = {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            loadUrl("file:///android_asset/open_source_licenses.html")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 300.dp)
                )
            },
            confirmButton = {
                V2pherDialogButton(
                    text = stringResource(R.string.action_ok),
                    onClick = { showOssDialog = false },
                    primary = true
                )
            },
            modifier = Modifier.padding(bottom = 60.dp)
        )
    }
}

/** The caption of a group of the page, with the line under it that the group's rows hang from. */
@Composable
private fun AboutCaption(text: String) {
    Column {
        V2pherEyebrow(
            text = text,
            modifier = Modifier.padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 20.dp, bottom = 10.dp)
        )
        V2pherRowDivider()
    }
}
