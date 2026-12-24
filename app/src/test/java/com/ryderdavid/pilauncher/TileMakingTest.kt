package com.ryderdavid.pilauncher

import android.app.job.JobScheduler
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.display.DisplayManager
import android.util.Base64
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import com.ryderdavid.pilauncher.tiles.CheckJob
import com.ryderdavid.pilauncher.tiles.Checked
import com.ryderdavid.pilauncher.tiles.Checker
import com.ryderdavid.pilauncher.tiles.Draft
import com.ryderdavid.pilauncher.tiles.HiddenStage
import com.ryderdavid.pilauncher.tiles.Looks
import com.ryderdavid.pilauncher.tiles.ScriptSaid
import com.ryderdavid.pilauncher.tiles.Stage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Draws on an ordinary screen, because the simulator has no hidden displays. It has a clock of its own: the one all windows share stays stuck
 * once an earlier test ended in the middle of a frame. And it paints all the time, as a phone does.
 */
class TestStage : Stage {
    @Volatile var shown = 0
    private val frames = object : MonotonicFrameClock { override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R { delay(16); return onFrame(System.nanoTime()) } }
    override suspend fun <T> show(width: Int, height: Int, content: @Composable () -> Unit, then: suspend (ComposeView, shoot: suspend () -> Bitmap?) -> T): T? = withContext(Dispatchers.Main + frames) {
        shown++
        val composer = Recomposer(coroutineContext)
        val screen = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(screen.get()).apply { setParentCompositionContext(composer); setContent(content) }
        screen.get().setContentView(FrameLayout(screen.get()).apply { addView(view, FrameLayout.LayoutParams(width, height)) })
        fun paint() = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        val work = listOf(launch { composer.runRecomposeAndApplyChanges() }, launch { while (true) { delay(16); Snapshot.sendApplyNotifications() } }, launch { while (true) { delay(100); if (view.width > 0) paint().recycle() } })
        try { then(view) { paint() } } finally { work.forEach { it.cancel() }; composer.cancel(); screen.pause().stop().destroy() }
    }
}

/** How this phone judges what Pi drafts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = PiApp::class, qualifiers = "w384dp-h832dp-port-450dpi")
class TileMakingTest {
    private val app get() = RuntimeEnvironment.getApplication() as PiApp
    private val mac = FakeMac()
    private val web = FakeWeb()
    private val where = FakeWhere()
    private val stage = TestStage()
    private val parts by lazy { fakeParts(app, mac, whereabouts = where, web = web.client, stage = stage) }
    private var looks = Looks(352, false, 1f)
    @After fun close() = mac.close()

    private fun check(body: String, size: String = "large", scripts: Map<String, ScriptSaid> = emptyMap()): Checked =
        finish("the check") { Checker(stage, parts.tiles.feeds, patience = 3_000) { looks }.check(Draft("d1", size, if (body.startsWith("tile")) body else "tile \"t\" {\nsays: \"A test\"\n$body\n}", scripts)) }
    private fun Checked.save(name: String) = apply { picture?.let { File("build/pictures/tile-check").mkdirs(); File("build/pictures/tile-check/$name.png").writeBytes(Base64.decode(it, 0)) } }
    private fun Checked.has(vararg wanted: String) = wanted.forEach { assertTrue("$it in $notes $errors", (notes + errors).any { n -> it in n }) }
    private val sky get() = app.assets.open("tiles/sky.tile").reader().readText()

    @Test fun `What the picture shows`() {
        web.sky()
        val seen = check(sky).save("sky")
        assertEquals(emptyList<String>(), seen.errors + seen.notes)
        assertTrue(seen.samples.getValue("sky"), "\"temp\":51.6" in seen.samples.getValue("sky") && "more" in seen.samples.getValue("sky"))
        assertTrue("${seen.height}", seen.height!! in 200..400)
        val size = Base64.decode(seen.picture, 0).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals("three states next to each other", 3 * (352 + 12) + 12, (size.width / 1.5f).toInt())
        looks = Looks(352, true, 1.3f)
        assertEquals(emptyList<String>(), check(sky).save("sky-dark").let { it.errors + it.notes })
    }

    @Test fun `one that doesn't work isn't drawn`() {
        check("Text { txt: 1 }").has("3:8: Text has no property 'txt'")
        web.pages["https://a.test"] = { "fine" }
        val late = check("source n = http(\"https://a.test\")\nText { text: n.there ? n.data : match(str(n.there), \"(\") }").also { it.has("(with nothing yet)") }
        assertNull(late.picture)
        assertEquals(0, stage.shown)
    }

    @Test fun `what looks wrong`() {
        check("""
            Text { text: "A headline that is much too long for one line of this tile, whatever the font"; maxLines: 1 }
            Row { Text { text: "This one pushes the next one out of its row entirely, all of it" }; Text { text: "Pushed out" } }
            Text { text: "tiny words"; fontSize: 9 }
            Text { text: "pale words"; color: #dddddd }
            Box { size: 20; background: red; onTap: refresh() }
            Canvas { height: 40; text("left", 0, 20); text("over it", 10, 20); text("far right", width - 5, 20) }
        """.trimIndent()).save("wrong").has(
            "\"A headline that is much too long for one\" is cut off", "\"Pushed out\" is cut off or has no room", "\"tiny words\" is 9 sp", "\"pale words\" is hard to read", "Something that can be tapped is 20 by 20 dp",
            "\"left\" and \"over it\" lie over each other", "\"far right\" runs over the edge",
        )
    }

    @Test fun `A still picture of a moving tile`() {
        val seen = check("state w = 40\nCanvas { height: 60; circle(width / 2 + sin(time) * 40, 30, 12, color: blue) }\nBox { width: w; height: 8; background: red; animate width: 4 }\nInput { placeholder: \"Note\"; onSubmit: ask(value) }\nSlider { value: w; says: \"Width\"; onChange: w = value }").save("moving")
        assertEquals(emptyList<String>(), seen.errors + seen.notes)
        assertNotNull(seen.picture)
        check("Input { onSubmit: ask(value) }\nSlider { value: 3; onChange: refresh() }").has("has no placeholder", "a screen reader can't tell")
        check("Canvas { height: 60; for i in range(60) { for j in range(60) { circle(i * 4 + sin(time + j), j, 1) } } }").has("This drawing moves", "steps for each frame")
    }

    @Test fun `Trying sets nothing off`() {
        val hands = FakeHands(); val player = parts.around.player as FakePlayer
        player.now.value = com.ryderdavid.pilauncher.shade.Playing(true, "Night Drive", null, null, "Tunes", "p", null, 1.0, 2.0, true, 1.0)
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationListenerAccessGranted(parts.shade.component, true)
        val raw = com.ryderdavid.pilauncher.shade.RawNotification("p", 0, "k", "Chat", "s", "Mom", "Dinner at 7?", null, false, System.currentTimeMillis(), listOf(com.ryderdavid.pilauncher.shade.RawLine("Dinner at 7?", System.currentTimeMillis(), "Mom", false)), false)
        parts.shade.connected(hands, listOf(com.ryderdavid.pilauncher.shade.Note("k", "p", "Chat", "Mom", "Dinner at 7?", 1, canReply = true, raw = raw)))
        val seen = check("source c = pi.chats\nsource m = pi.media\nsource n = pi.notifications\nonTap: media(\"toggle\")\nColumn { Text { text: \"\${c.chats[0].text} \${m.title} \${len(n.items)}\" }\nInput { placeholder: \"Answer\"; onSubmit: reply(c.chats[0].id, value) }\nButton { text: \"Clear\"; onTap: notification(\"dismiss\", n.items[0].key) } }")
        assertEquals(emptyList<String>(), seen.errors + seen.notes)
        assertTrue(seen.samples.getValue("c"), "Dinner at 7?" in seen.samples.getValue("c"))
        assertTrue(hands.did.isEmpty() && player.did.isEmpty())
        assertEquals("nothing is written down for a draft", 0, com.ryderdavid.pilauncher.shade.MessageStore(app).count())
    }

    @Test fun `A change that breaks a list`() {
        val had = dev.omalauncher.widgets.lang.Json.parse("""[{"name": "socks"}]""")
        fun change(row: String) = finish("the check") { Checker(stage, parts.tiles.feeds, held = { if (it == "t1") mapOf("items" to had) else emptyMap() }) { looks }
            .check(Draft("d1", "large", "tile \"t\" {\nstate items = [] persist\nsays: \"Packing\"\nColumn { for i in items { Text { text: $row } }\nInput { placeholder: \"Add\"; onSubmit: items = items + [{name: value, count: 1}] } }\n}", tile = "t1")) }
        val bad = change("match(i.count == null ? 1 : \"x\", \"(\")")
        assertTrue(bad.errors.toString(), "what the owner has put into it" in bad.errors.single())
        assertEquals("""[{"name":"socks"}]""", bad.samples["items (kept, what the owner put in)"])
        val good = change("\"\${i.name} \${i.count ?? 1}\"")
        assertEquals(emptyList<String>(), good.errors); assertNotNull(good.picture)
    }

    @Test fun `A page that has to be scrolled`() {
        looks = Looks(352, false, 1f, 500)
        fun page(rows: Int) = check("size: page\nColumn { for i in range($rows) { Text { text: \"fish \${i}\" } } }", size = "page")
        val fits = page(5); assertEquals(emptyList<String>(), fits.notes); assertEquals("all of the page", 500, fits.height)
        val long = page(40); assertTrue(long.notes.toString(), long.notes.single().let { it.startsWith("It is ") && it.endsWith("and 500 can be seen without scrolling.") })
    }

    @Test fun `only wrong with nothing yet`() {
        web.pages["https://a.test"] = { "fine" }
        val seen = check("source n = http(\"https://a.test\")\nText { text: n.there ? n.data : \"wait\"; fontSize: n.there ? 15 : 8 }")
        assertEquals(listOf("\"wait\" is 8 sp. The app's smallest text is 13, with nothing yet."), seen.notes)
    }

    @Test fun `data that can't be had`() {
        where.allowed = false
        val seen = check("source s = pi.sky\nsource n = http(\"https://nowhere.test/x\") json\nText { text: \"\${s.now.temp ?? \"–\"} \${n.data.x ?? \"–\"}\" }")
        seen.has("s isn't allowed or connected yet", "n couldn't be read: It answered 404")
        assertEquals(emptyList<String>(), seen.errors)
        assertTrue(seen.samples.getValue("n"), "It answered 404" in seen.samples.getValue("n"))
    }

    @Test fun `a picture from the web, and one that isn't there`() {
        check("Image { src: \"https://a.test/none.png\"; height: 40 }").has("The picture at https://a.test/none.png didn't load")
    }

    @Test fun `what a script printed comes with the draft`() {
        val seen = check("source s = pi.script(\"agents\") json\nText { text: \"\${s.data.open} open\" }", scripts = mapOf("agents" to ScriptSaid(1.0, "{\"open\": 4}")))
        assertTrue(seen.samples.toString(), "\"open\":4" in seen.samples.getValue("s"))
        assertTrue("the Mac wasn't asked for it", mac.asked.none { "scripts" in it.first })
    }

    @Test fun `a small one, and one without any source`() {
        val seen = check("Text { text: \"Hello\" }", size = "small")
        assertEquals(171 + 24, Base64.decode(seen.picture, 0).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }.let { (it.width / 1.5f).toInt() })
    }

    @Test fun `a display without a size is never made`() {
        val hidden = HiddenStage(app)
        for ((w, h) in listOf(0 to 100, 100 to 0, -1 to 5, 9000 to 10)) assertNull(finish("nothing") { hidden.show(w, h, {}) { _, _ -> "drawn" } })
        assertEquals(1, app.getSystemService(DisplayManager::class.java).displays.size)
    }

    @Test fun `Answer for an older draft`() {
        mac.drafts += Draft("one", "wide", "tile \"a\" { says: \"a\"; Text { text: \"one\" } }"); mac.making = true
        parts.checks.follow(); parts.mac.follow()
        until("the first") { mac.checked.containsKey("one") }
        // Another came while this one was being tried, so the Mac no longer wants the answer.
        mac.drafts += Draft("two", "wide", "tile \"a\" { says: \"a\"; Text { text: \"two\" } }")
        until("the second") { mac.checked.containsKey("two") }
        assertEquals(emptyList<String>(), mac.checked.getValue("two").errors)
    }

    @Test fun `Phone away`() {
        mac.offline = true
        parts.checks.follow(); parts.mac.follow(); passTime(3_000)
        mac.drafts += Draft("one", "wide", "tile \"a\" { Text { text: 1 } }")
        passTime(5_000); assertTrue(mac.checked.isEmpty())
        mac.offline = false; parts.mac.hurry()
        until("the check once it is back") { mac.checked.containsKey("one") }
        // Without the owner looking: the push plans a job, and that does the same.
        parts.checks.rest()
        CheckJob.plan(app)
        val job = app.getSystemService(JobScheduler::class.java).allPendingJobs.single { it.service.className == CheckJob::class.java.name }
        assertTrue(job.isExpedited)
        mac.drafts += Draft("two", "wide", "tile \"a\" { Text { text: 1 } }")
        assertTrue(finish("the job") { parts.checks.away() })
        assertNotNull(mac.checked["two"])
        mac.offline = true
        assertFalse("tried again later", finish("the job without a Mac") { parts.checks.away() })
    }
}
