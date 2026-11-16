package io.github.lazy.dsh.core.interactive

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import io.github.lazy.dsh.feature.interactive.LabOperations
import io.github.lazy.dsh.feature.interactive.sandboxedWebView
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class LabDrawingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    @After fun clean() { File(context.filesDir, "drawings").deleteRecursively(); File(context.filesDir, "interactive").deleteRecursively() }

    @Test fun `javascript confirmation dialogs are supported while network and file isolation remain on`() {
        val web = sandboxedWebView(context)
        try {
            assertNotNull(web.webChromeClient)
            assertTrue(web.settings.blockNetworkLoads)
            assertTrue(web.settings.blockNetworkImage)
            assertFalse(web.settings.allowFileAccess)
            assertFalse(web.settings.allowContentAccess)
            assertFalse(web.settings.javaScriptCanOpenWindowsAutomatically)
        } finally { web.destroy() }
    }

    @Test fun `lab channels are opt in persisted and removed on ordinary update`() {
        val page = InteractiveArtifacts.save(context, "<p>memory</p>", "Memory", "lab-test", "lab-memory")
        assertEquals("lab-memory", InteractiveArtifacts.read(context, page.id)!!.interaction)
        InteractiveArtifacts.save(context, "<p>ordinary</p>", null, page.id)
        assertNull(InteractiveArtifacts.read(context, page.id)!!.interaction)
        assertTrue(runCatching { InteractiveArtifacts.save(context, "x", null, interaction = "shell") }.isFailure)
    }

    @Test fun `each bridge channel has only its narrow operations`() {
        assertTrue(LabOperations.allowed("lab-memory", "memory.change"))
        assertTrue(LabOperations.allowed("lab-observer", "trace.snapshot"))
        assertTrue(LabOperations.allowed("lab-drawing", "drawing.save"))
        for (op in listOf("shell", "capability/invoke", "memory.change", "trace.snapshot", "drawing.save")) {
            assertFalse(LabOperations.allowed("unknown", op))
        }
        assertFalse(LabOperations.allowed("lab-drawing", "memory.change"))
        assertFalse(LabOperations.allowed("lab-memory", "drawing.save"))
        assertFalse(LabOperations.allowed("lab-observer", "memory.change"))
    }

    @Test fun `invalid png cannot create a file`() {
        for (input in listOf("../../escape", "data:image/svg+xml;base64,PHN2Zz4=", "data:image/png;base64,bm90LXBuZw==", "data:image/png;base64," + "A".repeat(3 * 1024 * 1024))) {
            assertTrue(runCatching { DrawingFiles.save(context, input) }.isFailure)
        }
        assertFalse(File(context.filesDir, "drawings").exists())
    }

    @Test fun `png save uses generated private path and enforces quota`() {
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        val png = "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        val result = DrawingFiles.save(context, png)
        val dir = File(context.filesDir, "drawings")
        val saved = dir.listFiles()!!.single()
        assertTrue(saved.name.matches(Regex("^[0-9a-f-]+\\.png$")))
        assertTrue(saved.length() > 0)
        assertEquals(saved.absolutePath, result["path"]!!.jsonPrimitive.content)
        repeat(49) { File(dir, "quota-$it.png").writeBytes(bytes) }
        assertTrue(runCatching { DrawingFiles.save(context, png) }.isFailure)
    }
}
