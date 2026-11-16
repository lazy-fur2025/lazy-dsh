package io.github.lazy.dsh.core.memory

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class ChatMemory(
    val id: String, val text: String, val sourceSession: String, val sourceSeq: Long,
    val quote: String, val createdAt: Long, val updatedAt: Long,
    val approved: Boolean = false, val enabled: Boolean = true, val edited: Boolean = false,
)
@Serializable
data class MemoryState(val version: Int = 1, val enabled: Boolean = false, val revision: Long = 0, val items: List<ChatMemory> = emptyList())

/** App-owned memory. Only approved enabled rows are supplied to later prompts. */
@Singleton
class ConversationMemory @Inject constructor(@ApplicationContext private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = AtomicFile(File(context.filesDir, "memory/conversation-memory.json"))
    var errorMessage: String? = null; private set
    private val initial = try {
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()) json.decodeFromString(MemoryState.serializer(), file.openRead().bufferedReader().use { it.readText() }).also { require(it.version == 1) }
        else MemoryState()
    } catch (error: Exception) {
        errorMessage = error.message ?: "Invalid memory data"; MemoryState()
    }
    private val mutable = MutableStateFlow(initial)
    val state = mutable.asStateFlow()

    @Synchronized private fun commit(next: MemoryState) {
        check(errorMessage == null) { "Memory store could not be read; original file is preserved" }
        file.baseFile.parentFile?.mkdirs()
        val saved = next.copy(revision = mutable.value.revision + 1)
        val out = file.startWrite()
        try { out.write(json.encodeToString(MemoryState.serializer(), saved).toByteArray()); file.finishWrite(out) }
        catch (error: Exception) { file.failWrite(out); throw error }
        mutable.value = saved
    }
    @Synchronized fun setEnabled(enabled: Boolean) = commit(mutable.value.copy(enabled = enabled))
    @Synchronized fun suggest(text: String, session: String, seq: Long, quote: String): ChatMemory {
        require(mutable.value.enabled) { "Memory mode is off" }
        require(text.isNotBlank() && text.length <= 800 && quote.isNotBlank() && quote.length <= 1200 && session.isNotBlank() && seq >= 0) { "Invalid memory or source" }
        mutable.value.items.firstOrNull { it.text == text.trim() }?.let { return it }
        require(mutable.value.items.size < 1000) { "Memory limit reached" }
        val now = System.currentTimeMillis()
        val item = ChatMemory(UUID.randomUUID().toString(), text.trim(), session, seq, quote, now, now)
        commit(mutable.value.copy(items = mutable.value.items + item)); return item
    }
    @Synchronized fun update(id: String, text: String? = null, approved: Boolean? = null, enabled: Boolean? = null) {
        require(mutable.value.items.any { it.id == id }) { "Memory not found" }
        require(text == null || (text.isNotBlank() && text.length <= 800)) { "Invalid memory text" }
        commit(mutable.value.copy(items = mutable.value.items.map { item -> if (item.id != id) item else item.copy(
            text = text?.trim() ?: item.text, approved = approved ?: item.approved, enabled = enabled ?: item.enabled,
            updatedAt = System.currentTimeMillis(), edited = item.edited || (text != null && text.trim() != item.text),
        ) }))
    }
    @Synchronized fun remove(id: String) { commit(mutable.value.copy(items = mutable.value.items.filterNot { it.id == id })) }
    fun active(): List<ChatMemory> = if (!state.value.enabled || errorMessage != null) emptyList() else state.value.items.filter { it.approved && it.enabled }
    fun payload(allowed: Boolean, query: String): JsonObject = buildJsonObject {
        val on = allowed && state.value.enabled && errorMessage == null
        put("enabled", on)
        val tokens = queryTokens(query)
        val ranked = if (!on) emptyList() else active().sortedWith(compareByDescending<ChatMemory> { item ->
            val lower = item.text.lowercase()
            tokens.count { it in lower }
        }.thenByDescending { it.updatedAt }).take(8)
        putJsonArray("items") { ranked.forEach { memory -> addJsonObject { put("id", memory.id); put("text", memory.text) } } }
    }

    /** Extracts Latin/Cyrillic words plus CJK bigrams/characters so unspaced CJK queries rank relevant memories first. */
    internal fun queryTokens(query: String): List<String> {
        val lower = query.lowercase()
        val out = LinkedHashSet<String>()
        Regex("[\\p{IsAlphabetic}\\p{IsDigit}_]{2,}").findAll(lower).forEach { m ->
            val w = m.value
            if (w.any { Character.isIdeographic(it.code) }) {
                if (w.length == 1) out += w else for (i in 0 until w.length - 1) out += w.substring(i, i + 2)
            } else {
                out += w
            }
        }
        Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsHangul}]").findAll(lower).forEach { m ->
            if (out.size < 32) out += m.value
        }
        return out.take(32)
    }
    /** Explicit import only. Legacy source files remain untouched and imported rows need review. */
    @Synchronized fun importPlugin(): Int {
        val source = File(context.filesDir, "dsh-home/data/memory-garden/memories.json")
        if (!source.isFile) return 0
        val old = json.parseToJsonElement(source.readText()).jsonObject["items"]?.jsonArray.orEmpty()
        val current = mutable.value.items.toMutableList(); var count = 0
        old.take(1000).forEach { value ->
            val row = value.jsonObject; val text = row["text"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val origin = row["source"]?.jsonObject ?: return@forEach
            val quote = origin["quote"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val session = origin["sessionId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val seq = origin["eventSeq"]?.jsonPrimitive?.longOrNull ?: return@forEach
            if (text.isBlank() || text.length > 800 || quote.isBlank() || quote.length > 1200 || current.size >= 1000 || current.any { it.text == text }) return@forEach
            val now = System.currentTimeMillis()
            current.add(ChatMemory(UUID.randomUUID().toString(), text, session, seq, quote, now, now, approved = false, enabled = row["enabled"]?.jsonPrimitive?.booleanOrNull ?: true)); count++
        }
        if (count > 0) commit(mutable.value.copy(items = current))
        return count
    }
}
