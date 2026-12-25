package io.github.revocx35.kopyo.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.revocx35.kopyo.BuildConfig
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.ServerAddress
import io.github.revocx35.kopyo.data.AuthentikSignIn
import io.github.revocx35.kopyo.data.ServerTrust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

@Composable
fun Field(label: String, value: String, change: (String) -> Unit, tag: String, keyboard: KeyboardType = KeyboardType.Text, secret: Boolean = false,
          action: ImeAction = ImeAction.Next, content: ContentType? = null, go: () -> Unit = {}) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, Modifier.fillMaxWidth().testTag(tag).semantics { content?.let { contentType = it } }, label = { Text(label) }, singleLine = true,
        shape = RoundedCornerShape(16.dp), visualTransformation = if (secret && !show) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) { { Round(Ico.eye, if (show) "Hide the password" else "Show the password", { show = !show }, tint = if (show) K.ink else K.mut) } } else null,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, keyboard, action), keyboardActions = KeyboardActions(onGo = { go() }))
}

/** Address, then whatever the server wants: a look at its certificate, authentik, name and password, a code. */
@Composable
fun SignIn(watchHere: () -> Unit) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    var stage by rememberSaveable { mutableStateOf("server") }
    var server by rememberSaveable { mutableStateOf(graph.client.value?.server?.let { ServerAddress.show(it) }.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(graph.prefs.username) }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var door by remember { mutableStateOf<ApiException?>(null) }
    val context = LocalContext.current

    suspend fun look() {
        val url = when (val p = ServerAddress.parse(server)) {
            is ServerAddress.Parsed.Ok -> p.url
            ServerAddress.Parsed.Cleartext -> { error = "Kopyo is only used over https."; return }
            ServerAddress.Parsed.Invalid -> { error = "That is not an address."; return }
        }
        val s = try { graph.connect(url).session() } catch (e: ApiException) {
            if (e.code == ApiException.AUTHENTIK || e.code == ApiException.CERTIFICATE) door = e else error = e.message ?: ""
            return
        }
        when {
            s.logged_in -> graph.refresh()
            s.setup_needed -> error = "Nobody has set up this Kopyo yet. Open it in a browser on your home network first."
            else -> stage = if (s.totp_needed) "code" else "account"
        }
    }

    fun act(f: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch { try { f() } catch (e: ApiException) { error = e.message ?: "" } finally { busy = false } }
    }

    var refused by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) act { look() } else { refused = true; error = "Android does not let Kopyo reach your home network. Allow it to go on." }
    }
    fun next() = act {
        val host = (ServerAddress.parse(server) as? ServerAddress.Parsed.Ok)?.url?.host
        val ask = Build.VERSION.SDK_INT >= 37 && host != null && ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED &&
            withContext(Dispatchers.IO) { ServerAddress.isLan(host) }
        if (!ask) look()
        else if (refused) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
        else permission.launch(LOCAL_NETWORK)
    }
    fun account() = act {
        val a = graph.client.value!!.login(name, password)
        password = ""
        if (a.totp_needed) stage = "code" else if (!graph.refresh()) error = graph.trouble.value?.message ?: "The sign-in did not last. Try again."
    }
    fun code() = act {
        try { graph.client.value!!.totp(code) } finally { code = "" }
        if (!graph.refresh()) error = graph.trouble.value?.message ?: "The sign-in did not last. Try again."
    }

    BackHandler(stage != "server") { stage = "server"; error = "" }
    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 26.dp, vertical = 56.dp), Arrangement.spacedBy(16.dp)) {
            Text("kopyo", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            when (stage) {
                "server" -> {
                    Text("Where is your Kopyo?", style = MaterialTheme.typography.titleLarge)
                    Text("The address you open it with in a browser.", color = K.mut)
                    Field("Address", server, { server = it }, "server", KeyboardType.Uri, action = ImeAction.Go) { next() }
                }
                "account" -> {
                    Text("Welcome back", style = MaterialTheme.typography.titleLarge)
                    Text("Sign in to ${ServerAddress.show(client()!!.server)}", color = K.mut)
                    Field("Username", name, { name = it }, "user", content = ContentType.Username)
                    Field("Password", password, { password = it }, "password", KeyboardType.Password, secret = true, action = ImeAction.Go, content = ContentType.Password) { account() }
                }
                else -> {
                    Text("One more step", style = MaterialTheme.typography.titleLarge)
                    Text("Enter the code from your authenticator app.", color = K.mut)
                    Field("Code", code, { code = it.take(12) }, "code", KeyboardType.NumberPassword, action = ImeAction.Go, content = ContentType.SmsOtpCode) { code() }
                }
            }
            if (error.isNotEmpty()) Text(error, color = K.warn)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill(if (busy) "One moment" else if (stage == "server") "Continue" else "Sign in", { when (stage) { "server" -> next(); "account" -> account(); else -> code() } },
                    Modifier.testTag("go"), primary = true, enabled = !busy)
                if (stage != "server") Pill("Another server", { stage = "server"; error = "" }, quiet = true)
            }
            val kept by graph.downloads.items.collectAsStateWithLifecycle()
            if (kept.any { it.done }) Pill("Watch what is on this phone", watchHere, icon = Ico.phone)
        }
    }
    door?.let { e -> Door(server, e, { door = null }) { door = null; next() } }
}

/** What stands between the app and Kopyo: an unknown certificate, or authentik. */
@Composable
fun Door(server: String, e: ApiException, close: () -> Unit, passed: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val cert = remember { graph.trust.lastRejected?.firstOrNull() }
    if (e.code == ApiException.CERTIFICATE) {
        val pinned = remember { graph.trust.pinned().isNotEmpty() }
        AlertDialog(close, {
            if (cert != null) Pill("Trust it", { graph.trust.pin(cert); graph.http.connectionPool.let { p -> scope.launch(Dispatchers.IO) { p.evictAll() } }; passed() }, Modifier.testTag("trust"), primary = true)
        }, dismissButton = { Pill("Cancel", close, quiet = true) }, title = { Text(if (pinned) "The certificate changed" else "Is this your Kopyo?") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                Text(if (cert == null) "The certificate of $server can't be checked. The name in it may not fit to this address."
                    else if (pinned) "$server shows another certificate than the one you trusted. That is normal after Kopyo's names or addresses were changed. If nobody changed anything, cancel."
                    else "$server made its certificate itself, so your phone can't check it. On your home network that is normal. Trust it if this is the fingerprint your browser shows:")
                cert?.let { Text(ServerTrust.sha256(it), Modifier.background(K.surf, RoundedCornerShape(10.dp)).padding(10.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
            }
        })
    } else AlertDialog({ AuthentikSignIn.cancel(); close() }, {
        Pill(if (waiting) "Waiting for the browser" else "Open the browser", {
            waiting = true
            error = ""
            scope.launch {
                try {
                    val c = graph.client.value!!
                    AuthentikSignIn.signIn(context, graph.authentik, graph.http, c.server, null, BuildConfig.AUTHENTIK_CLIENT_ID)
                    passed()
                } catch (x: CancellationException) { throw x } catch (x: IOException) { error = x.message ?: "The sign-in did not work." }
                catch (_: android.content.ActivityNotFoundException) { error = "There is no browser on this phone." } finally { waiting = false }
            }
        }, primary = true, enabled = !waiting)
    }, dismissButton = { Pill("Cancel", { AuthentikSignIn.cancel(); close() }, quiet = true) }, title = { Text("Sign in with authentik") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("$server is protected by authentik. Sign in there first, then with your Kopyo account.")
            if (error.isNotEmpty()) Text(error, color = K.warn)
        }
    })
}
