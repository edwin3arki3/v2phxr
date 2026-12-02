package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.ui.mobile.compose.V2pherPageMargin
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

private val CHIP_SPACING = 6.dp
private val CHIP_HEIGHT = 36.dp
private val SELECTED_CHIP_MARGIN = 12.dp

/** The edge of a chip that is not the one picked. */
private val ChipEdge = Color(0xFF3D3D40)

/**
 * Subscription group tabs. v2pher: a row of chips to pick one of, as the desktop app draws its groups: the same
 * height and corners as a button, outlined, and the one picked filled with the text colour. A group's server
 * count stands after its name.
 *
 * The chips keep their natural width and the row scrolls sideways, keeping the picked chip in view. [trailing],
 * when given, stands after the last chip and scrolls with them.
 */
@Composable
fun GroupTabBar(
    groups: List<GroupMapItem>,
    selectedTabIndex: Int,
    mainViewModel: MainViewModel,
    onTabClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val selectedIndex = if (groups.isEmpty()) 0 else selectedTabIndex.coerceIn(0, groups.lastIndex)
    val scrollState = rememberScrollState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(horizontal = V2pherPageMargin, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(CHIP_SPACING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        groups.forEachIndexed { index, group ->
            key(group.id) {
                val serverFlow = remember(group.id, mainViewModel) {
                    mainViewModel.serversForGroup(group.id)
                }
                GroupTabItem(
                    group = group,
                    selected = index == selectedIndex,
                    serverFlow = serverFlow,
                    scrollState = scrollState,
                    onClick = { onTabClick(index) }
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
private fun GroupTabItem(
    group: GroupMapItem,
    selected: Boolean,
    serverFlow: StateFlow<List<ServersCache>>,
    scrollState: ScrollState,
    onClick: () -> Unit
) {
    val servers by serverFlow.collectAsStateWithLifecycle()
    // The default group (empty id) never showed a count.
    val count = if (group.id.isEmpty()) 0 else servers.size
    // Where the chip starts in the row, in pixels; below zero until it is placed
    var left by remember { mutableIntStateOf(-1) }
    val marginPx = with(LocalDensity.current) { SELECTED_CHIP_MARGIN.roundToPx() }
    val textColor = if (selected) V2pher.Ground else V2pher.Dim

    // The picked chip is scrolled to, with some room before it. The row is scrolled itself: asking for the chip to
    // be brought into view would also scroll the list, and the pager, that the row stands in.
    LaunchedEffect(selected, left) {
        if (selected && left >= 0) {
            scrollState.animateScrollTo((left - marginPx).coerceAtLeast(0))
        }
    }

    // One selectable node: name, count and selected state are announced together.
    Row(
        modifier = Modifier
            .onGloballyPositioned { left = it.positionInParent().x.roundToInt() }
            .height(CHIP_HEIGHT)
            .clip(V2pher.Control)
            .background(if (selected) V2pher.Text else Color.Transparent)
            .border(1.dp, if (selected) V2pher.Text else ChipEdge, V2pher.Control)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = group.remarks,
            color = textColor,
            fontFamily = V2pher.Sans,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (count > 0) {
            Spacer(Modifier.width(7.dp))
            Text(
                text = count.toString(),
                color = textColor,
                fontFamily = V2pher.Mono,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}
