package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.delay

/** v2pher: the four places of the app, along the bottom of the screen. */
enum class V2pherTab(val label: String, val icon: Int) {
    Home("Home", R.drawable.ic_v2pher_home),
    Servers("Servers", R.drawable.ic_v2pher_servers),
    Routing("Routing", R.drawable.ic_routing_24dp),
    Logs("Logs", R.drawable.ic_logcat_24dp),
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

    // The last answer of a connection test: the delay, and where the connection comes out
    var delayMs by remember { mutableLongStateOf(-1L) }
    var exitIp by remember { mutableStateOf("") }
    var exitCountry by remember { mutableStateOf("") }
    LaunchedEffect(status) {
        if (status is MainStatus.ConnectionTest) {
            delayMs = status.result.delayMillis
            status.result.ipAddress?.takeIf { it.isNotBlank() }?.let { exitIp = it }
            status.result.country?.takeIf { it.isNotBlank() }?.let { exitCountry = it }
        }
    }
    LaunchedEffect(running) {
        if (running) {
            // Once connected, the app looks for itself where the connection comes out
            delay(1500)
            onAction(MainAction.TestCurrentServer)
        } else {
            delayMs = -1
            exitIp = ""
            exitCountry = ""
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

    Column(
        Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HomeHeader(onNavigate, onSignOut)
        warnings.forEach { warning ->
            Spacer(Modifier.height(12.dp))
            LeakBar(warning)
        }
        Spacer(Modifier.height(36.dp))
        ConnectSwitch(on = running, connecting = status is MainStatus.Connecting) { onAction(MainAction.ToggleService) }
        Spacer(Modifier.height(20.dp))
        Text(
            text = when {
                status is MainStatus.Connecting -> status.message.ifBlank { "Connecting" }
                running -> "Connected"
                else -> "Not connected"
            },
            color = if (running) V2pher.Green else V2pher.Text,
            fontFamily = V2pher.Sans,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (running) "Your traffic goes through the server below" else "Tap the switch to connect",
            color = V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(28.dp))
        ServerPanel(serverName, exitCountry, delayMs, running, onOpenServers)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("EXIT IP", if (running) exitIp.ifEmpty { "…" } else "—", Modifier.weight(1f))
            Stat(
                "COUNTRY",
                if (running && exitCountry.isNotEmpty()) "${V2pher.flagOf(exitCountry)} ${V2pher.countryNameOf(exitCountry)}".trim() else if (running) "…" else "—",
                Modifier.weight(1f),
                mono = false,
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("CONNECTED", if (running) V2pher.durationText(seconds) else "—", Modifier.weight(1f))
            Stat("UP", if (running) V2pher.bytesText(up) else "—", Modifier.weight(1f))
            Stat("DOWN", if (running) V2pher.bytesText(down) else "—", Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun HomeHeader(onNavigate: (MainDestination) -> Unit, onSignOut: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("v2pher", color = V2pher.Text, fontFamily = V2pher.Sans, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Box {
            Row(
                modifier = Modifier
                    .clip(V2pher.Control)
                    .background(V2pher.Surface)
                    .border(1.dp, V2pher.Edge, V2pher.Control)
                    .clickable { menu = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(V2pher.Green, CircleShape)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    AccountManager.username().ifEmpty { "Account" },
                    color = V2pher.Text,
                    fontFamily = V2pher.Sans,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
}

/** The one big switch: a track with a knob that sits right and green while connected. */
@Composable
private fun ConnectSwitch(on: Boolean, connecting: Boolean, onToggle: () -> Unit) {
    val trackWidth = 208.dp
    val trackHeight = 104.dp
    val knob = 88.dp
    val gap = (trackHeight - knob) / 2
    val track by animateColorAsState(if (on) Color(0xFF12351F) else V2pher.Surface, label = "track")
    val edge by animateColorAsState(if (on) V2pher.Green else V2pher.Edge, label = "edge")
    val knobColor by animateColorAsState(
        when {
            connecting -> V2pher.Yellow
            on -> V2pher.Green
            else -> V2pher.Dim
        },
        label = "knob",
    )
    val shift by animateDpAsState(if (on) trackWidth - knob - gap else gap, label = "shift")
    val shape = RoundedCornerShape(trackHeight / 2)
    Box(
        modifier = Modifier
            .size(trackWidth, trackHeight)
            .clip(shape)
            .background(track)
            .border(2.dp, edge, shape)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = shift)
                .size(knob)
                .background(knobColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(34.dp)) {
                val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round)
                drawArc(
                    color = V2pher.Ground,
                    startAngle = -60f,
                    sweepAngle = 300f,
                    useCenter = false,
                    topLeft = Offset(size.width * 0.1f, size.height * 0.14f),
                    size = Size(size.width * 0.8f, size.height * 0.8f),
                    style = stroke,
                )
                drawLine(
                    color = V2pher.Ground,
                    start = Offset(size.width / 2, size.height * 0.04f),
                    end = Offset(size.width / 2, size.height * 0.46f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun ServerPanel(name: String, country: String, delayMs: Long, running: Boolean, onOpen: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(V2pher.Panel)
            .background(V2pher.Surface)
            .border(1.dp, V2pher.Edge, V2pher.Panel)
            .clickable(onClick = onOpen)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(V2pher.flagOf(country).ifEmpty { "🌐" }, fontSize = 26.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("SERVER", color = V2pher.Dim, fontFamily = V2pher.Sans, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(
                name.ifBlank { "No server chosen" },
                color = V2pher.Text,
                fontFamily = V2pher.Sans,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (running && delayMs >= 0) {
            Text("$delayMs ms", color = V2pher.Green, fontFamily = V2pher.Mono, fontSize = 14.sp)
            Spacer(Modifier.width(8.dp))
        }
        Text("›", color = V2pher.Dim, fontSize = 22.sp)
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = true) {
    Column(
        modifier = modifier
            .clip(V2pher.Panel)
            .background(V2pher.SurfaceLow)
            .border(1.dp, V2pher.Edge, V2pher.Panel)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text(label, color = V2pher.Dim, fontFamily = V2pher.Sans, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            value,
            color = V2pher.Text,
            fontFamily = if (mono) V2pher.Mono else V2pher.Sans,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LeakBar(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(V2pher.Control)
            .background(Color(0xFF2A2408))
            .border(1.dp, V2pher.Yellow, V2pher.Control)
            .padding(PaddingValues(horizontal = 12.dp, vertical = 10.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("!", color = V2pher.Yellow, fontFamily = V2pher.Mono, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(10.dp))
        Text(text, color = V2pher.Yellow, fontFamily = V2pher.Sans, fontSize = 13.sp)
    }
}

/** What, as the app is set up, lets traffic go around the connection. */
private fun leakWarnings(): List<String> {
    val found = ArrayList<String>()
    val mode = MmkvManager.decodeSettingsString(AppConfig.PREF_MODE, AppConfig.VPN) ?: AppConfig.VPN
    if (mode != AppConfig.VPN) {
        found.add("Proxy-only mode: only apps set to use the proxy go through v2pher. Everything else leaves directly.")
    } else if (MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)) {
        found.add("Some apps are set to skip the VPN. Their traffic leaves directly, with your real address.")
    }
    return found
}
