package io.github.lazy.dsh.core.interactive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** One bounded PNG, one generated file name; never accepts a caller-supplied path. */
object DrawingFiles {
    private const val MAX_BYTES = 2 * 1024 * 1024
    fun save(context: Context, data: String): JsonObject {
        val prefix = "data:image/png;base64,"
        require(data.startsWith(prefix) && data.length <= MAX_BYTES * 4 / 3 + 100) { "绘画必须是小于 2 MB 的 PNG" }
        val bytes = Base64.decode(data.substring(prefix.length), Base64.DEFAULT)
        require(bytes.size <= MAX_BYTES && bytes.take(8) == listOf(137, 80, 78, 71, 13, 10, 26, 10).map { it.toByte() }) { "PNG 数据无效或过大" }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048 && bounds.outWidth.toLong() * bounds.outHeight <= 4_000_000) { "绘画尺寸无效或过大" }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("无法解码绘画")
        try {
            val dir = File(context.filesDir, "drawings").apply { mkdirs() }
            val existing = dir.listFiles()?.filter { it.extension == "png" }.orEmpty()
            require(existing.size < 50 && existing.sumOf { it.length() } + bytes.size <= 25L * 1024 * 1024) { "绘画目录已满，请先整理已保存的作品" }
            val id = UUID.randomUUID().toString()
            val temp = File(dir, "$id.tmp")
            val target = File(dir, "$id.png")
            try {
                temp.outputStream().use { require(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "绘画保存失败" } }
                require(temp.length() <= MAX_BYTES && temp.renameTo(target)) { "绘画保存失败或文件过大" }
            } finally { temp.delete() }
            return buildJsonObject { put("id", id); put("path", target.absolutePath); put("bytes", target.length()) }
        } finally { bitmap.recycle() }
    }
}
