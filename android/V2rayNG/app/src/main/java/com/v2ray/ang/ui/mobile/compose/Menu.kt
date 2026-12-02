package com.v2ray.ang.ui.mobile.compose

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * The choices of a dropdown menu, each in the app's Sans. The menu itself is given its colour where it is opened.
 * v2pher: a choice [label] gives a name is called that, in place of the string [labelRes] names.
 */
@Composable
fun <T> AppDropdownMenuItems(
    items: List<T>,
    labelRes: (T) -> Int,
    label: (T) -> String? = { null },
    onSelected: (T) -> Unit
) {
    items.forEach { item ->
        DropdownMenuItem(
            text = {
                Text(
                    text = label(item) ?: stringResource(labelRes(item)),
                    color = V2pher.Text,
                    fontFamily = V2pher.Sans,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
            },
            onClick = { onSelected(item) }
        )
    }
}
