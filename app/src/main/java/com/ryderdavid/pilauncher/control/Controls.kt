package com.ryderdavid.pilauncher.control

import com.ryderdavid.pilauncher.pi.Got
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryderdavid.pilauncher.Parts
import com.ryderdavid.pilauncher.pi.Connection
import com.ryderdavid.pilauncher.pi.Contact
import com.ryderdavid.pilauncher.pi.Entry
import com.ryderdavid.pilauncher.pi.Now
import com.ryderdavid.pilauncher.pi.Notice
import com.ryderdavid.pilauncher.ui.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.ZoneId

// Places of these pages, as text like all others.
const val ROLES = "roles"
const val ENGINE = "engine"
const val TOOLS = "tools"
const val SKILLS = "skills"
const val ALWAYS = "always"
/** One service in Tools: "tool:mail". */
const val TOOL = "tool:"
const val JOB = "job:"
/** Connecting an MCP server or an API: "link:" for a new one, "link:<name>" for the key and address of one. */
const val LINK = "link:"
/** Something new: "grow:" to say what, "grow:<id>" for one that was drafted. */
const val GROW = "grow:"

fun isControl(place: String) = place in setOf(ROLES, ENGINE, TOOLS, SKILLS, ALWAYS) || listOf(TOOL, JOB, GROW, LINK).any(place::startsWith)

/** Where these pages lead. [swap] goes to a page in place of this one, so tabs don't pile up behind Back. */
class Ways(val go: (String) -> Unit, val swap: (String) -> Unit, val back: () -> Unit, val phone: () -> Unit, val widgets: () -> Unit, val chat: (String) -> Unit, val entry: (Entry) -> Unit, val link: (String) -> Unit)

/** The pages about what Pi is and may do. Each reads from the Mac while it is open, and again after every change. */
@Composable
fun Controls(parts: Parts, place: String, now: Now, time: Long, clock: (Long) -> String, ways: Ways, /** The page beside this one, when two are open. */ beside: String? = null, strip: @Composable (Modifier) -> Unit) {
    val control = parts.control
    val away = now.contact != Contact.Good
    val news by control.news.collectAsStateWithLifecycle()
    val always by control.always.collectAsStateWithLifecycle()
    val notice: @Composable () -> Unit = { strip(Modifier.padding(vertical = 4.dp)) }
    val tab = { side: Side -> when (side) { Side.Pi -> ways.swap(ROLES); Side.Engine -> ways.swap(ENGINE); Side.Tools -> ways.swap(TOOLS); Side.Skills -> ways.swap(SKILLS); Side.Widgets -> ways.widgets() } }
    LifecycleResumeEffect(place, news, away) {
        val work = parts.scope.launch {
            var first = true
            while (!away) {
                when {
                    place == ALWAYS -> control.lookAlways()
                    place == ROLES -> { control.lookRoles(); control.lookAlways(); control.lookAbilities() }
                    place == TOOLS -> control.lookServices()
                    place == SKILLS -> control.lookSkills()
                    place == ENGINE -> control.lookEngine(check = first)
                    place.startsWith(TOOL) -> control.lookService(place.removePrefix(TOOL))
                    place.startsWith(JOB) -> { if (always == null) control.lookAlways(); if (!control.lookJob(place.removePrefix(JOB))) { parts.mac.notice(Notice("This job isn't kept any more.")); ways.back(); return@launch } }
                    place.length > GROW.length && place.startsWith(GROW) -> control.followAbility(place.removePrefix(GROW))
                }
                first = false
                delay(10_000)
            }
        }
        onPauseOrDispose { work.cancel() }
    }
    when {
        place == ALWAYS -> AlwaysPage(always, away, time, remember(always?.timeZone) { runCatching { ZoneId.of(always?.timeZone) }.getOrDefault(ZoneId.systemDefault()) }, clock, AlwaysActions(control::pause, { job, on -> control.turn(job.id, on) }, { ways.go(JOB + it.id) }, { ways.go(GROW) }, beside?.removePrefix(JOB)), ways.back, notice)
        place == ROLES -> {
            val roles by control.roles.collectAsStateWithLifecycle()
            val abilities by control.abilities.collectAsStateWithLifecycle()
            RolesPage(roles, always, abilities, away, time, clock, tab, RolesActions({ role, on -> control.turnRole(role.name, on) }, { ways.go(GROW) }, { ways.go(ALWAYS) }, { ways.go(GROW + it.id) }, ways.phone), notice, ways.back)
        }
        place == TOOLS -> {
            val services by control.services.collectAsStateWithLifecycle()
            ToolsPage(services, away, tab, ToolsActions({ ways.go(TOOL + it.id) }, { service, role, on -> control.give(service.id, role, on) }, { parts.mac.notice(Notice(it)) }, beside?.removePrefix(TOOL), { ways.go(LINK) }), notice, ways.back)
        }
        place == SKILLS -> {
            val skills by control.skills.collectAsStateWithLifecycle()
            SkillsPage(skills, away, tab, SkillActions({ parts.scope.launch { control.openSkill(it.id) } }, { skill, on -> control.turnSkill(skill.id, on) }, { skill -> parts.scope.launch { control.runSkill(skill.id)?.let(ways.chat) } }, { ways.go(JOB + it) }), notice, close = ways.back)
        }
        place == ENGINE -> {
            val engine by control.engine.collectAsStateWithLifecycle()
            EnginePage(engine, away, time, tab, EngineActions({ parts.scope.launch { control.lookEngine(check = true) } }, { c -> mend(c, ways) { parts.scope.launch { control.lookEngine(check = true) } } }, control::backup), notice, ways.back)
        }
        place.startsWith(TOOL) -> {
            val id = place.removePrefix(TOOL)
            val service by control.service.collectAsStateWithLifecycle()
            var testing by remember(id) { mutableStateOf(false) }
            ServicePage(service?.takeIf { it.id == id }, away, ServiceActions(
                { control.preset(id, it) }, { part, to -> control.part(id, part.name, to) }, { role, on -> control.give(id, role, on) }, { parts.mac.notice(Notice(it)) },
                { if (!testing) { testing = true; parts.scope.launch { (control.testLink(id.substringAfter(':')) as? Got.Not)?.let { parts.mac.notice(Notice(it.why)) }; testing = false } } }, { ways.go(LINK + id.substringAfter(':')) }, { control.unlink(id.substringAfter(':')); ways.back() }, { control.onlyLooks(id.substringAfter(':'), true) }, testing,
            ), notice, ways.back)
        }
        place == LINK -> NewLinkPage(LinkActions(control::lookAt, control::tryPath, control::connect) { ways.swap(TOOL + it) }, notice, ways.back)
        place.startsWith(LINK) -> {
            val name = place.removePrefix(LINK)
            val service by control.service.collectAsStateWithLifecycle()
            RekeyPage(service?.connection?.takeIf { it.name == name }, name, { url, key, at -> control.relink(name, url, key, at) }, notice, ways.back)
        }
        place.startsWith(JOB) -> {
            val id = place.removePrefix(JOB)
            val job by control.job.collectAsStateWithLifecycle()
            val told by control.told.collectAsStateWithLifecycle()
            val one = job?.takeIf { it.id == id }
            val cards = one?.runs?.mapNotNull { it.card }.orEmpty()
            JobPage(one, away, always?.paused != null, now.needs.firstOrNull { it.card?.id in cards }, always?.quiet, told, time, clock, JobActions(
                { control.turn(id, it) }, { control.alone(id, it) }, { control.quiet(id, it) }, { control.plan(id, it) }, { control.tell(id, it) }, control::untell, { control.runNow(id) }, { control.dropJob(id); ways.back() }, ways.entry,
            ), notice, ways.back)
        }
        place == GROW -> TeachPage(GrowActions(teach = { ways.swap(GROW + control.teach(it)) }), notice, ways.back)
        place.startsWith(GROW) -> {
            val id = place.removePrefix(GROW)
            val ability by control.ability.collectAsStateWithLifecycle()
            ability?.takeIf { it.id == id }?.let { one ->
                GrowPage(one, away, clock, GrowActions({}, { name, on -> control.touch(id, name, on) }, { control.tryIt(id) }, { control.keep(id) }, { control.dropAbility(id); ways.back() }, { control.tellAbility(id, it) }, { ways.go(TOOL + it.service) }, { ways.go(JOB + it) }), notice, ways.back)
            }
        }
    }
}

/** The one tap that puts a connection right: the page to sign in, or another look when that is all there is to do. */
private fun mend(connection: Connection, ways: Ways, again: () -> Unit) { connection.fix?.open?.let { ways.go(TOOL + it) } ?: connection.fix?.url?.let(ways.link) ?: again() }
