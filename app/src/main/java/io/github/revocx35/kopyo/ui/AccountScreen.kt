package io.github.revocx35.kopyo.ui

import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.revocx35.kopyo.BuildConfig
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.ServerAddress
import io.github.revocx35.kopyo.data.DownloadWorker
import kotlinx.coroutines.launch

val HEIGHTS = listOf(1080, 720, 480, 360)

@Composable
fun AccountScreen(openAdmin: () -> Unit = {}, back: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val context = LocalContext.current
    val me = graph.me.collectAsStateWithLifecycle().value
    val server = graph.client.collectAsStateWithLifecycle().value?.server ?: return
    var wifi by remember { mutableStateOf(graph.prefs.wifiOnly) }
    var streamWifi by remember { mutableStateOf(graph.prefs.streamWifi) }
    var streamMobile by remember { mutableStateOf(graph.prefs.streamMobile) }
    val kept by graph.downloads.items.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf(false) }
    val stream = listOf(0 to "Best") + HEIGHTS.map { it to "Up to ${it}p" }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).wrapContentWidth().widthIn(max = 640.dp).padding(18.dp, 4.dp, 18.dp, 28.dp), Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Round(Ico.back, "Back", back); Text("Your account", style = MaterialTheme.typography.headlineMedium) }
        Panel {
            Text(me?.username.orEmpty(), style = MaterialTheme.typography.titleLarge)
            Text("${if (me?.admin == true) "Admin" else "Member"} on ${ServerAddress.show(server)}", color = K.mut)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Pill("Sign out", { leaving = true }, Modifier.testTag("signout")) }
        }
        if (me?.admin == true) {
            Panel {
                Text("Server admin", style = MaterialTheme.typography.titleMedium)
                Text("Downloads, library folders, people, connections, ADM and playback settings.", color = K.mut)
                Pill("Open Admin", openAdmin, Modifier.testTag("open_admin"), Ico.gear)
            }
        }
        Panel {
            Text("Downloads", style = MaterialTheme.typography.titleMedium)
            Toggle("Only on Wi-Fi", "Downloads wait while you are on mobile data", wifi, { wifi = it; graph.prefs.wifiOnly = it; if (graph.downloads.hasWork) DownloadWorker.enqueue(graph, anew = true) })
            Text("You choose the size each time you download. The last choice is remembered.", color = K.mut, style = MaterialTheme.typography.bodySmall)
        }
        Panel {
            Text("Streaming quality", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("On Wi-Fi"); Choice(stream, streamWifi) { streamWifi = it; graph.prefs.streamWifi = it } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text("On mobile data"); Choice(stream, streamMobile) { streamMobile = it; graph.prefs.streamMobile = it } }
        }
        Panel {
            Text("In the browser", style = MaterialTheme.typography.titleMedium)
            Text("Your password and two-step sign-in are on the web page.", color = K.mut)
            Pill("Open Kopyo in the browser", {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, server.toString().toUri())) }.onFailure { say("There is no browser on this phone.") }
            })
        }
        Text("Kopyo for Android ${BuildConfig.VERSION_NAME}", color = K.mut, style = MaterialTheme.typography.bodySmall)
    }
    if (leaving) {
        val n = kept.size
        AlertDialog({ leaving = false }, { Pill("Sign out", { leaving = false; graph.scope.launch { graph.signOut() } }, Modifier.testTag("really"), primary = true) },
            dismissButton = { Pill("Stay", { leaving = false }, quiet = true) }, title = { Text("Sign out?") },
            text = { Text(if (n > 0) "${Say.plural(n, "download")} on this phone will be removed too." else "You need your password to come back.") })
    }
}
