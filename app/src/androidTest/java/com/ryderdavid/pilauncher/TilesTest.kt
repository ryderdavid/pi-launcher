package com.ryderdavid.pilauncher

import android.graphics.Rect
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import android.view.WindowInsets
import com.ryderdavid.pilauncher.widgets.Size
import com.ryderdavid.pilauncher.widgets.TilePlace
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What tiles need a real Android for. */
class TilesTest {
    private val run = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(run)
    private val parts get() = (run.targetContext.applicationContext as PiApp).parts
    private var keys = emptyList<String>()

    @Before fun tiles() = run.runOnMainSync {
        // Enough above it that the keyboard would cover the field.
        val filler = parts.tiles.keep("Filler", "tile \"Filler\" { Box { height: 420; Text { text: \"filler\" } } }")
        val field = parts.tiles.keep("Field", "tile \"Field\" { state said = \"\"\nColumn { Input { placeholder: \"Type here\"; onSubmit: said = value }\nText { text: \"said (\${said})\" } } }")
        val before = parts.widgets.all.value.map { it.key }
        parts.widgets.add(TilePlace(filler.id, filler.name), Size.Large); parts.widgets.add(TilePlace(field.id, field.name), Size.Wide)
        keys = parts.widgets.all.value.map { it.key } - before.toSet()
    }
    @After fun clean() = run.runOnMainSync { keys.forEach { parts.widgets.remove(it) } }

    @Test fun `Above the keyboard`() {
        device.wakeUp()
        run.targetContext.startActivity(run.targetContext.packageManager.getLaunchIntentForPackage(run.targetContext.packageName)!!.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        val page = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("House|Widgets"))), 10_000)
        page.click()
        repeat(8) { if (device.findObject(By.desc("Type here")) == null) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 20); device.waitForIdle() } }
        device.findObject(By.desc("Type here")).click()
        fun keyboard(): Int { var bottom = 0; run.runOnMainSync { bottom = parts.screen!!.window.decorView.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom }; return bottom }
        val end = System.currentTimeMillis() + 10_000
        while (keyboard() < 200 && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("there is a keyboard", keyboard() >= 200)
        Thread.sleep(800)
        val field: Rect = device.findObject(By.desc("Type here")).visibleBounds
        val top = device.displayHeight - keyboard()
        assertTrue("$field ends above $top", field.bottom <= top && field.height() > 60)
        device.executeShellCommand("input text tomatoes"); Thread.sleep(500)
        device.pressEnter()
        assertTrue("the keyboard's own button sends, and the answer can be seen", device.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile("said \\(tomatoes\\)", java.util.regex.Pattern.CASE_INSENSITIVE))), 5_000))
    }
}
