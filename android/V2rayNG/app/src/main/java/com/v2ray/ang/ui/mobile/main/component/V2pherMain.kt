package com.v2ray.ang.ui.mobile.main.component

import android.content.Context
import android.telephony.TelephonyManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AccountManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.UsageReporter
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherFlags
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.vm.MainViewModel
import com.v2ray.ang.vm.PerAppProxyViewModel
import com.v2ray.ang.ui.mobile.PerAppProxyScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import java.util.Locale

/** v2pher: the places of the app, along the bottom of the screen; the same five the desktop app has along its top. */
enum class V2pherTab(val label: String, val icon: Int) {
    Home("Home", R.drawable.ic_v2pher_home),
    Servers("Servers", R.drawable.ic_v2pher_servers),
    Excluded("Excluded", R.drawable.ic_per_apps_24dp),
    Routing("Routing", R.drawable.ic_routing_24dp),
    Logs("Logs", R.drawable.ic_logcat_24dp),
}

/** v2pher: the Excluded apps page as one of the places; what PerAppProxyActivity gives it, given here. */
@Composable
private fun ExcludedPlace(onBack: () -> Unit) {
    val viewModel: PerAppProxyViewModel = viewModel()
    LaunchedEffect(Unit) { viewModel.loadApps() }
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
        onBackClick = onBack,
        onPerAppProxyChanged = { viewModel.setPerAppProxyEnabled(it) },
        onBypassAppsChanged = { viewModel.setBypassAppsEnabled(it) },
        onToggleApp = { viewModel.toggle(it) },
        onSearch = { viewModel.filterApps(it) },
        onSelectAll = { viewModel.selectAll() },
        onInvertSelection = { viewModel.invertSelection() },
        onSelectProxyAuto = { viewModel.selectProxyAppAuto() },
        onImportProxyApp = { viewModel.importProxyApp() },
        onExportProxyApp = { viewModel.exportProxyApp() },
    )
}

/**
 * v2pher: the main screen. Home has the one switch and what the connection is doing; Servers has the servers;
 * Routing and Logs are the screens PattNG opens from its drawer, here a tap away. [routing] and [logs] draw those
 * two, told what their back arrow does.
 */
@Composable
fun V2pherMainScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    routing: @Composable (onBack: () -> Unit) -> Unit,
    logs: @Composable (onBack: () -> Unit) -> Unit,
    onSignOut: () -> Unit,
) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tab = V2pherTab.entries[tabIndex.coerceIn(0, V2pherTab.entries.lastIndex)]
    val goHome = { tabIndex = 0 }

    Scaffold(
        containerColor = V2pher.Ground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { V2pherBottomBar(tab) { tabIndex = it.ordinal } },
    ) { inner ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .consumeWindowInsets(inner)
        ) {
            when (tab) {
                V2pherTab.Home -> HomeTab(mainViewModel, onAction, onNavigate, onSignOut) { tabIndex = V2pherTab.Servers.ordinal }
                V2pherTab.Servers -> MainScreen(mainViewModel, onAction, onNavigate, showConnectBar = false)
                V2pherTab.Excluded -> ExcludedPlace(goHome)
                V2pherTab.Routing -> routing(goHome)
                V2pherTab.Logs -> logs(goHome)
            }
        }
    }
}

@Composable
private fun V2pherBottomBar(current: V2pherTab, onSelect: (V2pherTab) -> Unit) {
    Column(Modifier.background(V2pher.SurfaceLow)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(V2pher.Edge)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V2pherTab.entries.forEach { item ->
                val selected = item == current
                val tint = if (selected) V2pher.Green else V2pher.Dim
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(item) }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(painterResource(item.icon), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(
                        item.label,
                        color = tint,
                        fontSize = 11.sp,
                        fontFamily = V2pher.Sans,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Home

/**
 * v2pher: Home, the desktop app's Home in one column: the status line, what the connection is, the switch, the four
 * checks, the route and its hops, the globe, and the strip of facts.
 */
@Composable
private fun HomeTab(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onSignOut: () -> Unit,
    onOpenServers: () -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val running = uiState.isRunning
    val status = uiState.status
    val connecting = status is MainStatus.Connecting
    val on = running && !connecting

    // The route the switch connects through: one server, or the hops of Home's chain
    val holder = rememberHomeHops(
        selectedGuid = uiState.selectedGuid,
        reloadKey = uiState.groups,
        running = running,
        onSelect = { onAction(MainAction.SelectServer(it)) },
        onRestart = { onAction(MainAction.RestartService) },
        onProfilesChanged = { onAction(MainAction.RefreshGroups) },
    )
    val hops = holder.hops
    val chain = hops.size >= 2

    // The last answer of a connection test: the delay, and where the connection comes out
    var tested by remember { mutableStateOf(false) }
    var delayMs by remember { mutableLongStateOf(-1L) }
    var exitIp by remember { mutableStateOf("") }
    var exitCountry by remember { mutableStateOf("") }
    LaunchedEffect(status) {
        if (status is MainStatus.ConnectionTest) {
            tested = true
            delayMs = status.result.delayMillis
            status.result.ipAddress?.takeIf { it.isNotBlank() }?.let { exitIp = it }
            status.result.country?.takeIf { it.isNotBlank() }?.let { exitCountry = it }
        }
    }
    // Asked once the tunnel is up, and again when the route changes while connected: the connection restarts then,
    // and may come out elsewhere
    LaunchedEffect(on, uiState.selectedGuid, hops) {
        tested = false
        delayMs = -1
        exitIp = ""
        exitCountry = ""
        if (on) {
            // Once connected, the app looks for itself where the connection comes out
            delay(2000)
            onAction(MainAction.TestCurrentServer)
        }
    }
    LaunchedEffect(exitCountry, running) {
        // For the usage report, which names the country by its name
        val name = if (running) V2pher.countryNameOf(exitCountry) else ""
        if (MmkvManager.decodeSettingsString(UsageReporter.PREF_EXIT_COUNTRY, "") != name) {
            MmkvManager.encodeSettings(UsageReporter.PREF_EXIT_COUNTRY, name)
        }
    }

    // The session as the service wrote it down when it started: since when, and the traffic counters then
    var seconds by remember { mutableLongStateOf(0L) }
    var up by remember { mutableLongStateOf(0L) }
    var down by remember { mutableLongStateOf(0L) }
    LaunchedEffect(running) {
        while (running) {
            val session = UsageReporter.readSession()
            if (session != null) {
                seconds = (System.currentTimeMillis() - session.since) / 1000
                up = session.upNow() - session.up
                down = session.downNow() - session.down
            }
            delay(1000)
        }
        seconds = 0
        up = 0
        down = 0
    }

    val serverName = remember(uiState.selectedGuid, uiState.groups) {
        uiState.selectedGuid?.let { MmkvManager.decodeServerConfig(it)?.remarks }.orEmpty()
    }
    val warnings = remember(running, uiState.groups) { if (running) leakWarnings() else emptyList() }
    val mode = remember(running, uiState.groups) { modeName() }
    val apps = remember(running, uiState.groups) { appsLine() }
    val context = LocalContext.current
    val youCode = remember { deviceCountry(context) }

    // The route in words: the server's name, or the hops in the order traffic takes them
    val routeLine = if (chain) hops.joinToString(" → ") { hopTitle(it) } else V2pherFlags.withoutFlag(serverName).ifEmpty { serverName }
    val exitName = if (chain) hopTitle(hops[hops.lastIndex]) else routeLine
    // The countries of the hops before the exit, as their names tell them; "" where a name tells none
    val hopCodes = remember(hops) {
        if (hops.size >= 2) hops.subList(0, hops.size - 1).map { GlobeMath.codeOfFlag(V2pherFlags.flagIn(it.name)) } else emptyList()
    }

    val checks = HomeChecksLogic.of(
        running = running,
        connecting = connecting,
        tested = tested,
        delayMs = delayMs,
        message = if (status is MainStatus.Connecting) status.message else "",
    )
    val noInternet = on && tested && delayMs < 0
    val caution = on && warnings.isNotEmpty()
    val signal = when {
        connecting -> V2pher.Yellow
        noInternet -> V2pher.Red
        caution -> V2pher.Yellow
        on -> V2pher.Green
        else -> V2pher.Dim
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        warnings.forEach { warning ->
            LeakBar(warning)
            Spacer(Modifier.height(12.dp))
        }

        // The status line, with the account at its right
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .background(signal, CircleShape)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (caution && !noInternet) "CONNECTED, NOT ALL TRAFFIC" else checks.word,
                color = V2pher.Dim,
                fontFamily = V2pher.Mono,
                fontSize = 11.sp,
                letterSpacing = 1.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            AccountMenu(onNavigate, onSignOut)
        }

        // What the connection is
        Spacer(Modifier.height(24.dp))
        Text(
            when {
                on -> "Connected to"
                connecting -> "Connecting to"
                else -> "Your connection is"
            },
            color = V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontSize = 20.sp,
        )
        Spacer(Modifier.height(4.dp))
        val headline = when {
            on && exitCountry.isNotEmpty() -> "${V2pher.countryNameOf(exitCountry)} ${V2pher.flagOf(exitCountry)}".trim()
            on || connecting -> exitName.ifBlank { "your server" }
            else -> "Unprotected"
        }
        // A long name gets smaller letters rather than three lines
        val large = headline.length <= 14
        Text(
            headline,
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontSize = if (large) 46.sp else 32.sp,
            lineHeight = if (large) 52.sp else 38.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-1).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                caution -> "The tunnel is up, but part of your traffic is going around it."
                on || connecting -> routeLine.ifBlank { "No server chosen" }
                else -> "Sites can see your real IP."
            },
            color = V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontSize = 14.sp,
        )

        // The switch and the four checks
        Spacer(Modifier.height(20.dp))
        ConnectSwitch(on = on, connecting = connecting, caution = caution) { onAction(MainAction.ToggleService) }
        Spacer(Modifier.height(18.dp))
        CheckBars(checks)

        // How traffic is taken, and the apps left out
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("MODE", color = V2pher.Dim, fontFamily = V2pher.Mono, fontSize = 10.sp, letterSpacing = 1.sp)
            Spacer(Modifier.width(8.dp))
            Text(mode, color = V2pher.Text, fontFamily = V2pher.Sans, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(V2pher.Edge)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                apps,
                color = V2pher.Text,
                fontFamily = V2pher.Sans,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { onNavigate(MainDestination.PerAppProxy) },
            )
        }

        // The route: change the server, or add a hop after it
        Spacer(Modifier.height(16.dp))
        WrapRow(gap = 8.dp, modifier = Modifier.fillMaxWidth()) {
            OutlineButton("Change server", enabled = true, onClick = onOpenServers)
            OutlineButton("Add a hop", enabled = !holder.busy) { holder.openPicker() }
        }
        if (chain || holder.note.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            HomeHopChips(holder, exitFlag = if (on) V2pher.flagOf(exitCountry) else "", modifier = Modifier.fillMaxWidth())
        }
        HomeHopPicker(holder)

        // The globe: you, the hops, and where the connection comes out
        Spacer(Modifier.height(8.dp))
        HomeGlobe(
            countryCode = exitCountry,
            connected = on,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            youCode = youCode,
            hopCodes = hopCodes,
            connecting = connecting,
            caution = caution,
        )

        // The strip of facts
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .border(1.dp, V2pher.Edge)
        ) {
            StatCell(
                label = if (on) "PUBLIC IP, VIA VPN" else "PUBLIC IP",
                value = if (running) exitIp.ifEmpty { "…" } else "none",
                modifier = Modifier.fillMaxWidth(),
                valueColor = if (running) V2pher.Text else V2pher.Dim,
                dot = signal,
            )
            StatLine()
            StatPair(
                left = { StatCell("EXIT LOCATION", if (running) V2pher.countryNameOf(exitCountry).ifEmpty { "…" } else "none", it, if (running) V2pher.Text else V2pher.Dim) },
                right = { StatCell("CONNECTED FOR", clockText(if (running) seconds else 0), it, if (running) V2pher.Text else V2pher.Dim) },
            )
            StatLine()
            StatPair(
                left = { StatCell("DOWNLOADED", V2pher.bytesText(if (running) down else 0), it, if (running) V2pher.Text else V2pher.Dim) },
                right = { StatCell("UPLOADED", V2pher.bytesText(if (running) up else 0), it, if (running) V2pher.Text else V2pher.Dim) },
            )
            StatLine()
            StatPair(
                left = {
                    StatCell(
                        "DELAY",
                        when {
                            !running -> "none"
                            !tested -> "…"
                            delayMs >= 0 -> "$delayMs ms"
                            else -> "failed"
                        },
                        it,
                        when {
                            !running -> V2pher.Dim
                            noInternet -> V2pher.Red
                            else -> V2pher.Text
                        },
                    )
                },
                right = {
                    // What the app can tell without a test of its own: whether its settings let traffic go around
                    StatCell(
                        "LEAK CHECK",
                        when {
                            !running -> "Not running"
                            warnings.isNotEmpty() -> "Traffic outside"
                            else -> "No bypass set"
                        },
                        it,
                        when {
                            !running -> V2pher.Dim
                            warnings.isNotEmpty() -> V2pher.Yellow
                            else -> V2pher.Green
                        },
                    )
                },
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The account, small: its name, and the menu of the places that have no tab. */
@Composable
private fun AccountMenu(onNavigate: (MainDestination) -> Unit, onSignOut: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(V2pher.Control)
                .border(1.dp, V2pher.Edge, V2pher.Control)
                .clickable { menu = true }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                AccountManager.username().ifEmpty { "Account" },
                color = V2pher.Text,
                fontFamily = V2pher.Sans,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(6.dp))
            Text("⋮", color = V2pher.Dim, fontSize = 12.sp)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = V2pher.SurfaceHigh) {
            listOf(
                "Settings" to MainDestination.Settings,
                "Subscriptions" to MainDestination.Subscriptions,
                "Apps that skip the VPN" to MainDestination.PerAppProxy,
                "Geo files" to MainDestination.UserAssets,
                "Backup and restore" to MainDestination.BackupRestore,
                "Check for update" to MainDestination.CheckUpdate,
                "About" to MainDestination.About,
            ).forEach { (label, destination) ->
                DropdownMenuItem(
                    text = { Text(label, color = V2pher.Text, fontFamily = V2pher.Sans) },
                    onClick = {
                        menu = false
                        onNavigate(destination)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Sign out", color = V2pher.Red, fontFamily = V2pher.Sans) },
                onClick = {
                    menu = false
                    onSignOut()
                },
            )
        }
    }
}

/**
 * The one switch, as the desktop draws it: a wide pill. Off, it is dark with a cream power button at the left and the
 * word at the right; on, the whole pill is green, or yellow under [caution], with the word at the left and a dark
 * power button at the right. The whole pill toggles.
 */
@Composable
private fun ConnectSwitch(on: Boolean, connecting: Boolean, caution: Boolean, onToggle: () -> Unit) {
    val lit = if (caution) V2pher.Yellow else V2pher.Green
    val fill by animateColorAsState(if (on) lit else V2pher.Surface, label = "fill")
    val edge by animateColorAsState(
        when {
            on -> lit
            connecting -> V2pher.Yellow
            else -> V2pher.Edge
        },
        label = "edge",
    )
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .clickable(onClick = onToggle)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Spacer(Modifier.width(16.dp))
            SwitchWord("CONNECTED", V2pher.Ground)
            Spacer(Modifier.weight(1f))
            PowerButton(ground = V2pher.Ground, glyph = lit)
        } else {
            PowerButton(ground = if (connecting) V2pher.Yellow else V2pher.Text, glyph = V2pher.Ground)
            Spacer(Modifier.weight(1f))
            SwitchWord(if (connecting) "CONNECTING" else "CONNECT", V2pher.Text)
            Spacer(Modifier.width(18.dp))
        }
    }
}

@Composable
private fun SwitchWord(word: String, color: Color) {
    Text(word, color = color, fontFamily = V2pher.Mono, fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp)
}

/** The square button of the switch, with the power sign drawn in it. */
@Composable
private fun PowerButton(ground: Color, glyph: Color) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .background(ground, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(20.dp)) {
            val stroke = Stroke(width = size.minDimension * 0.1f, cap = StrokeCap.Round)
            drawArc(
                color = glyph,
                startAngle = -60f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(size.width * 0.1f, size.height * 0.14f),
                size = Size(size.width * 0.8f, size.height * 0.8f),
                style = stroke,
            )
            drawLine(
                color = glyph,
                start = Offset(size.width / 2, size.height * 0.04f),
                end = Offset(size.width / 2, size.height * 0.46f),
                strokeWidth = stroke.width,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** The four checks: a thin bar and a caption each, and the sentence that tells where they stand. */
@Composable
private fun CheckBars(checks: HomeChecks) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        checks.steps.forEachIndexed { index, step ->
            val color = when (step) {
                HomeCheck.WAITING -> V2pher.Edge
                HomeCheck.RUNNING -> V2pher.Yellow
                HomeCheck.PASSED -> V2pher.Green
                HomeCheck.FAILED -> V2pher.Red
            }
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(color)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    HomeChecksLogic.NAMES.getOrElse(index) { "" },
                    color = if (step == HomeCheck.WAITING) V2pher.Dim else V2pher.Text,
                    fontFamily = V2pher.Mono,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(checks.line, color = V2pher.Dim, fontFamily = V2pher.Sans, fontSize = 13.sp)
}

/** A button drawn as an outline, as the desktop's "Change server". */
@Composable
private fun OutlineButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (enabled) V2pher.Text else V2pher.Dim,
        fontFamily = V2pher.Sans,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(V2pher.Control)
            .border(1.dp, V2pher.Edge, V2pher.Control)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** One fact of the strip: a small label and its value, with a dot before the value when [dot] is given. */
@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = V2pher.Text, dot: Color? = null) {
    Column(modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(label, color = V2pher.Dim, fontFamily = V2pher.Mono, fontSize = 10.sp, letterSpacing = 1.sp, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot != null) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(dot, CircleShape)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                value,
                color = valueColor,
                fontFamily = V2pher.Mono,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Two facts side by side, a line between them. */
@Composable
private fun StatPair(left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        left(Modifier.weight(1f))
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(V2pher.Edge)
        )
        right(Modifier.weight(1f))
    }
}

@Composable
private fun StatLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(V2pher.Edge)
    )
}

/** The warning across the top, as the desktop's: yellow, with dark text. */
@Composable
private fun LeakBar(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(V2pher.Control)
            .background(V2pher.Yellow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("!", color = V2pher.Ground, fontFamily = V2pher.Mono, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(10.dp))
        Text(text, color = V2pher.Ground, fontFamily = V2pher.Sans, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** [seconds] as the strip shows a time: "00:42:17". */
private fun clockText(seconds: Long): String {
    val s = maxOf(seconds, 0)
    return String.format(Locale.ENGLISH, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

/** What, as the app is set up, lets traffic go around the connection. */
private fun leakWarnings(): List<String> {
    val found = ArrayList<String>()
    val mode = MmkvManager.decodeSettingsString(AppConfig.PREF_MODE, AppConfig.VPN) ?: AppConfig.VPN
    if (mode != AppConfig.VPN) {
        found.add("Proxy-only mode: only apps set to use the proxy go through v2pher. Everything else leaves directly.")
    } else {
        // With no app chosen every app uses the VPN, whichever way the list is read; see CoreVpnService
        val count = chosenApps()
        if (count > 0 && MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)) {
            found.add(
                (if (count == 1) "1 app is set" else "$count apps are set") +
                    " to skip the VPN. Their traffic leaves directly, with your real address."
            )
        } else if (count > 0) {
            found.add(
                "Only " + (if (count == 1) "1 app uses" else "$count apps use") +
                    " the VPN. Every other app leaves directly, with your real address."
            )
        }
    }
    return found
}

/** How many apps are chosen on the Excluded apps page; none while the page's switch is off. */
private fun chosenApps(): Int {
    if (!MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)) return 0
    return MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.size ?: 0
}

/** How the app takes traffic, in a word or two. */
private fun modeName(): String {
    val mode = MmkvManager.decodeSettingsString(AppConfig.PREF_MODE, AppConfig.VPN) ?: AppConfig.VPN
    return if (mode == AppConfig.VPN) "VPN" else "Proxy only"
}

/** The apps the connection leaves out, as the link to their screen says it. */
private fun appsLine(): String {
    val count = chosenApps()
    if (count == 0) return "No apps excluded"
    // The list is either the apps left out, or the only apps let in, see CoreVpnService
    return if (MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)) {
        if (count == 1) "1 app excluded" else "$count apps excluded"
    } else {
        if (count == 1) "Only 1 app uses the VPN" else "Only $count apps use the VPN"
    }
}

/**
 * A guess of the country the phone is in, two capital letters, for the "you" marker of the globe: the country of the
 * mobile network, which a VPN does not change and which needs no permission; else that of the SIM; else that of the
 * language settings. "" when none tells.
 */
private fun deviceCountry(context: Context): String {
    val found = try {
        val phone = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        phone?.networkCountryIso?.takeIf { it.length == 2 } ?: phone?.simCountryIso?.takeIf { it.length == 2 }
    } catch (e: Exception) {
        null
    }
    return (found ?: Locale.getDefault().country).uppercase()
}

