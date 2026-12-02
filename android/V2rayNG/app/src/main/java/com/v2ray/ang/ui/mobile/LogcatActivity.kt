package com.v2ray.ang.ui.mobile

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherField
import com.v2ray.ang.ui.mobile.compose.V2pherOutlineButton
import com.v2ray.ang.ui.mobile.compose.V2pherPageHeader
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.ui.mobile.compose.V2pherPrimaryButton
import com.v2ray.ang.ui.mobile.compose.V2pherRowDivider
import com.v2ray.ang.ui.mobile.compose.V2pherTextAction
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.LogcatViewModel
import kotlinx.coroutines.launch

class LogcatActivity : BaseComponentActivity() {
    private val viewModel: LogcatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is LogcatViewModel.LogcatViewModelEvent.ShareLogcat -> {
                            handleShareLogcat(event.uri, event.title)
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        LogcatScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onShareLogcat = { viewModel.shareLogcat(cacheDir) }
        )
    }

    private fun handleShareLogcat(uri: Uri, title: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, title, uri)
        }

        startActivity(
            Intent.createChooser(
                shareIntent,
                getString(R.string.logcat_share)
            )
        )
    }
}

/**
 * v2pher: the Logs page, drawn as the desktop app draws it: the page named in big letters, its actions as buttons,
 * a field to find text with, and the lines in the mono font, the ones that tell of trouble in colour.
 */
@Composable
fun LogcatScreen(
    viewModel: LogcatViewModel,
    onBackClick: () -> Unit,
    onShareLogcat: () -> Unit
) {
    val context = LocalContext.current
    val logs by viewModel.logEntries.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()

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
            item(key = "page_header") {
                Column {
                    V2pherPageHeader(
                        eyebrow = when {
                            isLoading -> "READING THE LOG"
                            searchQuery.isNotBlank() -> if (logs.size == 1) "1 LINE MATCHES" else "${logs.size} LINES MATCH"
                            logs.size == 1 -> "1 LINE"
                            else -> "${logs.size} LINES"
                        },
                        title = "Logs",
                        lead = "What the app and the VPN core wrote down, the newest line first. Hold a line to copy it.",
                        onBack = onBackClick,
                    ) {
                        V2pherPrimaryButton(text = "Refresh", onClick = { viewModel.loadLogcat() })
                        V2pherOutlineButton(text = "Copy all", onClick = { viewModel.copyLogcat() })
                        V2pherOutlineButton(text = "Share", onClick = { onShareLogcat() })
                        V2pherTextAction(text = "Clear", onClick = { viewModel.clearLogcat() })
                    }
                    V2pherField(
                        value = searchQuery,
                        onValueChange = { viewModel.filter(it) },
                        placeholder = "Find text in the lines",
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
                    Spacer(modifier = Modifier.height(8.dp))
                    if (logs.isEmpty() && !isLoading) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "No line has that text." else "No lines yet.",
                            modifier = Modifier.padding(horizontal = V2pherPageMargin, vertical = 12.dp),
                            color = V2pher.Dim,
                            fontFamily = V2pher.Sans,
                            fontSize = 14.sp
                        )
                    }
                }
            }
            items(items = logs, key = { it.key }) { log ->
                LogcatItem(log = log.text, onLongClick = { Utils.setClipboard(context, log.text) })
            }
        }
    }
}

/** One line of the log: when and from where in dim letters, then what it says, red or yellow when it tells of trouble. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogcatItem(log: String, onLongClick: () -> Unit) {
    val (tag, content) = if (log.isEmpty()) {
        "" to ""
    } else {
        val parts = log.split("):", limit = 2)
        val tagPart = parts.first().split("(", limit = 2).first().trim()
        val contentPart = if (parts.size > 1) parts.last().trim() else ""
        tagPart to contentPart
    }
    // The level logcat gives the line, or what the line itself says of it
    val color = remember(log) {
        val lower = log.lowercase()
        when {
            tag.contains(" E/") || tag.contains(" F/") || lower.contains("error") || lower.contains("failed") -> V2pher.Red
            tag.contains(" W/") || lower.contains("warning") -> V2pher.Yellow
            else -> V2pher.Text
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(horizontal = V2pherPageMargin, vertical = 5.dp)
    ) {
        if (content.isNotEmpty()) {
            Text(
                text = tag,
                color = V2pher.Dim,
                fontFamily = V2pher.Mono,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Text(
                text = content,
                color = color,
                fontFamily = V2pher.Mono,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        } else {
            Text(
                text = tag,
                color = color,
                fontFamily = V2pher.Mono,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}

