package io.github.revocx35.kopyo.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.AudioTrack
import io.github.revocx35.kopyo.core.Cue
import io.github.revocx35.kopyo.core.Download
import io.github.revocx35.kopyo.core.DubJob
import io.github.revocx35.kopyo.core.Extras
import io.github.revocx35.kopyo.core.KopyoClient
import io.github.revocx35.kopyo.core.Next
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Stream
import io.github.revocx35.kopyo.core.SubDelay
import io.github.revocx35.kopyo.core.Subtitle
import io.github.revocx35.kopyo.core.textAt
import io.github.revocx35.kopyo.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Plays one video after the other: the copy on this phone when there is one, else from the server.
 *
 * The clock on screen is the film's own: `offset` (where the server started this stream) + the player's. A far seek, another
 * quality or another sound track starts a new stream; the newest wins ([wave]). The rules are those of the page's player.js.
 */
class PlayerModel(private val context: Context, private val graph: AppGraph, private val scope: CoroutineScope, private val leave: () -> Unit) {
    // -- what the screen shows
    var title by mutableStateOf("")
    var below by mutableStateOf("")
    var duration by mutableStateOf(0.0)
    var position by mutableStateOf(0.0)
    var buffered by mutableStateOf(0.0)
    var loading by mutableStateOf(true)
    var playing by mutableStateOf(true)                             // what the viewer wants, not what the player does
    var error by mutableStateOf<String?>(null)
    var cue by mutableStateOf("")
    var offer by mutableStateOf("")                                 // "", intro, credits, next
    var ratio by mutableStateOf(16 / 9f)
    var subtitles by mutableStateOf<List<Subtitle>>(emptyList())
    var subtitle by mutableStateOf<Subtitle?>(null)
    var delay by mutableStateOf(SubDelay())
    var extras by mutableStateOf<Extras?>(null)
    /** The language to fetch, and whether that is being asked right now. */
    var wanted by mutableStateOf("en")
    var asking by mutableStateOf(false)
    var wantedDub by mutableStateOf("en")
    var askingDub by mutableStateOf(false)
    var dubsActive by mutableStateOf<List<DubJob>>(emptyList())
    var audios by mutableStateOf<List<AudioTrack>>(emptyList())
    var audio by mutableStateOf<Int?>(null)
    var quality by mutableStateOf(0)
    var stream by mutableStateOf<Stream?>(null)
    var local by mutableStateOf<Download?>(null)
    var next by mutableStateOf(0)
    var markers by mutableStateOf<Map<String, List<Double>>>(emptyMap())
    var note by mutableStateOf("")                                  // said for a moment

    var captions by mutableStateOf(graph.prefs.captions)
        private set
    fun style(value: io.github.revocx35.kopyo.data.CaptionStyle) {
        captions = value
        graph.prefs.captions = value
    }

    private var mediaId = 0
    private val who = graph.downloads.owner                         // a place counts for the one who began to watch
    private var away = false                                        // not on screen, not even as a small window
    private var retry: Job? = null
    private var offset = 0.0
    private var target: Double? = null
    private var wave = 0
    private var tries = 0
    private var lastBreak = 0L
    private var over = false
    private var saved = 0.0
    private var skipMode = "button"
    private val skipped = mutableSetOf<String>()
    private var cues: List<Cue> = emptyList()
    private var opening: Job? = null
    private var dubPoller: Job? = null
    private var dubChosen = false
    private val client: KopyoClient? get() = graph.client.value

    val player: ExoPlayer = ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true).setMediaCodecSelector { mime, secure, tunneling ->
        MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling).let { all -> if (softly) all.sortedBy { !it.softwareOnly } else all }
    })
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(40_000, 60_000, 1_000, 2_000).setBackBuffer(30_000, true).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    /** For headphones, the lock screen and the small window: they seek on the film's clock too. */
    private val session = MediaSession.Builder(context, object : ForwardingPlayer(player) {
        override fun getCurrentPosition() = (now() * 1000).toLong()
        override fun getContentPosition() = currentPosition
        override fun getBufferedPosition() = (offset * 1000).toLong() + super.getBufferedPosition()
        override fun getContentBufferedPosition() = bufferedPosition
        override fun getDuration() = (this@PlayerModel.duration * 1000).toLong()
        override fun getContentDuration() = duration
        override fun isCurrentMediaItemLive() = false
        override fun isCurrentMediaItemSeekable() = true
        override fun seekTo(positionMs: Long) = seek(positionMs / 1000.0)
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) = seek(positionMs / 1000.0)
        override fun seekForward() = jump(10)
        override fun seekBack() = jump(-10)
        override fun play() = want(true)
        override fun pause() = want(false)
        override fun setPlayWhenReady(playWhenReady: Boolean) = want(playWhenReady)
    }).setId("kopyo-player").build()

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                loading = state == Player.STATE_BUFFERING || state == Player.STATE_IDLE && error == null
                if (state == Player.STATE_READY) target = null
                if (state == Player.STATE_ENDED) ended()
            }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
                // a call, or headphones that were pulled out
                if (!on && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) { playing = false; save() }
            }
            override fun onVideoSizeChanged(v: VideoSize) { if (v.height > 0) ratio = v.width * v.pixelWidthHeightRatio / v.height }
            override fun onTracksChanged(t: Tracks) { if (local != null) localAudio(t) }
            override fun onPlayerError(e: PlaybackException) = broke(e.errorCode in 4000..4999)
        })
        scope.launch { while (isActive) { tick(); delay(200) } }
        scope.launch { while (isActive) { delay(12_000); beat() } }
    }

    fun now(): Double = target ?: (offset + player.currentPosition / 1000.0).let { if (duration > 0) min(duration, it) else it }

    // -- opening -----------------------------------------------------------------------------------------------------
    fun open(id: Int) {
        if (id == mediaId && error == null) return
        close()
        mediaId = id
        error = null; loading = true; playing = true; over = false; offer = ""; cue = ""; cues = emptyList(); subtitle = null; delay = SubDelay(); extras = null; subtitles = emptyList(); dubsActive = emptyList(); dubChosen = false; picks++
        tries = 0; saved = 0.0; offset = 0.0; target = null; next = 0; markers = emptyMap(); skipped.clear(); audios = emptyList(); audio = null
        quality = if (graph.metered) graph.prefs.streamMobile else graph.prefs.streamWifi
        val here = graph.downloads.ready(id)
        local = here
        opening = scope.launch { graph.kept(); if (here != null) fromPhone(here) else fromServer() }
    }

    private fun describe(x: Extras, name: String, year: Int?) {
        extras = x
        delays = x.delays.orEmpty()
        dubsActive = x.dubs_active
        title = x.title
        below = if (x.kind == "show") listOf(Say.code(x.season, x.episode), name).filter { it.isNotEmpty() }.joinToString("  ·  ") else year?.toString().orEmpty()
        markers = x.markers.filterValues { it.size == 2 }
        skipMode = x.skip_mode
        if (duration <= 0) duration = x.duration
    }

    private suspend fun fromPhone(d: Download) {
        duration = d.duration
        val x = withContext(Dispatchers.IO) { graph.downloads.extras(d) } ?: Extras(d.mediaId, title = d.title, kind = d.kind, season = d.season, episode = d.episode, duration = d.duration)
        describe(x.copy(title = d.title), d.name, d.year)
        subtitles = withContext(Dispatchers.IO) { graph.downloads.subtitles(d) }
        // where it was left on another device, when that can be found out quickly
        client?.takeIf { graph.me.value != null }?.let { c -> withTimeoutOrNull(2000) { withContext(Dispatchers.IO) { runCatching { graph.downloads.learn(c, d.key, who); graph.downloads.learnDelays(c, d) } } } }
        withContext(Dispatchers.IO) { graph.downloads.extras(d) }?.let { delays = it.delays.orEmpty(); extras = extras?.copy(names = it.names) }
        extras?.let { offerLanguage(it) }
        val start = graph.downloads.find(d.id)?.position ?: 0.0
        next = after(d, x.next)
        if (d.want.audio.isNotEmpty()) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(d.want.audio).build()
        player.setMediaItem(item(graph.downloads.video(d).toUri().toString()), (start * 1000).toLong())
        player.playWhenReady = playing
        player.prepare()
        firstSubtitle(x.languages, d.want.audio)
    }

    /** The episode that really follows: from this phone, else from the server. Never one further on. */
    private fun after(d: Download, told: Next?): Int {
        if (!d.isShow) return 0
        fun here(season: Int, episode: Int) = graph.downloads.items.value.firstOrNull { it.done && it.key == d.key && it.season == season && it.episode == episode }?.mediaId
        if (told != null && told.media_id != 0)
            return graph.downloads.ready(told.media_id)?.mediaId ?: if (graph.trouble.value == null && graph.me.value != null) told.media_id else 0
        // it was the last one when it was downloaded
        return here(d.season, d.episode + 1) ?: here(d.season + 1, 1) ?: 0
    }

    private suspend fun fromServer() {
        val c = client ?: return
        try {
            val x = c.extras(mediaId)
            graph.prefs.ahead = x.now - System.currentTimeMillis() / 1000.0
            val t = runCatching { c.title(x.key) }.getOrNull()
            val e = t?.episodes?.firstOrNull { it.season == x.season && it.episode == x.episode }
            describe(x, e?.name.orEmpty(), t?.year)
            subtitles = x.subtitles
            offerLanguage(x)
            next = x.next?.media_id ?: 0
            val start = if (x.kind == "show") e?.position?.takeIf { !e.watched } else t?.position?.takeIf { !t.watched }
            begin(start ?: 0.0)
            if (x.dubs_active.isNotEmpty()) ensureDubPolling()
            firstSubtitle(x.languages, stream?.audios?.firstOrNull { it.index == audio }?.lang.orEmpty())
        } catch (e: ApiException) { fail(e.message ?: "") }
    }

    private fun item(uri: String) = MediaItem.Builder().setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(below).build())
        // it only looks like a live stream while the server is still making it
        .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build()).build()

    // -- the server's stream -----------------------------------------------------------------------------------------
    private suspend fun begin(at: Double) {
        val c = client ?: return
        val mine = ++wave
        loading = true
        target = at
        stream?.let { old -> stream = null; drop(c, old) }
        try {
            val s = c.play(mediaId, at, graph.caps.all, quality, audio)
            if (mine != wave) drop(c, s) else use(s, at)
        } catch (e: ApiException) { if (mine == wave) fail(e.message ?: "") }
    }

    private fun drop(c: KopyoClient, s: Stream) { graph.scope.launch { runCatching { c.stop(s.id) } } }

    private fun use(s: Stream, at: Double) {
        val c = client ?: return
        stream = s
        if (s.duration > 0) duration = s.duration
        offset = s.offset
        audio = s.audio
        audios = s.audios
        if (!dubChosen) extras?.let { offerDubLang(it) }
        val data = OkHttpDataSource.Factory(graph.http)
        val item = item(c.url(s.url).toString())
        val source = if (s.direct) ProgressiveMediaSource.Factory(data).createMediaSource(item) else HlsMediaSource.Factory(data).createMediaSource(item)
        player.setMediaSource(source, (max(0.0, at - offset) * 1000).toLong())
        player.playWhenReady = playing
        player.prepare()
    }

    fun seek(to: Double, change: Boolean = false) {
        val at = to.coerceIn(0.0, max(0.0, duration - 1))
        over = false
        position = at
        if (local != null) { target = at; player.seekTo((at * 1000).toLong()); if (playing) player.play(); return }
        val s = stream
        val inside = at - offset
        val waiting = retry?.isActive == true
        retry?.cancel()
        val near = !waiting && s != null && (s.direct || inside * 1000 <= player.bufferedPosition - 500 && inside * 1000 >= player.currentPosition - 25_000 && inside >= 0)
        if (!change && near && target == null) { target = at; player.seekTo((inside * 1000).toLong()); if (playing) player.play(); return }
        val c = client ?: return
        if (s == null || waiting) { scope.launch { begin(at) }; return }
        val mine = ++wave
        target = at
        loading = true
        player.pause()
        scope.launch {
            var turn = 0
            while (mine == wave) {
                try {
                    val n = c.seek(s.id, at, quality, audio)
                    if (mine == wave) use(n, at)
                    return@launch
                } catch (e: ApiException) {
                    if (mine != wave) return@launch
                    // 409: an older jump reached the server after this one and won there. Ask again.
                    if (e.code == 409 && turn++ < 3) { delay(200); continue }
                    if (e.code in setOf(404, 409, 500)) { stream = null; begin(at) } else fail(e.message ?: "")
                    return@launch
                }
            }
        }
    }

    private var jumpTo: Double? = null
    private var jumping: Job? = null
    /** Several quick taps make one jump. */
    fun jump(by: Int) {
        val to = ((jumpTo ?: now()) + by).coerceIn(0.0, max(0.0, duration - 1))
        jumpTo = to
        position = to
        jumping?.cancel()
        jumping = scope.launch { delay(280); jumpTo = null; seek(to) }
    }

    fun want(on: Boolean) {
        playing = on
        if (on && over) seek(0.0) else if (on && local == null && stream == null && !loading && error == null) scope.launch { begin(position) }
        else if (on) player.play() else { player.pause(); save() }
    }

    fun quality(height: Int) {
        quality = height
        if (graph.metered) graph.prefs.streamMobile = height else graph.prefs.streamWifi = height
        seek(now(), change = true)
    }

    fun audio(index: Int) {
        audio = index
        if (local == null) return seek(now(), change = true)
        val g = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.getOrNull(index) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
    }

    private fun localAudio(t: Tracks) {
        val groups = t.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        audios = groups.mapIndexed { i, g -> g.getTrackFormat(0).let { f -> AudioTrack(i, f.language.orEmpty().substringBefore('-').takeIf { it != "und" }.orEmpty(), f.label.orEmpty(), f.channelCount.takeIf { it > 0 } ?: 2, g.isTrackSupported(0).toString()) } }
        audio = groups.indexOfFirst { it.isSelected }.takeIf { it >= 0 }
    }

    // -- trouble -----------------------------------------------------------------------------------------------------
    private fun fail(why: String) { loading = false; error = why; player.stop() }

    private fun broke(decoder: Boolean = false) {
        if (decoder && !softly) {
            softly = true
            val at = now()
            if (local == null) later(0, at) else { target = at; player.seekTo((at * 1000).toLong()); player.prepare() }
            return
        }
        if (local != null) return fail("This phone can't play this file. Remove it and download a smaller size, which always works.")
        if (System.currentTimeMillis() - lastBreak > 60_000) tries = 0
        lastBreak = System.currentTimeMillis()
        val at = now()
        if (tries++ < 3) later(300L * tries, at) else fail(if (decoder) "This phone can't show this video. Try a lower quality." else "The stream stopped. The connection may be weak, or the server is busy.")
    }

    /** Another stream from there, unless the viewer went somewhere else meanwhile. */
    private fun later(wait: Long, at: Double) {
        val mine = wave
        val id = mediaId
        retry?.cancel()
        retry = scope.launch { delay(wait); if (mine == wave && id == mediaId) begin(at) }
    }

    fun again() {
        val id = mediaId
        val at = position
        tries = 0
        error = null
        if (local == null && title.isNotEmpty()) scope.launch { begin(at) } else { mediaId = 0; open(id) }
    }

    private fun ended() {
        if (duration > 0 && now() < duration - 30 && local == null) return broke()        // a stream that ended too early
        if (over) return
        over = true
        val end = max(duration, now())
        saved = end
        graph.saw(mediaId, end, who)
        if (next != 0) open(next) else leave()
    }

    // -- the clock ---------------------------------------------------------------------------------------------------
    private fun tick() {
        if (jumpTo == null) position = now()
        buffered = offset + player.bufferedPosition / 1000.0
        val p = position
        cue = if (subtitle == null || target != null) "" else textAt(cues, p - delay.seconds)
        if (target == null && player.isPlaying) offers(p)
    }

    private fun offers(p: Double) {
        var want = ""
        for ((k, m) in markers) {
            val (a, b) = m
            if (p < a || p >= b - 1) { if (p < a - 5) skipped -= k; continue }
            val toEnd = b > duration - 25
            if (k == "credits" && next != 0) want = "next" else if (!(k == "credits" && toEnd)) want = k
            if (skipMode == "off" && want != "next") want = ""
            if (skipMode == "auto" && want.isNotEmpty() && k !in skipped) {
                if (want == "next") { if (toEnd) { skipped += k; return open(next) } }
                else { skipped += k; note = if (k == "intro") "Intro skipped" else "Credits skipped"; return seek(b) }
            }
        }
        if (want.isEmpty() && next != 0 && duration > 300 && p > duration - 20) want = "next"
        offer = want
    }

    fun takeOffer() {
        val o = offer
        offer = ""
        if (o == "next") { save(); open(next) } else markers[o]?.let { seek(it[1]) }
    }

    fun save() {
        val p = now()
        if (mediaId == 0 || target != null || over || abs(p - saved) < 1) return
        saved = p
        graph.saw(mediaId, p, who)
    }

    private suspend fun beat() {
        if (player.isPlaying) save()
        if (away) return                                            // the server ends a stream nobody asks about, which frees its place
        val s = stream ?: return
        try { client?.ping(s.id, now()) } catch (e: ApiException) {
            if (e.code == 404 && stream?.id == s.id) { stream = null; if (playing) begin(now()) }
        }
    }

    fun hidden() { want(false); away = true }

    /** Back on screen: the server may have ended the stream meanwhile. */
    fun shown() { away = false; if (local == null && mediaId != 0 && error == null) scope.launch { beat() } }

    // -- subtitles ---------------------------------------------------------------------------------------------------
    private fun prefer(languages: List<String>): Subtitle? {
        fun find(l: String) = subtitles.firstOrNull { it.lang == l && !it.forced && !it.hi } ?: subtitles.firstOrNull { it.lang == l && !it.forced }
        val last = graph.prefs.subtitles
        return if (last != null) find(last) else languages.firstNotNullOfOrNull { find(it) }
    }

    /** The last choice, else the first language chosen on the server when the film speaks another one. */
    private fun firstSubtitle(languages: List<String>, spoken: String) {
        val last = graph.prefs.subtitles
        if (last == "off" || last == null && spoken.isNotEmpty() && spoken == languages.firstOrNull()) return
        prefer(languages)?.let { pick(it, quiet = true) }
    }

    fun pick(s: Subtitle?, quiet: Boolean = false) {
        subtitle = s
        cues = emptyList()
        delay = delays[s?.lang] ?: SubDelay()
        if (!quiet) picks++
        if (!quiet) graph.prefs.subtitles = s?.lang ?: "off"
        if (s == null) return
        val here = local
        val id = mediaId
        scope.launch {
            val got = try {
                if (here != null) withContext(Dispatchers.IO) { graph.downloads.cues(here, s.ref) } else client?.cues(id, s.ref)
            } catch (e: ApiException) { note = e.message ?: ""; null }
            if (subtitle == s && mediaId == id) if (got != null) cues = got else subtitle = null
        }
    }

    private fun offerLanguage(x: Extras) {
        wanted = (x.languages + java.util.Locale.getDefault().language + "en").firstOrNull { it in x.names && !here(it) } ?: x.names.keys.firstOrNull { !here(it) } ?: "en"
        wantedDub = (x.languages + java.util.Locale.getDefault().language + "en").firstOrNull { it in x.names && audios.none { a -> a.lang == it } }
            ?: x.names.keys.firstOrNull { audios.none { a -> a.lang == it } } ?: "en"
    }

    /** By language, for this video. */
    private var delays = emptyMap<String, SubDelay>()
    private var saving: Job? = null
    private var unsaved: (() -> Unit)? = null
    private var unsavedFor = ""

    /** Show them [seconds] later, for this episode, its season or the show. The server keeps it. */
    fun shift(seconds: Double, reach: String = delay.scope) {
        val x = extras ?: return
        val lang = subtitle?.lang ?: return
        val d = SubDelay((seconds * 10).roundToInt().coerceIn(-6000, 6000) / 10.0, reach)
        if ("$lang ${d.scope}" != unsavedFor) keepDelay()            // the last change was for something else
        unsavedFor = "$lang ${d.scope}"
        delay = d
        delays = delays + (lang to d)
        unsaved = { graph.delay(x, lang, d, who) }
        saving?.cancel()
        saving = scope.launch { delay(600); keepDelay() }      // several quick taps are one change
    }

    private fun keepDelay() { saving?.cancel(); unsaved?.also { unsaved = null }?.invoke() }

    /** The viewer's own choices: a late find must not undo them. */
    private var picks = 0
    val online get() = local == null || graph.trouble.value == null && graph.me.value != null
    fun here(lang: String) = subtitles.any { it.lang == lang && !it.forced }

    /** For a show every season and episode, this one first. */
    fun fetch() {
        val x = extras ?: return
        val c = client ?: return
        val lang = wanted
        val name = x.names[lang] ?: Say.language(lang)
        val show = x.kind == "show"
        val missing = !here(lang)
        val look = search(null, lang, name)
        asking = true
        scope.launch {
            try {
                val a = c.fetchSubtitles(x.key, lang, x.media_id)
                val others = a.queued - if (missing) 1 else 0
                note = if (a.queued <= 0) "$name is already there" + if (show) " for every episode" else ""
                    else if (!show || local != null) "Looking for $name subtitles"
                    else "Looking for $name subtitles for " + if (!missing) Say.plural(others, "episode") else "this episode" + if (others > 0) " and $others more" else ""
                if (missing) look()
            } catch (e: ApiException) { note = e.message ?: "" } finally { asking = false }
        }
    }

    /** These are wrong or out of time: take the next best instead. */
    fun another() {
        val old = subtitle ?: return
        val c = client ?: return
        val id = mediaId
        val look = search(old, old.lang, extras?.names?.get(old.lang) ?: Say.language(old.lang))
        scope.launch {
            try { c.otherSubtitles(id, old.ref); note = "Looking for another one"; look() }
            catch (e: ApiException) { note = e.message ?: "" }
        }
    }

    /**
     * A fetched subtitle appears a few seconds later: look for it for a minute. Made before anything is asked, because the
     * viewer can choose something else, or go on to the next episode, while the server still answers.
     */
    private fun search(old: Subtitle?, lang: String, name: String): () -> Unit {
        val c = client ?: return {}
        val here = local
        val id = mediaId
        val chosen = picks
        val known = subtitles.map { it.ref }.toSet()
        return { scope.launch {
            repeat(20) {
                delay(3000)
                if (mediaId != id) return@launch
                val x = try { c.extras(id) } catch (_: ApiException) { null } ?: return@repeat
                val new = x.subtitles.firstOrNull { it.lang == lang && it.ref !in known } ?: return@repeat
                if (mediaId != id) return@launch
                if (here != null) try { withContext(Dispatchers.IO) { graph.downloads.keep(c, here, new) } } catch (_: ApiException) { return@repeat }
                val all = if (here != null) withContext(Dispatchers.IO) { graph.downloads.subtitles(here) } else x.subtitles
                if (mediaId != id) return@launch
                subtitles = all
                if (old != null) x.delays?.let { delays = it }      // the old one's delay went with it
                note = "$name subtitles are here"
                if (picks == chosen) pick(new)
                return@launch
            }
            if (mediaId == id) note = "No ${if (old != null) "other " else ""}$name subtitles found" + if (extras?.kind == "show") " for this episode" else ""
        } }
    }

    /** Ask ADM to find and auto-sync a real dub for this movie or show. */
    fun pickDubLang(lang: String) {
        dubChosen = true
        wantedDub = lang
    }

    fun refreshDubs() {
        val c = client ?: return
        val id = mediaId
        if (id == 0 || local != null) return
        scope.launch {
            val d = try { c.mediaDubs(id) } catch (_: ApiException) { null } ?: return@launch
            if (mediaId != id) return@launch
            dubsActive = d.active
            if (d.audios.isNotEmpty()) {
                audios = d.audios
                if (!dubChosen) extras?.let { offerDubLang(it) }
            }
            if (d.active.isNotEmpty()) ensureDubPolling()
        }
    }

    private fun offerDubLang(x: Extras) {
        wantedDub = (x.languages + java.util.Locale.getDefault().language + "en").firstOrNull { it in x.names && audios.none { a -> a.lang == it } }
            ?: x.names.keys.firstOrNull { audios.none { a -> a.lang == it } } ?: "en"
    }

    fun fetchDub() {
        val x = extras ?: return
        val c = client ?: return
        val lang = wantedDub
        val name = x.names[lang] ?: Say.language(lang)
        val show = x.kind == "show"
        val existing = audios.firstOrNull { it.lang == lang }
        if (existing != null) {
            audio(existing.index)
            if (!show) return
        }
        val id = mediaId
        askingDub = true
        scope.launch {
            try {
                val a = c.fetchDub(x.key, lang, x.media_id)
                if (mediaId != id) return@launch
                note = if (a.queued <= 0) "$name audio is already there" + if (show) " for every episode" else ""
                    else if (!show) "Looking for $name dub"
                    else "Looking for $name dub for ${Say.plural(a.queued, "episode")}"
                if (a.queued > 0) {
                    dubsActive = dubsActive.filterNot { it.lang == lang } + DubJob(a.id, lang, if (show) "show" else "episode", a.state.ifEmpty { "working" }, "Looking for $name dub")
                    ensureDubPolling()
                }
            } catch (e: ApiException) { if (mediaId == id) note = e.message ?: "" } finally { askingDub = false }
        }
    }

    private fun ensureDubPolling() {
        val c = client ?: return
        val id = mediaId
        if (id == 0 || local != null || dubPoller?.isActive == true) return
        dubPoller = scope.launch {
            while (isActive && mediaId == id && dubsActive.isNotEmpty()) {
                delay(10_000)
                if (mediaId != id) return@launch
                val known = audios.map { it.index }.toSet()
                val prevActive = dubsActive.associateBy { it.lang }
                val d = try { c.mediaDubs(id) } catch (_: ApiException) { null } ?: continue
                if (mediaId != id) return@launch
                dubsActive = d.active
                if (d.audios.isNotEmpty()) audios = d.audios
                d.audios.firstOrNull { it.index !in known && it.lang in prevActive }?.let {
                    note = "${extras?.names?.get(it.lang) ?: Say.language(it.lang)} dub is ready"
                }
                prevActive.keys.firstOrNull { l -> d.active.none { it.lang == l } && d.audios.none { it.lang == l } }?.let { l ->
                    note = "Could not get ${extras?.names?.get(l) ?: Say.language(l)} dub"
                }
            }
        }
    }

    // -- the end -----------------------------------------------------------------------------------------------------
    private fun close() {
        save()
        keepDelay()
        opening?.cancel()
        dubPoller?.cancel()
        dubPoller = null
        retry?.cancel()
        jumping?.cancel()
        jumpTo = null
        wave++
        stream?.let { s -> stream = null; client?.let { drop(it, s) } }
        player.stop()
        player.clearMediaItems()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().setPreferredAudioLanguage(null).build()
    }

    /** Say where it was, and let go of the file and the stream. */
    fun halt() { close(); mediaId = 0; playing = false }

    fun release() {
        halt()
        session.release()
        player.release()
    }

    private companion object {
        /** The chip that decodes video gave up once: Android's own decoders first until the app is started anew. Slower, but they work. */
        var softly = false
    }
}
