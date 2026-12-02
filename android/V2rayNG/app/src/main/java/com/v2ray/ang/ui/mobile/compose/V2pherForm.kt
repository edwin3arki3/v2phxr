package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/*
 * v2pher: what a form is built from, the same pieces the desktop app's editors have: a label over a filled field,
 * a line and a caption between two groups of fields, a switch with its name beside it, and the frame of an editor
 * page, which names the page in big letters and keeps Cancel and Save under the form.
 */

/** The fill of a form's field, the same shade the fields of the pages have. */
internal val V2pherFormFieldFill = Color(0xFF242426)

/** The line round a field that has the focus. */
internal val V2pherFormFieldFocus = Color(0xFF5B5B62)

/** The text a field holds, cream, or dim when the field is off. */
internal fun v2pherFormTextStyle(enabled: Boolean = true): TextStyle = TextStyle(
    color = if (enabled) V2pher.Text else V2pher.Dim,
    fontFamily = V2pher.Sans,
    fontSize = 14.sp,
    lineHeight = 20.sp,
)

/** The name of a field, over it. */
@Composable
internal fun V2pherFormLabel(text: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Text(
        text = text,
        modifier = modifier,
        color = if (enabled) V2pher.Text else V2pher.Dim,
        fontFamily = V2pher.Sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

/** The sentence under a field: what it is for, or in red what is wrong with it. */
@Composable
internal fun V2pherFormHint(text: String, modifier: Modifier = Modifier, isError: Boolean = false) {
    Text(
        text = text,
        modifier = modifier,
        color = if (isError) V2pher.Red else V2pher.Dim,
        fontFamily = V2pher.Sans,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    )
}

/** A sentence of a form that belongs to no field, with the page's margins. */
@Composable
internal fun V2pherFormNote(text: String, modifier: Modifier = Modifier, color: Color = V2pher.Dim) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = V2pherPageMargin, vertical = 6.dp),
        color = color,
        fontFamily = V2pher.Sans,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
}

/**
 * The filled box a field is drawn in: what is typed in [content], and [trailing] at its end. It has a line round it
 * while it is [focused], red when it [isError].
 */
@Composable
internal fun V2pherFormFieldBox(
    focused: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val edge = when {
        isError -> V2pher.Red
        focused -> V2pherFormFieldFocus
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 44.dp)
            .clip(V2pher.Control)
            .background(V2pherFormFieldFill)
            .border(1.dp, edge, V2pher.Control)
            .padding(start = 14.dp, end = if (trailing != null) 2.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            content()
        }
        if (trailing != null) trailing()
    }
}

/** The arrow at the end of a field that opens a list, turned over while the list is [expanded]. */
@Composable
internal fun V2pherFormChevron(expanded: Boolean, modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(R.drawable.ic_expand_more_24dp),
            contentDescription = null,
            tint = V2pher.Dim,
            modifier = Modifier
                .size(20.dp)
                .rotate(if (expanded) 180f else 0f),
        )
    }
}

/** The colours of a selection and its handles in the fields of a form. */
@Composable
internal fun V2pherFormSelection(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalTextSelectionColors provides TextSelectionColors(
            handleColor = V2pher.Text,
            backgroundColor = V2pher.Text.copy(alpha = 0.25f),
        ),
        content = content,
    )
}

/** What parts two groups of fields: a line, and under it the [caption] of the group that follows. */
@Composable
internal fun V2pherFormSection(caption: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 18.dp, bottom = 4.dp)
    ) {
        V2pherRowDivider()
        Spacer(Modifier.height(16.dp))
        V2pherEyebrow(caption)
    }
}

/** A [V2pherFormSection] that opens and closes what follows it when tapped. */
@Composable
internal fun V2pherFormCollapsibleSection(
    caption: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 18.dp)
    ) {
        V2pherRowDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(V2pher.Control)
                .clickable(role = Role.Button) { onExpandedChange(!expanded) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            V2pherEyebrow(text = caption, modifier = Modifier.weight(1f))
            Icon(
                painter = painterResource(R.drawable.ic_expand_more_24dp),
                contentDescription = null,
                tint = V2pher.Dim,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(if (expanded) 180f else 0f),
            )
        }
    }
}

/**
 * A switch of a form with its [title] beside it and maybe a [summary] under that. The whole row switches, and takes
 * the focus an editor restores, see [EditorFocus].
 */
@Composable
internal fun V2pherFormSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(LocalEditorFocus.current?.target() ?: Modifier)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = V2pherPageMargin, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            V2pherFormLabel(text = title, enabled = enabled)
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                V2pherFormHint(text = summary)
            }
        }
        Spacer(Modifier.width(14.dp))
        V2pherSwitchMark(checked = checked)
    }
}

/**
 * The top of an editor page: the back arrow, which takes [backModifier] so an editor can give it the focus, the
 * [eyebrow], the [title] in big letters, the [lead] sentence, and the page's [actions] under them.
 */
@Composable
internal fun V2pherFormHeader(
    eyebrow: String,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    lead: String = "",
    backModifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = V2pherPageMargin, end = V2pherPageMargin, top = 8.dp, bottom = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = (-10).dp)
                .size(44.dp)
                .clip(V2pher.Control)
                .then(backModifier)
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
        V2pherEyebrow(eyebrow)
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 32.sp,
            lineHeight = 36.sp,
            letterSpacing = (-1.0).sp,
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
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/** The line under an editor's header: a thin green progress line while the page [isLoading]. */
@Composable
internal fun V2pherFormProgress(isLoading: Boolean, modifier: Modifier = Modifier) {
    if (isLoading) {
        LinearProgressIndicator(
            modifier = modifier
                .fillMaxWidth()
                .height(1.dp),
            color = V2pher.Green,
            trackColor = V2pher.Edge,
        )
    } else {
        Spacer(modifier.height(1.dp))
    }
}

/**
 * The bar under an editor's form, as the desktop app's editors end: Delete in red at its start when [onDelete] is
 * given, then [extra], and at its end Cancel and the page's main action, [saveText]; no main action when [onSave] is
 * null. The buttons take the focus an editor restores when [focus] is given.
 */
@Composable
internal fun V2pherFormBar(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    focus: EditorFocus? = null,
    saveText: String = stringResource(R.string.acc_save),
    saveEnabled: Boolean = true,
    onSave: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    extra: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        V2pherRowDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = V2pherPageMargin - 10.dp, end = V2pherPageMargin, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDelete != null) {
                V2pherTextAction(
                    text = stringResource(R.string.acc_delete),
                    onClick = onDelete,
                    modifier = focus?.target() ?: Modifier,
                    color = V2pher.Red,
                )
            }
            if (extra != null) extra()
            Spacer(Modifier.weight(1f))
            V2pherOutlineButton(
                text = stringResource(R.string.action_cancel),
                onClick = onCancel,
                modifier = focus?.target() ?: Modifier,
            )
            if (onSave != null) {
                Spacer(Modifier.width(8.dp))
                V2pherPrimaryButton(
                    text = saveText,
                    onClick = onSave,
                    modifier = focus?.target() ?: Modifier,
                    enabled = saveEnabled,
                )
            }
        }
    }
}

/**
 * The frame of an editor page: the header, the form in [content], which scrolls, and under it the bar with Delete,
 * Cancel and Save, which stays above the keyboard. The fields in [content] and the buttons of the frame take the
 * focus [focus] restores.
 */
@Composable
internal fun V2pherEditorPage(
    eyebrow: String,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    lead: String = "",
    isLoading: Boolean = false,
    focus: EditorFocus? = null,
    saveText: String = stringResource(R.string.acc_save),
    saveEnabled: Boolean = true,
    onSave: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    barExtra: (@Composable RowScope.() -> Unit)? = null,
    showBar: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .verticalScrollbar(scrollState)
                .padding(bottom = 28.dp)
        ) {
            V2pherFormHeader(
                eyebrow = eyebrow,
                title = title,
                onBack = onBack,
                lead = lead,
                backModifier = focus?.target() ?: Modifier,
            )
            V2pherFormProgress(isLoading)
            CompositionLocalProvider(LocalEditorFocus provides focus) { content() }
        }
        if (showBar) {
            V2pherFormBar(
                onCancel = onBack,
                focus = focus,
                saveText = saveText,
                saveEnabled = saveEnabled,
                onSave = onSave,
                onDelete = onDelete,
                extra = barExtra,
            )
        }
    }
}
