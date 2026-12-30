package io.github.revocx35.kopyo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Kopyo's answers (kopyo/library.py, acquire.py, playback.py, offline.py). Every field has a default: servers differ in age. */
val KopyoJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
}

@Serializable data class User(val id: Int = 0, val username: String = "", val role: String = "member", val totp_enabled: Boolean = false) {
    val admin get() = role == "admin"
}

@Serializable data class Session(
    val setup_needed: Boolean = false, val logged_in: Boolean = false, val totp_needed: Boolean = false,
    val csrf: String = "", val user: User? = null, val version: String = "",
    /** The server itself, whatever address it is reached at. */
    val server: String = "",
)

@Serializable data class LoginAnswer(val ok: Boolean = false, val totp_needed: Boolean = false)

/** What Play starts. */
@Serializable data class Next(
    val media_id: Int = 0, val season: Int = 0, val episode: Int = 0, val position: Double = 0.0, val duration: Double = 0.0,
    val started: Boolean = false, val finished: Boolean = false,
)

/** The state of a title that is on its way into the library. */
@Serializable data class RequestBadge(val state: String = "", val progress: Double = 0.0)

@Serializable data class Episode(
    val season: Int = 0, val episode: Int = 0, val name: String = "", val overview: String = "", val aired: String = "",
    val media_id: Int = 0, val duration: Double = 0.0, val position: Double = 0.0, val watched: Boolean = false,
) {
    val here get() = media_id != 0
}

/** A title: a card in a row, or with everything on its own page. */
@Serializable data class Title(
    val key: String = "", val imdb: String = "", val kind: String = "movie", val title: String = "", val year: Int? = null,
    val rating: String = "", val genres: List<String> = emptyList(), val overview: String = "", val runtime: Int = 0,
    val in_library: Boolean = false, val seen: Boolean = false, val newest: Double = 0.0, val shelves: List<String> = emptyList(),
    val next: Next? = null, val request: RequestBadge? = null, val cast: List<String> = emptyList(), val director: List<String> = emptyList(),
    val art_variant: String = "", val episodes: List<Episode> = emptyList(), val watched: Boolean = false, val position: Double = 0.0,
) {
    val isShow get() = kind == "show"
}

@Serializable data class Row(val id: String = "", val name: String = "", val kind: String = "", val count: Int = 0, val titles: List<Title> = emptyList())

@Serializable data class Home(
    val `continue`: List<Title> = emptyList(), val recent: List<Title> = emptyList(), val rows: List<Row> = emptyList(),
    val total: Int = 0, val featured: List<Title> = emptyList(),
)

@Serializable data class Library(val titles: List<Title> = emptyList(), val shelves: Map<String, String> = emptyMap())
@Serializable data class Found(val titles: List<Title> = emptyList(), val next: Int? = null, val genres: List<String> = emptyList())

@Serializable data class RequestEvent(val at: Double = 0.0, val text: String = "")

@Serializable data class Wish(
    val id: Int = 0, val kind: String = "movie", val key: String = "", val title: String = "", val year: Int? = null, val state: String = "",
    val progress: Double = 0.0, val speed: Double = 0.0, val eta: Double = 0.0, val note: String = "", val seasons: List<Int> = emptyList(),
    val mine: Boolean = false, val manager: String = "", val direct: Boolean = false, val had_adm: Boolean = false, val user: String = "",
    val created: Double = 0.0, val finished: Double? = null, val events: List<RequestEvent> = emptyList(), val jobs: List<String> = emptyList(),
) {
    val open get() = state !in setOf("done", "failed", "cancelled")
    val failed get() = state == "failed"
}
@Serializable data class Wishes(val requests: List<Wish> = emptyList())

@Serializable data class Subtitle(
    val ref: String = "", val lang: String = "", val forced: Boolean = false, val hi: Boolean = false, val title: String = "", val source: String = "",
)

/** How many seconds later subtitles are shown, and for what: "episode", "season" or "show". */
@Serializable data class SubDelay(val seconds: Double = 0.0, val scope: String = "episode")

/** An active ADM dub request for a video or show. */
@Serializable data class DubJob(val id: Int = 0, val lang: String = "", val scope: String = "episode", val state: String = "", val note: String = "")

/** Everything the player shows around a video. */
@Serializable data class Extras(
    val media_id: Int = 0, val now: Double = 0.0, val key: String = "", val title: String = "", val kind: String = "movie",
    val season: Int = 0, val episode: Int = 0, val duration: Double = 0.0, val subtitles: List<Subtitle> = emptyList(),
    val markers: Map<String, List<Double>> = emptyMap(), val next: Next? = null, val skip_mode: String = "button",
    val languages: List<String> = emptyList(),
    /** By language. Null: the server is too old to keep them. */
    val delays: Map<String, SubDelay>? = null,
    /** The languages subtitles and dubs can be fetched in. */
    val names: Map<String, String> = emptyMap(),
    /** True on servers that support requesting dubs for this account. */
    val dubs_enabled: Boolean = false,
    val dubs_active: List<DubJob> = emptyList(),
)

@Serializable data class AudioTrack(
    val index: Int = 0, val lang: String = "", val title: String = "", val channels: Int = 2, val codec: String = "",
    val default: Boolean = false, val source: String = "video",
)

@Serializable data class DubQueued(val id: Int = 0, val state: String = "", val queued: Int = 0)
@Serializable data class MediaDubs(val audios: List<AudioTrack> = emptyList(), val active: List<DubJob> = emptyList())

@Serializable data class Stream(
    val id: String = "", val mode: String = "", val offset: Double = 0.0, val duration: Double = 0.0, val url: String = "", val height: Int = 0,
    val on: String = "", val reason: String = "", val audio: Int? = null, val audios: List<AudioTrack> = emptyList(), val source_height: Int = 0,
) {
    val direct get() = mode == "direct"
}

@Serializable data class SubLanguage(val lang: String = "", val total: Int = 0, val have: Int = 0, val working: Int = 0, val none: Int = 0)
@Serializable data class SubStatus(
    val languages: List<SubLanguage> = emptyList(), val names: Map<String, String> = emptyMap(), val trouble: String = "", val queued: Int = 0,
)

// -- files for this phone ------------------------------------------------------------------------------------------
@Serializable data class Smaller(val height: Int = 0, val codec: String = "h264", val size: Long = 0)
@Serializable data class Original(
    val size: Long = 0, val height: Int = 0, val codec: String = "", val bits: Int = 8, val hdr: Boolean = false, val container: String = "",
)
@Serializable data class OfflineOptions(
    val media_id: Int = 0, val duration: Double = 0.0, val smaller: List<Smaller> = emptyList(), val original: Original = Original(),
    val audios: List<AudioTrack> = emptyList(),
)
@Serializable data class OfflineJob(
    val id: String = "", val media_id: Int = 0, val height: Int = 0, val codec: String = "", val audio: Int? = null, val state: String = "",
    val size: Long = 0, val error: String = "", val progress: Double = 0.0,
)
@Serializable data class OfflineJobs(val jobs: List<OfflineJob> = emptyList())

// -- admin ----------------------------------------------------------------------------------------------------------
@Serializable data class NativeSettings(val countries: List<String> = emptyList(), val token_set: Boolean = false)
@Serializable data class LibraryFolder(val kind: String = "movies", val path: String = "")
@Serializable data class ArrSettings(
    val url: String = "", val api_key_set: Boolean = false, val quality_profile: Int = 0,
    val root_folder: String = "", val remote_path: String = "", val local_path: String = "",
)
@Serializable data class QbitSettings(val url: String = "", val username: String = "", val password_set: Boolean = false)
@Serializable data class JellyfinSettings(val url: String = "", val api_key_set: Boolean = false)
@Serializable data class HandoffSettings(
    val enabled: Boolean = true, val min_kbps: Int = 500, val slow_minutes: Int = 30,
    val notfound_minutes: Int = 120, val give_back: Boolean = true, val keep_slow: Boolean = true,
)
@Serializable data class SubtitleSettings(
    val languages: List<String> = listOf("en"), val auto: Boolean = true,
    val beside_media: Boolean = false, val hearing_impaired: Boolean = false,
)
@Serializable data class PlaybackSettings(
    val gpu: String = "auto", val max_transcodes: Int = 4, val offline_gb: Int = 10,
    val detect_intros: Boolean = true, val skip_mode: String = "button",
)
@Serializable data class SecuritySettings(val session_idle_days: Int = 14, val session_absolute_days: Int = 60)

@Serializable data class AdminSettings(
    val native: NativeSettings = NativeSettings(),
    val libraries: List<LibraryFolder> = emptyList(),
    val radarr: ArrSettings = ArrSettings(),
    val sonarr: ArrSettings = ArrSettings(),
    val qbittorrent: QbitSettings = QbitSettings(),
    val jellyfin: JellyfinSettings = JellyfinSettings(),
    val handoff: HandoffSettings = HandoffSettings(),
    val subtitles: SubtitleSettings = SubtitleSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val security: SecuritySettings = SecuritySettings(),
    val countries: Map<String, String> = emptyMap(),
    val languages: Map<String, String> = emptyMap(),
    val media_roots: List<String> = emptyList(),
)

@Serializable data class ScanLast(val at: Double = 0.0)
@Serializable data class UnmatchedTitle(val id: Int = 0, val title: String = "", val year: Int? = null, val kind: String = "movie", val folder: String = "")
@Serializable data class AdminLibrary(
    val movies: Int = 0, val shows: Int = 0, val files: Int = 0, val bytes: Long = 0L,
    val scanning: Boolean = false, val last: ScanLast? = null, val roots: List<String> = emptyList(),
    val unmatched: List<UnmatchedTitle> = emptyList(),
)
@Serializable data class FolderListing(val path: String = "", val folders: List<String> = emptyList())

@Serializable data class PlayingSession(
    val user: String = "", val title: String = "", val season: Int = 0, val episode: Int = 0, val kind: String = "movie",
    val mode: String = "", val height: Int = 0, val on: String = "", val reason: String = "",
    val position: Double = 0.0, val duration: Double = 0.0, val started: Double = 0.0,
)
@Serializable data class GpuInfo(val kind: String = "off", val name: String = "", val tried: List<String> = emptyList())
@Serializable data class PlayingResponse(val sessions: List<PlayingSession> = emptyList(), val gpu: GpuInfo = GpuInfo())

@Serializable data class AdminUser(
    val id: Int = 0, val username: String = "", val role: String = "member",
    val created: Double = 0.0, val last_seen: Double? = null, val disabled: Boolean = false, val totp_enabled: Boolean = false,
)
@Serializable data class AdminUsers(val users: List<AdminUser> = emptyList())

@Serializable data class QualityProfile(val id: Int = 0, val name: String = "")
@Serializable data class ServiceTest(
    val ok: Boolean = false, val message: String = "", val version: String = "",
    val profiles: List<QualityProfile> = emptyList(), val roots: List<String> = emptyList(),
)

@Serializable data class JellyfinUser(val id: String = "", val name: String = "")
@Serializable data class JellyfinPerson(
    val id: Int = 0, val username: String = "", val jellyfin_user: String = "", val jellyfin_name: String = "",
    val at: Double = 0.0, val matched: Int = 0, val problem: String = "",
)
@Serializable data class JellyfinInfo(val jellyfin_users: List<JellyfinUser> = emptyList(), val people: List<JellyfinPerson> = emptyList())

@Serializable data class AdminSubtitles(val languages: List<SubLanguage> = emptyList(), val now: String = "", val trouble: String = "")

// -- adm ------------------------------------------------------------------------------------------------------------
@Serializable data class AdmTelerouter(
    val url: String = "", val token_set: Boolean = false, val ca_pem: String = "",
    val machine: String = "", val folder: String = "~/kopyo-jobs",
)
@Serializable data class AdmAgent(
    val adm_url: String = "", val guidance: String = "", val max_concurrent: Int = 2,
    val job_timeout_hours: Double = 12.0, val default_runner: String = "telerouter", val telerouter_model: String = "",
)
@Serializable data class AdmMachineStatus(val error: String = "")
@Serializable data class AdmMachine(
    val id: String = "", val name: String = "", val host: String = "", val port: Int = 22, val username: String = "",
    val host_key: String = "", val fingerprint: String = "", val kind: String = "claude", val agent: String = "",
    val default_model: String = "", val models: List<String> = emptyList(), val available_models: List<String> = emptyList(),
    val agent_default: String = "", val permission_mode: String = "auto", val codex_sandbox: String = "workspace-write",
    val folder: String = "~/kopyo-jobs", val tunnel_port: Int = 0, val enabled: Boolean = true,
    val status: AdmMachineStatus = AdmMachineStatus(),
)
@Serializable data class AdmRunner(
    val id: String = "", val name: String = "", val agent: String = "", val agent_default: String = "",
    val default_model: String = "", val label: String = "", val models: List<String> = emptyList(), val problem: String = "",
)
@Serializable data class AdmState(
    val telerouter: AdmTelerouter = AdmTelerouter(),
    val agent: AdmAgent = AdmAgent(),
    val machines: List<AdmMachine> = emptyList(),
    val runners: List<AdmRunner> = emptyList(),
    val public_key: String = "",
    val problem: String = "",
    val suggested_url: String = "",
)
@Serializable data class AdmHostKey(val host_key: String = "", val fingerprint: String = "")
@Serializable data class AdmMachineTest(val ok: Boolean = false, val message: String = "", val machine: AdmMachine? = null)
@Serializable data class AdmJobEvent(val at: Double = 0.0, val kind: String = "", val text: String = "")
@Serializable data class AdmJob(
    val id: String = "", val title: String = "", val details: String = "", val state: String = "", val stage: String = "",
    val progress: Double = 0.0, val message: String = "", val summary: String = "", val error: String = "",
    val folder: String = "", val agent: String = "", val screen: String = "", val events: List<AdmJobEvent> = emptyList(),
)

@Serializable data class AdmUpdate(val id: String = "", val text: String = "", val finished: Boolean = false)
