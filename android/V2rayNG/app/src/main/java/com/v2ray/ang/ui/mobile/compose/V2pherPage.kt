package com.v2ray.ang.ui.mobile.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/*
 * v2pher: what a page is built from, the same pieces the desktop app's pages have (V2pherStyles.axaml): a header
 * that names the page in big letters, buttons, rows parted by lines, outlined panels and filled fields.
 */

/** The fill of an input field, a shade above the panels. */
private val FieldFill = Color(0xFF242426)

/** The track of a switch that is off. */
private val SwitchOff = Color(0xFF2E2E31)

/** The margin a page keeps left and right of everything on it. */
val V2pherPageMargin = 20.dp

/** The small line over a headline or a panel: mono, upper case, spaced. */
@Composable
fun V2pherEyebrow(text: String, modifier: Modifier = Modifier) {
    V2pherTag(text = text, color = V2pher.Dim, modifier = modifier)
}

/** A state word: mono, upper case, spaced, in [color]. */
@Composable
fun V2pherTag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = color,
        fontFamily = V2pher.Mono,
        fontSize = 11.sp,
        letterSpacing = 0.9.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The top of a page: a back arrow when [onBack] is given, the [eyebrow], the [title] in big letters, the [lead]
 * sentence saying what the page is for, and under them the page's [actions], which scroll sideways when they
 * do not fit.
 */
@Composable
fun V2pherPageHeader(
    eyebrow: String,
    title: String,
    lead: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 8.dp, bottom = 16.dp)
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .offset(x = (-10).dp)
                    .size(44.dp)
                    .clip(V2pher.Control)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = stringResource(R.string.acc_back),
                    tint = V2pher.Dim,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
        } else {
            Spacer(Modifier.height(16.dp))
        }
        V2pherEyebrow(eyebrow)
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 36.sp,
            lineHeight = 40.sp,
            letterSpacing = (-1.2).sp,
        )
        if (lead.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = lead,
                color = V2pher.Dim,
                fontFamily = V2pher.Sans,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
        if (actions != null) {
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/** The one main action of a page: cream, with dark letters. */
@Composable
fun V2pherPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(V2pher.Control)
            .background(if (enabled) V2pher.Text else V2pher.SurfaceHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) V2pher.Ground else V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}

/** Any other action of a page: outlined, with cream letters. */
@Composable
fun V2pherOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(V2pher.Control)
            .border(1.dp, V2pher.Edge, V2pher.Control)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) V2pher.Text else V2pher.Dim,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}

/** A minor action, as plain words: "Edit", "Remove". */
@Composable
fun V2pherTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = V2pher.Dim,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(V2pher.Control)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

/** The line between two rows of a list. */
@Composable
fun V2pherRowDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(V2pher.Edge)
    )
}

/** An outlined box with a [caption] over what it holds. */
@Composable
fun V2pherPanel(caption: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, V2pher.Edge, V2pher.Panel)
            .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 18.dp),
    ) {
        V2pherEyebrow(caption)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/** A filled field to type one line in. */
@Composable
fun V2pherField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val style = TextStyle(color = V2pher.Text, fontFamily = V2pher.Sans, fontSize = 14.sp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = style,
        cursorBrush = SolidColor(V2pher.Text),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(V2pher.Control)
                    .background(FieldFill)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(text = placeholder, style = style, color = V2pher.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    V2pherTextAction(text = "Clear", onClick = { onValueChange("") })
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }
        },
    )
}

/** A filled field that shows the [value] chosen and opens the choices when tapped. */
@Composable
fun V2pherSelectField(value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(V2pher.Control)
            .background(FieldFill)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            color = V2pher.Text,
            fontFamily = V2pher.Mono,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painter = painterResource(R.drawable.ic_expand_more_24dp),
            contentDescription = null,
            tint = V2pher.Dim,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** The switch as it is drawn, without a touch target of its own: a squared track, green when on. */
@Composable
fun V2pherSwitchMark(checked: Boolean, modifier: Modifier = Modifier) {
    val trackWidth = 34.dp
    val trackHeight = 20.dp
    val knob = 16.dp
    val gap = (trackHeight - knob) / 2
    val track by animateColorAsState(if (checked) V2pher.Green else SwitchOff, label = "switchTrack")
    val knobColor by animateColorAsState(if (checked) V2pher.Ground else V2pher.Dim, label = "switchKnob")
    val shift by animateDpAsState(if (checked) trackWidth - knob - gap else gap, label = "switchShift")
    Box(
        modifier = modifier
            .size(trackWidth, trackHeight)
            .background(track, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = shift)
                .size(knob)
                .background(knobColor, RoundedCornerShape(4.dp))
        )
    }
}

/** A switch on its own, with a touch target around it. */
@Composable
fun V2pherSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(width = 48.dp, height = 44.dp)
            .clip(V2pher.Control)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        V2pherSwitchMark(checked)
    }
}

/** A switch and what it switches, in one outlined button: "Exclusions on". */
@Composable
fun V2pherSwitchPill(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(V2pher.Control)
            .border(1.dp, V2pher.Edge, V2pher.Control)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        V2pherSwitchMark(checked)
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}
