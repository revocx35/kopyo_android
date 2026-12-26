package io.github.revocx35.kopyo.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val kopyo = FakeKopyo()
    private var free = Long.MAX_VALUE
    private lateinit var d: Downloads
    private val film = Title(key = "tt1", kind = "movie", title = "X", next = Next(media_id = 7, duration = 100.0))
    private val show = Title(key = "tt2", kind = "show", title = "Y")

    @Before fun open() { kopyo.signedIn(); d = reopen() }
    @After fun close() = kopyo.close()
    private fun reopen() = Downloads(File(tmp.root, "offline"), { free }).apply { owner = "alex" }
    private fun run(d: Downloads = this.d) = runBlocking { d.run(kopyo.client(), "alex", 10) }
    private val only get() = d.items.value.single()

    @Test fun `a film is converted, fetched and playable without the server`() {
        d.add(film, emptyList(), Quality(720, audio = "tr"), "alex")
        run()
        assertTrue(only.toString(), only.done)
        assertEquals(720, only.height)
        assertArrayEquals(kopyo.film, d.video(only).readBytes())
        assertTrue("the server's copy is dropped", kopyo.jobs.isEmpty())
        kopyo.close()
        val again = reopen()
        val x = again.ready(7)!!
        assertEquals(listOf("s1"), again.subtitles(x).map { it.ref })           // Finnish was not wanted
        assertEquals("Hello\nthere", textAt(again.cues(x, "s1")!!, 2.2))
        assertEquals(kopyo.film.size.toLong(), again.used)
    }

    @Test fun `a broken transfer goes on where it stopped, also after a restart of the app`() {
        kopyo.cutAfter = 1_000_000
        d.add(film, emptyList(), Quality(), "alex")
        try { run(); fail() } catch (e: ApiException) { assertTrue(e.passing) }
        assertFalse(only.done)
        d = reopen()
        assertEquals(1_000_000L, only.have)
        run()
        assertEquals(listOf(null, "bytes=1000000-"), kopyo.ranges)
        assertArrayEquals(kopyo.film, d.video(only).readBytes())
    }

    @Test fun `a job the server lost starts again from nothing`() {
        kopyo.cutAfter = 1_000_000
        d.add(film, emptyList(), Quality(), "alex")
        try { run(); fail() } catch (_: ApiException) { }
        kopyo.jobs.clear()
        run()
        assertTrue(only.done)
        assertEquals(listOf(null, null), kopyo.ranges)
        assertArrayEquals(kopyo.film, d.video(only).readBytes())
    }

    @Test fun `a file of another size is never glued together`() {
        kopyo.cutAfter = 1_000_000
        d.add(film, emptyList(), Quality(), "alex")
        try { run(); fail() } catch (_: ApiException) { }
        kopyo.sent = ByteArray(2_000_000)
        run()
        assertEquals(DownloadState.Failed, only.state)
        assertFalse(d.video(only).exists())
    }

    @Test fun `no room, a failed conversion, and another try`() {
        free = 1000
        d.add(film, emptyList(), Quality(), "alex")
        run()
        assertEquals(DownloadState.Failed, only.state)
        assertTrue(only.error, "room" in only.error)
        free = Long.MAX_VALUE
        d.resume(only.id)
        kopyo.jobs.keys.forEach { kopyo.jobs[it] = "failed" }
        run()
        assertEquals("Broken.", only.error)
        d.resume(only.id)
        run()
        assertTrue(only.done)
    }

    @Test fun `a season, once each, and removing while it runs`() = runBlocking {
        val eps = (1..8).map { Episode(season = 1, episode = it, media_id = 10 + it, duration = 100.0) } +
            Episode(season = 1, episode = 9, media_id = 18) + Episode(season = 1, episode = 10)
        d.add(show, eps, Quality(480), "alex")
        d.add(show, eps, Quality(720), "alex")
        assertEquals(8, d.items.value.size)
        val work = async(Dispatchers.Default) { d.run(kopyo.client(), "alex", 10) }
        while (d.items.value.none { it.done }) delay(5)
        val gone = d.items.value.last()
        d.remove(listOf(gone.id))
        work.await()
        assertEquals(7, d.items.value.count { it.done })
        assertNull(d.find(gone.id))
        assertFalse(d.folder(gone).exists())
        assertTrue(kopyo.jobs.isEmpty())
    }

    @Test fun `cancelling and pausing keep what is there`() = runBlocking {
        d.add(film, emptyList(), Quality(), "alex")
        d.pause(only.id)
        d.run(kopyo.client(), "alex", 10)                                       // nothing to do
        assertEquals(DownloadState.Paused, only.state)
        d.resume(only.id)
        val work = async(Dispatchers.Default) { d.run(kopyo.client(), "alex", 10) }
        while (only.job.isEmpty()) delay(2)
        work.cancelAndJoin()
        d.run(kopyo.client(), "alex", 10)
        assertTrue(only.done)
        assertEquals(1, kopyo.asked.count { it == "POST /api/offline" })
    }

    @Test fun `somebody else's downloads wait for them`() {
        d.add(film, emptyList(), Quality(), "deniz")
        run()
        assertTrue("not shown to alex", d.items.value.isEmpty())
        assertTrue(kopyo.jobs.isEmpty())
        d.add(film, emptyList(), Quality(480), "alex")                          // the same film, once for each of them
        run()
        d.saw(7, 40.0, 1000.0, "alex")
        d.owner = "deniz"
        assertNull(d.ready(7))
        assertEquals(DownloadState.Waiting, only.state)
        assertEquals(0.0, only.position, 0.0)
        assertEquals(kopyo.film.size.toLong(), d.others)
        runBlocking { d.clearOthers() }
        assertEquals(0L, d.others)
        assertTrue(d.pending("alex").isEmpty())
        assertEquals(1, d.items.value.size)
    }

    @Test fun `places are kept offline and told later`() = runBlocking {
        d.add(film, emptyList(), Quality(), "alex")
        d.run(kopyo.client(), "alex", 10)
        d.saw(7, 40.0, 1000.0, "alex")
        d.saw(7, 50.5, 1010.0, "alex")
        assertEquals(50.5, only.position, 0.0)
        kopyo.down = true
        try { d.flush(kopyo.client(), "alex"); fail() } catch (_: ApiException) { }
        kopyo.down = false
        d = reopen()
        d.flush(kopyo.client(), "alex")
        assertEquals(listOf("""{"media_id":7,"position":50.5,"at":1010.0}"""), kopyo.progress)
        assertTrue(d.pending("alex").isEmpty())
        d.saw(7, 90.5, 1020.0, "alex")                                          // the credits
        assertTrue(only.watched)
        assertEquals(0.0, only.position, 0.0)
    }

    @Test fun `a delay counts for the episode, its season or the show, also without a connection`() = runBlocking {
        val t = Title(key = "tt1", kind = "show", title = "X")
        d.add(t, listOf(11 to 1, 12 to 1, 21 to 2).map { (id, s) -> Episode(season = s, episode = id % 10, media_id = id, duration = 100.0) }, Quality(480), "alex")
        d.run(kopyo.client(), "alex", 10)
        fun item(id: Int) = d.items.value.first { it.mediaId == id }
        fun seen() = listOf(11, 12, 21).map { d.extras(item(it))!!.delays!!["tr"] }
        val here = d.extras(item(11))!!
        d.delay(here, "tr", SubDelay(1.5), "alex")
        assertEquals(listOf(SubDelay(1.5), null, null), seen())
        d.delay(here, "tr", SubDelay(-2.0, "season"), "alex")
        d.delay(here, "tr", SubDelay(-3.0, "season"), "alex")                   // one change, told once
        assertEquals(listOf(SubDelay(-3.0, "season"), SubDelay(-3.0, "season"), null), seen())
        d.delay(here, "tr", SubDelay(4.0, "show"), "alex")
        assertEquals(List(3) { SubDelay(4.0, "show") }, seen())
        kopyo.down = true
        try { d.flush(kopyo.client(), "alex"); fail() } catch (_: ApiException) { }
        kopyo.down = false
        kopyo.known = """{"tr":{"seconds":9,"scope":"show"}}"""
        d = reopen()
        d.learnDelays(kopyo.client(), item(12))                                 // the phone has news of its own
        assertEquals(List(3) { SubDelay(4.0, "show") }, seen())
        d.flush(kopyo.client(), "alex")
        assertEquals(listOf("""11 {"lang":"tr","seconds":1.5,"scope":"episode"}""", """11 {"lang":"tr","seconds":-3.0,"scope":"season"}""", """11 {"lang":"tr","seconds":4.0,"scope":"show"}"""), kopyo.delays)
        d.learnDelays(kopyo.client(), item(12))
        assertEquals(SubDelay(9.0, "show"), seen()[1])
    }

    @Test fun `a subtitle fetched later joins the download`() = runBlocking {
        d.add(film, emptyList(), Quality(), "alex")
        d.run(kopyo.client(), "alex", 10)
        val before = d.subtitles(only).size
        d.keep(kopyo.client(), only, Subtitle("s9", "de", source = "net"))
        assertEquals(before + 1, d.subtitles(only).size)
        assertEquals("Hello", d.cues(only, "s9")!!.first().text)
    }

    @Test fun `a damaged list does not cost the films`() {
        d.add(film, emptyList(), Quality(), "alex")
        run()
        val file = File(tmp.root, "offline/index.json")
        for (bad in listOf("{ half of", "")) {
            file.writeText(bad)
            d = reopen()
            assertTrue(only.done)
            assertArrayEquals(kopyo.film, d.video(only).readBytes())
        }
        file.delete()
        assertTrue(reopen().items.value.single().done)
    }

    @Test fun `the wrong part of a file is refused`() {
        kopyo.cutAfter = 1_000_000
        d.add(film, emptyList(), Quality(), "alex")
        try { run(); fail() } catch (_: ApiException) { }
        kopyo.shift = 500_000                                                   // the right length and total, from another place
        run()
        assertTrue(only.toString(), only.done)
        assertArrayEquals(kopyo.film, d.video(only).readBytes())
        assertEquals(1, only.restarts)
    }

    @Test fun `pausing and going on at once never makes half a film`() = runBlocking {
        kopyo.slow = true
        d.add(film, emptyList(), Quality(), "alex")
        val work = async(Dispatchers.Default) { d.run(kopyo.client(), "alex", 10) }
        while (only.state != DownloadState.Fetching) delay(2)
        repeat(20) { d.pause(only.id); d.resume(only.id); delay(20) }
        kopyo.slow = false
        work.await()
        assertTrue(only.done)
        assertArrayEquals(kopyo.film, d.video(only).readBytes())
    }

    @Test fun `what the server lost or refused is known after a restart`() {
        d.add(film, emptyList(), Quality(), "alex")
        kopyo.failing = true
        run()
        assertEquals(DownloadState.Failed, only.state)
        assertEquals(DownloadState.Failed, reopen().items.value.single().state)
    }

    @Test fun `jobs are dropped at the server also when it is away at first`() = runBlocking {
        d.add(film, emptyList(), Quality(), "alex")
        val work = async(Dispatchers.Default) { d.run(kopyo.client(), "alex", 10) }
        while (only.job.isEmpty()) delay(2)
        work.cancelAndJoin()
        d.remove(listOf(only.id))
        assertTrue(d.hasWork)
        kopyo.down = true
        d.run(kopyo.client(), "alex", 10)
        kopyo.down = false
        d = reopen()
        assertTrue(d.hasWork)
        d.run(kopyo.client(), "alex", 10)
        assertFalse(d.hasWork)
        assertTrue(kopyo.jobs.isEmpty())
    }

    @Test fun `an older place does not replace a newer one`() {
        d.saw(7, 50.0, 1010.0, "alex")
        d.saw(7, 40.0, 1000.0, "alex")
        assertEquals(50.0, d.pending("alex").single().position, 0.0)
    }

    @Test fun `a full disk is said, not thrown`() {
        d.add(film, emptyList(), Quality(), "alex")
        File(d.folder(only), "video").mkdirs()                                  // it can't be written to
        File(d.folder(only), "video/x").writeText("x")
        run()
        assertEquals(DownloadState.Failed, only.state)
        assertTrue(only.error, "saved" in only.error)
    }

    @Test fun `the best match for a wish`() {
        val o = OfflineOptions(smaller = listOf(Smaller(1080, "h264", 50), Smaller(1080, "hevc", 30), Smaller(480, "h264", 9)),
            original = Original(size = 100, height = 2160), audios = listOf(AudioTrack(1, "en"), AudioTrack(2, "tr", default = true)))
        assertEquals(Pick(1080, "hevc", 30, 2), pick(o, Quality(1080, "hevc")))
        assertEquals(Pick(480, "h264", 9, 1), pick(o, Quality(720, "h264", "en")))
        assertEquals(Pick(0, "", 100, 2), pick(o, Quality(0)))
        assertEquals(Pick(0, "", 100, 2), pick(o, Quality(360)))
        // 720p was not offered because the file is small already
        assertEquals(0, pick(o.copy(original = Original(100, 720), smaller = listOf(Smaller(480, "h264", 80))), Quality(720)).height)
    }
}
