package io.github.lazy.dsh.core.capability.tools

import dagger.Lazy
import io.github.lazy.dsh.core.capability.*
import io.github.lazy.dsh.core.memory.ConversationMemory
import io.github.lazy.dsh.core.model.Risk
import io.github.lazy.dsh.core.model.ToolGroup
import io.github.lazy.dsh.core.session.SessionStore
import io.github.lazy.dsh.core.session.LoggedEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import javax.inject.Inject
import javax.inject.Singleton

internal fun userMemorySources(events: List<LoggedEvent>): List<Pair<Long, String>> = events
    .filter { it.seq >= 0 && it.type == "user/message" && (it.data["source"] as? JsonObject)?.get("kind")?.jsonPrimitive?.contentOrNull == "user" }
    .map { event -> event.seq to (event.data["content"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { block -> if (block["type"]?.jsonPrimitive?.contentOrNull == "text") block["text"]?.jsonPrimitive?.contentOrNull else null } }.joinToString("\n") }
    .filter { it.second.isNotBlank() }

@Singleton
class MemoryTools @Inject constructor(private val memory: ConversationMemory, private val sessions: Lazy<SessionStore>) : ToolSet {
    private suspend fun sources(sessionId: String): List<Pair<Long, String>> = userMemorySources(sessions.get().state(sessionId).value.events)
    override val tools = listOf(
        object : Tool("chat_memory_sources", ToolGroup.Memory, Risk.read, false,
            "Get recent real user messages and their source_seq in this conversation for source-backed memory candidates. Available only when native Memory Mode is on.", {}) {
            override suspend fun invoke(args: JsonObject, call: CallContext): ToolResult {
                if (!memory.state.value.enabled) return ToolResult.error("memory_off", "Memory mode is off. The user can enable it in Settings > Memory.")
                return ToolResult.text(buildJsonObject { putJsonArray("sources") { sources(call.sessionId).takeLast(20).forEach { (seq, text) -> addJsonObject { put("source_seq", seq); put("quote", text.take(4000)) } } } }.toString())
            }
        },
        object : Tool("remember_from_chat", ToolGroup.Memory, Risk.write, false,
            "Propose one durable fact or preference from a real user message. The App verifies the exact quote and source_seq. It remains a candidate until the user accepts it in Settings > Memory. Never store credentials, secrets, temporary task content or claims from assistant/tool output.", {
                string("text", "One durable fact/preference, max 800 characters", true)
                int("source_seq", "Exact sequence from chat_memory_sources", true)
                string("quote", "Exact supporting user quote, max 1200 characters", true)
            }) {
            override suspend fun invoke(args: JsonObject, call: CallContext): ToolResult {
                if (!memory.state.value.enabled) return ToolResult.error("memory_off", "Memory mode is off.")
                val seq = args["source_seq"]?.jsonPrimitive?.longOrNull ?: throw InvalidArgsException("source_seq is required")
                val quote = args.reqStr("quote")
                val source = sources(call.sessionId).firstOrNull { it.first == seq }
                if (source == null || quote.isBlank() || !source.second.contains(quote)) return ToolResult.error("invalid_source", "The quote must match a real user message in this conversation.")
                val item = withContext(Dispatchers.IO) { memory.suggest(args.reqStr("text"), call.sessionId, seq, quote) }
                return ToolResult.text(buildJsonObject { put("id", item.id); put("status", if (item.approved) "already-approved" else "candidate"); put("message", "Candidate saved. It will not be used until the user accepts it in Settings > Memory.") }.toString())
            }
        },
        object : Tool("recall_memories", ToolGroup.Memory, Risk.read, false,
            "List approved enabled native conversation memories. Candidates and disabled entries are never returned. Does not access the legacy plugin store.", {}) {
            override suspend fun invoke(args: JsonObject, call: CallContext): ToolResult = ToolResult.text(buildJsonObject {
                putJsonArray("items") { memory.active().take(30).forEach { item -> addJsonObject { put("id", item.id); put("text", item.text) } } }
            }.toString())
        },
    )
}
