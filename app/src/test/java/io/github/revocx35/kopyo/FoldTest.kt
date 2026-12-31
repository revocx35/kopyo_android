package io.github.revocx35.kopyo

import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.revocx35.kopyo.data.AppGraph
import io.github.revocx35.kopyo.ui.Root
import io.github.revocx35.kopyo.ui.TwoPanes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The screens on a phone and on an opened folding phone. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class FoldTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val window = WindowLayoutInfoPublisherRule()
    private val web = MockWebServer()
    private lateinit var graph: AppGraph

    @Before fun up() {
        val app: KopyoApp = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().build())
        web.useHttps(HandshakeCertificates.Builder().heldCertificate(HeldCertificate.Builder().commonName("Kopyo").build()).build().sslSocketFactory())
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val title = { n: Int -> """{"key":"tt$n","imdb":"tt$n","kind":"show","title":"Show $n","overview":"About $n","in_library":true}""" }
                val body = when (request.url.encodedPath) {
                    "/api/session" -> """{"logged_in":true,"csrf":"t","server":"s","user":{"id":1,"username":"alex","role":"member"}}"""
                    "/api/adm/activity" -> """[{"id":"dub","text":"ADM · Searching for Turkish dub · The Further Mis-Adventures of Cliff Booth"}]"""
                    "/api/home" -> """{"continue":[],"rows":[{"id":"a","name":"Comedy","titles":[${title(1)}]},{"id":"b","name":"Drama","titles":[${title(2)}]},{"id":"c","name":"Family","titles":[${title(3)}]}],"featured":[${title(1)},${title(2)},${title(3)}]}"""
                    "/api/requests" -> """{"requests":[]}"""
                    "/api/titles/tt1" -> title(1).dropLast(1) + ""","episodes":[{"season":1,"episode":1,"name":"Pilot","here":true,"media_id":5}]}"""
                    else -> return MockResponse.Builder().code(404).addHeader("Content-Type", "application/json").body("""{"detail":"Not Found"}""").build()
                }
                return MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        web.start()
        graph = AppGraph(app)
        graph.connect(web.url("/"))
        runBlocking {
            runCatching { graph.client.value!!.session() }
            graph.trust.pin(graph.trust.lastRejected!!.first())
            graph.http.connectionPool.evictAll()
            assertTrue(graph.refresh())
        }
    }
    @After fun down() = web.close()

    private fun home() {
        ui.setContent { Root(graph, MutableStateFlow(false)) }
        ui.waitUntilAtLeastOneExists(hasTestTag("dots"), 15_000)
    }

    @Test @Config(qualifiers = "w841dp-h701dp") fun `home controls stay separate and fixed while shelves scroll`() {
        home()
        ui.waitUntilAtLeastOneExists(hasTestTag("adm_status"), 15_000)
        val list = ui.onNodeWithTag("home_list")
        val controls = listOf(ui.onNodeWithText("kopyo"), ui.onNodeWithTag("adm_status"), ui.onNodeWithContentDescription("Your account"))
        val before = controls.map { it.assertIsDisplayed().getBoundsInRoot() }
        assertTrue(before.all { it.right <= ui.onNodeWithTag("side").getBoundsInRoot().right })
        list.performScrollToIndex(1)
        ui.onNodeWithText("Comedy").assertIsDisplayed()
        assertEquals(before, controls.map { it.assertIsDisplayed().getBoundsInRoot() })
    }

    @Test @Config(qualifiers = "w411dp-h890dp") fun `the dots stay while the banner moves`() {
        home()
        assertEquals(0, ui.onAllNodesWithTag("side").fetchSemanticsNodes().size)
        ui.waitUntilAtLeastOneExists(hasTestTag("adm_status"), 15_000)
        val line = ui.onNodeWithTag("adm_status").getBoundsInRoot()
        assertTrue("narrow: a row of its own, above the name", line.bottom <= ui.onNodeWithText("kopyo").getBoundsInRoot().top)
        assertTrue(line.right - line.left > 350.dp)
        val dots = ui.onNodeWithTag("dots").getBoundsInRoot()
        val name = ui.onNodeWithText("About 1").getUnclippedBoundsInRoot()
        ui.onNodeWithTag("featured").performTouchInput { down(center); moveBy(Offset(-60f, 0f)); moveBy(Offset(-width / 4f, 0f)) }
        ui.waitForIdle()
        assertNotEquals("the banner must be moving", name.left, ui.onNodeWithText("About 1").getUnclippedBoundsInRoot().left)
        assertEquals(1, ui.onAllNodesWithTag("dots").fetchSemanticsNodes().size)
        assertEquals(dots.left, ui.onNodeWithTag("dots").getBoundsInRoot().left)
        assertEquals(dots.top, ui.onNodeWithTag("dots").getBoundsInRoot().top)
        ui.onNodeWithTag("featured").performTouchInput { up() }
        ui.waitForIdle()
    }

    @Test @Config(qualifiers = "w841dp-h701dp") fun `opened, tabs are at the side and a title has two halves`() {
        home()
        ui.onNodeWithTag("side").assertExists()
        ui.waitUntilAtLeastOneExists(hasTestTag("adm_status"), 15_000)
        val status = ui.onNodeWithTag("adm_status").getBoundsInRoot()
        assertTrue(status.right <= ui.onNodeWithTag("side").getBoundsInRoot().right)
        ui.onNodeWithTag("adm_status").performClick()
        ui.onNodeWithText("ADM · Searching for Turkish dub · The Further Mis-Adventures of Cliff Booth").assertIsDisplayed()
        ui.onNodeWithText("Close").performClick()
        assertTrue("the banner leaves room below", ui.onNodeWithTag("featured").getBoundsInRoot().bottom < 560.dp)
        ui.onNodeWithTag("featured").performClick()
        ui.waitUntilAtLeastOneExists(hasText("1. Pilot"), 15_000)
        val episodes = ui.onNodeWithTag("second").getBoundsInRoot()
        assertTrue(episodes.left > 400.dp)
        val line = ui.onNodeWithTag("adm_status").getBoundsInRoot()
        assertTrue("ADM stays in the sidebar", line.right <= ui.onNodeWithTag("side").getBoundsInRoot().right)
    }

    @Test @Config(qualifiers = "w841dp-h701dp-mdpi") fun `the gap lies on the bend`() {
        ui.setContent { Box(Modifier.padding(start = 84.dp)) { TwoPanes({ Box(Modifier.fillMaxSize().testTag("a")) }, { Box(Modifier.fillMaxSize().testTag("b")) }) } }
        ui.waitForIdle()
        window.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(FoldingFeature(windowBounds = Rect(0, 0, 841, 701), center = 420, size = 20,
            state = FoldingFeature.State.FLAT, orientation = FoldingFeature.Orientation.VERTICAL))))
        ui.waitForIdle()
        val a = ui.onNodeWithTag("a").getBoundsInRoot()
        val b = ui.onNodeWithTag("b").getBoundsInRoot()
        assertEquals(410f, a.right.value, 1f)
        assertEquals(430f, b.left.value, 1f)
        assertTrue(b.width > 380.dp)
    }
}
