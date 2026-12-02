package com.v2ray.ang.ui.mobile.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.handler.AccountManager
import com.v2ray.ang.ui.mobile.compose.V2pher
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v2pher: what the app shows instead of its main screen while it may not be used: the sign-in screen while nobody is
 * signed in, or the update screen while this version is older than the service allows. Drawn as the desktop app
 * draws them: the mark and name at the top, a large headline, a dim sentence, filled fields, a cream button.
 */
@Composable
fun AccountScreen(state: AccountManager.State) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(V2pher.Ground)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_v2pher_logo),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text("v2pher", color = V2pher.Text, fontFamily = V2pher.Mono, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(72.dp))
            if (state == AccountManager.State.UPDATE_REQUIRED) UpdateBlock() else SignInBlock()
        }
    }
}

@Composable
private fun Headline(text: String) {
    Text(
        text,
        color = V2pher.Text,
        fontFamily = V2pher.Sans,
        fontSize = 38.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun Lead(text: String) {
    Text(text, color = V2pher.Dim, fontFamily = V2pher.Sans, fontSize = 15.sp, lineHeight = 21.sp)
}

@Composable
private fun UpdateBlock() {
    val context = LocalContext.current
    Headline("Update v2pher")
    Spacer(Modifier.height(16.dp))
    Lead("This version is no longer supported. Install version ${AccountManager.requiredVersion()} or newer to keep using v2pher.")
    Spacer(Modifier.height(20.dp))
    CreamButton("Get the update", enabled = true) { Utils.openUri(context, AccountManager.downloadUrl()) }
}

@Composable
private fun SignInBlock() {
    val scope = rememberCoroutineScope()
    var username by rememberSaveable { mutableStateOf(AccountManager.username()) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf(AccountManager.message()) }
    var noteIsGood by rememberSaveable { mutableStateOf(false) }

    fun attempt(work: () -> Pair<Boolean, String>) {
        val problem = AccountManager.problemWith(username, password)
        if (problem != null) {
            note = problem
            noteIsGood = false
            return
        }
        busy = true
        note = ""
        scope.launch {
            val (good, text) = withContext(Dispatchers.IO) {
                try {
                    work()
                } catch (e: Exception) {
                    false to "Something went wrong. Try again."
                }
            }
            busy = false
            note = text
            noteIsGood = good
        }
    }

    Headline("Sign in to v2pher")
    Spacer(Modifier.height(16.dp))
    Lead("Use the username and password you were given, or choose a username and password and ask for an account.")
    Spacer(Modifier.height(20.dp))
    Field("Username", username, password = false, enabled = !busy) { username = it }
    Spacer(Modifier.height(12.dp))
    Field("Password", password, password = true, enabled = !busy) { password = it }
    if (note.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        Text(note, color = if (noteIsGood) V2pher.Green else V2pher.Yellow, fontFamily = V2pher.Sans, fontSize = 14.sp)
    }
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CreamButton(if (busy) "Please wait" else "Sign in", enabled = !busy) {
            attempt {
                val problem = AccountManager.signIn(username, password)
                (problem == null) to (problem ?: "")
            }
        }
        if (AccountManager.signupOpen()) {
            OutlinedButton(
                onClick = { attempt { AccountManager.requestAccess(username, password) } },
                enabled = !busy,
                shape = V2pher.Control,
                border = BorderStroke(1.dp, V2pher.Edge),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = V2pher.Text, disabledContentColor = V2pher.Dim),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            ) {
                Text("Request access", fontFamily = V2pher.Sans, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Spacer(Modifier.height(56.dp))
    Text(
        "While you are signed in, the time you are connected, the traffic you use and the servers you use are reported to the operator of this service.",
        color = V2pher.Dim,
        fontFamily = V2pher.Mono,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    )
}

@Composable
private fun Field(label: String, value: String, password: Boolean, enabled: Boolean, onChange: (String) -> Unit) {
    val fill = Color(0xFF242426)
    TextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = true,
        placeholder = { Text(label, color = V2pher.Dim, fontFamily = V2pher.Sans, fontSize = 14.sp) },
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Ascii,
            imeAction = if (password) ImeAction.Done else ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        shape = V2pher.Control,
        colors = TextFieldDefaults.colors(
            focusedTextColor = V2pher.Text,
            unfocusedTextColor = V2pher.Text,
            disabledTextColor = V2pher.Dim,
            focusedContainerColor = fill,
            unfocusedContainerColor = fill,
            disabledContainerColor = fill,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = V2pher.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The main button of a screen: cream with dark text, as on the desktop. */
@Composable
private fun CreamButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = V2pher.Control,
        colors = ButtonDefaults.buttonColors(
            containerColor = V2pher.Text,
            contentColor = V2pher.Ground,
            disabledContainerColor = V2pher.Edge,
            disabledContentColor = V2pher.Dim,
        ),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(text, fontFamily = V2pher.Sans, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
