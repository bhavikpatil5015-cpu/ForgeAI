package com.forge.ai.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.R
import com.forge.ai.data.remote.ForgeCloudAccount
import com.forge.ai.data.remote.StartupSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal val ForgeAccountColors = darkColorScheme(
    primary = Color(0xFFE6E6E6), onPrimary = Color(0xFF111111),
    surface = Color(0xFF1A1A1A), onSurface = Color(0xFFF1F1F1),
    onSurfaceVariant = Color(0xFFBFBFBF), outline = Color(0xFF777777)
)

private enum class Step { Welcome, Login, Signup, Reset }

@Composable
private fun AuthButton(label: String, filled: Boolean, enabled: Boolean, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, shape = CircleShape,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        border = if (filled) null else BorderStroke(1.dp, Color(0xff393939)),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (filled) Color.White else Color.Black,
            contentColor = if (filled) Color.Black else Color.White
        )) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ForgeAuthScreen(account: ForgeCloudAccount, session: StartupSession, online: Boolean, scope: CoroutineScope) {
    val context = LocalContext.current
    val identity by account.identity.collectAsStateWithLifecycle()
    val recovery by account.recovery.collectAsStateWithLifecycle()
    val busy by account.busy.collectAsStateWithLifecycle()
    val notice by account.notice.collectAsStateWithLifecycle()
    val resetting = identity != null && recovery == identity?.id
    val error = session as? StartupSession.RecoverableError
    val checking = session is StartupSession.Checking
    var step by rememberSaveable { mutableStateOf(Step.Welcome) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember(step, resetting) { mutableStateOf("") }
    var document by remember { mutableStateOf("") }
    val welcome = !resetting && step == Step.Welcome
    val available = online && !busy
    val validEmail = remember(email) {
        android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    }
    fun navigate(target: Step) {
        if (busy) return
        account.clearNotice()
        step = target
    }
    fun back() {
        navigate(if (step == Step.Reset) Step.Login else Step.Welcome)
    }
    BackHandler(!welcome && !resetting && !checking && error == null) { back() }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color.White, onPrimary = Color.Black,
        surface = Color.Black, onSurface = Color.White, outline = Color(0xff484848))) {
        Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().imePadding(),
            contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.widthIn(max = 480.dp).fillMaxSize()) {
                val height = maxHeight
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
                    .padding(horizontal = 26.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val form = !welcome && !checking && error == null
                    if (form && !resetting) {
                        IconButton(::back, Modifier.align(Alignment.Start).background(Color(0xff262626), CircleShape)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Image(painterResource(R.drawable.ic_launcher_monochrome), "Forge AI",
                        Modifier.size(if (form) 88.dp else 124.dp))
                    Text(when {
                        !form -> "Forge AI"
                        resetting -> "Choose a new password"
                        step == Step.Signup -> "Create your account"
                        step == Step.Reset -> "Reset your password"
                        step == Step.Login -> "Log in"
                        else -> "Log in or sign up"
                    }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, lineHeight = 26.sp)
                    if (!form) Spacer(Modifier.weight(1f))
                    Spacer(Modifier.height(22.dp))
                    val message = error?.message ?: if (checking) "Checking your session…" else
                        notice ?: if (!online) "Connect to the internet to sign in." else null
                    if (message != null) {
                        Text(message, color = Color.LightGray, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(14.dp))
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    when {
                        checking -> Spacer(Modifier.height(40.dp))
                        error != null -> {
                            AuthButton("Retry connection", true, !busy) { account.retryConnection() }
                            if (identity != null) TextButton({ scope.launch { account.logout(online) } },enabled = !busy) {
                                Text("Sign out")
                            }
                        }
                        welcome -> {
                            AuthButton("Log in with email", true, !busy) { navigate(Step.Login) }
                            Spacer(Modifier.height(12.dp))
                            AuthButton("Create an account", false, !busy) { navigate(Step.Signup) }
                            Spacer(Modifier.height(22.dp))
                        }
                        else -> {
                            if (!resetting) OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text("Email") },
                                isError = email.isNotBlank() && !validEmail, shape = RoundedCornerShape(6.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                            val needsPassword = resetting || step == Step.Login || step == Step.Signup
                            val newPassword = resetting || step == Step.Signup
                            if (needsPassword) OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(),
                                singleLine = true, label = { Text(if (resetting) "New password" else "Password") },
                                supportingText = if (newPassword) ({ Text("At least 6 characters") }) else null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                visualTransformation = PasswordVisualTransformation())
                            Spacer(Modifier.height(22.dp))
                            AuthButton(when {
                                resetting -> "Update password"
                                step == Step.Reset -> "Send reset link"
                                step == Step.Signup -> "Create account"
                                else -> "Log in"
                            }, true, available && (resetting || validEmail) &&
                                (!needsPassword || password.isNotEmpty()) && (!newPassword || password.length >= 6)) {
                                val action = step
                                val address = email.trim()
                                val submitted = password
                                password = ""
                                scope.launch {
                                    when {
                                        resetting -> account.changePassword(submitted)
                                        action == Step.Signup -> account.requestEmail(address, submitted)
                                        action == Step.Reset -> account.requestEmail(address)
                                        else -> account.login(address, submitted)
                                    }
                                }
                            }
                            if (resetting) TextButton({ scope.launch { account.logout(online) } }) { Text("Sign out") }
                            else {
                                if (step == Step.Login) {
                                    TextButton({ navigate(Step.Signup) }) { Text("Create an account") }
                                    TextButton({ navigate(Step.Reset) }) { Text("Forgot password?") }
                                }
                                if (step == Step.Signup || step == Step.Reset) {
                                    TextButton({ navigate(Step.Login) }, enabled = !busy) { Text("Back to login") }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                for (name in listOf("Terms of Use", "Privacy Policy")) {
                                    TextButton({ document = name }) { Text(name, textDecoration = TextDecoration.Underline) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (document.isNotEmpty()) {
            val body = remember(document) {
                if (document == "Terms of Use") context.resources.openRawResource(R.raw.forge_license)
                    .bufferedReader().use { it.readText() }
                else "Forge AI uses Supabase for account authentication. Forge Cloud checks your access token to verify your account. The app encrypts saved session credentials on this device.\n\nChat history is stored locally. When you enable cloud sync, eligible chat content and preferences are sent to Forge Cloud. Memory sync is a separate option. Your prompts and relevant context are sent to the model service to generate responses. Connected tools may receive data needed for requested actions.\n\nManage sync and sign out in Accounts. Signing out does not erase your local chat history."
            }
            AlertDialog({ document = "" }, title = { Text(document) },
                text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { TextButton({ document = "" }) { Text("Close") } })
        }
    }
}
