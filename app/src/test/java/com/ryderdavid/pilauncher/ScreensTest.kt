package com.ryderdavid.pilauncher

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ryderdavid.pilauncher.home.AppsScreen
import com.ryderdavid.pilauncher.home.MainActions
import com.ryderdavid.pilauncher.home.MainScreen
import com.ryderdavid.pilauncher.home.MainState
import com.ryderdavid.pilauncher.home.SearchScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every screen, in every shape. Pictures: ./gradlew :app:testDebugUnitTest --tests '*ScreensTest*' -Ppictures=true */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w1000dp-h1000dp-240dpi")
class ScreensTest(private val screen: String, private val frame: Frame) {
    @get:Rule val rule = createComposeRule()

    @Test fun `fits and can be used`() {
        rule.setContent { InFrame(frame) { screens.getValue(screen)() } }
        rule.waitForIdle()
        rule.photograph(screen, frame)
        rule.checkReadable(screen, frame, mayShorten = { it in FakeApps.NAMES })
    }

    companion object {
        private val apps = FakeApps.NAMES.map(FakeApps::app)
        private val dock = listOf("Phone", "Messages", "Camera", "Browser", "Calendar").map(FakeApps::app)
        val screens: Map<String, @Composable () -> Unit> = mapOf(
            "main" to { MainScreen(MainState("6:42", "Tuesday 19 January", dock, apps), MainActions()) },
            "apps" to { AppsScreen(apps, {}, {}, {}, {}) },
            "search" to { SearchScreen("ca", apps.filter { it.name.startsWith("Ca") }, {}, {}, {}, {}) },
            "search-nothing" to { SearchScreen("zzz", emptyList(), {}, {}, {}, {}) },
        )

        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun all() = screens.keys.flatMap { screen -> Frame.all.map { arrayOf(screen, it) } }
    }
}
