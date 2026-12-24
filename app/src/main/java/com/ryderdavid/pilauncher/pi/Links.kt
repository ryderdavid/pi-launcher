package com.ryderdavid.pilauncher.pi

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where a service wants its key: bearer (the usual header), a header of its own, query (the end of the address) or body (what is sent). */
@Immutable @Serializable
data class KeyPlace(@SerialName("in") val where: String = "bearer", val name: String = "") {
    fun json(): JsonObject = buildJsonObject { put("in", where); if (where != "bearer") put("name", name) }
    /** A name is missing. */
    val whole get() = where == "bearer" || Regex("""[\w.-]{1,60}""").matches(name.trim())
}
/** An MCP server or API as the Mac has it. Its key stays there. */
@Immutable @Serializable
data class Linked(
    val id: String, val name: String = "", /** mcp or api. */ val kind: String = "mcp", val url: String = "", val host: String = "", val about: String = "", val hasKey: Boolean = false, val place: KeyPlace = KeyPlace(), val probe: String? = null, val postReads: Boolean = false,
    /** Written in a file on the Mac, so it is changed there. */ val onMac: Boolean = false, val problem: String? = null, val okAt: Long? = null,
)
@Immutable @Serializable
data class FoundTool(val tool: String, val title: String = "", val about: String = "", /** Null when its server doesn't say whether it changes anything. */ val reads: Boolean? = null, val shape: String = "")
/** What an address turned out to be: mcp, api, signin, locked (it wants a key first), refused (not this key) or away. */
@Immutable @Serializable
data class SeenThere(val kind: String, val title: String? = null, val name: String = "", val problem: String? = null, val place: KeyPlace = KeyPlace(), val tools: List<FoundTool> = emptyList())
/** One path of an API, tried. [says] is what came back in a few words. */
@Immutable @Serializable
data class TriedApi(val ok: Boolean = false, val refused: Boolean = false, val status: Int? = null, val problem: String? = null, val says: String? = null, val text: String = "")

/** What the owner puts in to add one. The key is held only as long as the page is open. */
data class NewLink(val name: String, val kind: String, val url: String, val about: String = "", val key: String = "", val place: KeyPlace = KeyPlace(), val probe: String? = null, val postReads: Boolean = false, /** Tools they said only look things up, with the shape they saw. */ val looks: Map<String, String> = emptyMap()) {
    fun json(): JsonObject = buildJsonObject {
        put("name", name.trim()); put("kind", kind); put("url", url.trim()); put("about", about.trim()); put("postReads", postReads); put("place", place.json())
        if (key.isNotBlank()) put("key", key.trim())
        if (!probe.isNullOrBlank()) put("probe", probe.trim())
        put("looks", JsonObject(looks.mapValues { JsonPrimitive(it.value) }))
    }
}
/** Something the Mac did, or why not. */
sealed interface Got<out T> { data class Here<T>(val it: T) : Got<T>; data class Not(val why: String, val code: String = "") : Got<Nothing> }
