package io.github.revocx35.kopyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.revocx35.kopyo.core.AdmJob
import io.github.revocx35.kopyo.core.AdmRunner
import io.github.revocx35.kopyo.core.AdmState
import io.github.revocx35.kopyo.core.AdminSettings
import io.github.revocx35.kopyo.core.AdminUser
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.JellyfinInfo
import io.github.revocx35.kopyo.core.LibraryFolder
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.ServiceTest
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.core.UnmatchedTitle
import io.github.revocx35.kopyo.core.Wish
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MODEL_RE = Regex("^[A-Za-z0-9._:/\\[\\]@+-]{1,100}$")
private val LOG_TIME = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

fun formatLogTime(epochSeconds: Double): String =
    if (epochSeconds <= 0) "" else Instant.ofEpochSecond(epochSeconds.toLong()).atZone(ZoneId.systemDefault()).format(LOG_TIME)

fun defaultModelName(model: String) = if (model.isNotEmpty()) "Default ($model)" else "Default, the agent decides"

/** A row inside an Admin panel, matching hit() in admin.js. */
@Composable
fun AdminRow(
    title: String,
    subtitle: String = "",
    badge: String = "",
    badgeColor: Color = K.mut,
    avatar: String = "",
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        if (avatar.isNotEmpty()) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(K.surf3), Alignment.Center) {
                Text(avatar.take(1).uppercase(), style = MaterialTheme.typography.titleSmall)
            }
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, color = K.mut, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (badge.isNotEmpty()) Text(badge, color = badgeColor, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        if (onClick != null) Icon(Ico.right, null, Modifier.size(18.dp), tint = K.mut)
    }
}

/** Searchable picker dialog for long lists (countries, languages). */
@Composable
fun SearchPickDialog(
    title: String,
    options: List<Pair<String, String>>,
    close: () -> Unit,
    pick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(options, query) {
        val q = query.trim().lowercase()
        (if (q.isEmpty()) options else options.filter { it.second.lowercase().contains(q) || it.first.lowercase().contains(q) }).take(80)
    }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { Pill("Close", close, quiet = true) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Search", query, { query = it }, "pick_search", action = ImeAction.Search)
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
                    shown.forEach { (code, name) ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { pick(code); close() }.padding(horizontal = 10.dp, vertical = 10.dp)) {
                            Text(name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (shown.isEmpty()) Text("Nothing found.", color = K.mut, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}

/** Searchable and typeable model picker dialog, matching modelPicker() in adm.js. */
@Composable
fun ModelPickerDialog(
    title: String,
    models: List<String>,
    fallback: String,
    current: String,
    close: () -> Unit,
    pick: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val low = q.lowercase()
    val hits = remember(models, low) {
        models.filter { it.lowercase().contains(low) }.sortedByDescending { it.lowercase() == low }
    }
    val own = if (current.isNotEmpty() && current !in models && current.lowercase().contains(low)) listOf(current) else emptyList()
    AlertDialog(
        onDismissRequest = close,
        confirmButton = { Pill("Close", close, quiet = true) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Search or type a name", query, { query = it }, "model_search", action = ImeAction.Done)
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
                    if (q.isEmpty() || "default".startsWith(low)) {
                        ModelOption(defaultModelName(fallback), current.isEmpty()) { pick(""); close() }
                    }
                    (own + hits.take(60)).forEach { m ->
                        ModelOption(m, m == current) { pick(m); close() }
                    }
                    if (q.isNotEmpty() && q !in models && q != current) {
                        if (MODEL_RE.matches(q)) ModelOption("Use \"$q\"", false) { pick(q); close() }
                        else Text("A name has no spaces or special characters.", color = K.warn, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                    }
                    if (hits.size > 60) Text("${hits.size - 60} more. Type to find one.", color = K.mut, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
                }
            }
        },
    )
}

@Composable
private fun ModelOption(label: String, selected: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) K.surf2 else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (selected) Icon(Ico.check, null, Modifier.size(18.dp), tint = K.ok)
    }

/** Hand a request to ADM: pick agent and model. */
@Composable
fun GiveToAdmDialog(
    wish: Wish,
    openAgents: (() -> Unit)?,
    close: () -> Unit,
    done: () -> Unit,
) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AdmState?>(null) }
    var error by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<AdmRunner?>(null) }
    var model by remember { mutableStateOf("") }
    var pickingModel by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(wish.id) {
        try {
            val a = graph.client.value!!.adminAdm()
            state = a
            val ready = a.runners.filter { it.problem.isEmpty() }
            chosen = ready.firstOrNull { it.id == a.agent.default_runner } ?: ready.firstOrNull()
        } catch (e: ApiException) {
            error = e.message ?: "Could not load ADM."
        }
    }

    val a = state
    val ready = a?.runners?.filter { it.problem.isEmpty() }.orEmpty()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (a != null && ready.isEmpty()) "No agent is ready" else "Give ${wish.title} to ADM") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                when {
                    error.isNotEmpty() -> Text(error, color = K.warn)
                    a == null -> Text("Loading...", color = K.mut)
                    ready.isEmpty() -> {
                        Text(if (a.runners.isNotEmpty()) "ADM needs an agent to do the work, and none of yours can take a job now:"
                        else "ADM needs an agent to do the work: Claude Code, Codex or Hermes on one of your machines. None is set up yet.")
                        a.runners.forEach { r ->
                            AdminRow(r.label, Say.cap(r.problem))
                        }
                    }
                    else -> {
                        Text("An agent looks for a better copy and puts it into your library.", color = K.mut)
                        Text("Agent", style = MaterialTheme.typography.titleSmall)
                        a.runners.forEach { r ->
                            val enabled = r.problem.isEmpty()
                            val selected = chosen?.id == r.id
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) K.surf2 else Color.Transparent)
                                    .selectable(selected, enabled, Role.RadioButton) { chosen = r; model = "" }
                                    .alpha(if (enabled) 1f else 0.5f)
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                Arrangement.spacedBy(10.dp),
                                Alignment.CenterVertically,
                            ) {
                                RadioButton(selected, null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = Color.White))
                                Column(Modifier.weight(1f)) {
                                    Text(r.label, style = MaterialTheme.typography.titleSmall)
                                    val sub = if (r.problem.isNotEmpty()) Say.cap(r.problem) else if (r.id == a.agent.default_runner) "Your default" else ""
                                    if (sub.isNotEmpty()) Text(sub, color = if (r.problem.isNotEmpty()) K.warn else K.mut, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        chosen?.let { r ->
                            Text("Model", style = MaterialTheme.typography.titleSmall)
                            AdminRow(model.ifEmpty { defaultModelName(r.default_model) }, onClick = { pickingModel = true })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (a != null && ready.isEmpty()) {
                if (openAgents != null) Pill("Open the ADM settings", { close(); openAgents() }, primary = true)
            } else if (chosen != null) {
                Pill(if (busy) "Starting..." else "Start", {
                    val r = chosen ?: return@Pill
                    busy = true
                    scope.launch {
                        val ok = attempt(say) { graph.client.value!!.adminGiveToAdm(wish.id, r.id, model) }
                        busy = false
                        if (ok) { say("${r.agent} is looking for ${wish.title}"); close(); done() }
                    }
                }, primary = true, enabled = !busy)
            }
        },
        dismissButton = { Pill("Cancel", close, quiet = true) },
    )
    if (pickingModel && chosen != null) {
        val r = chosen!!
        ModelPickerDialog("Model", r.models, r.default_model, model, { pickingModel = false }) { model = it }
    }
}

/** Request event log + ADM job logs & screen. */
@Composable
fun RequestDetailsDialog(wish: Wish, close: () -> Unit) {
    val graph = LocalGraph.current
    var jobs by remember { mutableStateOf<List<AdmJob>?>(null) }
    var openScreens by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(wish.id, wish.state, wish.jobs) {
        while (true) {
            val c = graph.client.value ?: break
            jobs = coroutineScope {
                wish.jobs.takeLast(3).reversed().map { id -> async { runCatching { c.adminAdmJob(id) }.getOrNull() } }.awaitAll().filterNotNull()
            }
            if (wish.state != "adm") break
            delay(5000)
        }
    }

    AlertDialog(
        onDismissRequest = close,
        confirmButton = { Pill("Close", close) },
        title = { Text(wish.title) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                wish.events.forEach { e ->
                    Text("${formatLogTime(e.at)}  ${e.text}", style = MaterialTheme.typography.bodySmall, color = K.mut)
                }
                if (jobs == null && wish.jobs.isNotEmpty()) Text("Loading...", color = K.mut)
                jobs.orEmpty().forEach { j ->
                    HorizontalDivider(color = K.line)
                    Text("ADM: ${j.state}", style = MaterialTheme.typography.titleMedium)
                    val summary = listOf(j.agent, j.message.ifEmpty { j.summary.ifEmpty { j.error } }).filter { it.isNotEmpty() }.joinToString(". ")
                    if (summary.isNotEmpty()) Text(summary, color = K.mut, style = MaterialTheme.typography.bodySmall)
                    j.events.takeLast(60).forEach { e ->
                        Text("${formatLogTime(e.at)}  ${e.text}", style = MaterialTheme.typography.bodySmall, color = K.mut)
                    }
                    if (j.screen.isNotEmpty()) {
                        val shown = j.id in openScreens
                        Pill(if (shown) "Hide agent's screen" else "The agent's screen", {
                            openScreens = if (shown) openScreens - j.id else openScreens + j.id
                        }, quiet = true)
                        if (shown) {
                            Text(j.screen, Modifier.fillMaxWidth().background(K.surf, RoundedCornerShape(10.dp)).padding(10.dp),
                                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
    )
}

/** Add or edit a library folder by browsing below media_roots. */
@Composable
fun LibraryFolderDialog(
    cfg: AdminSettings,
    editing: Pair<Int, LibraryFolder>?,
    close: () -> Unit,
    save: suspend (List<LibraryFolder>) -> Unit,
) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(editing?.second?.kind ?: "movies") }
    var path by remember { mutableStateOf(editing?.second?.path.orEmpty()) }
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    LaunchedEffect(path) {
        error = ""
        try {
            folders = graph.client.value!!.adminFolders(path).folders
        } catch (e: ApiException) {
            folders = emptyList()
            error = e.message ?: "Could not list folders."
        }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (editing != null) "Library folder" else "Add a library folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("It holds")
                    Choice(listOf("movies" to "Movies", "shows" to "Shows"), kind) { kind = it }
                }
                Text(path.ifEmpty { "Choose a folder" }, Modifier.fillMaxWidth().background(K.surf, RoundedCornerShape(10.dp)).padding(10.dp),
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
                    if (path.isNotEmpty()) {
                        val root = cfg.media_roots.firstOrNull { path == it || path.startsWith("$it/") }
                        val up = if (path == root) "" else path.substringBeforeLast('/', "")
                        AdminRow("Up one folder", onClick = { path = up })
                    }
                    folders.forEach { dir ->
                        val label = dir.removePrefix(path).removePrefix("/").ifEmpty { dir }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { path = dir }.padding(horizontal = 8.dp, vertical = 10.dp),
                            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            Icon(Ico.folder, null, Modifier.size(18.dp), tint = K.mut)
                            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (error.isNotEmpty()) Text(error, color = K.warn, style = MaterialTheme.typography.bodySmall)
                    if (folders.isEmpty() && path.isEmpty() && error.isEmpty()) {
                        Text("No media folder is mounted. Kopyo looks below ${cfg.media_roots.joinToString(", ")}.", color = K.mut, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (editing != null) {
                    Pill("Remove folder", { confirmRemove = true }, quiet = true, tint = K.bad)
                }
            }
        },
        confirmButton = {
            Pill(if (busy) "Saving..." else "Save", {
                busy = true
                scope.launch {
                    val next = cfg.libraries.toMutableList()
                    val entry = LibraryFolder(kind, path)
                    if (editing != null) next[editing.first] = entry else next.add(entry)
                    val ok = attempt(say) { save(next) }
                    busy = false
                    if (ok) close()
                }
            }, primary = true, enabled = path.isNotEmpty() && !busy)
        },
        dismissButton = { Pill("Cancel", close, quiet = true) },
    )
    if (confirmRemove && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove this folder?") },
            text = { Text("Your files stay where they are. Kopyo only stops showing them.") },
            confirmButton = {
                Pill("Remove folder", {
                    confirmRemove = false
                    busy = true
                    scope.launch {
                        val next = cfg.libraries.filterIndexed { i, _ -> i != editing.first }
                        val ok = attempt(say) { save(next) }
                        busy = false
                        if (ok) close()
                    }
                }, primary = true, tint = K.bad)
            },
            dismissButton = { Pill("Cancel", { confirmRemove = false }, quiet = true) },
        )
    }
}

/** Match an unrecognised folder to a catalogue title. */
@Composable
fun MatchTitleDialog(unmatched: UnmatchedTitle, close: () -> Unit, matched: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(unmatched.title) }
    var results by remember { mutableStateOf<List<Title>?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            results = null; error = ""
            try {
                results = graph.client.value!!.search(q).titles.filter { it.kind == unmatched.kind }.take(12)
            } catch (e: ApiException) {
                error = e.message ?: "Search failed."
            }
        }
    }
    LaunchedEffect(unmatched.id) { search() }

    AlertDialog(
        onDismissRequest = close,
        confirmButton = { Pill("Cancel", close, quiet = true) },
        title = { Text("What is \"${unmatched.folder}\"?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Field("Title", query, { query = it }, "match_q", action = ImeAction.Search) { search() } }
                    Pill("Search", { search() })
                }
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                    when {
                        error.isNotEmpty() -> Text(error, color = K.warn)
                        results == null -> Text("Searching...", color = K.mut)
                        results!!.isEmpty() -> Text("Nothing found. Try another spelling.", color = K.mut)
                        else -> results!!.forEach { t ->
                            AdminRow(t.title, t.year?.toString().orEmpty(), onClick = if (busy) null else {
                                {
                                    busy = true
                                    scope.launch {
                                        val ok = attempt(say) { graph.client.value!!.adminMatchTitle(unmatched.id, t.imdb) }
                                        busy = false
                                        if (ok) { say("Matched to ${t.title}"); close(); matched() }
                                    }
                                }
                            })
                        }
                    }
                }
            }
        },
    )
}

/** Edit another user's role, sign-in status, password, or delete their account. */
@Composable
fun UserEditDialog(user: AdminUser, close: () -> Unit, changed: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    var admin by remember(user) { mutableStateOf(user.role == "admin") }
    var active by remember(user) { mutableStateOf(!user.disabled) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(user.username) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                Toggle("Admin", "Can change everything on this page", admin, { on ->
                    admin = on
                    scope.launch {
                        if (attempt(say) { graph.client.value!!.adminEditUser(user.id, role = if (on) "admin" else "member") }) changed()
                        else admin = !on
                    }
                })
                Toggle("May sign in", "", active, { on ->
                    active = on
                    scope.launch {
                        if (attempt(say) { graph.client.value!!.adminEditUser(user.id, disabled = !on) }) changed()
                        else active = !on
                    }
                })
                HorizontalDivider(color = K.line)
                Field("New password", password, { password = it }, "reset_pw", KeyboardType.Password, secret = true, action = ImeAction.Done)
                Text("This also turns off their two-step sign-in, for example after they lost their phone.", color = K.mut, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Set password", {
                        busy = true
                        scope.launch {
                            val ok = attempt(say) { graph.client.value!!.adminEditUser(user.id, password = password) }
                            busy = false
                            if (ok) { password = ""; say("New password set. They have to sign in again."); changed() }
                        }
                    }, enabled = password.length >= 10 && !busy)
                }
                HorizontalDivider(color = K.line)
                Pill("Delete account", { confirmDelete = true }, quiet = true, tint = K.bad)
            }
        },
        confirmButton = { Pill("Close", close) },
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${user.username}?") },
            text = { Text("Their account and what they have watched are gone. Movies and shows stay.") },
            confirmButton = {
                Pill("Delete account", {
                    confirmDelete = false
                    scope.launch {
                        if (attempt(say) { graph.client.value!!.adminDeleteUser(user.id) }) { close(); changed() }
                    }
                }, primary = true, tint = K.bad)
            },
            dismissButton = { Pill("Cancel", { confirmDelete = false }, quiet = true) },
        )
    }
}

/** Configure Radarr, Sonarr, qBittorrent, or Jellyfin (+ Jellyfin user links). */
@Composable
fun ConnectionDialog(
    service: String,
    name: String,
    cfg: AdminSettings,
    initialTest: ServiceTest?,
    close: () -> Unit,
    saveSection: suspend (String, JsonObject) -> AdminSettings,
    onTested: (ServiceTest) -> Unit,
) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val keyed = service != "qbittorrent"
    val arr = keyed && service != "jellyfin"

    var currentCfg by remember { mutableStateOf(cfg) }
    var url by remember {
        mutableStateOf(when (service) {
            "radarr" -> cfg.radarr.url; "sonarr" -> cfg.sonarr.url; "qbittorrent" -> cfg.qbittorrent.url; else -> cfg.jellyfin.url
        })
    }
    var secret by remember { mutableStateOf("") }
    var username by remember { mutableStateOf(if (service == "qbittorrent") cfg.qbittorrent.username else "") }
    var test by remember { mutableStateOf(initialTest) }
    var testing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var jf by remember { mutableStateOf<JellyfinInfo?>(null) }
    var jfError by remember { mutableStateOf("") }
    var pendingLink by remember { mutableStateOf<Triple<Int, String, Pair<String, String>>?>(null) }

    val secretSet = when (service) {
        "radarr" -> currentCfg.radarr.api_key_set
        "sonarr" -> currentCfg.sonarr.api_key_set
        "jellyfin" -> currentCfg.jellyfin.api_key_set
        else -> currentCfg.qbittorrent.password_set
    }

    suspend fun loadJellyfin() {
        jfError = ""
        try { jf = graph.client.value!!.adminJellyfin() } catch (e: ApiException) { jfError = e.message ?: "Could not load Jellyfin users." }
    }

    LaunchedEffect(service, test?.ok) {
        if (service == "jellyfin" && test?.ok == true) loadJellyfin()
    }

    val arrCfg = if (service == "radarr") currentCfg.radarr else currentCfg.sonarr
    val libs = remember(currentCfg, service) {
        listOf("" to "The same path") + currentCfg.libraries.filter { it.kind == if (service == "radarr") "movies" else "shows" }.map { it.path to it.path }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(name) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                Field("Address", url, { url = it }, "conn_url", KeyboardType.Uri)
                if (keyed) {
                    Field(if (secretSet) "API key (saved, type to replace)" else "API key", secret, { secret = it }, "conn_key", KeyboardType.Password, secret = true)
                    Text(if (arr) "In $name under Settings, General" else "In Jellyfin under Dashboard, API Keys", color = K.mut, style = MaterialTheme.typography.bodySmall)
                } else {
                    Field("Username", username, { username = it }, "conn_user")
                    Field(if (secretSet) "Password (saved, type to replace)" else "Password", secret, { secret = it }, "conn_pw", KeyboardType.Password, secret = true)
                }
                if (testing) Text("Connecting...", color = K.mut, style = MaterialTheme.typography.bodySmall)
                else test?.let { r -> Text(r.message, color = if (r.ok) K.ok else K.warn, style = MaterialTheme.typography.bodySmall) }

                if (arr && test?.ok == true) {
                    val info = test!!
                    HorizontalDivider(color = K.line)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Quality", Modifier.weight(1f))
                        Choice(listOf(0 to "The first one") + info.profiles.map { it.id to it.name }, arrCfg.quality_profile) { id ->
                            scope.launch { attempt(say) { currentCfg = saveSection(service, buildJsonObject { put("quality_profile", id) }) } }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Folder for new titles", Modifier.weight(1f))
                        Choice(listOf("" to "The first one") + info.roots.map { it to it }, arrCfg.root_folder) { root ->
                            scope.launch {
                                attempt(say) {
                                    currentCfg = saveSection(service, buildJsonObject {
                                        put("root_folder", root)
                                        if (arrCfg.local_path.isNotEmpty()) put("remote_path", root.ifEmpty { info.roots.firstOrNull().orEmpty() })
                                    })
                                }
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$name's folder is here in Kopyo")
                        Text("Only when $name sees the library under another path", color = K.mut, style = MaterialTheme.typography.bodySmall)
                        Choice(libs, arrCfg.local_path) { local ->
                            scope.launch {
                                attempt(say) {
                                    currentCfg = saveSection(service, buildJsonObject {
                                        put("local_path", local)
                                        put("remote_path", if (local.isNotEmpty()) arrCfg.root_folder.ifEmpty { info.roots.firstOrNull().orEmpty() } else "")
                                    })
                                }
                            }
                        }
                    }
                }

                if (service == "jellyfin" && test?.ok == true) {
                    HorizontalDivider(color = K.line)
                    Text("Who is who", style = MaterialTheme.typography.titleMedium)
                    if (jfError.isNotEmpty()) Text(jfError, color = K.warn, style = MaterialTheme.typography.bodySmall)
                    else if (jf == null) Text("Loading...", color = K.mut, style = MaterialTheme.typography.bodySmall)
                    else jf!!.people.forEach { p ->
                        val statusText = when {
                            p.jellyfin_user.isEmpty() -> "Not synced"
                            p.problem.isNotEmpty() -> Say.cap(p.problem)
                            p.at > 0 -> "${Say.plural(p.matched, "movie or episode", "movies and episodes")} in both. Synced ${Say.ago(p.at)}"
                            else -> "Starting..."
                        }
                        val opts = buildList {
                            add("" to "Nobody")
                            jf!!.jellyfin_users.forEach { add(it.id to it.name) }
                            if (p.jellyfin_user.isNotEmpty() && jf!!.jellyfin_users.none { it.id == p.jellyfin_user }) add(p.jellyfin_user to p.jellyfin_name)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(p.username, style = MaterialTheme.typography.titleSmall)
                                Text(statusText, color = K.mut, style = MaterialTheme.typography.bodySmall)
                            }
                            Choice(opts, p.jellyfin_user) { chosenId ->
                                if (chosenId == p.jellyfin_user) return@Choice
                                val chosenName = opts.firstOrNull { it.first == chosenId }?.second.orEmpty()
                                if (chosenId.isNotEmpty()) pendingLink = Triple(p.id, p.username, chosenId to chosenName)
                                else scope.launch {
                                    if (attempt(say) { graph.client.value!!.adminLinkJellyfin(p.id, "") }) say("Not synced any more")
                                    loadJellyfin()
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Pill(if (busy) "Saving..." else "Save and test", {
                busy = true
                scope.launch {
                    val body = buildJsonObject {
                        put("url", url.trim())
                        if (keyed) put("api_key", secret) else { put("username", username.trim()); put("password", secret) }
                    }
                    val ok = attempt(say) { currentCfg = saveSection(service, body) }
                    if (ok) {
                        secret = ""
                        testing = true
                        val r = if (url.trim().isNotEmpty()) {
                            runCatching { graph.client.value!!.adminTestService(service) }.getOrElse { ServiceTest(false, it.message ?: "Failed.") }
                        } else ServiceTest(true, "Not used any more")
                        testing = false
                        test = r
                        onTested(r)
                    }
                    busy = false
                }
            }, primary = true, enabled = !busy)
        },
        dismissButton = { Pill("Close", close, quiet = true) },
    )
    pendingLink?.let { (uid, uname, target) ->
        AlertDialog(
            onDismissRequest = { pendingLink = null },
            title = { Text("Sync $uname with ${target.second}?") },
            text = { Text("What $uname watched here and what ${target.second} watched in Jellyfin become one history, in both places. This can't be taken apart again.") },
            confirmButton = {
                Pill("Sync", {
                    pendingLink = null
                    scope.launch {
                        if (attempt(say) { graph.client.value!!.adminLinkJellyfin(uid, target.first) }) say("Syncing now")
                        loadJellyfin()
                    }
                }, primary = true)
            },
            dismissButton = { Pill("Cancel", { pendingLink = null }, quiet = true) },
        )
    }
}
