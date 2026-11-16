package io.github.lazy.dsh.feature.conversation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

data class InkPoint(val x: Float, val y: Float)
data class InkStroke(val points: List<InkPoint>, val color: Int, val width: Float)

internal fun clampCanvasPan(pan: Offset, width: Float, height: Float, scale: Float): Offset {
    val s = scale.coerceIn(1f, 4f)
    if (s <= 1f || width <= 0f || height <= 0f) return Offset.Zero
    val maxX = (width * (s - 1f)) / 2f
    val maxY = (height * (s - 1f)) / 2f
    return Offset(pan.x.coerceIn(-maxX, maxX), pan.y.coerceIn(-maxY, maxY))
}

internal fun canvasToDocument(point: Offset, width: Float, height: Float, scale: Float = 1f, pan: Offset = Offset.Zero): InkPoint {
    if (width <= 0f || height <= 0f) return InkPoint(0f, 0f)
    val s = scale.coerceIn(1f, 4f)
    val clamped = clampCanvasPan(pan, width, height, s)
    val cx = width / 2f
    val cy = height / 2f
    val docX = (((point.x - cx - clamped.x) / s) + cx) / width
    val docY = (((point.y - cy - clamped.y) / s) + cy) / height
    return InkPoint(docX.coerceIn(0f, 1f), docY.coerceIn(0f, 1f))
}

internal fun documentToCanvas(point: InkPoint, width: Float, height: Float, scale: Float = 1f, pan: Offset = Offset.Zero): Offset {
    val s = scale.coerceIn(1f, 4f)
    val clamped = clampCanvasPan(pan, width, height, s)
    val cx = width / 2f
    val cy = height / 2f
    return Offset(
        x = (point.x * width - cx) * s + cx + clamped.x,
        y = (point.y * height - cy) * s + cy + clamped.y,
    )
}

/** Native drawing draft. Shared with the composer draft, so rotation does not erase it. */
class DrawingDocument {
    var strokes by mutableStateOf<List<InkStroke>>(emptyList()); private set
    private val past = ArrayDeque<List<InkStroke>>()
    private val future = ArrayDeque<List<InkStroke>>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    fun append(stroke: InkStroke) {
        if (stroke.points.isEmpty() || strokes.size >= 500) return
        checkpoint()
        strokes = strokes + stroke.copy(points = stroke.points.take(4000).map { InkPoint(it.x.coerceIn(0f, 1f), it.y.coerceIn(0f, 1f)) })
    }
    fun clear() { if (strokes.isNotEmpty()) { checkpoint(); strokes = emptyList() } }
    fun undo() { if (past.isNotEmpty()) { future.addLast(strokes); strokes = past.removeLast(); sync() } }
    fun redo() { if (future.isNotEmpty()) { past.addLast(strokes); strokes = future.removeLast(); sync() } }
    fun reset() { strokes = emptyList(); past.clear(); future.clear(); sync() }
    private fun checkpoint() { past.addLast(strokes); if (past.size > 80) past.removeFirst(); future.clear(); sync() }
    private fun sync() { canUndo = past.isNotEmpty(); canRedo = future.isNotEmpty() }
    fun bitmap(): Bitmap = render(strokes)
    companion object {
        fun render(strokes: List<InkStroke>, width: Int = 900, height: Int = 600): Bitmap {
            require(width in 1..2048 && height in 1..2048)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            strokes.forEach { stroke ->
                paint.color = stroke.color; paint.strokeWidth = stroke.width * width / 900f
                if (stroke.points.size == 1) { paint.style = Paint.Style.FILL; canvas.drawCircle(stroke.points[0].x * width, stroke.points[0].y * height, paint.strokeWidth / 2, paint) }
                else if (stroke.points.isNotEmpty()) {
                    paint.style = Paint.Style.STROKE
                    val line = Path().apply { moveTo(stroke.points[0].x * width, stroke.points[0].y * height); stroke.points.drop(1).forEach { lineTo(it.x * width, it.y * height) } }
                    canvas.drawPath(line, paint)
                }
            }
            return bitmap
        }
    }
}
