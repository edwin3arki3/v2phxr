package com.v2ray.ang.ui.mobile.compose

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * v2pher: a field of a form as the desktop app's editors draw it: its [label] over a filled box to type in, and under
 * the box what the field is for, [supportingText]. The box has a red line round it when [isError].
 */
@Composable
fun FormTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null,
    maxLines: Int = 5,
    isError: Boolean = false,
    supportingText: String? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val style = v2pherFormTextStyle(enabled)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = V2pherPageMargin, vertical = 6.dp)
    ) {
        V2pherFormLabel(text = label, enabled = enabled)
        Spacer(Modifier.height(6.dp))
        V2pherFormSelection {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(LocalEditorFocus.current?.target() ?: Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = label },
                enabled = enabled,
                textStyle = style,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                singleLine = false,
                maxLines = maxLines,
                cursorBrush = SolidColor(V2pher.Text),
                decorationBox = { innerTextField ->
                    V2pherFormFieldBox(focused = focused, isError = isError, trailing = trailingIcon) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                text = placeholder,
                                style = style,
                                color = V2pher.Dim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }
        if (supportingText != null) {
            Spacer(Modifier.height(6.dp))
            V2pherFormHint(text = supportingText, isError = isError)
        }
    }
}

/**
 * v2pher: a field of a form that lists what it can hold, drawn as [FormTextField] is with an arrow at its end. When
 * [editable], what is typed in it searches the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormDropdownField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    enabled: Boolean = true,
    placeholder: String? = null,
    supportingText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    defaultOption: String? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val menuScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val visibleOptions = remember(value, options, editable) {
        if (editable) filterDropdownOptions(options, value) else options
    }
    val style = v2pherFormTextStyle(enabled)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = V2pherPageMargin, vertical = 6.dp)
    ) {
        V2pherFormLabel(text = label, enabled = enabled)
        Spacer(Modifier.height(6.dp))
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { newExpanded ->
                if (!enabled) return@ExposedDropdownMenuBox
                if (!editable && newExpanded) {
                    keyboardController?.hide()
                }
                expanded = newExpanded && dropdownHasEntries(visibleOptions, defaultOption)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            // The anchor of the menu, made here where the scope of the box gives it.
            val anchor = Modifier.menuAnchor(
                type = if (editable) ExposedDropdownMenuAnchorType.PrimaryEditable
                else ExposedDropdownMenuAnchorType.PrimaryNotEditable
            )
            V2pherFormSelection {
                BasicTextField(
                    value = value,
                    onValueChange = {
                        if (editable) {
                            onValueChange(it)
                            // Typing is the search: open the menu as soon as the text matches an option, so
                            // a name that is already filled in can be replaced without tapping the field
                            // again, and close it instead of showing an empty menu when nothing matches.
                            expanded = filterDropdownOptions(options, it).isNotEmpty()
                        }
                    },
                    modifier = Modifier
                        .then(LocalEditorFocus.current?.target() ?: Modifier)
                        .then(anchor)
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            focused = focusState.isFocused
                            if (!editable && focusState.isFocused) {
                                keyboardController?.hide()
                            }
                        }
                        .semantics { contentDescription = label },
                    enabled = enabled,
                    readOnly = !editable,
                    textStyle = style,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    singleLine = true,
                    cursorBrush = SolidColor(V2pher.Text),
                    decorationBox = { innerTextField ->
                        V2pherFormFieldBox(
                            focused = focused || expanded,
                            isError = false,
                            trailing = { V2pherFormChevron(expanded = expanded) },
                        ) {
                            if (value.isEmpty() && placeholder != null) {
                                Text(
                                    text = placeholder,
                                    style = style,
                                    color = V2pher.Dim,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
            }
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.verticalScrollbar(menuScrollState),
                scrollState = menuScrollState,
                containerColor = V2pher.SurfaceHigh
            ) {
                // A first entry, by its name, whose pick blanks the field, as the default of a preset field does.
                defaultOption?.let { name ->
                    DropdownMenuItem(
                        text = { Text(text = name, style = v2pherFormTextStyle()) },
                        onClick = {
                            onValueChange("")
                            expanded = false
                            focusManager.clearFocus()
                        }
                    )
                    HorizontalDivider(color = V2pher.Edge)
                }
                visibleOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(text = option, style = v2pherFormTextStyle()) },
                        onClick = {
                            onValueChange(option)
                            expanded = false
                            focusManager.clearFocus()
                        }
                    )
                }
            }
        }
        if (supportingText != null) {
            Spacer(Modifier.height(6.dp))
            V2pherFormHint(text = supportingText)
        }
    }
}

/**
 * Options an editable dropdown offers for the text the user has typed.
 *
 * A blank query, or one that already equals an option, keeps every option so the menu still works
 * as a plain picker. Any other query keeps the options containing it anywhere, ignoring case, so a
 * partly remembered or mid-string fragment still finds its entry.
 */
internal fun filterDropdownOptions(options: List<String>, query: String): List<String> {
    val trimmed = query.trim()
    return if (trimmed.isEmpty() || trimmed in options) {
        options
    } else {
        options.filter { it.contains(trimmed, ignoreCase = true) }
    }
}

/**
 * PattNG: whether a dropdown's menu has anything to list, its default entry or an option [visibleOptions] keeps. A tap
 * opens no empty menu, as typing never does.
 */
internal fun dropdownHasEntries(visibleOptions: List<String>, defaultOption: String?): Boolean =
    defaultOption != null || visibleOptions.isNotEmpty()
