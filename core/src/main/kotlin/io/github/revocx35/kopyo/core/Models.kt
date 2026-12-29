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

@Serializable data class Wish(
    val id: Int = 0, val kind: String = "movie", val key: String = "", val title: String = "", val year: Int? = null, val state: String = "",
    val progress: Double = 0.0, val speed: Double = 0.0, val eta: Double = 0.0, val note: String = "", val seasons: List<Int> = emptyList(),
    val mine: Boolean = false, val manager: String = "", val direct: Boolean = false, val user: String = "",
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

/** Everything the player shows around a video. */
@Serializable data class Extras(
    val media_id: Int = 0, val now: Double = 0.0, val key: String = "", val title: String = "", val kind: String = "movie",
    val season: Int = 0, val episode: Int = 0, val duration: Double = 0.0, val subtitles: List<Subtitle> = emptyList(),
    val markers: Map<String, List<Double>> = emptyMap(), val next: Next? = null, val skip_mode: String = "button",
    val languages: List<String> = emptyList(),
    /** By language. Null: the server is too old to keep them. */
    val delays: Map<String, SubDelay>? = null,
    /** The languages subtitles can be fetched in. */
    val names: Map<String, String> = emptyMap(),
)

@Serializable data class AudioTrack(
    val index: Int = 0, val lang: String = "", val title: String = "", val channels: Int = 2, val codec: String = "", val default: Boolean = false,
)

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
