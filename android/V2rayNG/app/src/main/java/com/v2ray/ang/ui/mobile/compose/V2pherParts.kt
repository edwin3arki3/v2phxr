package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/*
 * v2pher: more of what a page is built from, beside V2pherPage.kt: the line under a row, the progress line, the
 * marks of a choice, a row that leads somewhere, and a field to type in that dialogs and bars use.
 */

/** The fill of an input field, the same shade the fields of V2pherPage.kt have. */
private val PartsFieldFill = Color(0xFF242426)

/** The edge of a mark that is not chosen. */
private val MarkEdge = Color(0xFF4A4A50)

/** Draws the 1dp line that parts a row from the one under it, along the row's bottom edge. */
fun Modifier.v2pherRowLine(): Modifier = this.drawBehind {
    val stroke = 1.dp.toPx()
    val y = size.height - stroke / 2f
    drawLine(color = V2pher.Edge, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = stroke)
}

/** The line under a page's header: a plain line, or a moving green one while the page is [loading]. */
@Composable
fun V2pherProgressLine(loading: Boolean, modifier: Modifier = Modifier) {
    if (loading) {
        LinearProgressIndicator(
            modifier = modifier
                .fillMaxWidth()
                .height(1.dp),
            color = V2pher.Green,
            trackColor = V2pher.Edge
        )
    } else {
        V2pherRowDivider(modifier)
    }
}

/** The mark of one choice among several: a ring, green with a dark dot when it is the one [selected]. */
@Composable
fun V2pherRadioMark(selected: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(20.dp)
            .then(
                if (selected) Modifier.background(V2pher.Green, CircleShape)
                else Modifier.border(1.5.dp, MarkEdge, CircleShape)
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(V2pher.Ground, CircleShape)
            )
        }
    }
}

/** The mark of a choice that is on or off: a squared box, green with a dark tick when it is [checked]. */
@Composable
fun V2pherCheckMark(checked: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier = modifier
            .size(20.dp)
            .then(
                if (checked) Modifier.background(V2pher.Green, shape)
                else Modifier.border(1.5.dp, MarkEdge, shape)
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(
                painter = painterResource(R.drawable.ic_fab_check),
                contentDescription = null,
                tint = V2pher.Ground,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * A row that leads somewhere or does something when tapped: its [title], under it a [detail] in dim letters
 * (in the mono font when [detailMono], for addresses and numbers), and a [tag] at its end. The line under it is
 * part of the row.
 */
@Composable
fun V2pherNavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    detailMono: Boolean = false,
    tag: String? = null,
    titleColor: Color = V2pher.Text,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .v2pherRowLine()
            .padding(horizontal = V2pherPageMargin, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontFamily = V2pher.Sans,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            if (!detail.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = detail,
                    color = V2pher.Dim,
                    fontFamily = if (detailMono) V2pher.Mono else V2pher.Sans,
                    fontSize = if (detailMono) 12.sp else 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }
        if (!tag.isNullOrEmpty()) {
            V2pherTag(text = tag, color = V2pher.Dim, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/** What a filled field is drawn as, around the text that is typed in it. */
@Composable
private fun V2pherInputBox(
    isEmpty: Boolean,
    placeholder: String,
    style: TextStyle,
    singleLine: Boolean,
    trailing: (@Composable () -> Unit)?,
    innerTextField: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(V2pher.Control)
            .background(PartsFieldFill)
            .padding(
                start = 14.dp,
                end = if (trailing != null) 4.dp else 14.dp,
                top = if (singleLine) 0.dp else 11.dp,
                bottom = if (singleLine) 0.dp else 11.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (isEmpty && placeholder.isNotEmpty()) {
                Text(text = placeholder, style = style, color = V2pher.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            innerTextField()
        }
        if (trailing != null) trailing()
    }
}

private fun v2pherInputStyle(mono: Boolean): TextStyle = TextStyle(
    color = V2pher.Text,
    fontFamily = if (mono) V2pher.Mono else V2pher.Sans,
    fontSize = 14.sp,
    lineHeight = 20.sp,
)

/**
 * A filled field to type in, of one line or of up to [maxLines]; [mono] for addresses and numbers. Unlike
 * [V2pherField] it has no "Clear" of its own: what stands at its end is the [trailing] given.
 */
@Composable
fun V2pherTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 5,
    mono: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val style = v2pherInputStyle(mono)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        maxLines = maxLines,
        textStyle = style,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        cursorBrush = SolidColor(V2pher.Text),
        decorationBox = { innerTextField ->
            V2pherInputBox(
                isEmpty = value.isEmpty(),
                placeholder = placeholder,
                style = style,
                singleLine = singleLine,
                trailing = trailing,
                innerTextField = innerTextField,
            )
        },
    )
}

/** The same field, holding its text with the caret and the selection in it. */
@Composable
fun V2pherTextInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 5,
    mono: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    val style = v2pherInputStyle(mono)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        maxLines = maxLines,
        textStyle = style,
        keyboardOptions = keyboardOptions,
        cursorBrush = SolidColor(V2pher.Text),
        decorationBox = { innerTextField ->
            V2pherInputBox(
                isEmpty = value.text.isEmpty(),
                placeholder = placeholder,
                style = style,
                singleLine = singleLine,
                trailing = trailing,
                innerTextField = innerTextField,
            )
        },
    )
}
