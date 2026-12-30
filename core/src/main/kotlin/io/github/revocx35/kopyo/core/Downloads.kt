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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executor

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

/** A subtitle delay that the server does not know yet. */
@Serializable data class Delayed(val mediaId: Int, val key: String, val lang: String, val delay: SubDelay, val user: String)

/** A job at the server that nobody needs any more. */
@Serializable data class Drop(val job: String, val user: String)

@Serializable private data class Shelf(val items: List<Download> = emptyList(), val seen: List<Seen> = emptyList(), val drops: List<Drop> = emptyList(),
                                       val delays: List<Delayed> = emptyList(),
                                       val version: Int = 1)

/** What to ask the server for: height 0 is the original. */
data class Pick(val height: Int, val codec: String, val size: Long, val audio: Int?)

/**
 * The best match for a wish. Episodes of one season differ: a size that is not offered would hardly be smaller than the
 * original, or larger than the picture is, so the original or the next smaller one takes its place.
 */
fun pick(o: OfflineOptions, want: Quality): Pick {
    val embedded = o.audios.filter { it.source == "video" }.ifEmpty { o.audios }
    val embTrack = embedded.firstOrNull { want.audio.isNotEmpty() && it.lang == want.audio } ?: embedded.firstOrNull { it.default } ?: embedded.firstOrNull()
    val anyTrack = o.audios.firstOrNull { want.audio.isNotEmpty() && it.lang == want.audio } ?: o.audios.firstOrNull { it.default } ?: o.audios.firstOrNull()
    val original = Pick(0, "", o.original.size, embTrack?.index)
    if (want.height == 0) return original
    fun at(codec: String) = o.smaller.filter { it.codec == codec && it.height <= want.height }.maxByOrNull { it.height }
    val best = at(want.codec) ?: at("h264") ?: return original
    // nothing at that height, and the original is no larger than that anyway (unless an external dub was requested)
    if (best.height < want.height && o.original.height <= want.height && anyTrack?.source == "video") return original
    return Pick(best.height, best.codec, best.size, anyTrack?.index)
}

/**
 * The films on this phone: the list, the files, and the work of getting them. The server converts one after the other;
 * this side asks for the next few, fetches what is ready, and goes on where it stopped after a break.
 *
 * Every item has a folder: `video`, `extras.json`, `sub-<ref>.json`, `poster`, `still`, and `item.json` once it is complete, so
 * that the films survive a damaged list.
 *
 * Everything belongs to somebody: `user` is an account on one server. Only what belongs to [owner] is shown and played.
 * [disk] writes the list; the app uses a thread of its own, because the screen changes the list too.
 */
class Downloads(private val dir: File, private val space: () -> Long, private val clock: () -> Long = System::currentTimeMillis,
                private val disk: Executor = Executor { it.run() }) {
    private val index = File(dir, "index.json")
    private val lock = Any()
    private val files = Any()
    /** One at a time: a delay for the show must not arrive after a newer one for an episode. */
    private val telling = Mutex()
    private var shelf = load()
    /** Whose downloads these are right now. The last one stays while nobody is signed in. */
    @Volatile var owner = ""
        set(v) { field = v; synchronized(lock) { show() } }
    private val _items = MutableStateFlow(emptyList<Download>())
    val items: StateFlow<List<Download>> = _items.asStateFlow()
    private val running = Mutex()

    /** Bytes per second of what is being fetched. */
    val speed = MutableStateFlow(0.0)

    fun folder(d: Download) = File(dir, d.id)
    fun video(d: Download) = File(folder(d), "video")
    fun poster(d: Download) = File(folder(d), "poster")
    fun still(d: Download) = File(folder(d), "still")
    fun find(id: String) = shelf.items.firstOrNull { it.id == id }
    fun ready(mediaId: Int) = shelf.items.firstOrNull { it.mediaId == mediaId && it.user == owner && it.done && video(it).isFile }
    val used: Long get() = shelf.items.filter { it.user == owner }.sumOf { if (it.done) it.size else it.have }
    /** What other accounts keep on this phone. */
    val others: Long get() = shelf.items.filter { it.user != owner }.sumOf { if (it.done) it.size else it.have }

    fun extras(d: Download): Extras? = runCatching { KopyoJson.decodeFromString<Extras>(File(folder(d), "extras.json").readText()) }.getOrNull()
    fun cues(d: Download, ref: String): List<Cue>? =
        runCatching { KopyoJson.decodeFromString<List<Cue>>(File(folder(d), "sub-${safe(ref)}.json").readText()) }.getOrNull()
    /** The subtitles that are here, not only announced. */
    fun subtitles(d: Download): List<Subtitle> = extras(d)?.subtitles.orEmpty().filter { File(folder(d), "sub-${safe(it.ref)}.json").isFile }

    // -- the list ------------------------------------------------------------------------------------------------
    private fun load(): Shelf {
        dir.mkdirs()
        val s = try {
            KopyoJson.decodeFromString<Shelf>(index.readText())
        } catch (_: Exception) {
            // The first start, or a damaged list. The films are more precious than the list: take what is complete.
            if (index.exists()) index.renameTo(File(dir, "index.bad"))
            return Shelf(dir.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { complete(it.name) }.sortedBy { it.added })
        }
        val known = s.items.map { it.id }.toSet()
        dir.listFiles().orEmpty().filter { it.isDirectory && it.name !in known }.forEach { it.deleteRecursively() }
        return s.copy(items = s.items.mapNotNull {
            when {
                // the list on disk is a moment older than the files when the app was killed
                it.done -> it.takeIf { d -> video(d).isFile }
                else -> complete(it.id) ?: if (it.job.isEmpty()) it else it.copy(have = video(it).length())
            }
        })
    }

    private fun complete(id: String): Download? =
        runCatching { KopyoJson.decodeFromString<Download>(File(File(dir, id), "item.json").readText()) }.getOrNull()?.takeIf { it.id == id && it.done && video(it).length() == it.size }

    private fun show() { _items.value = shelf.items.filter { it.user == owner } }

    private fun change(save: Boolean = true, f: (Shelf) -> Shelf) = synchronized(lock) {
        val was = shelf
        shelf = f(was)
        if (shelf == was) return@synchronized
        show()
        if (save) disk.execute { write() }
    }

    /** A full disk must not stop anything: the list is written with the next change, and [load] copes with an older one. */
    private fun write() = synchronized(index) {
        try {
            val tmp = File(dir, "index.tmp")
            FileOutputStream(tmp).use { it.write(KopyoJson.encodeToString(Shelf.serializer(), shelf).toByteArray()); it.fd.sync() }
            tmp.renameTo(index)
        } catch (_: IOException) { false }
    }

    private fun edit(id: String, save: Boolean = true, f: (Download) -> Download) = change(save) { s -> s.copy(items = s.items.map { if (it.id == id) f(it) else it }) }

    /** What is there already, or on its way, is left as it is. */
    fun add(t: Title, episodes: List<Episode>, want: Quality, user: String) {
        val list = if (t.isShow) episodes.filter { it.here } else listOfNotNull(t.next?.let { Episode(media_id = it.media_id, duration = it.duration) })
        change { s ->
            val have = s.items.filter { it.user == user && it.state != DownloadState.Failed }.map { it.mediaId }.toSet()
            // one file can hold two episodes: once is enough
            val new = list.distinctBy { it.media_id }.filter { it.media_id !in have }
            val again = s.items.filter { it.user == user && it.state == DownloadState.Failed && new.any { n -> n.media_id == it.mediaId } }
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

    /** The files go at once, the server's copy with the next [run]. */
    fun remove(ids: Collection<String>) {
        val gone = shelf.items.filter { it.id in ids }
        change { s -> s.copy(items = s.items.filterNot { it.id in ids }, drops = s.drops + gone.filter { it.job.isNotEmpty() }.map { Drop(it.job, it.user) }) }
        gone.forEach { folder(it).deleteRecursively() }
    }

    /** Wait until the work has stopped. Cancel it first. */
    suspend fun idle() { withTimeoutOrNull(10_000) { running.withLock { } } }

    /** Forget everything of an account. */
    suspend fun clear(user: String) {
        remove(shelf.items.filter { it.user == user }.map { it.id })
        change { s -> s.copy(seen = s.seen.filterNot { it.user == user }, drops = s.drops.filterNot { it.user == user }, delays = s.delays.filterNot { it.user == user }) }
    }

    /** Forget what other accounts keep here. Their copies on the server go by themselves. */
    suspend fun clearOthers() = shelf.items.map { it.user }.distinct().filter { it != owner }.forEach { clear(it) }

    // -- where people are ----------------------------------------------------------------------------------------
    /** Remember a place: on the phone at once, on the server when it can be reached ([flush]). [at] is by the server's clock. */
    fun saw(mediaId: Int, position: Double, at: Double, user: String) {
        if (position < 15) return
        change { s ->
            if (s.seen.any { it.mediaId == mediaId && it.user == user && it.at > at }) return@change s          // two saves overtook each other
            s.copy(items = s.items.map { if (it.mediaId == mediaId && it.user == user) place(it, position) else it },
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
    suspend fun flush(client: KopyoClient, user: String) = telling.withLock {
        for (s in pending(user)) {
            try {
                client.progress(s.mediaId, s.position, s.at)
            } catch (e: ApiException) {
                if (e.code != 404 && e.code != 422) throw e                 // 404: the file is gone there, and with it the place
            }
            change { x -> x.copy(seen = x.seen - s) }
        }
        // in the order they were made: one for the show replaces those of its episodes
        for (d in shelf.delays.filter { it.user == user }) {
            try {
                client.delay(d.mediaId, d.lang, d.delay)
            } catch (e: ApiException) {
                if (e.code !in setOf(404, 405, 422)) throw e        // the file is gone, or the server too old
            }
            change { x -> x.copy(delays = x.delays - d) }
        }
    }

    // -- subtitle delays -----------------------------------------------------------------------------------------
    /** Remember a delay for [x]: for the server ([flush]), and for every download it counts for. Reads and writes files. */
    fun delay(x: Extras, lang: String, d: SubDelay, user: String) {
        change { s ->
            val same = { o: Delayed -> o.mediaId == x.media_id && o.lang == lang && o.user == user && o.delay.scope == d.scope }
            s.copy(delays = s.delays.filterNot(same) + Delayed(x.media_id, x.key, lang, d, user))
        }
        shelf.items.filter { it.user == user && it.key == x.key && when (d.scope) {
            "show" -> true
            "season" -> it.season == x.season
            else -> it.season == x.season && it.episode == x.episode
        } }.forEach { i -> rewrite(i) { e -> e.copy(delays = e.delays.orEmpty() + (lang to d)) } }
    }

    /** Take over the delays the server knows, unless this phone has news of its own for that title. */
    suspend fun learnDelays(client: KopyoClient, d: Download) {
        val new = client.extras(d.mediaId)
        val own = shelf.delays.any { it.user == d.user && it.key == d.key }
        rewrite(d) { it.copy(delays = if (own) it.delays else new.delays ?: it.delays, names = new.names.ifEmpty { it.names }) }
    }

    /** Keep a subtitle that the server got after the film was downloaded. */
    suspend fun keep(client: KopyoClient, d: Download, s: Subtitle) {
        val cues = client.cues(d.mediaId, s.ref)
        if (find(d.id) == null) return
        try { File(folder(d), "sub-${safe(s.ref)}.json").writeText(KopyoJson.encodeToString(cues)) } catch (_: IOException) { return }
        rewrite(d) { it.copy(subtitles = it.subtitles.filterNot { o -> o.ref == s.ref } + s) }
    }

    private fun rewrite(d: Download, f: (Extras) -> Extras) = synchronized(files) {
        val was = extras(d) ?: return@synchronized
        val x = f(was)
        if (x == was) return@synchronized
        try {
            val tmp = File(folder(d), "extras.tmp")
            tmp.writeText(KopyoJson.encodeToString(Extras.serializer(), x))
            tmp.renameTo(File(folder(d), "extras.json"))
        } catch (_: IOException) { }                                // a full phone: it counts until the player closes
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
                    drop(client, user)
                    val todo = shelf.items.filter { it.active && it.user == user }
                    if (todo.isEmpty()) break
                    todo.filter { it.job.isEmpty() }.take(maxOf(0, AHEAD - todo.count { it.job.isNotEmpty() })).forEach { ask(client, it) }
                    val next = look(client, user)
                    if (next == null) { delay(wait); continue }
                    // while this one is fetched, keep an eye on the ones being converted
                    val watch = launch { while (true) { delay(wait * 2); quietly { look(client, user) } } }
                    try { fetch(client, next) } finally { watch.cancel() }
                }
                drop(client, user)
                shelf.items.filter { it.done && it.user == user && it.missing.isNotEmpty() && it.subTries < SUB_TRIES }.forEach { subs(client, it) }
            }
        } finally {
            speed.value = 0.0
        }
    }

    val hasWork get() = shelf.drops.any { it.user == owner } ||
        shelf.items.any { it.user == owner && (it.active || it.done && it.missing.isNotEmpty() && it.subTries < SUB_TRIES) }
    val busy get() = running.isLocked

    /** Tell the server which jobs are over. What it does not hear is said again later. */
    private suspend fun drop(client: KopyoClient, user: String) {
        for (x in shelf.drops.filter { it.user == user }) {
            try { client.offlineDrop(x.job) } catch (e: ApiException) { if (e.code != 404) { if (e.passing) return else throw e } }
            change { s -> s.copy(drops = s.drops - x) }
        }
    }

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
            if (!kept) change { s -> s.copy(drops = s.drops + Drop(job.id, d.user)) }
        } catch (e: ApiException) {
            if (e.code == 404 || e.code == 409) fail(d.id, e.message ?: "This is not available.") else if (e.code != 429) throw e
        }
    }

    /** Bring the list in line with the server's. Returns one that can be fetched. */
    private suspend fun look(client: KopyoClient, user: String): Download? {
        val jobs = client.offlineJobs().associateBy { it.id }
        val before = shelf.items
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
        // how far it is changes all the time, anything else must be known after a restart too
        fun lasting(l: List<Download>) = l.map { listOf(it.id, it.state, it.job, it.restarts, it.size) }
        if (lasting(before) != lasting(shelf.items)) disk.execute { write() }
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
            if (!transfer(client, d, out)) return
            val left = extras(d)?.let { wanted(it) }.orEmpty().map { it.ref }
            val now = find(d.id)?.takeIf { it.active && it.job == d.job } ?: return
            val whole = now.copy(state = DownloadState.Done, have = d.size, size = d.size, part = 1.0, job = "", missing = left)
            File(into, "item.json").writeText(KopyoJson.encodeToString(Download.serializer(), whole))
            change { s -> if (s.items.none { it.id == d.id && it.active && it.job == d.job }) s else
                s.copy(items = s.items.map { if (it.id == d.id) whole else it }, drops = s.drops + Drop(d.job, d.user)) }
            find(d.id)?.let { subs(client, it) }
        } catch (e: ApiException) {
            // 404, 409, 416: that job is over, and what is here of it belongs to nothing any more
            if (e.code !in setOf(404, 409, 416)) throw e
            out.delete()
            edit(d.id) {
                if (!it.active) it else if (it.restarts >= 3) it.copy(state = DownloadState.Failed, error = e.message ?: "The server lost this download.")
                else it.copy(state = DownloadState.Waiting, job = "", have = 0, part = 0.0, restarts = it.restarts + 1)
            }
        } catch (_: IOException) {
            fail(d.id, "The file could not be saved. Is this phone full?")
        } finally {
            speed.value = 0.0
            if (find(d.id) == null) into.deleteRecursively()    // removed while it was being written
        }
    }

    /** True when the whole file is here, false when it was paused or removed meanwhile. */
    private suspend fun transfer(client: KopyoClient, d: Download, out: File): Boolean = withContext(Dispatchers.IO) {
        if (out.length() > d.size) out.delete()
        var at = out.length()
        if (at == d.size) return@withContext true
        client.offlineFile(d.job, at).use { r ->
            // exactly the rest that was asked for, or all of it again: anything else would make a file that is broken inside
            val rest = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(r.header("Content-Range").orEmpty())?.destructured?.toList()?.map { it.toLong() }
            when {
                r.code == 200 && r.body.contentLength() == d.size -> { out.delete(); at = 0 }
                r.code == 206 && at > 0 && rest == listOf(at, d.size - 1, d.size) -> Unit
                else -> throw ApiException(409, "The file on the server changed.")
            }
            FileOutputStream(out, true).use { f ->
                val buffer = ByteArray(256 * 1024)
                val source = r.body.byteStream()
                var told = clock()
                var before = at
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = try { source.read(buffer) } catch (e: IOException) { throw KopyoClient.translate(e) }
                    if (n < 0) break
                    if (at + n > d.size) throw ApiException(409, "The file on the server changed.")
                    f.write(buffer, 0, n)
                    at += n
                    val now = clock()
                    if (now - told >= 500) {
                        if (find(d.id)?.let { it.active && it.job == d.job } != true) return@withContext false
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
        true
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
