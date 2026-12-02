package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.handler.HomeHop
import com.v2ray.ang.handler.HomeHopAction
import com.v2ray.ang.handler.HomeHops
import com.v2ray.ang.handler.HomeHopsChange
import com.v2ray.ang.ui.mobile.compose.ServerSelectListDialog
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherFlags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * v2pher: the hops of Home as the screen holds them: the route the switch connects through, one server or a chain,
 * read from the storage and changed through it, see [HomeHops]. A change is stored first; then the profile to
 * connect through is chosen, which restarts a running connection the way choosing a server does.
 */
class HomeHopsHolder internal constructor(private val scope: CoroutineScope) {
    /** The route, the entry first and the exit last. */
    var hops by mutableStateOf<List<HomeHop>>(emptyList())
        private set

    /** What is wrong with the hops, or why the last change was not made; "" when nothing. */
    var note by mutableStateOf("")
        private set

    /** A change is being stored. */
    var busy by mutableStateOf(false)
        private set

    /** The servers the picker offers; null while it is closed. */
    var options by mutableStateOf<List<String>?>(null)
        private set

    internal var selectedGuid: String? = null
    internal var running = false
    internal var onSelect: (String) -> Unit = {}
    internal var onRestart: () -> Unit = {}
    internal var onProfilesChanged: () -> Unit = {}

    internal suspend fun reload() {
        hops = HomeHops.load().hops
    }

    /** Opens the list of servers that can be added after the last hop. */
    fun openPicker() {
        if (busy) return
        scope.launch {
            val found = HomeHops.candidates(hops)
            if (found.isEmpty()) note = "There is no other server to add." else options = found
        }
    }

    fun closePicker() {
        options = null
    }

    /** Adds the server named [name] after the last hop: it becomes the exit. */
    fun add(name: String) {
        options = null
        change { HomeHops.add(name) }
    }

    fun act(action: HomeHopAction) {
        change { HomeHops.change(action) }
    }

    private fun change(work: suspend () -> HomeHopsChange) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val done = work()
                hops = done.hops
                note = done.problem
                if (done.changed) {
                    // A chain profile made just now is a new entry in the list of servers
                    if (done.created) onProfilesChanged()
                    val select = done.select
                    if (select != null && select != selectedGuid) {
                        // Another profile to connect through: choosing it restarts a running connection
                        onSelect(select)
                    } else if (done.written && running) {
                        // The same chain with other hops: only a restart takes them up
                        onRestart()
                    }
                }
            } finally {
                busy = false
            }
        }
    }
}

/**
 * v2pher: the hops of Home, read again whenever the server in use ([selectedGuid]) or [reloadKey] changes. [onSelect]
 * chooses the profile to connect through, [onRestart] restarts the connection that runs, and [onProfilesChanged]
 * tells that a profile was added to the list of servers.
 */
@Composable
fun rememberHomeHops(
    selectedGuid: String?,
    reloadKey: Any?,
    running: Boolean,
    onSelect: (String) -> Unit,
    onRestart: () -> Unit,
    onProfilesChanged: () -> Unit,
): HomeHopsHolder {
    val scope = rememberCoroutineScope()
    val holder = remember { HomeHopsHolder(scope) }
    SideEffect {
        holder.selectedGuid = selectedGuid
        holder.running = running
        holder.onSelect = onSelect
        holder.onRestart = onRestart
        holder.onProfilesChanged = onProfilesChanged
    }
    LaunchedEffect(selectedGuid, reloadKey) { holder.reload() }
    return holder
}

/** The name of a hop as a chip or a line shows it: without the flag written in it, which is shown on its own. */
fun hopTitle(hop: HomeHop): String = V2pherFlags.withoutFlag(hop.name).ifEmpty { hop.name }

/**
 * v2pher: the chain of Home as chips, in the order traffic takes them, with what is wrong with it under them. A tap
 * on a chip offers to move it or to take it out. [exitFlag] is the flag of the country the connection comes out
 * in, when known: the last hop shows it.
 */
@Composable
fun HomeHopChips(holder: HomeHopsHolder, exitFlag: String, modifier: Modifier = Modifier) {
    val hops = holder.hops
    Column(modifier) {
        if (hops.size >= 2) {
            Text(
                "CHAIN OF ${hops.size}. TAP A HOP TO MOVE OR REMOVE IT",
                color = V2pher.Dim,
                fontFamily = V2pher.Mono,
                fontSize = 10.sp,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.height(8.dp))
            WrapRow(gap = 8.dp) {
                hops.forEachIndexed { index, hop ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (index > 0) {
                            Text("→", color = V2pher.Dim, fontSize = 14.sp)
                            Spacer(Modifier.width(8.dp))
                        }
                        HopChip(
                            hop = hop,
                            flag = if (index == hops.lastIndex && exitFlag.isNotEmpty()) exitFlag else V2pherFlags.flagIn(hop.name),
                            first = index == 0,
                            last = index == hops.lastIndex,
                            enabled = !holder.busy,
                            onUp = { holder.act(HomeHopAction.MoveUp(index)) },
                            onDown = { holder.act(HomeHopAction.MoveDown(index)) },
                            onRemove = { holder.act(HomeHopAction.Remove(index)) },
                        )
                    }
                }
            }
        }
        if (holder.note.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(holder.note, color = V2pher.Yellow, fontFamily = V2pher.Sans, fontSize = 13.sp)
        }
    }
}

@Composable
private fun HopChip(
    hop: HomeHop,
    flag: String,
    first: Boolean,
    last: Boolean,
    enabled: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(V2pher.Control)
                .background(V2pher.Surface)
                .border(1.dp, V2pher.Edge, V2pher.Control)
                .clickable(enabled = enabled) { menu = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (flag.isNotEmpty()) {
                Text(flag, fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                hopTitle(hop),
                // A hop no profile is found for any more is told by its colour, and by the note under the chips
                color = if (hop.guid.isBlank()) V2pher.Yellow else V2pher.Text,
                fontFamily = V2pher.Sans,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = V2pher.SurfaceHigh) {
            if (!first) {
                DropdownMenuItem(
                    text = { Text("Move earlier", color = V2pher.Text, fontFamily = V2pher.Sans) },
                    onClick = {
                        menu = false
                        onUp()
                    },
                )
            }
            if (!last) {
                DropdownMenuItem(
                    text = { Text("Move later", color = V2pher.Text, fontFamily = V2pher.Sans) },
                    onClick = {
                        menu = false
                        onDown()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Remove", color = V2pher.Red, fontFamily = V2pher.Sans) },
                onClick = {
                    menu = false
                    onRemove()
                },
            )
        }
    }
}

/** v2pher: the list of servers to add as a hop, shown while the holder has it open. */
@Composable
fun HomeHopPicker(holder: HomeHopsHolder) {
    val options = holder.options ?: return
    ServerSelectListDialog(
        options = options,
        onSelected = { holder.add(it) },
        onDismiss = { holder.closePicker() },
        title = "Add a hop",
        showRadio = false,
    )
}

/** A row that goes on in a new line when it is full, [gap] between its items and its lines. */
@Composable
internal fun WrapRow(gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val space = gap.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val xs = IntArray(placeables.size)
        val ys = IntArray(placeables.size)
        var x = 0
        var y = 0
        var lineHeight = 0
        var widest = 0
        placeables.forEachIndexed { index, placeable ->
            if (x > 0 && x + placeable.width > constraints.maxWidth) {
                x = 0
                y += lineHeight + space
                lineHeight = 0
            }
            xs[index] = x
            ys[index] = y
            x += placeable.width
            widest = maxOf(widest, x)
            x += space
            lineHeight = maxOf(lineHeight, placeable.height)
        }
        val width = widest.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (y + lineHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            placeables.forEachIndexed { index, placeable -> placeable.placeRelative(xs[index], ys[index]) }
        }
    }
}
