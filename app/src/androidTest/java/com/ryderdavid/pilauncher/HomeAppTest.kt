package com.ryderdavid.pilauncher

import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** On a real Android, as the real home app. Run with scripts/device-tests.sh. */
@RunWith(AndroidJUnit4::class)
class HomeAppTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun home() { device.wakeUp(); device.pressHome(); see(By.desc("All apps")) }
    @After fun remove() { device.executeShellCommand("pm uninstall $FIXTURE") }

    private fun see(what: BySelector) = assertNotNull("$what should be on the screen", device.wait(Until.findObject(what), WAIT))

    @Test fun `Press Home`() {
        context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue(device.wait(Until.gone(By.desc("All apps")), WAIT))
        device.pressHome()
        see(By.desc("All apps"))
        device.pressBack()
        see(By.desc("All apps"))
        device.findObject(By.desc("All apps")).click()
        see(By.text("Apps"))
        device.pressHome()
        see(By.desc("All apps"))
    }

    @Test fun `App installed or removed`() {
        search("zebra")
        // Connected to a Mac it offers to ask Pi, and otherwise says that there is nothing by that name.
        see(By.text("zebra"))
        assertTrue("not there yet", device.findObject(By.text("Zebra test")) == null)
        device.executeShellCommand("pm install -r /data/local/tmp/pi-fixture.apk")
        see(By.text("Zebra test"))
        device.executeShellCommand("pm uninstall $FIXTURE")
        assertTrue("it leaves the list", device.wait(Until.gone(By.text("Zebra test")), WAIT))
    }

    @Test fun `Swipe up for all apps`() {
        device.swipe(device.displayWidth / 4, device.displayHeight * 6 / 10, device.displayWidth / 4, device.displayHeight * 2 / 10, 12)
        see(By.text("Apps"))
    }

    private fun search(typed: String) {
        device.findObject(By.text("Ask or open anything")).click()
        // For a moment the page around the field has the focus. Only the field itself can be typed in.
        val field = By.focused(true).clazz("android.widget.EditText")
        see(field)
        device.findObject(field).text = typed
    }

    private companion object {
        const val FIXTURE = "com.ryderdavid.pilauncher.fixture"
        const val WAIT = 8_000L
    }
}
