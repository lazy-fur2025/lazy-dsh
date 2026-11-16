package io.github.lazy.dsh.feature.conversation

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.lazy.dsh.R
import io.github.lazy.dsh.core.designsystem.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class DrawTool { Pen, Eraser, Pan }

private val PALETTE = listOf(
    0xff22664b.toInt(),
    0xff172633.toInt(),
    0xffcb7427.toInt(),
    0xff3b65b0.toInt(),
    0xffc93b3b.toInt(),
    0xff7a42b8.toInt(),
)

@Composable
fun DrawingDialog(document: DrawingDocument, onDismiss: () -> Unit, onAttach: (Bitmap) -> Unit) {
    val c = Dsh.colors
    var color by remember { mutableIntStateOf(PALETTE[0]) }
    var width by remember { mutableFloatStateOf(8f) }
    var tool by remember { mutableStateOf(DrawTool.Pen) }
    var expanded by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var busy by remember { mutableStateOf(false) }
    val active = remember { mutableStateListOf<InkPoint>() }
    val scope = rememberCoroutineScope()
    val canvasLabel = stringResource(R.string.drawing_canvas)
    val erasing = tool == DrawTool.Eraser

    fun updateZoom(nextScale: Float, nextPan: Offset = pan) {
        val clampedScale = nextScale.coerceIn(1f, 4f)
        scale = clampedScale
        pan = clampCanvasPan(nextPan, canvasSize.width.toFloat(), canvasSize.height.toFloat(), clampedScale)
        if (clampedScale <= 1f && tool == DrawTool.Pan) tool = DrawTool.Pen
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        DialogBlurBehind()
        Column(
            Modifier
                .padding(horizontal = if (expanded) 6.dp else 18.dp, vertical = if (expanded) 8.dp else 20.dp)
                .widthIn(max = if (expanded) 960.dp else 480.dp)
                .fillMaxWidth()
                .then(if (expanded) Modifier.fillMaxHeight(0.95f) else Modifier)
                .frost(Radius.panel, GlassTier.Thick, elevation = 28.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            c.brandGradStart.copy(alpha = if (c.isDark) 0.08f else 0.05f),
                            Color.Transparent,
                        ),
                    ),
                )
                .background(c.canvas.copy(alpha = 1f))
                .border(
                    0.75.dp,
                    Brush.verticalGradient(
                        listOf(
                            c.brandGradStart.copy(alpha = if (c.isDark) 0.45f else 0.32f),
                            c.glassStrokeTop,
                            c.glassStrokeBottom,
                        ),
                    ),
                    Radius.panel,
                )
                .padding(if (expanded) 14.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(if (expanded) 10.dp else 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(4.dp, 18.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(c.brandGradStart, c.brandGradEnd))))
                Spacer(Modifier.width(8.dp))
                DIcon(R.drawable.dsw_draw_outline, size = 16.dp, tint = c.labelPrimary)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.drawing_title), Modifier.weight(1f), style = DshType.l20, color = c.labelPrimary)
                DButton(
                    text = stringResource(if (expanded) R.string.drawing_collapse else R.string.drawing_expand),
                    onClick = { expanded = !expanded },
                    variant = if (expanded) BtnVariant.Outline else BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    icon = if (expanded) R.drawable.dsw_compact_outline else R.drawable.dsw_fullscreen_outline,
                )
            }
            GlassDivider()
            if (!expanded) {
                Text(stringResource(R.string.drawing_description), style = DshType.xs13, color = c.labelSecondary)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PALETTE.forEachIndexed { index, value ->
                    val label = stringResource(R.string.drawing_color, index + 1)
                    val selected = color == value && tool == DrawTool.Pen
                    Box(
                        Modifier.padding(end = if (index == PALETTE.lastIndex) 0.dp else 8.dp)
                            .size(if (expanded) 30.dp else 28.dp)
                            .background(Color(value), CircleShape)
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) c.labelPrimary else c.borderL2,
                                CircleShape,
                            )
                            .semantics { contentDescription = label }
                            .pressable({ color = value; tool = DrawTool.Pen }, CircleShape),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DButton(
                    text = stringResource(R.string.drawing_pen),
                    onClick = { tool = DrawTool.Pen },
                    variant = if (tool == DrawTool.Pen) BtnVariant.Outline else BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    icon = R.drawable.dsw_draw_outline,
                )
                DButton(
                    text = stringResource(if (erasing) R.string.drawing_eraser_on else R.string.drawing_eraser),
                    onClick = { tool = if (erasing) DrawTool.Pen else DrawTool.Eraser },
                    variant = if (erasing) BtnVariant.Outline else BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    icon = R.drawable.dsw_eraser_outline,
                )
                DButton(
                    text = stringResource(R.string.drawing_pan),
                    onClick = {
                        if (tool == DrawTool.Pan) {
                            tool = DrawTool.Pen
                        } else {
                            if (scale <= 1.01f) updateZoom(2f)
                            tool = DrawTool.Pan
                        }
                    },
                    variant = if (tool == DrawTool.Pan) BtnVariant.Outline else BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    icon = R.drawable.dsw_pan_outline,
                )
                Slider(width, { width = it }, Modifier.weight(1f).height(36.dp), valueRange = 2f..40f)
            }
            val canvasModifier = if (expanded) {
                Modifier.fillMaxWidth().weight(1f)
            } else {
                Modifier.fillMaxWidth().aspectRatio(1.4f)
            }
            Box(canvasModifier) {
            Canvas(
                Modifier.fillMaxSize()
                    .clip(Radius.md)
                    .clipToBounds()
                    .background(Color.White)
                    .border(1.dp, c.borderL2, Radius.md)
                    .onSizeChanged { sz ->
                        canvasSize = sz
                        pan = clampCanvasPan(pan, sz.width.toFloat(), sz.height.toFloat(), scale)
                    }
                    .semantics { contentDescription = canvasLabel }
                    .pointerInput(color, width, tool, busy) {
                        if (busy) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            active.clear()
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            if (w <= 0f || h <= 0f) return@awaitEachGesture

                            if (tool == DrawTool.Pan) {
                                down.consume()
                                do {
                                    val event = awaitPointerEvent()
                                    val z = event.calculateZoom()
                                    val p = event.calculatePan()
                                    val nextScale = (scale * z).coerceIn(1f, 4f)
                                    scale = nextScale
                                    pan = clampCanvasPan(pan + p, w, h, nextScale)
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                                return@awaitEachGesture
                            }

                            var multiTouch = false
                            active.add(canvasToDocument(down.position, w, h, scale, pan))
                            down.consume()
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount > 1) {
                                    if (!multiTouch) {
                                        multiTouch = true
                                        active.clear()
                                    }
                                    val z = event.calculateZoom()
                                    val p = event.calculatePan()
                                    val nextScale = (scale * z).coerceIn(1f, 4f)
                                    scale = nextScale
                                    pan = clampCanvasPan(pan + p, w, h, nextScale)
                                    event.changes.forEach { it.consume() }
                                } else if (!multiTouch) {
                                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (active.size < 4000) {
                                        active.add(canvasToDocument(pointer.position, w, h, scale, pan))
                                    }
                                    pointer.consume()
                                }
                            } while (event.changes.any { it.pressed })

                            if (!multiTouch && active.isNotEmpty()) {
                                val strokeColor = if (erasing) android.graphics.Color.WHITE else color
                                val strokeWidth = if (erasing) width * 2 else width
                                document.append(InkStroke(active.toList(), strokeColor, strokeWidth))
                            }
                            active.clear()
                        }
                    },
            ) {
                val w = size.width
                val h = size.height
                fun ink(stroke: InkStroke) {
                    val points = stroke.points.map { documentToCanvas(it, w, h, scale, pan) }
                    val thickness = stroke.width * (w / 900f) * scale
                    if (points.size == 1) drawCircle(Color(stroke.color), thickness / 2, points[0])
                    points.zipWithNext().forEach { (from, to) -> drawLine(Color(stroke.color), from, to, thickness, StrokeCap.Round) }
                }
                document.strokes.forEach(::ink)
                if (active.isNotEmpty()) {
                    ink(InkStroke(active.toList(), if (erasing) android.graphics.Color.WHITE else color, if (erasing) width * 2 else width))
                }
                if (scale > 1.01f && w > 0f && h > 0f) {
                    val mapW = 72.dp.toPx()
                    val mapH = mapW * (h / w)
                    val pad = 8.dp.toPx()
                    val mapLeft = w - mapW - pad
                    val mapTop = pad
                    drawRect(Color(0xCCFFFFFF), topLeft = Offset(mapLeft, mapTop), size = Size(mapW, mapH))
                    drawRect(Color(0x55172633), topLeft = Offset(mapLeft, mapTop), size = Size(mapW, mapH), style = Stroke(1.dp.toPx()))
                    val topLeftDoc = canvasToDocument(Offset.Zero, w, h, scale, pan)
                    val bottomRightDoc = canvasToDocument(Offset(w, h), w, h, scale, pan)
                    val vx = mapLeft + topLeftDoc.x * mapW
                    val vy = mapTop + topLeftDoc.y * mapH
                    val vw = ((bottomRightDoc.x - topLeftDoc.x) * mapW).coerceAtLeast(6f)
                    val vh = ((bottomRightDoc.y - topLeftDoc.y) * mapH).coerceAtLeast(6f)
                    drawRect(Color(0xFF22664B), topLeft = Offset(vx, vy), size = Size(vw, vh), style = Stroke(1.5.dp.toPx()))
                }
            }
            // Zoom pill floats over the canvas, so it never competes for width with the palette.
            Row(
                Modifier.align(Alignment.TopStart).padding(8.dp)
                    .clip(CircleShape)
                    .background(c.labelPrimary.copy(alpha = if (c.isDark) 0.55f else 0.06f))
                    .border(Hairline, c.borderL3, CircleShape)
                    .alpha(0.96f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(
                    res = R.drawable.dsw_zoom_out_outline,
                    onClick = { updateZoom(scale - 0.5f) },
                    size = 32.dp,
                    iconSize = 14.dp,
                    tint = c.labelPrimary,
                    enabled = scale > 1.01f && !busy,
                    contentDescription = stringResource(R.string.drawing_zoom_out),
                )
                Text(
                    "${(scale * 100).roundToInt()}%",
                    Modifier.clip(CircleShape)
                        .pressable({ updateZoom(1f, Offset.Zero) }, CircleShape, enabled = scale > 1.01f && !busy)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    style = DshType.xxs12m,
                    color = c.labelPrimary,
                )
                IconBtn(
                    res = R.drawable.dsw_zoom_in_outline,
                    onClick = { updateZoom(scale + 0.5f) },
                    size = 32.dp,
                    iconSize = 14.dp,
                    tint = c.labelPrimary,
                    enabled = scale < 3.99f && !busy,
                    contentDescription = stringResource(R.string.drawing_zoom_in),
                )
            }
            }
            Text(stringResource(R.string.drawing_zoom_hint), style = DshType.xxs12, color = c.labelTertiary)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DButton(
                    text = stringResource(R.string.drawing_undo),
                    onClick = document::undo,
                    variant = BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    enabled = document.canUndo && !busy,
                    icon = R.drawable.dsw_undo_outline,
                )
                DButton(
                    text = stringResource(R.string.drawing_redo),
                    onClick = document::redo,
                    variant = BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    enabled = document.canRedo && !busy,
                    icon = R.drawable.dsw_redo_outline,
                )
                DButton(
                    text = stringResource(R.string.drawing_clear),
                    onClick = document::clear,
                    variant = BtnVariant.Ghost,
                    size = BtnSize.Sm,
                    enabled = document.strokes.isNotEmpty() && !busy,
                    icon = R.drawable.dsw_trash_outline,
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DButton(stringResource(R.string.drawing_cancel), onDismiss, variant = BtnVariant.Ghost, enabled = !busy)
                Spacer(Modifier.weight(1f))
                DButton(
                    text = stringResource(R.string.drawing_attach),
                    onClick = {
                        busy = true
                        val snapshot = document.strokes.toList()
                        scope.launch {
                            val bitmap = withContext(Dispatchers.Default) { DrawingDocument.render(snapshot) }
                            onAttach(bitmap)
                            document.reset()
                            onDismiss()
                        }
                    },
                    enabled = !busy && document.strokes.isNotEmpty(),
                    icon = R.drawable.dsw_check_outline,
                )
            }
        }
    }
}
