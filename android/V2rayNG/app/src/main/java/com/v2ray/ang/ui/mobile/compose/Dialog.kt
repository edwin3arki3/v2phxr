package com.v2ray.ang.ui.mobile.compose

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/*
 * v2pher: the app's dialogs, in the app's language: a panel a shade above the ground with an edge around it, the
 * title in semibold Sans, what it says in dim letters, the main button cream and the other outlined, and choices
 * as rows parted by lines.
 */

/**
 * The frame every dialog of the app is drawn in: material's alert dialog, given the panel's colour, its 12dp
 * corners and a 1dp edge. [confirmButton] and [dismissButton] are best made of [V2pherDialogButton].
 */
@Composable
fun V2pherAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: String? = null,
    text: @Composable (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier.border(1.dp, V2pher.Edge, V2pher.Panel),
        dismissButton = dismissButton,
        title = title?.let { shown ->
            {
                Text(
                    text = shown,
                    color = V2pher.Text,
                    fontFamily = V2pher.Sans,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    lineHeight = 24.sp,
                    letterSpacing = (-0.3).sp,
                )
            }
        },
        text = text,
        shape = V2pher.Panel,
        containerColor = V2pher.Surface,
        titleContentColor = V2pher.Text,
        textContentColor = V2pher.Dim,
        tonalElevation = 0.dp,
    )
}

/**
 * A button of a dialog: cream with dark letters when it is the [primary] one, outlined otherwise; [leading] is
 * drawn before its text, in the colour of the letters.
 */
@Composable
fun V2pherDialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    if (leading == null) {
        if (primary) V2pherPrimaryButton(text = text, onClick = onClick, modifier = modifier)
        else V2pherOutlineButton(text = text, onClick = onClick, modifier = modifier)
        return
    }
    val letters = if (primary) V2pher.Ground else V2pher.Text
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(V2pher.Control)
            .then(
                if (primary) Modifier.background(V2pher.Text)
                else Modifier.border(1.dp, V2pher.Edge, V2pher.Control)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides letters) {
            leading()
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = letters,
            fontFamily = V2pher.Sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun ConfirmDialog(
    title: String? = null,
    message: String,
    confirmText: String = stringResource(R.string.action_ok),
    dismissText: String? = stringResource(R.string.action_cancel),
    confirmIcon: @Composable (() -> Unit)? = null,
    messageTextAlign: TextAlign = TextAlign.Start,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val confirmFocusRequester = remember { FocusRequester() }
    val dismissFocusRequester = remember { FocusRequester() }

    LaunchedEffect(dismissText) {
        if (dismissText != null) dismissFocusRequester.requestFocus()
        else confirmFocusRequester.requestFocus()
    }

    V2pherAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        text = {
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth(),
                color = V2pher.Dim,
                fontFamily = V2pher.Sans,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = messageTextAlign
            )
        },
        confirmButton = {
            V2pherDialogButton(
                text = confirmText,
                onClick = { onConfirm(); onDismiss() },
                modifier = Modifier.focusRequester(confirmFocusRequester),
                primary = true,
                leading = confirmIcon
            )
        },
        dismissButton = dismissText?.let { text ->
            {
                V2pherDialogButton(
                    text = text,
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(dismissFocusRequester)
                )
            }
        }
    )
}

@Composable
fun DeleteConfirmDialog(
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    itemName: String? = null,
) {
    ConfirmDialog(
        message = if (itemName.isNullOrBlank()) message else "$message\n\n$itemName",
        messageTextAlign = TextAlign.Center,
        confirmText = stringResource(R.string.action_delete),
        confirmIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_delete_24dp),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss
    )
}

data class InputField(
    val label: String,
    val value: String,
    val singleLine: Boolean = true,
    val visualTransformation: VisualTransformation = VisualTransformation.None
)

@Composable
fun InputDialog(
    title: String,
    fields: List<InputField>,
    onFieldChange: (Int, String) -> Unit,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    V2pherAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                fields.forEachIndexed { index, field ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = field.label,
                            color = V2pher.Dim,
                            fontFamily = V2pher.Mono,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                        Spacer(Modifier.height(6.dp))
                        // What is typed here is an address, a port, a name or a path: the mono font
                        V2pherTextInput(
                            value = field.value,
                            onValueChange = { onFieldChange(index, it) },
                            singleLine = false,
                            maxLines = 5,
                            mono = true,
                            visualTransformation = field.visualTransformation,
                        )
                    }
                }
            }
        },
        confirmButton = {
            V2pherDialogButton(text = confirmText, onClick = onConfirm, primary = true)
        },
        dismissButton = {
            V2pherDialogButton(text = dismissText, onClick = onDismiss)
        }
    )
}

@Composable
fun QRCodeDialog(
    bitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    if (bitmap == null) return
    V2pherAlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.acc_qr_code),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(V2pher.Control)
            )
        },
        confirmButton = {
            V2pherDialogButton(text = stringResource(R.string.action_close), onClick = onDismiss)
        }
    )
}

/** One choice of a list in a dialog: a radio mark when [showRadio], then what it is called. */
@Composable
internal fun V2pherChoiceRow(
    text: String,
    selected: Boolean,
    showRadio: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .then(
                if (showRadio) Modifier.selectable(
                    selected = selected,
                    onClick = onClick,
                    role = Role.RadioButton
                ) else Modifier.clickable(onClick = onClick)
            )
            .padding(vertical = 12.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showRadio) {
            V2pherRadioMark(selected = selected)
            Spacer(modifier = Modifier.width(12.dp))
        }
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = V2pher.Text,
            fontFamily = V2pher.Sans,
            fontWeight = if (showRadio && selected) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
    }
}

/**
 * When showRadio is true, displays a radio mark (single selection mode);
 * otherwise, plain clickable list mode.
 * The selectedOption parameter is used to highlight the selected item only when showRadio is true.
 */
@Composable
fun <T> SelectListDialog(
    options: List<T>,
    optionText: @Composable (T) -> String,
    onSelected: (T) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    selectedOption: T? = null,
    showRadio: Boolean = false
) {
    V2pherAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        text = {
            LazyColumn {
                itemsIndexed(options) { index, option ->
                    V2pherChoiceRow(
                        text = optionText(option),
                        selected = option == selectedOption,
                        showRadio = showRadio,
                        onClick = { onSelected(option) }
                    )
                    if (index < options.lastIndex) V2pherRowDivider()
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            V2pherDialogButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
        }
    )
}
