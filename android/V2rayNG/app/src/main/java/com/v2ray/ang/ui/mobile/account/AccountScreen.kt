package com.v2ray.ang.ui.mobile.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.handler.AccountManager
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// v2pher's own colours: the ground, a panel on it, its edge, the text and its dim form, and the signals.
private val Ground = Color(0xFF0B0B0C)
private val Surface = Color(0xFF141415)
private val Edge = Color(0xFF26262A)
private val TextColor = Color(0xFFEDEBE6)
private val Dim = Color(0xFF9B9891)
private val Green = Color(0xFF35E07A)
private val Yellow = Color(0xFFFFD21F)

private val ControlShape = RoundedCornerShape(8.dp)
private val PanelShape = RoundedCornerShape(12.dp)

/**
 * v2pher: what the app shows instead of its main screen while it may not be used: the sign-in screen while nobody is
 * signed in, or the update screen while this version is older than the service allows.
 */
@Composable
fun AccountScreen(state: AccountManager.State) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_v2pher_logo),
                contentDescription = null,
                modifier = Modifier.size(72.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text("v2pher", color = TextColor, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(24.dp))
            if (state == AccountManager.State.UPDATE_REQUIRED) UpdatePanel() else SignInPanel()
        }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Surface, PanelShape)
            .border(1.dp, Edge, PanelShape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        content()
    }
}

@Composable
private fun UpdatePanel() {
    val context = LocalContext.current
    Panel {
        Text("Update needed", color = TextColor, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "This version of v2pher is no longer supported. Install version ${AccountManager.requiredVersion()} or newer to keep using it.",
            color = Dim,
            fontSize = 14.sp,
        )
        PrimaryButton("Get the update", enabled = true) { Utils.openUri(context, AccountManager.downloadUrl()) }
    }
}

@Composable
private fun SignInPanel() {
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

    Panel {
        Text("Sign in", color = TextColor, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("v2pher works with an account from its operator.", color = Dim, fontSize = 14.sp)
        Field("Username", username, password = false, enabled = !busy) { username = it }
        Field("Password", password, password = true, enabled = !busy) { password = it }
        if (note.isNotEmpty()) {
            Text(note, color = if (noteIsGood) Green else Yellow, fontSize = 14.sp)
        }
        PrimaryButton(if (busy) "Please wait…" else "Sign in", enabled = !busy) {
            attempt {
                val problem = AccountManager.signIn(username, password)
                (problem == null) to (problem ?: "")
            }
        }
        if (AccountManager.signupOpen()) {
            TextButton(onClick = { attempt { AccountManager.requestAccess(username, password) } }, enabled = !busy) {
                Text("No account? Ask for access with this username and password", color = Dim, fontSize = 13.sp)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Text(
        "While you are signed in, the app reports how it is used to the operator: time connected, traffic, and which servers were used.",
        color = Dim,
        fontSize = 12.sp,
    )
}

@Composable
private fun Field(label: String, value: String, password: Boolean, enabled: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = true,
        label = { Text(label) },
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Ascii,
            imeAction = if (password) ImeAction.Done else ImeAction.Next,
            autoCorrectEnabled = false,
        ),
        shape = ControlShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextColor,
            unfocusedTextColor = TextColor,
            disabledTextColor = Dim,
            focusedBorderColor = Green,
            unfocusedBorderColor = Edge,
            disabledBorderColor = Edge,
            focusedLabelColor = Green,
            unfocusedLabelColor = Dim,
            disabledLabelColor = Dim,
            cursorColor = Green,
            focusedContainerColor = Ground,
            unfocusedContainerColor = Ground,
            disabledContainerColor = Ground,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Green,
            contentColor = Ground,
            disabledContainerColor = Edge,
            disabledContentColor = Dim,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}
