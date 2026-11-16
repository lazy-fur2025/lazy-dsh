package io.github.lazy.dsh.feature.conversation

import android.app.Application
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DrawingDocumentTest {
    private fun stroke(x: Float) = InkStroke(listOf(InkPoint(x, .5f)), Color.GREEN, 8f)
    @Test fun `clear can be undone and redo is discarded after new drawing`() {
        val doc = DrawingDocument(); doc.append(stroke(.2f)); doc.append(stroke(.7f))
        doc.clear(); assertTrue(doc.strokes.isEmpty())
        doc.undo(); assertEquals(2, doc.strokes.size)
        doc.redo(); assertTrue(doc.strokes.isEmpty())
        doc.undo(); doc.append(stroke(.5f)); assertFalse(doc.canRedo)
        doc.reset(); assertFalse(doc.canUndo); assertTrue(doc.strokes.isEmpty())
    }
    @Test fun `stroke coordinates are normalized and rendered at attachment dimensions`() {
        val doc = DrawingDocument(); doc.append(InkStroke(listOf(InkPoint(-1f, 2f)), Color.BLUE, 8f))
        assertEquals(InkPoint(0f, 1f), doc.strokes.single().points.single())
        val bitmap = doc.bitmap()
        assertEquals(900, bitmap.width); assertEquals(600, bitmap.height); bitmap.recycle()
    }
    @Test fun `drawing limits bound individual strokes and total document`() {
        val doc = DrawingDocument(); doc.append(InkStroke(List(5000) { InkPoint(.5f, .5f) }, Color.BLACK, 8f))
        assertEquals(4000, doc.strokes.single().points.size)
        repeat(600) { doc.append(stroke(.5f)) }
        assertEquals(500, doc.strokes.size)
    }
    @Test fun `zoomed and panned canvas coordinates round trip to normalized document points`() {
        val w = 900f
        val h = 600f
        val scale = 2.5f
        val pan = clampCanvasPan(Offset(180f, -120f), w, h, scale)
        val original = InkPoint(0.32f, 0.68f)
        val screen = documentToCanvas(original, w, h, scale, pan)
        val roundTrip = canvasToDocument(screen, w, h, scale, pan)
        assertEquals(original.x, roundTrip.x, 0.0001f)
        assertEquals(original.y, roundTrip.y, 0.0001f)
        assertEquals(Offset.Zero, clampCanvasPan(Offset(100f, 100f), w, h, 1f))
    }
}
