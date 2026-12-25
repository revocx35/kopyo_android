package io.github.revocx35.kopyo.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** Which file to keep. [height] 0 is the original. [audio] is a language, because track numbers differ between episodes. */
@Serializable data class Quality(val height: Int = 720, val codec: String = "h264", val audio: String = "")

enum class DownloadState { Waiting, Converting, Fetching, Done, Paused, Failed }

/** One film or episode on this phone, or on its way there. */
@Serializable data class Download(
    val id: String, val mediaId: Int, val key: String, val imdb: String, val kind: String, val title: String, val year: Int? = null,
    val season: Int = 0, val episode: Int = 0, val name: String = "", val duration: Double = 0.0, val user: String = "", val added: Long = 0,
    val want: Quality = Quality(),
    val state: DownloadState = DownloadState.Waiting,
    /** What it became: the wish and what the file offers can differ. -1 = not known yet. */
    val height: Int = -1, val codec: String = "",
    val job: String = "", val size: Long = 0, val have: Long = 0, val part: Double = 0.0, val error: String = "", val restarts: Int = 0,
    /** Subtitles that still could not be fetched. */
    val missing: List<String> = emptyList(), val subTries: Int = 0,
    val position: Double = 0.0, val watched: Boolean = false,
) {
    val isShow get() = kind == "show"
    val done get() = state == DownloadState.Done
    val active get() = state == DownloadState.Waiting || state == DownloadState.Converting || state == DownloadState.Fetching
}

/** A place in a film that the server does not know yet. */
@Serializable data class Seen(val mediaId: Int, val position: Double, val at: Double, val user: String)

@Serializable private data class Shelf(val items: List<Download> = emptyList(), val seen: List<Seen> = emptyList())

/** What to ask the server for: height 0 is the original. */
data class Pick(val height: Int, val codec: String, val size: Long, val audio: Int?)

/**
 * The best match for a wish. Episodes of one season differ: a size that is not offered would hardly be smaller than the
 * original, or larger than the picture is, so the original or the next smaller one takes its place.
 */
fun pick(o: OfflineOptions, want: Quality): Pick {
    val track = o.audios.firstOrNull { want.audio.isNotEmpty() && it.lang == want.audio } ?: o.audios.firstOrNull { it.default } ?: o.audios.firstOrNull()
    val original = Pick(0, "", o.original.size, track?.index)
    if (want.height == 0) return original
    fun at(codec: String) = o.smaller.filter { it.codec == codec && it.height <= want.height }.maxByOrNull { it.height }
    val best = at(want.codec) ?: at("h264") ?: return original
    // nothing at that height, and the original is no larger than that anyway
    if (best.height < want.height && o.original.height <= want.height) return original
    return Pick(best.height, best.codec, best.size, track?.index)
}

/**
 * The films on this phone: the list, the files, and the work of getting them. The server converts one after the other;
 * this side asks for the next few, fetches what is ready, and goes on where it stopped after a break.
 *
 * Every item has a folder: `video`, `extras.json`, `sub-<ref>.json`, `poster`, `still`.
 */
class Downloads(private val dir: File, private val space: () -> Long, private val clock: () -> Long = System::currentTimeMillis) {
    private val index = File(dir, "index.json")
    private val lock = Any()
    private var shelf = load()
    private val _items = MutableStateFlow(shelf.items)
    val items: StateFlow<List<Download>> = _items.asStateFlow()
    private val running = Mutex()

    /** Bytes per second of what is being fetched. */
    val speed = MutableStateFlow(0.0)

    fun folder(d: Download) = File(dir, d.id)
    fun video(d: Download) = File(folder(d), "video")
    fun poster(d: Download) = File(folder(d), "poster")
    fun still(d: Download) = File(folder(d), "still")
    fun find(id: String) = shelf.items.firstOrNull { it.id == id }
    fun ready(mediaId: Int) = shelf.items.firstOrNull { it.mediaId == mediaId && it.done && video(it).isFile }
    fun of(mediaId: Int) = shelf.items.firstOrNull { it.mediaId == mediaId }
    val used: Long get() = shelf.items.sumOf { if (it.done) it.size else it.have }

    fun extras(d: Download): Extras? = runCatching { KopyoJson.decodeFromString<Extras>(File(folder(d), "extras.json").readText()) }.getOrNull()
    fun cues(d: Download, ref: String): List<Cue>? =
        runCatching { KopyoJson.decodeFromString<List<Cue>>(File(folder(d), "sub-${safe(ref)}.json").readText()) }.getOrNull()
    /** The subtitles that are here, not only announced. */
    fun subtitles(d: Download): List<Subtitle> = extras(d)?.subtitles.orEmpty().filter { File(folder(d), "sub-${safe(it.ref)}.json").isFile }

    // -- the list ------------------------------------------------------------------------------------------------
    private fun load(): Shelf {
        dir.mkdirs()
        val s = runCatching { KopyoJson.decodeFromString<Shelf>(index.readText()) }.getOrNull() ?: Shelf()
        val known = s.items.map { it.id }.toSet()
        dir.listFiles().orEmpty().filter { it.isDirectory && it.name !in known }.forEach { it.deleteRecursively() }
        // the count on file is older than the file itself when the app was killed
        return s.copy(items = s.items.map { if (it.done || it.job.isEmpty()) it else it.copy(have = File(File(dir, it.id), "video").length()) })
    }

    private fun change(save: Boolean = true, f: (Shelf) -> Shelf) = synchronized(lock) {
        shelf = f(shelf)
        _items.value = shelf.items
        if (save) {
            val tmp = File(dir, "index.tmp")
            FileOutputStream(tmp).use { it.write(KopyoJson.encodeToString(Shelf.serializer(), shelf).toByteArray()); it.fd.sync() }
            if (!tmp.renameTo(index)) throw IOException("The list of downloads could not be saved.")
        }
    }

    private fun edit(id: String, save: Boolean = true, f: (Download) -> Download) = change(save) { s -> s.copy(items = s.items.map { if (it.id == id) f(it) else it }) }

    /** What is there already, or on its way, is left as it is. */
    fun add(t: Title, episodes: List<Episode>, want: Quality, user: String) {
        val list = if (t.isShow) episodes.filter { it.here } else listOfNotNull(t.next?.let { Episode(media_id = it.media_id, duration = it.duration) })
        change { s ->
            val have = s.items.filter { it.state != DownloadState.Failed }.map { it.mediaId }.toSet()
            // one file can hold two episodes: once is enough
            val new = list.distinctBy { it.media_id }.filter { it.media_id !in have }
            val again = s.items.filter { it.state == DownloadState.Failed && new.any { n -> n.media_id == it.mediaId } }
            again.forEach { folder(it).deleteRecursively() }
            s.copy(items = s.items - again.toSet() + new.map {
                Download(UUID.randomUUID().toString(), it.media_id, t.key, t.imdb, t.kind, t.title, t.year, it.season, it.episode, it.name, it.duration, user, clock(), want)
            })
        }
    }

    fun pause(id: String) = edit(id) { if (it.active) it.copy(state = DownloadState.Paused) else it }
    fun resume(id: String) = edit(id) {
        if (it.state == DownloadState.Paused || it.state == DownloadState.Failed) it.copy(state = DownloadState.Waiting, error = "", restarts = 0) else it
    }

    /** The files go at once; the server's copy is dropped by [run], or goes by itself after three days. */
    fun remove(ids: Collection<String>) {
        val gone = shelf.items.filter { it.id in ids }
        change { s -> s.copy(items = s.items.filterNot { it.id in ids }) }
        gone.forEach { folder(it).deleteRecursively() }
        synchronized(lock) { orphans += gone.filter { it.job.isNotEmpty() && !it.done }.map { it.job } }
    }
    private val orphans = mutableSetOf<String>()

    fun clear() {
        remove(shelf.items.map { it.id })
        change { Shelf() }
    }

    // -- where people are ----------------------------------------------------------------------------------------
    /** Remember a place: on the phone at once, on the server when it can be reached ([flush]). [at] is by the server's clock. */
    fun saw(mediaId: Int, position: Double, at: Double, user: String) {
        if (position < 15) return
        change { s ->
            s.copy(items = s.items.map { if (it.mediaId == mediaId) place(it, position) else it },
                seen = s.seen.filterNot { it.mediaId == mediaId && it.user == user } + Seen(mediaId, position, at, user))
        }
    }

    private fun place(d: Download, position: Double): Download {
        val credits = extras(d)?.markers?.get("credits")?.firstOrNull()?.takeIf { it > d.duration * 0.5 }
        val watched = d.duration > 0 && position >= minOf(d.duration * WATCHED_AT, credits ?: Double.MAX_VALUE)
        return d.copy(position = if (watched) 0.0 else position, watched = watched)
    }

    fun pending(user: String) = shelf.seen.filter { it.user == user }

    /** Tell the server what it does not know yet. Throws when it can't be reached. */
    suspend fun flush(client: KopyoClient, user: String) {
        for (s in pending(user)) {
            try {
                client.progress(s.mediaId, s.position, s.at)
            } catch (e: ApiException) {
                if (e.code != 404 && e.code != 422) throw e                 // 404: the file is gone there, and with it the place
            }
            change { x -> x.copy(seen = x.seen - s) }
        }
    }

    /** What was watched elsewhere counts here too, unless this phone has news of its own. */
    suspend fun learn(client: KopyoClient, key: String, user: String) {
        val t = client.title(key)
        val own = pending(user).map { it.mediaId }.toSet()
        change { s ->
            s.copy(items = s.items.map { d ->
                if (d.key != key || d.user != user || d.mediaId in own) return@map d
                if (!d.isShow) return@map if (t.next?.media_id == d.mediaId) d.copy(position = t.position, watched = t.watched) else d
                t.episodes.firstOrNull { it.media_id == d.mediaId }?.let { d.copy(position = it.position, watched = it.watched) } ?: d
            })
        }
    }

    // -- the work ------------------------------------------------------------------------------------------------
    /**
     * Work until nothing is left to do. Throws an [ApiException] when the server is away or wants a sign-in: call it again
     * later. Safe to cancel at any point.
     */
    suspend fun run(client: KopyoClient, user: String, wait: Long = 3000) = running.withLock {
        try {
            coroutineScope {
                while (true) {
                    ensureActive()
                    synchronized(lock) { orphans.toList() }.forEach { job ->
                        quietly { client.offlineDrop(job) }
                        synchronized(lock) { orphans -= job }
                    }
                    val todo = shelf.items.filter { it.active && it.user == user }
                    if (todo.isEmpty()) break
                    todo.filter { it.job.isEmpty() }.take(maxOf(0, AHEAD - todo.count { it.job.isNotEmpty() })).forEach { ask(client, it) }
                    val next = look(client, user)
                    if (next == null) { delay(wait); continue }
                    // while this one is fetched, keep an eye on the ones being converted
                    val watch = launch { while (true) { delay(wait * 2); quietly { look(client, user) } } }
                    try { fetch(client, next) } finally { watch.cancel() }
                }
                shelf.items.filter { it.done && it.user == user && it.missing.isNotEmpty() && it.subTries < SUB_TRIES }.forEach { subs(client, it) }
            }
        } finally {
            speed.value = 0.0
        }
    }

    val hasWork get() = shelf.items.any { it.active || it.done && it.missing.isNotEmpty() && it.subTries < SUB_TRIES }

    private suspend fun quietly(f: suspend () -> Unit) {
        try { f() } catch (e: CancellationException) { throw e } catch (_: IOException) { }
    }

    private fun fail(id: String, why: String) = edit(id) { if (it.active) it.copy(state = DownloadState.Failed, error = why) else it }

    /** Order the file. */
    private suspend fun ask(client: KopyoClient, d: Download) {
        try {
            val p = pick(client.offlineOptions(d.mediaId), d.want)
            val job = client.offlineCreate(d.mediaId, p.height, p.codec, p.audio)
            video(d).delete()                                   // the rest of another file does not fit to this one
            var kept = false
            edit(d.id) {
                kept = it.active
                if (it.active) it.copy(job = job.id, height = p.height, codec = p.codec, size = if (job.size > 0) job.size else p.size, have = 0, part = 0.0) else it
            }
            if (!kept) quietly { client.offlineDrop(job.id) }
        } catch (e: ApiException) {
            if (e.code == 404 || e.code == 409) fail(d.id, e.message ?: "This is not available.") else if (e.code != 429) throw e
        }
    }

    /** Bring the list in line with the server's. Returns one that can be fetched. */
    private suspend fun look(client: KopyoClient, user: String): Download? {
        val jobs = client.offlineJobs().associateBy { it.id }
        change(save = false) { s ->
            s.copy(items = s.items.map { d ->
                if (!d.active || d.job.isEmpty() || d.user != user) return@map d
                val j = jobs[d.job]
                when {
                    j == null && d.restarts >= 3 -> d.copy(state = DownloadState.Failed, error = "The server lost this download several times.")
                    j == null -> d.copy(state = DownloadState.Waiting, job = "", have = 0, part = 0.0, restarts = d.restarts + 1)
                    j.state == "failed" -> d.copy(state = DownloadState.Failed, error = j.error.ifEmpty { "This file could not be converted." }, job = "")
                    j.state == "ready" -> if (d.state == DownloadState.Fetching) d else d.copy(state = DownloadState.Waiting, size = j.size, part = 1.0)
                    else -> d.copy(state = if (j.state == "converting") DownloadState.Converting else DownloadState.Waiting, part = j.progress)
                }
            })
        }
        return shelf.items.firstOrNull { it.active && it.user == user && it.job.isNotEmpty() && jobs[it.job]?.state == "ready" }
    }

    private suspend fun fetch(client: KopyoClient, d: Download) {
        val out = video(d)
        val into = folder(d)
        try {
            into.mkdirs()
            if (space() < d.size - out.length() + SPARE) return fail(d.id, "There is not enough room on this phone. It needs ${Say.size(d.size)}.")
            edit(d.id) { if (it.active) it.copy(state = DownloadState.Fetching) else it }
            if (!File(into, "extras.json").isFile) around(client, d)
            transfer(client, d, out)
            if (find(d.id)?.active != true) return
            val left = extras(d)?.let { wanted(it) }.orEmpty().map { it.ref }
            edit(d.id) { it.copy(state = DownloadState.Done, have = d.size, size = d.size, part = 1.0, job = "", missing = left) }
            quietly { client.offlineDrop(d.job) }
            find(d.id)?.let { subs(client, it) }
        } catch (e: ApiException) {
            // 404, 409, 416: that job is over, and what is here of it belongs to nothing any more
            if (e.code !in setOf(404, 409, 416)) throw e
            out.delete()
            edit(d.id) {
                if (!it.active) it else if (it.restarts >= 3) it.copy(state = DownloadState.Failed, error = e.message ?: "The server lost this download.")
                else it.copy(state = DownloadState.Waiting, job = "", have = 0, part = 0.0, restarts = it.restarts + 1)
            }
        } finally {
            speed.value = 0.0
            if (find(d.id) == null) into.deleteRecursively()    // removed while it was being written
        }
    }

    private suspend fun transfer(client: KopyoClient, d: Download, out: File) = withContext(Dispatchers.IO) {
        if (out.length() > d.size) out.delete()
        var at = out.length()
        if (at == d.size) return@withContext
        client.offlineFile(d.job, at).use { r ->
            if (at > 0 && r.code != 206) { out.delete(); at = 0 }
            val whole = if (r.code == 206) r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() else r.body.contentLength()
            if (whole != d.size) throw ApiException(409, "The file on the server changed.")
            FileOutputStream(out, true).use { f ->
                val buffer = ByteArray(256 * 1024)
                val source = r.body.byteStream()
                var told = clock()
                var before = at
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = try { source.read(buffer) } catch (e: IOException) { throw KopyoClient.translate(e) }
                    if (n < 0) break
                    try { f.write(buffer, 0, n) } catch (e: IOException) {
                        fail(d.id, "The file could not be saved. Is this phone full?")
                        return@withContext
                    }
                    at += n
                    val now = clock()
                    if (now - told >= 500) {
                        if (find(d.id)?.active != true) return@withContext        // paused or removed
                        speed.value = (at - before) * 1000.0 / (now - told)
                        told = now
                        before = at
                        edit(d.id, save = false) { it.copy(have = at) }
                    }
                }
                f.fd.sync()
            }
        }
        if (out.length() != d.size) throw ApiException(ApiException.UNREACHABLE, "The connection broke.")
    }

    /** What the player needs besides the video. Pictures are nice to have. */
    private suspend fun around(client: KopyoClient, d: Download) {
        val x = client.extras(d.mediaId)
        val into = folder(d)
        if (d.imdb.isNotEmpty()) {
            quietly { File(into, "poster").writeBytes(client.bytes("/api/img/${d.imdb}/poster")) }
            quietly { File(into, "still").writeBytes(client.bytes(if (d.isShow) "/api/img/${d.imdb}/${d.season}/${d.episode}" else "/api/img/${d.imdb}/backdrop")) }
        }
        File(into, "extras.json").writeText(KopyoJson.encodeToString(Extras.serializer(), x))
    }

    private suspend fun subs(client: KopyoClient, d: Download) {
        val left = d.missing.toMutableList()
        for (ref in d.missing) {
            quietly {
                val cues = try { client.cues(d.mediaId, ref) } catch (e: ApiException) {
                    if (e.code == 404) left -= ref                  // replaced or removed there
                    throw e
                }
                File(folder(d), "sub-${safe(ref)}.json").writeText(KopyoJson.encodeToString(cues))
                left -= ref
            }
        }
        if (find(d.id) == null) folder(d).deleteRecursively()
        edit(d.id) { it.copy(missing = left, subTries = it.subTries + 1) }
    }

    /** Look for subtitles again, for example after new ones were found on the server. */
    suspend fun refreshSubtitles(client: KopyoClient, d: Download) {
        val x = client.extras(d.mediaId)
        File(folder(d), "extras.json").writeText(KopyoJson.encodeToString(Extras.serializer(), x))
        val here = subtitles(d).map { it.ref }
        edit(d.id) { it.copy(missing = wanted(x).map { s -> s.ref } - here.toSet(), subTries = 0) }
        find(d.id)?.let { subs(client, it) }
    }

    companion object {
        const val AHEAD = 4                                         // jobs at the server at the same time
        const val SPARE = 200L * 1024 * 1024
        const val SUB_TRIES = 8
        const val WATCHED_AT = 0.92

        private fun safe(ref: String) = ref.filter { it.isLetterOrDigit() }

        /** The languages people chose on the server, English and the phone's own. If that finds none: what there is. */
        fun wanted(x: Extras): List<Subtitle> {
            val langs = (x.languages + "en" + java.util.Locale.getDefault().language).toSet()
            return x.subtitles.filter { it.lang in langs }.ifEmpty { x.subtitles }.take(12)
        }
    }
}
