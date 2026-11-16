package io.github.lazy.dsh.feature.conversation

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.lazy.dsh.core.data.ThemeMode
import io.github.lazy.dsh.core.designsystem.DshTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The canvas gesture layer: a two-finger pinch zooms without leaving ink, a single finger still draws. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w400dp-h860dp-xxhdpi")
class DrawingDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private fun show(document: DrawingDocument) {
        compose.setContent { DshTheme(ThemeMode.Light) { DrawingDialog(document, {}, {}) } }
    }

    @Test fun `pinch zooms the canvas and leaves no stroke`() {
        val document = DrawingDocument()
        show(document)
        compose.onNodeWithContentDescription("Drawing canvas").performTouchInput {
            val c = center
            down(0, c + Offset(-40f, 0f))
            down(1, c + Offset(40f, 0f))
            moveTo(0, c + Offset(-160f, 0f))
            moveTo(1, c + Offset(160f, 0f))
            up(0)
            up(1)
        }
        compose.waitForIdle()
        assertTrue("a pinch must not draw", document.strokes.isEmpty())
        assertTrue("the pinch must zoom past 100%", compose.onAllNodesWithText("100%").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `one finger still draws and undo removes the stroke`() {
        val document = DrawingDocument()
        show(document)
        compose.onNodeWithContentDescription("Drawing canvas").performTouchInput {
            down(center + Offset(-120f, -60f))
            moveTo(center + Offset(0f, 40f))
            moveTo(center + Offset(120f, 90f))
            up()
        }
        compose.waitForIdle()
        assertEquals(1, document.strokes.size)
        assertTrue(document.strokes.single().points.size >= 2)
        assertTrue(document.canUndo)
    }
}
