package com.ryderdavid.pilauncher

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Looper
import androidx.activity.BackEventCompat
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** How one page becomes the next, through the real screens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w444dp-h657dp-port-450dpi")
class PageMotionTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private lateinit var home: ActivityController<MainActivity>

    @Before fun connect() { app.makeParts = { fakeParts(it, mac) } }
    @After fun close() { speed(1f); mac.close() }

    private fun start(open: Boolean = false) {
        if (open) RuntimeEnvironment.setQualifiers("w870dp-h613dp-land-450dpi")
        home = Robolectric.buildActivity(MainActivity::class.java, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)).setup()
        until("the bar") { shown(BAR) }; until("the row of pages") { shown("Reading") }
        rule.waitForIdle(); rule.mainClock.autoAdvance = false
        // The simulator draws only when it is looked at, and a page that was never drawn leaves no picture.
        rule.onRoot().captureToImage()
    }
    private fun speed(scale: Float) = ReflectionHelpers.callStaticMethod<Any>(ValueAnimator::class.java, "setDurationScale", ClassParameter.from(Float::class.javaPrimitiveType, scale))
    private fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private val density get() = app.resources.displayMetrics.density
    /** Where something is right now, in dp. */
    private fun left(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().first().positionInRoot.x / density
    /** Lets what was just done reach the screen, and then time go by. */
    private fun after(ms: Long) { shadowOf(Looper.getMainLooper()).idle(); Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeBy(ms); snap() }
    private fun snap() { val dir = System.getenv("FRAMES") ?: return; shot++; java.io.File(dir, "%02d.png".format(shot)).outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
    private var shot = 0
    private fun colour(x: Float, y: Float) = rule.onRoot().captureToImage().asAndroidBitmap().getPixel((x * density).toInt(), (y * density).toInt())
    private fun settings() = rule.onNodeWithContentDescription("Settings").performClick()
    private val back get() = home.get().onBackPressedDispatcher
    private fun pull(far: Float) = rule.runOnUiThread { back.dispatchOnBackProgressed(BackEventCompat(0f, 0f, far, BackEventCompat.EDGE_LEFT)) }
    private fun begin() = rule.runOnUiThread { back.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
    private fun on(tab: String) = rule.onNodeWithText(tab).assertIsSelected()

    @Test fun `Follow the finger`() {
        start()
        val rest = left(BAR); val sky = colour(6f, 330f)
        rule.onRoot().performTouchInput { down(Offset(width * .3f, height * .5f)); repeat(12) { moveBy(Offset(20 * density, 0f), 16) } }
        after(32)
        val moved = left(BAR) - rest
        assertTrue("the page is under the finger: $moved", moved in 200f..240f)
        assertNotEquals("the reading list has come in from the left", sky, colour(6f, 330f))
        on("Now")
        rule.onRoot().performTouchInput { up() }
        after(48)
        on("Reading")
        assertEquals("only one page can be used", 1, rule.onAllNodesWithText("Reading").fetchSemanticsNodes().size)
        assertTrue("it goes on from where the finger left it", left("Reading") < 0)
        after(300)
        assertEquals(22f, left("Reading"), 1f)
        // And the other way, with a tap on the name.
        rule.onNodeWithText("Now").performClick(); after(64)
        assertTrue("Now comes from the right", left(BAR) > rest)
        after(300)
        assertEquals(rest, left(BAR), 1f)
    }

    @Test fun `Let go too soon`() {
        start()
        val rest = left(BAR)
        rule.onRoot().performTouchInput { down(center); repeat(10) { moveBy(Offset(-6 * density, 0f), 40) }; advanceEventTime(200); moveBy(Offset(-.1f, 0f), 100) }
        after(32)
        assertTrue(left(BAR) < rest - 20)
        rule.onRoot().performTouchInput { up() }
        after(300)
        on("Now"); assertEquals(rest, left(BAR), .5f)
    }

    @Test fun `Open and go back`() {
        start()
        val rest = left(BAR); val bar = colour(30f, 610f)
        settings(); after(48)
        assertFalse("the page that left can't be used", shown(BAR))
        val early = left(PAGE)
        assertEquals("the page that left is still seen below", bar, colour(30f, 610f))
        after(300)
        val there = left(PAGE)
        assertTrue("it slides in from the right: $early, then $there", early > there + 10)
        val page = colour(222f, 4f)
        rule.runOnUiThread { back.onBackPressed() }; after(48)
        assertFalse(shown(PAGE)); assertEquals("the page below doesn't move", rest, left(BAR), .5f)
        assertEquals("what is left still lies over it", page, colour(300f, 12f))
        after(300)
        assertNotEquals(page, colour(300f, 12f))
    }

    @Test fun `Look back first`() {
        start(); settings(); after(400)
        val there = left(PAGE); val page = colour(3f, 330f)
        begin(); pull(.3f); pull(.8f); after(32)
        assertTrue("the page moves aside", left(PAGE) > there + 10)
        assertNotEquals("what is below shows", page, colour(3f, 330f))
        rule.runOnUiThread { back.dispatchOnBackCancelled() }; after(300)
        assertEquals(there, left(PAGE), .5f); assertEquals(page, colour(3f, 330f))
        begin(); pull(.8f); after(32)
        rule.runOnUiThread { back.onBackPressed() }; after(400)
        assertTrue(shown(BAR)); assertFalse(shown(PAGE))
    }

    @Test fun `Only what changes`() {
        start(open = true)
        val rest = left(BAR)
        settings(); after(48)
        assertEquals("Now stays still", rest, left(BAR), .1f)
        val early = left(PAGE)
        after(300)
        assertTrue("the other side moves", early > left(PAGE) + 10)
        assertEquals(rest, left(BAR), .1f)
        begin(); pull(1f); after(32)
        assertEquals("also with the back gesture", rest, left(BAR), .1f)
    }

    @Test fun `Pages without animations`() {
        speed(0f); start()
        val rest = left(BAR)
        settings(); after(32); val there = left(PAGE); after(300)
        assertEquals("it is there at once", left(PAGE), there, .1f)
        begin(); pull(.8f); after(32); assertEquals(there, left(PAGE), .1f)
        rule.runOnUiThread { back.onBackPressed() }; after(64); assertEquals(rest, left(BAR), .1f)
        rule.onRoot().performTouchInput { down(Offset(width * .3f, height * .5f)); repeat(8) { moveBy(Offset(20 * density, 0f), 16) } }
        after(32); assertEquals("nothing follows the finger", rest, left(BAR), .1f)
        rule.onRoot().performTouchInput { up() }; after(48)
        on("Reading"); assertEquals(22f, left("Reading"), 1f)
    }

    private companion object { const val BAR = "Ask or open anything"; const val PAGE = "One Pi, three roles" }
}
