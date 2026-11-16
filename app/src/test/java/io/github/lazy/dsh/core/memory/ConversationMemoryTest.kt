package io.github.lazy.dsh.core.memory

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.lazy.dsh.core.capability.tools.userMemorySources
import io.github.lazy.dsh.core.session.LoggedEvent
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ConversationMemoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Before fun setup() = clean()
    @After fun clean() { File(context.filesDir, "memory").deleteRecursively(); File(context.filesDir, "dsh-home/data/memory-garden").deleteRecursively() }
    @Test fun `off by default, review needed, disable and deletion survive reload`() {
        val store = ConversationMemory(context)
        assertFalse(store.state.value.enabled)
        assertTrue(runCatching { store.suggest("中文", "s", 1, "喜欢中文") }.isFailure)
        store.setEnabled(true)
        val entry = store.suggest("偏好中文", "s", 1, "我喜欢中文")
        assertTrue(store.active().isEmpty())
        store.update(entry.id, approved = true)
        assertEquals(1, store.active().size)
        store.update(entry.id, enabled = false)
        assertTrue(ConversationMemory(context).active().isEmpty())
        store.remove(entry.id)
        assertTrue(ConversationMemory(context).state.value.items.isEmpty())
    }
    @Test fun `editing preserves provenance and excluded modes receive no memories`() {
        val store = ConversationMemory(context); store.setEnabled(true)
        val entry = store.suggest("中文", "source-chat", 8, "请用中文")
        store.update(entry.id, text = "使用中文回答", approved = true)
        assertEquals("请用中文", store.state.value.items.single().quote)
        assertEquals("source-chat", store.state.value.items.single().sourceSession)
        assertTrue(store.state.value.items.single().edited)
        assertEquals(0, store.payload(false, "中文")["items"]!!.jsonArray.size)
        assertEquals(1, store.payload(true, "中文")["items"]!!.jsonArray.size)
        store.setEnabled(false)
        assertEquals(0, store.payload(true, "中文")["items"]!!.jsonArray.size)
    }
    @Test fun `only actual user events can support a candidate`() {
        fun event(seq: Long, type: String, kind: String) = LoggedEvent(seq, type, 1, buildJsonObject {
            putJsonObject("source") { put("kind", kind) }; putJsonArray("content") { addJsonObject { put("type", "text"); put("text", "原话") } }
        })
        assertEquals(listOf(4L to "原话"), userMemorySources(listOf(event(4, "user/message", "user"), event(5, "user/message", "runtime-context"), event(6, "assistant/message", "user"), event(-1, "user/message", "user"))))
    }
    @Test fun `damaged store is preserved rather than reset on a write`() {
        val file = File(context.filesDir, "memory/conversation-memory.json"); file.parentFile!!.mkdirs(); file.writeText("broken")
        val store = ConversationMemory(context)
        assertNotNull(store.errorMessage)
        assertTrue(runCatching { store.setEnabled(true) }.isFailure)
        assertEquals("broken", file.readText())
    }
    @Test fun `legacy plugin import is explicit idempotent and requires review`() {
        val file = File(context.filesDir, "dsh-home/data/memory-garden/memories.json"); file.parentFile!!.mkdirs()
        val original = """{"items":[{"text":"中文","enabled":true,"source":{"sessionId":"s","eventSeq":9,"quote":"我喜欢中文"}}]}"""
        file.writeText(original)
        val store = ConversationMemory(context)
        assertTrue(store.state.value.items.isEmpty())
        assertEquals(1, store.importPlugin()); assertEquals(0, store.importPlugin())
        store.setEnabled(true); assertTrue(store.active().isEmpty())
        assertEquals(original, file.readText())
    }
    @Test fun `unspaced CJK query ranks matching memories above newer unrelated ones`() {
        val store = ConversationMemory(context); store.setEnabled(true)
        val relevant = store.suggest("出差一般坐高铁靠窗座位", "s", 1, "我喜欢坐高铁靠窗")
        store.update(relevant.id, approved = true)
        repeat(9) { i ->
            val other = store.suggest("无关偏好条目 $i", "s", (i + 2).toLong(), "无关原话 $i")
            store.update(other.id, approved = true)
        }
        val items = store.payload(true, "帮我查一下明天去上海的高铁座位")["items"]!!.jsonArray
        assertEquals(8, items.size)
        assertEquals(relevant.id, items.first().jsonObject["id"]!!.jsonPrimitive.content)
    }
}
