package io.github.revocx35.kopyo.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.revocx35.kopyo.core.AdmMachine
import io.github.revocx35.kopyo.core.AdmState
import io.github.revocx35.kopyo.core.Say
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val AGENT_KINDS = listOf("claude" to "Claude Code", "codex" to "Codex", "hermes" to "Hermes")
private val CLAUDE_MODES = listOf("auto" to "Decides by itself", "acceptEdits" to "Accepts edits", "bypassPermissions" to "Allows everything", "default" to "Asks (jobs will stall)", "dontAsk" to "Refuses what needs asking")
private val CODEX_SANDBOX = listOf("workspace-write" to "Only the job's folder", "danger-full-access" to "Everything")

@Composable
fun AgentsScreen(back: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val loaded = load("adm") { it.adminAdm() }
    var state by remember(loaded.value) { mutableStateOf(loaded.value) }
    var editingMachine by remember { mutableStateOf<AdmMachine?>(null) }
    var addingMachine by remember { mutableStateOf(false) }
    var pickingModel by remember { mutableStateOf(false) }

    suspend fun saveAgent(change: JsonObject) {
        state = graph.client.value!!.adminSaveAdm(buildJsonObject { put("agent", change) })
        say("Saved")
    }

    Show(loaded, Modifier.statusBarsPadding()) { initial ->
        val a = state ?: initial
        val g = a.agent
        val tr = a.telerouter
        var guidance by remember(initial) { mutableStateOf(g.guidance) }
        var trUrl by remember(initial) { mutableStateOf(tr.url) }
        var trToken by remember { mutableStateOf("") }
        var trMachine by remember(initial) { mutableStateOf(tr.machine) }
        var trCa by remember(initial) { mutableStateOf(tr.ca_pem) }
        var admUrl by remember(initial) { mutableStateOf(g.adm_url.ifEmpty { a.suggested_url }) }
        var busyTr by remember { mutableStateOf(false) }
        var busyNote by remember { mutableStateOf(false) }

        val run = a.runners.firstOrNull { it.id == g.default_runner }
        val own = a.machines.firstOrNull { it.id == g.default_runner }
        val currentModel = if (own != null) own.default_model else g.telerouter_model

        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
                .wrapContentWidth().widthIn(max = 680.dp).padding(18.dp, 4.dp, 18.dp, 28.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Round(Ico.back, "Back to Admin", back)
                Text("ADM", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.testTag("adm_title"))
            }

            Panel {
                Text("How it works", style = MaterialTheme.typography.titleMedium)
                Text("When Radarr, Sonarr and qBittorrent get nowhere, ADM sends an AI agent to find the title elsewhere, check it, and put it into your library.", color = K.mut)
                Text(if (a.problem.isNotEmpty()) "Not ready: ${a.problem}." else "Ready", color = if (a.problem.isNotEmpty()) K.warn else K.ok, style = MaterialTheme.typography.titleSmall)

                val runnerOptions = a.runners.map { it.id to it.label } +
                    if (a.runners.none { it.id == g.default_runner }) listOf(g.default_runner to "None yet") else emptyList()
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Default agent", Modifier.weight(1f))
                    Choice(runnerOptions, g.default_runner) { id ->
                        scope.launch { attempt(say) { saveAgent(buildJsonObject { put("default_runner", id) }) } }
                    }
                }
                if (run != null) {
                    AdminRow(
                        "Default model",
                        currentModel.ifEmpty { defaultModelName(run.agent_default) },
                        onClick = { pickingModel = true },
                    )
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Jobs at the same time", Modifier.weight(1f))
                    Choice(listOf(1, 2, 3, 4, 6, 10).map { it to "$it" }, g.max_concurrent) { n ->
                        scope.launch { attempt(say) { saveAgent(buildJsonObject { put("max_concurrent", n) }) } }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Give up after", Modifier.weight(1f))
                    val hours = listOf(1, 3, 6, 12, 24, 48).let { base ->
                        val cur = g.job_timeout_hours.toInt().coerceAtLeast(1)
                        if (cur in base) base else (base + cur).sorted()
                    }
                    Choice(hours.map { it to Say.plural(it, "hour") }, g.job_timeout_hours.toInt().coerceAtLeast(1)) { h ->
                        scope.launch { attempt(say) { saveAgent(buildJsonObject { put("job_timeout_hours", h) }) } }
                    }
                }
                OutlinedTextField(
                    guidance, { guidance = it.take(4000) }, Modifier.fillMaxWidth(),
                    label = { Text("What ADM should know") }, placeholder = { Text("Preferred sources, quality, languages...") },
                    minLines = 3, maxLines = 6, shape = RoundedCornerShape(16.dp),
                )
                Text("Every job starts with this note", color = K.mut, style = MaterialTheme.typography.bodySmall)
                Pill(if (busyNote) "Saving..." else "Save note", {
                    busyNote = true
                    scope.launch { attempt(say) { saveAgent(buildJsonObject { put("guidance", guidance) }) }; busyNote = false }
                }, enabled = !busyNote)
            }

            Panel {
                Text("Machines", style = MaterialTheme.typography.titleMedium)
                Text("Kopyo signs in to them over SSH and starts Claude Code, Codex or Hermes for each job. Several agents on one machine are several entries.", color = K.mut)
                a.machines.forEach { m ->
                    val kindLabel = m.agent.ifEmpty { AGENT_KINDS.firstOrNull { it.first == m.kind }?.second ?: m.kind }
                    val badge = if (!m.enabled) "Off" else if (m.status.error.isNotEmpty()) "Problem" else "On"
                    val color = if (!m.enabled) K.mut else if (m.status.error.isNotEmpty()) K.bad else K.ok
                    AdminRow(m.name, "$kindLabel on ${m.username}@${m.host}", badge, color, onClick = { editingMachine = m })
                }
                Pill("Add machine", { addingMachine = true }, icon = Ico.plus)
            }

            Panel {
                Text("telerouter", style = MaterialTheme.typography.titleMedium)
                Text("Another way: agent sessions that telerouter opens on its machines.", color = K.mut)
                Field("Address", trUrl, { trUrl = it }, "tr_url", KeyboardType.Uri)
                Field(if (a.telerouter.token_set) "Token (saved, type to replace)" else "Token", trToken, { trToken = it }, "tr_token", KeyboardType.Password, secret = true)
                Field("Machine", trMachine, { trMachine = it }, "tr_machine")
                Text("Which of its machines is the usual one. The others can be chosen too", color = K.mut, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    trCa, { trCa = it }, Modifier.fillMaxWidth(),
                    label = { Text("Its certificate") }, placeholder = { Text("-----BEGIN CERTIFICATE-----") },
                    minLines = 2, maxLines = 5, shape = RoundedCornerShape(16.dp),
                )
                Text("Only when it uses its own (telerouter offers it as /ca.pem)", color = K.mut, style = MaterialTheme.typography.bodySmall)
                Field("Kopyo's address for the agent", admUrl, { admUrl = it }, "adm_url", KeyboardType.Uri)
                Pill(if (busyTr) "Saving..." else "Save and test", {
                    busyTr = true
                    scope.launch {
                        val ok = attempt(say) {
                            state = graph.client.value!!.adminSaveAdm(buildJsonObject {
                                put("telerouter", buildJsonObject {
                                    put("url", trUrl.trim()); put("token", trToken); put("ca_pem", trCa); put("machine", trMachine.trim())
                                })
                                put("agent", buildJsonObject { put("adm_url", admUrl.trim()) })
                            })
                        }
                        if (ok) {
                            trToken = ""
                            if (trUrl.trim().isNotEmpty()) {
                                val r = runCatching { graph.client.value!!.adminTestTelerouter() }.getOrElse { null }
                                say(r?.message ?: "Saved")
                                runCatching { state = graph.client.value!!.adminAdm() }
                            } else say("Saved")
                        }
                        busyTr = false
                    }
                }, primary = true, enabled = !busyTr)
            }
        }

        if (pickingModel && run != null) {
            ModelPickerDialog("Default model", run.models, run.agent_default, currentModel, { pickingModel = false }) { chosen ->
                scope.launch {
                    attempt(say) {
                        if (own != null) {
                            state = graph.client.value!!.adminEditMachine(own.id, buildJsonObject { put("default_model", chosen) })
                            say("Saved")
                        } else saveAgent(buildJsonObject { put("telerouter_model", chosen) })
                    }
                }
            }
        }
        if (addingMachine || editingMachine != null) {
            MachineDialog(a, editingMachine, { addingMachine = false; editingMachine = null }) { updated ->
                state = updated
            }
        }
    }
}

@Composable
private fun MachineDialog(
    adm: AdmState,
    initial: AdmMachine?,
    close: () -> Unit,
    onUpdated: (AdmState) -> Unit,
) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var machine by remember { mutableStateOf(initial) }
    var enabled by remember { mutableStateOf(initial?.enabled ?: true) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf((initial?.port ?: 22).toString()) }
    var username by remember { mutableStateOf(initial?.username.orEmpty()) }
    var kind by remember { mutableStateOf(initial?.kind ?: "claude") }
    var permMode by remember { mutableStateOf(initial?.permission_mode ?: "auto") }
    var sandbox by remember { mutableStateOf(initial?.codex_sandbox ?: "workspace-write") }
    var defaultModel by remember { mutableStateOf(initial?.default_model.orEmpty()) }
    var folder by remember { mutableStateOf(initial?.folder ?: "~/kopyo-jobs") }
    var tunnelPort by remember { mutableStateOf(if ((initial?.tunnel_port ?: 0) > 0) initial!!.tunnel_port.toString() else "") }
    var hostKey by remember { mutableStateOf(initial?.host_key.orEmpty()) }
    var fingerprint by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("") }
    var statusOk by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    fun payload() = buildJsonObject {
        put("name", name.trim())
        put("host", host.trim())
        put("port", port.toIntOrNull() ?: 22)
        put("username", username.trim())
        put("kind", kind)
        put("default_model", defaultModel.trim())
        put("folder", folder.trim())
        put("host_key", hostKey)
        put("permission_mode", permMode)
        put("codex_sandbox", sandbox)
        tunnelPort.toIntOrNull()?.takeIf { it > 0 }?.let { put("tunnel_port", it) }
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(machine?.name ?: "Add a machine") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                machine?.let { m ->
                    Toggle("Use this machine", "", enabled, { on ->
                        enabled = on
                        scope.launch {
                            if (attempt(say) { onUpdated(graph.client.value!!.adminEditMachine(m.id, buildJsonObject { put("enabled", on) })) }) Unit
                            else enabled = !on
                        }
                    })
                }
                Field("Name", name, { name = it.take(64) }, "m_name")
                Field("Address", host, { host = it; hostKey = ""; fingerprint = "" }, "m_host")
                Field("Port", port, { port = it; hostKey = ""; fingerprint = "" }, "m_port", KeyboardType.Number)
                Field("User", username, { username = it }, "m_user")
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("Agent", Modifier.weight(1f))
                    Choice(AGENT_KINDS, kind) { kind = it }
                }
                if (kind == "claude") {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Permissions", Modifier.weight(1f))
                        Choice(CLAUDE_MODES, permMode) { permMode = it }
                    }
                }
                if (kind == "codex") {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("What it may change", Modifier.weight(1f))
                        Choice(CODEX_SANDBOX, sandbox) { sandbox = it }
                    }
                }
                Field("Model", defaultModel, { defaultModel = it }, "m_model")
                Field("Folder for jobs", folder, { folder = it }, "m_folder")
                Field("Tunnel port on that machine", tunnelPort, { tunnelPort = it }, "m_tunnel", KeyboardType.Number)
                Text("Add this line to ~/.ssh/authorized_keys of that user first:", color = K.mut, style = MaterialTheme.typography.bodySmall)
                Text(adm.public_key, Modifier.fillMaxWidth().background(K.surf, RoundedCornerShape(10.dp)).padding(10.dp),
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                Pill("Copy SSH key", {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("SSH key", adm.public_key))
                    say("Copied")
                }, quiet = true)
                if (fingerprint.isNotEmpty()) {
                    Text("Its fingerprint. Compare it with ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub:", color = K.mut, style = MaterialTheme.typography.bodySmall)
                    Text(fingerprint, Modifier.fillMaxWidth().background(K.surf, RoundedCornerShape(10.dp)).padding(10.dp),
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                if (statusText.isNotEmpty()) {
                    Text(statusText, color = when (statusOk) { true -> K.ok; false -> K.warn; null -> K.mut }, style = MaterialTheme.typography.bodySmall)
                }
                if (machine != null) {
                    Pill("Remove machine", { confirmRemove = true }, quiet = true, tint = K.bad)
                }
            }
        },
        confirmButton = {
            val label = when {
                busy -> "Working..."
                hostKey.isEmpty() -> "Read its key"
                fingerprint.isNotEmpty() -> "It matches, save"
                else -> "Save and test"
            }
            Pill(label, {
                busy = true
                scope.launch {
                    val c = graph.client.value!!
                    if (hostKey.isEmpty()) {
                        attempt(say) {
                            val hk = c.adminHostKey(host.trim(), port.toIntOrNull() ?: 22)
                            hostKey = hk.host_key
                            fingerprint = hk.fingerprint
                        }
                    } else {
                        val saved = runCatching {
                            if (machine != null) c.adminEditMachine(machine!!.id, payload()) else c.adminAddMachine(payload())
                        }
                        saved.onFailure { say(it.message ?: "Could not save machine.") }
                        saved.onSuccess { updated ->
                            onUpdated(updated)
                            val target = if (machine != null) updated.machines.firstOrNull { it.id == machine!!.id } else updated.machines.lastOrNull()
                            machine = target
                            fingerprint = ""
                            if (target != null) {
                                statusOk = null; statusText = "Signing in..."
                                val r = runCatching { c.adminTestMachine(target.id) }.getOrElse { null }
                                statusOk = r?.ok ?: false
                                statusText = r?.message ?: "Test failed."
                                runCatching { onUpdated(c.adminAdm()) }
                            }
                        }
                    }
                    busy = false
                }
            }, primary = true, enabled = name.isNotBlank() && host.isNotBlank() && username.isNotBlank() && !busy)
        },
        dismissButton = { Pill("Close", close, quiet = true) },
    )
    if (confirmRemove && machine != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${machine!!.name}?") },
            text = { Text("Kopyo stops using it. Nothing is changed on the machine.") },
            confirmButton = {
                Pill("Remove machine", {
                    confirmRemove = false
                    scope.launch {
                        if (attempt(say) { onUpdated(graph.client.value!!.adminDeleteMachine(machine!!.id)) }) close()
                    }
                }, primary = true, tint = K.bad)
            },
            dismissButton = { Pill("Cancel", { confirmRemove = false }, quiet = true) },
        )
    }
}
