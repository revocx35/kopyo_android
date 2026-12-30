package io.github.revocx35.kopyo.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.revocx35.kopyo.core.AdmState
import io.github.revocx35.kopyo.core.AdminLibrary
import io.github.revocx35.kopyo.core.AdminSettings
import io.github.revocx35.kopyo.core.AdminSubtitles
import io.github.revocx35.kopyo.core.AdminUser
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.LibraryFolder
import io.github.revocx35.kopyo.core.PlayingResponse
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.ServiceTest
import io.github.revocx35.kopyo.core.UnmatchedTitle
import io.github.revocx35.kopyo.core.Wish
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val SERVICES = listOf(
    "radarr" to ("Radarr" to "Gets movies"),
    "sonarr" to ("Sonarr" to "Gets shows"),
    "qbittorrent" to ("qBittorrent" to "Downloads, and tells Kopyo how fast"),
    "jellyfin" to ("Jellyfin" to "Keeps what you have watched the same in both"),
)

private val SPEEDS = listOf(100 to "100 KB/s", 250 to "250 KB/s", 500 to "500 KB/s", 1024 to "1 MB/s", 2048 to "2 MB/s", 5120 to "5 MB/s")
private val MINUTES = listOf(10 to "10 minutes", 30 to "30 minutes", 60 to "1 hour", 120 to "2 hours", 360 to "6 hours", 1440 to "1 day")
private val DAYS = listOf(1, 7, 14, 30, 60, 90, 180, 365)

private fun near(base: List<Pair<Int, String>>, value: Int, label: (Int) -> String): List<Pair<Int, String>> =
    if (base.any { it.first == value }) base else base + (value to label(value))

@Composable
fun AdminScreen(openTitle: (String) -> Unit, openAgents: () -> Unit, openAccount: () -> Unit, back: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val loaded = load("admin") { c ->
        coroutineScope {
            val cfg = async { c.adminSettings() }
            val lib = async { c.adminLibrary() }
            cfg.await() to lib.await()
        }
    }
    var cfg by remember(loaded.value) { mutableStateOf(loaded.value?.first) }
    var lib by remember(loaded.value) { mutableStateOf(loaded.value?.second) }

    suspend fun saveSection(section: String, body: JsonObject): AdminSettings {
        val next = graph.client.value!!.adminSaveSettings(section, body)
        cfg = next
        say("Saved")
        return next
    }

    suspend fun saveLibraries(libraries: List<LibraryFolder>) {
        cfg = graph.client.value!!.adminSaveLibraries(libraries)
        say("Saved. Scanning now.")
        runCatching { lib = graph.client.value!!.adminLibrary() }
    }

    Show(loaded, Modifier.statusBarsPadding()) { initial ->
        val currentCfg = cfg ?: initial.first
        val currentLib = lib ?: initial.second

        val left: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DownloadsPanel(openTitle, openAgents)
                PlayingPanel()
                LibraryPanel(currentCfg, currentLib, { lib = it }, ::saveLibraries)
                PeoplePanel(openAccount)
            }
        }
        val right: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ConnectionsPanel(currentCfg, ::saveSection, openAgents)
                HandoffPanel(currentCfg, ::saveSection)
                NativeTitlesPanel(currentCfg, ::saveSection)
                SubtitlesPanel(currentCfg, ::saveSection)
                PlaybackPanel(currentCfg, ::saveSection)
                ServerPanel(currentCfg, ::saveSection)
            }
        }

        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Round(Ico.back, "Back", back)
                Text("Admin", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("admin_title"))
            }
            if (roomForTwo()) {
                TwoPanes(
                    first = { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 9.dp, top = 8.dp, bottom = 28.dp)) { left() } },
                    second = { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 9.dp, end = 18.dp, top = 8.dp, bottom = 28.dp)) { right() } },
                )
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .wrapContentWidth().widthIn(max = 680.dp).padding(18.dp, 8.dp, 18.dp, 28.dp),
                    Arrangement.spacedBy(14.dp),
                ) {
                    left()
                    right()
                }
            }
        }
    }
}

// -- Downloads (server requests) ---------------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadsPanel(openTitle: (String) -> Unit, openAgents: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Wish>?>(null) }
    var error by remember { mutableStateOf("") }
    var showFinished by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<Wish?>(null) }
    var giveAdm by remember { mutableStateOf<Wish?>(null) }
    var cancelWish by remember { mutableStateOf<Wish?>(null) }

    suspend fun reload() {
        val c = graph.client.value ?: return
        try { list = c.wishes(all = true); error = "" } catch (e: ApiException) { if (list == null) error = e.message ?: "Could not load requests." }
    }
    LaunchedEffect(Unit) { while (true) { reload(); delay(4000) } }

    @Composable
    fun RequestItem(w: Wish) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(6.dp)) {
            val meta = listOfNotNull(Say.seasons(w.seasons).ifEmpty { null }, w.user.takeIf { it.isNotEmpty() }?.let { "for $it" }).joinToString(", ")
            Row(Modifier.fillMaxWidth().clickable { openTitle(w.key) }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Text(w.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (meta.isNotEmpty()) Text(meta, color = K.mut, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            if (w.open) {
                val route = if (w.direct) "ADM > Library" else listOfNotNull(w.manager.ifEmpty { null }, "qBittorrent", if (w.state == "adm" || w.had_adm) "ADM" else null, "Library").joinToString(" > ")
                Text(route, color = K.mut, style = MaterialTheme.typography.labelSmall)
                Bar(w.progress.toFloat())
                Text(Say.wish(w), color = K.mut, style = MaterialTheme.typography.bodySmall)
            } else {
                Text("${Say.state(w.state)}, ${Say.ago(w.finished)}", color = if (w.failed) K.warn else K.mut, style = MaterialTheme.typography.bodySmall)
                if (w.note.isNotEmpty()) Text(w.note, color = K.mut, style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (w.open) {
                    if (w.state == "adm" && !w.direct) {
                        Pill("Take back from ADM", { scope.launch { if (attempt(say) { graph.client.value!!.adminTakeBackFromAdm(w.id) }) reload() } })
                    }
                    if (w.state in setOf("searching", "downloading", "importing")) {
                        Pill("Give to ADM", { giveAdm = w })
                    }
                    Pill("Cancel", { cancelWish = w }, quiet = true)
                } else {
                    if (w.state != "done") Pill("Try again", { scope.launch { if (attempt(say) { graph.client.value!!.retryWish(w.id) }) reload() } })
                    Pill("Remove from list", { scope.launch { if (attempt(say) { graph.client.value!!.cancelWish(w.id) }) reload() } }, quiet = true)
                }
                Pill("Details", { details = w }, quiet = true)
            }
        }
    }

    Panel {
        Text("Downloads", style = MaterialTheme.typography.titleMedium)
        val items = list
        when {
            error.isNotEmpty() -> Text(error, color = K.warn)
            items == null -> Text("Loading...", color = K.mut)
            else -> {
                val going = items.filter { it.open }
                val done = items.filter { !it.open }
                if (going.isEmpty()) Text("Nothing is on the way.", color = K.mut)
                going.forEachIndexed { idx, w ->
                    if (idx > 0) HorizontalDivider(color = K.line)
                    RequestItem(w)
                }
                if (done.isNotEmpty()) {
                    Pill(if (showFinished) "Hide finished (${done.size})" else "Finished (${done.size})", { showFinished = !showFinished }, quiet = true)
                    if (showFinished) done.forEachIndexed { idx, w ->
                        if (idx > 0) HorizontalDivider(color = K.line)
                        RequestItem(w)
                    }
                }
            }
        }
    }

    details?.let { w -> RequestDetailsDialog(w) { details = null } }
    giveAdm?.let { w -> GiveToAdmDialog(w, openAgents, { giveAdm = null }) { scope.launch { reload() } } }
    cancelWish?.let { w ->
        AlertDialog(
            onDismissRequest = { cancelWish = null },
            title = { Text("Cancel ${w.title}?") },
            text = { Text("The unfinished download is removed.") },
            confirmButton = {
                Pill("Cancel download", {
                    cancelWish = null
                    scope.launch { if (attempt(say) { graph.client.value!!.cancelWish(w.id) }) reload() }
                }, primary = true)
            },
            dismissButton = { Pill("Keep downloading", { cancelWish = null }, quiet = true) },
        )
    }
}

// -- Playing now -------------------------------------------------------------------------------------------------
@Composable
private fun PlayingPanel() {
    val graph = LocalGraph.current
    var playing by remember { mutableStateOf<PlayingResponse?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { graph.client.value?.adminPlaying() }.getOrNull()?.let { playing = it }
            delay(6000)
        }
    }
    val sessions = playing?.sessions.orEmpty()
    if (sessions.isEmpty()) return
    Panel {
        Text("Playing now", style = MaterialTheme.typography.titleMedium)
        sessions.forEach { s ->
            val name = s.title + if (s.kind == "show") " S${s.season} E${s.episode}" else ""
            val sub = "${s.user}, ${Say.clock(s.position)} of ${Say.clock(s.duration)}" + if (s.reason.isNotEmpty()) ". ${s.reason}" else ""
            val mode = when (s.mode) {
                "transcode" -> "${s.height}p on ${s.on}"
                "copy" -> "Repackaged"
                else -> "Original"
            }
            AdminRow(name, sub, mode)
        }
    }
}

// -- Library -----------------------------------------------------------------------------------------------------
@Composable
private fun LibraryPanel(
    cfg: AdminSettings,
    lib: AdminLibrary,
    onLib: (AdminLibrary) -> Unit,
    saveLibraries: suspend (List<LibraryFolder>) -> Unit,
) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var showUnmatched by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<Pair<Int, LibraryFolder>?>(null) }
    var addingFolder by remember { mutableStateOf(false) }
    var matching by remember { mutableStateOf<UnmatchedTitle?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(5000)
            if (!showUnmatched) runCatching { graph.client.value?.adminLibrary() }.getOrNull()?.let(onLib)
        }
    }

    Panel {
        Text("Library", style = MaterialTheme.typography.titleMedium)
        cfg.libraries.forEachIndexed { i, folder ->
            AdminRow(if (folder.kind == "movies") "Movies" else "Shows", folder.path, "Change", onClick = { editingFolder = i to folder })
        }
        val summary = when {
            lib.scanning -> "Scanning..."
            cfg.libraries.isNotEmpty() -> "${Say.plural(lib.movies, "movie")}, ${Say.plural(lib.shows, "show")}, ${Say.size(lib.bytes)}" +
                (lib.last?.at?.takeIf { it > 0 }?.let { ". Scanned ${Say.ago(it)}" }.orEmpty())
            else -> "Add the folders where your movies and shows are."
        }
        Text(summary, color = K.mut, style = MaterialTheme.typography.bodySmall)
        if (lib.unmatched.isNotEmpty()) {
            Pill(if (showUnmatched) "Hide not recognised (${lib.unmatched.size})" else "Not recognised (${lib.unmatched.size})", { showUnmatched = !showUnmatched }, quiet = true)
            if (showUnmatched) lib.unmatched.forEach { t ->
                AdminRow(t.title, t.folder, "Match", onClick = { matching = t })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Add folder", { addingFolder = true }, icon = Ico.plus)
            Pill("Scan now", {
                scope.launch {
                    if (attempt(say) { graph.client.value!!.adminScanLibrary() }) {
                        say("Scanning")
                        runCatching { graph.client.value?.adminLibrary() }.getOrNull()?.let(onLib)
                    }
                }
            }, quiet = true)
        }
    }

    if (addingFolder || editingFolder != null) {
        LibraryFolderDialog(cfg, editingFolder, { addingFolder = false; editingFolder = null }, saveLibraries)
    }
    matching?.let { t ->
        MatchTitleDialog(t, { matching = null }) {
            scope.launch { runCatching { graph.client.value?.adminLibrary() }.getOrNull()?.let(onLib) }
        }
    }
}

// -- People ------------------------------------------------------------------------------------------------------
@Composable
private fun PeoplePanel(openAccount: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val me = graph.me.collectAsStateWithLifecycle().value
    var users by remember { mutableStateOf<List<AdminUser>?>(null) }
    var error by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<AdminUser?>(null) }
    var newName by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        try { users = graph.client.value!!.adminUsers(); error = "" } catch (e: ApiException) { error = e.message ?: "Could not load accounts." }
    }
    LaunchedEffect(Unit) { reload() }

    Panel {
        Text("People", style = MaterialTheme.typography.titleMedium)
        when {
            error.isNotEmpty() -> Text(error, color = K.warn)
            users == null -> Text("Loading...", color = K.mut)
            else -> users!!.forEach { u ->
                val sub = when {
                    u.disabled -> "Turned off"
                    u.id == me?.id -> "This is you"
                    else -> "Last here: ${Say.ago(u.last_seen)}"
                }
                AdminRow(u.username, sub, if (u.role == "admin") "Admin" else "Member", avatar = u.username, onClick = {
                    if (u.id == me?.id) openAccount() else editing = u
                })
            }
        }
        HorizontalDivider(color = K.line)
        Field("Username", newName, { newName = it.take(64) }, "new_user")
        Field("Password", newPassword, { newPassword = it }, "new_pw", KeyboardType.Password, secret = true, action = ImeAction.Done)
        Pill(if (busy) "Creating..." else "Create account", {
            val uname = newName.trim()
            busy = true
            scope.launch {
                val ok = attempt(say) { graph.client.value!!.adminAddUser(uname, newPassword) }
                busy = false
                if (ok) { newName = ""; newPassword = ""; say("Account created for $uname"); reload() }
            }
        }, enabled = newName.isNotBlank() && newPassword.length >= 10 && !busy)
    }

    editing?.let { u ->
        UserEditDialog(u, { editing = null }) { scope.launch { reload() } }
    }
}

// -- Connections -------------------------------------------------------------------------------------------------
@Composable
private fun ConnectionsPanel(
    cfg: AdminSettings,
    saveSection: suspend (String, JsonObject) -> AdminSettings,
    openAgents: () -> Unit,
) {
    val graph = LocalGraph.current
    val tests = remember { mutableStateMapOf<String, ServiceTest>() }
    var adm by remember { mutableStateOf<AdmState?>(null) }
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun ready(k: String) = when (k) {
        "radarr" -> cfg.radarr.url.isNotEmpty() && cfg.radarr.api_key_set
        "sonarr" -> cfg.sonarr.url.isNotEmpty() && cfg.sonarr.api_key_set
        "qbittorrent" -> cfg.qbittorrent.url.isNotEmpty()
        "jellyfin" -> cfg.jellyfin.url.isNotEmpty() && cfg.jellyfin.api_key_set
        else -> false
    }

    LaunchedEffect(cfg.radarr.url, cfg.sonarr.url, cfg.qbittorrent.url, cfg.jellyfin.url) {
        val c = graph.client.value ?: return@LaunchedEffect
        SERVICES.map { it.first }.filter(::ready).forEach { k ->
            launch {
                tests[k] = runCatching { c.adminTestService(k) }.getOrElse { ServiceTest(false, it.message ?: "Problem") }
            }
        }
        launch { adm = runCatching { c.adminAdm() }.getOrNull() }
    }

    Panel {
        Text("Connections", style = MaterialTheme.typography.titleMedium)
        SERVICES.forEach { (k, pair) ->
            val (name, what) = pair
            val r = tests[k]
            val sub = if (r?.ok == false && r.message.isNotEmpty()) r.message else what
            val (badge, color) = when {
                !ready(k) -> "Set up" to K.mut
                r == null -> "Checking" to K.mut
                r.ok -> "Connected" to K.ok
                else -> "Problem" to K.bad
            }
            AdminRow(name, sub, badge, color, onClick = { editing = k to name })
        }
        val admSub = if (!adm?.problem.isNullOrEmpty()) "Built in. ${Say.cap(adm!!.problem)}" else "Built in. Finds what the others can't"
        val (admBadge, admColor) = when {
            adm == null -> "Checking" to K.mut
            adm!!.problem.isNotEmpty() -> "Set up" to K.mut
            else -> "Ready" to K.ok
        }
        AdminRow("ADM", admSub, admBadge, admColor, onClick = openAgents, modifier = Modifier.testTag("adm_row"))
    }

    editing?.let { (service, name) ->
        ConnectionDialog(service, name, cfg, tests[service], { editing = null }, saveSection) { r -> tests[service] = r }
    }
}

// -- When ADM takes over (Handoff) -------------------------------------------------------------------------------
@Composable
private fun HandoffPanel(cfg: AdminSettings, saveSection: suspend (String, JsonObject) -> AdminSettings) {
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val h = cfg.handoff

    fun update(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        scope.launch { attempt(say) { saveSection("handoff", buildJsonObject(block)) } }
    }

    Panel {
        Text("When ADM takes over", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("If speed stays under", Modifier.weight(1f))
            Choice(near(SPEEDS, h.min_kbps) { "$it KB/s" }, h.min_kbps) { v -> update { put("min_kbps", v) } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("For", Modifier.weight(1f))
            Choice(near(MINUTES, h.slow_minutes) { "$it minutes" }, h.slow_minutes) { v -> update { put("slow_minutes", v) } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Or nothing found within", Modifier.weight(1f))
            Choice(near(MINUTES, h.notfound_minutes) { "$it minutes" }, h.notfound_minutes) { v -> update { put("notfound_minutes", v) } }
        }
        Toggle("Let ADM take over", "Off: only when an admin asks for it", h.enabled, { v -> update { put("enabled", v) } })
        Toggle("Hand back if ADM finds nothing better", "The download goes on in qBittorrent", h.give_back, { v -> update { put("give_back", v) } })
        Toggle("Keep the slow download running meanwhile", "", h.keep_slow, { v -> update { put("keep_slow", v) } })
    }
}

// -- Native titles and artwork -----------------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NativeTitlesPanel(cfg: AdminSettings, saveSection: suspend (String, JsonObject) -> AdminSettings) {
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun countryName(code: String) = if (code == "TR") "Türkiye (Turkey)" else cfg.countries[code] ?: code
    fun saveCountries(next: List<String>) {
        scope.launch {
            attempt(say) { saveSection("native", buildJsonObject { put("countries", JsonArray(next.map(::JsonPrimitive))) }) }
        }
    }

    val available = remember(cfg.countries, cfg.native.countries) {
        cfg.countries.keys.filter { it !in cfg.native.countries }.map { it to countryName(it) }.sortedBy { it.second }
    }

    Panel {
        Text("Native titles and artwork", style = MaterialTheme.typography.titleMedium)
        Text("For movies and shows from these countries, everyone sees the original title and matching posters and logos when available. Remove all countries to turn this off.", color = K.mut, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cfg.native.countries.forEach { code ->
                Chip(countryName(code), false, { saveCountries(cfg.native.countries.filter { it != code }) }, Ico.close)
            }
            if (available.isNotEmpty()) Pill("Add country", { picking = true }, icon = Ico.plus)
        }
        Text("Sources include Wikidata, Wikipedia and TVMaze. A TMDB token adds original-language artwork and logos.", color = K.mut, style = MaterialTheme.typography.bodySmall)
        Field(
            if (cfg.native.token_set) "TMDB API Read Access Token (saved, type to replace)" else "TMDB API Read Access Token (optional)",
            token, { token = it }, "tmdb_token", KeyboardType.Password, secret = true,
        )
        Text("From your TMDB account under Settings, API", color = K.mut, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (busy) "Saving..." else "Save token", {
                busy = true
                scope.launch {
                    val ok = attempt(say) { saveSection("native", buildJsonObject { put("token", token.trim()) }) }
                    busy = false
                    if (ok) token = ""
                }
            }, enabled = token.isNotBlank() && !busy)
            if (cfg.native.token_set) {
                Pill("Remove token", {
                    scope.launch { attempt(say) { saveSection("native", buildJsonObject { put("token", "") }) } }
                }, quiet = true)
            }
        }
        Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", color = K.mut, style = MaterialTheme.typography.bodySmall)
    }

    if (picking) {
        SearchPickDialog("Add country", available, { picking = false }) { code -> saveCountries(cfg.native.countries + code) }
    }
}

// -- Subtitles for everything ------------------------------------------------------------------------------------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitlesPanel(cfg: AdminSettings, saveSection: suspend (String, JsonObject) -> AdminSettings) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf<AdminSubtitles?>(null) }
    var picking by remember { mutableStateOf(false) }

    suspend fun reload() {
        runCatching { graph.client.value?.adminSubtitles() }.getOrNull()?.let { stats = it }
    }
    LaunchedEffect(Unit) { while (true) { reload(); delay(6000) } }

    fun saveLangs(next: List<String>) {
        scope.launch {
            if (attempt(say) { saveSection("subtitles", buildJsonObject { put("languages", JsonArray(next.map(::JsonPrimitive))) }) }) reload()
        }
    }

    val available = remember(cfg.languages, cfg.subtitles.languages) {
        cfg.languages.entries.filter { it.key !in cfg.subtitles.languages }.map { it.key to it.value }
    }

    Panel {
        Text("Subtitles for everything", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cfg.subtitles.languages.forEach { code ->
                Chip(cfg.languages[code] ?: code, false, { saveLangs(cfg.subtitles.languages.filter { it != code }) }, Ico.close)
            }
            if (available.isNotEmpty()) Pill("Add language", { picking = true }, icon = Ico.plus)
        }
        Toggle("Download with every title", "For everything in the library, also what is there already", cfg.subtitles.auto, { on ->
            scope.launch { if (attempt(say) { saveSection("subtitles", buildJsonObject { put("auto", on) }) }) reload() }
        })
        Toggle("Save next to the videos", "Other players can use them too", cfg.subtitles.beside_media, { on ->
            scope.launch { attempt(say) { saveSection("subtitles", buildJsonObject { put("beside_media", on) }) } }
        })
        Toggle("Prefer those for the hard of hearing", "", cfg.subtitles.hearing_impaired, { on ->
            scope.launch { attempt(say) { saveSection("subtitles", buildJsonObject { put("hearing_impaired", on) }) } }
        })
        stats?.let { s ->
            s.languages.forEach { x ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Text(cfg.languages[x.lang] ?: x.lang, Modifier.widthIn(min = 76.dp), style = MaterialTheme.typography.bodySmall)
                    Bar(if (x.total > 0) x.have.toFloat() / x.total else 0f, Modifier.weight(1f))
                    Text("${x.have} of ${x.total}", color = K.mut, style = MaterialTheme.typography.bodySmall)
                }
            }
            val none = s.languages.sumOf { it.none }
            val line = when {
                s.trouble.isNotEmpty() -> "Waiting: ${s.trouble}"
                s.now.isNotEmpty() -> "Working on ${s.now}"
                none > 0 -> "${Say.plural(none, "subtitle")} not found yet. Kopyo tries again every few days."
                else -> ""
            }
            if (line.isNotEmpty()) Text(line, color = if (s.trouble.isNotEmpty()) K.warn else K.mut, style = MaterialTheme.typography.bodySmall)
        }
        Pill("Fill in the whole library", {
            scope.launch {
                if (attempt(say) { stats = graph.client.value!!.adminFillSubtitles() }) say("Looking for everything that is missing")
            }
        })
    }

    if (picking) {
        SearchPickDialog("Add language", available, { picking = false }) { code -> saveLangs(cfg.subtitles.languages + code) }
    }
}

// -- Playback ----------------------------------------------------------------------------------------------------
@Composable
private fun PlaybackPanel(cfg: AdminSettings, saveSection: suspend (String, JsonObject) -> AdminSettings) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val p = cfg.playback
    var gpuText by remember { mutableStateOf("Checking") }

    suspend fun checkGpu(gpuSetting: String) {
        val d = runCatching { graph.client.value?.adminPlaying() }.getOrNull() ?: return
        gpuText = if (d.gpu.kind == "off") {
            if (gpuSetting == "off") "Converting on the processor"
            else "No working GPU found, using the processor" + (d.gpu.tried.firstOrNull()?.let { " (${it.take(160)})" }.orEmpty())
        } else "Working: ${d.gpu.name}"
    }
    LaunchedEffect(Unit) { checkGpu(p.gpu) }

    fun update(recheckGpu: String? = null, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        scope.launch {
            if (attempt(say) { saveSection("playback", buildJsonObject(block)) } && recheckGpu != null) {
                delay(2500)
                checkGpu(recheckGpu)
            }
        }
    }

    Panel {
        Text("Playback", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Convert on")
                Text(gpuText, color = K.mut, style = MaterialTheme.typography.bodySmall)
            }
            Choice(listOf("auto" to "Any GPU", "vaapi" to "Intel or AMD", "nvenc" to "NVIDIA", "off" to "Processor"), p.gpu) { v ->
                update(recheckGpu = v) { put("gpu", v) }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Conversions at the same time", Modifier.weight(1f))
            Choice(listOf(1, 2, 3, 4, 6, 8, 12).map { it to "$it" }, p.max_transcodes) { v -> update { put("max_transcodes", v) } }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Room for phone downloads")
                Text("Smaller copies wait here until the phone has fetched them", color = K.mut, style = MaterialTheme.typography.bodySmall)
            }
            Choice(listOf(0 to "Originals only") + listOf(5, 10, 20, 50, 100, 200).map { it to "$it GB" }, p.offline_gb) { v -> update { put("offline_gb", v) } }
        }
        Toggle("Find intros and credits", "Compares the sound of the episodes of a season", p.detect_intros, { v -> update { put("detect_intros", v) } })
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("When an intro starts", Modifier.weight(1f))
            Choice(listOf("button" to "Show a skip button", "auto" to "Skip automatically", "off" to "Do nothing"), p.skip_mode) { v -> update { put("skip_mode", v) } }
        }
    }
}

// -- Server ------------------------------------------------------------------------------------------------------
@Composable
private fun ServerPanel(cfg: AdminSettings, saveSection: suspend (String, JsonObject) -> AdminSettings) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = cfg.security
    val version by graph.serverVersion.collectAsStateWithLifecycle()

    Panel {
        Text("Server", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Sign out after no use for", Modifier.weight(1f))
            Choice(DAYS.filter { it <= 90 }.map { it to Say.plural(it, "day") }, s.session_idle_days) { v ->
                scope.launch { attempt(say) { saveSection("security", buildJsonObject { put("session_idle_days", v) }) } }
            }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Sign in again at the latest after", Modifier.weight(1f))
            Choice(DAYS.map { it to Say.plural(it, "day") }, s.session_absolute_days) { v ->
                scope.launch { attempt(say) { saveSection("security", buildJsonObject { put("session_absolute_days", v) }) } }
            }
        }
        if (version.isNotEmpty()) Text("Kopyo $version.", color = K.mut, style = MaterialTheme.typography.bodySmall)
        client()?.let { c ->
            Pill("Download server certificate", {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, c.url("/ca.pem").toString().toUri())) }
                    .onFailure { say("There is no browser on this phone.") }
            }, quiet = true)
        }
    }
}
