package com.v2ray.ang.ui.mobile.compose

import android.view.ViewTreeObserver.OnGlobalLayoutListener
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.v2ray.ang.R

/**
 * Dialog for selecting a server/profile remark with search filter functionality.
 */
@Composable
fun ServerSelectListDialog(
    options: List<String>,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String? = null,
    selectedOption: String? = null,
    showRadio: Boolean = true,
) {
    var search by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val searchQuery = search.text
    var resumeSearch by rememberSaveable { mutableStateOf(false) }
    val restoreSearch = remember { resumeSearch }
    val filteredOptions = remember(options, searchQuery) {
        if (searchQuery.isBlank()) {
            options
        } else {
            val query = searchQuery.trim()
            options.filter { it.contains(query, ignoreCase = true) }
        }
    }

    V2pherAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        text = {
            val searchFocus = remember { FocusRequester() }
            val view = LocalView.current
            val keyboard = LocalSoftwareKeyboardController.current
            var searchFocused by remember { mutableStateOf(false) }
            DisposableEffect(view, searchFocused) {
                val observer = view.viewTreeObserver
                fun updateSearchState() {
                    resumeSearch = searchFocused &&
                        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
                }
                // Read the dialog window's insets; the Compose IME inset can be zero in this dialog.
                val listener = OnGlobalLayoutListener { updateSearchState() }
                updateSearchState()
                if (searchFocused) observer.addOnGlobalLayoutListener(listener)
                onDispose { if (searchFocused && observer.isAlive) observer.removeOnGlobalLayoutListener(listener) }
            }
            LaunchedEffect(Unit) {
                if (restoreSearch) {
                    withFrameNanos { }
                    if (searchFocus.requestFocus()) keyboard?.show()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val clear: (@Composable () -> Unit)? = if (searchQuery.isNotEmpty()) {
                    { V2pherTextAction(text = "Clear", onClick = { search = TextFieldValue() }) }
                } else {
                    null
                }
                V2pherTextInput(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier
                        .focusRequester(searchFocus)
                        .onFocusChanged { searchFocused = it.isFocused },
                    placeholder = stringResource(R.string.menu_item_search),
                    trailing = clear
                )

                LazyColumn {
                    itemsIndexed(filteredOptions) { index, option ->
                        V2pherChoiceRow(
                            text = option,
                            selected = option == selectedOption,
                            showRadio = showRadio,
                            onClick = { onSelected(option) }
                        )
                        if (index < filteredOptions.lastIndex) V2pherRowDivider()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            V2pherDialogButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
        }
    )
}
