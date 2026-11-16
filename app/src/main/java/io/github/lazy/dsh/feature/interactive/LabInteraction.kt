package io.github.lazy.dsh.feature.interactive

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.lazy.dsh.R
import io.github.lazy.dsh.core.engine.EngineManager
import io.github.lazy.dsh.core.interactive.DrawingFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.coroutines.resume

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LabEngineEntryPoint { fun engine(): EngineManager }

/** Only opt-in lab artifacts get this bridge. It cannot run arbitrary tools, files or RPCs. */
internal class LabWebView(context: Context) : WebView(context) { var lab: LabInteraction? = null }

internal fun configureLabInteraction(web: WebView, interaction: String?) {
    val view = web as? LabWebView ?: return
    if (view.lab?.interaction == interaction) return
    releaseLabInteraction(view)
    if (interaction !in setOf("lab-memory", "lab-observer", "lab-drawing")) return
    view.lab = LabInteraction(view, interaction!!).also { view.addJavascriptInterface(it, "DSHLab") }
}

internal fun releaseLabInteraction(web: WebView) {
    (web as? LabWebView)?.let { view -> view.lab?.close(); view.lab = null; view.removeJavascriptInterface("DSHLab") }
}

/** Scope and confirmations die with the WebView; requests time out before the JS client does. */
internal class LabInteraction(private val web: WebView, val interaction: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var busy = false
    private var closed = false

    @JavascriptInterface
    fun postMessage(raw: String) {
        if (raw.length > 3 * 1024 * 1024) return
        scope.launch {
            val ctx = web.context
            val request = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return@launch
            val id = runCatching { request["id"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: return@launch
            if (!id.matches(Regex("^[0-9]{1,12}$"))) return@launch
            if (busy) { reply(id, error = ctx.getString(R.string.lab_busy_error)); return@launch }
            busy = true
            try {
                val result = withTimeout(18_000) {
                    val op = request["op"]?.jsonPrimitive?.contentOrNull ?: error(ctx.getString(R.string.lab_missing_op))
                    val args = request["args"] as? JsonObject ?: buildJsonObject { }
                    require(LabOperations.allowed(interaction, op)) { ctx.getString(R.string.lab_unsupported_op) }
                    when (op) {
                        "drawing.save" -> {
                            require(confirm(ctx.getString(R.string.lab_drawing_save_title), ctx.getString(R.string.lab_drawing_save_msg))) {
                                ctx.getString(R.string.lab_drawing_save_cancelled)
                            }
                            val png = args["png"]?.jsonPrimitive?.contentOrNull ?: error(ctx.getString(R.string.lab_drawing_missing_png))
                            withContext(Dispatchers.IO) { DrawingFiles.save(ctx.applicationContext, png) }
                        }
                        else -> {
                            if (op == "memory.change") {
                                val action = args["action"]?.jsonPrimitive?.contentOrNull ?: error(ctx.getString(R.string.lab_memory_missing_action))
                                val content = args["text"]?.jsonPrimitive?.contentOrNull?.take(800)
                                val enabled = args["enabled"]?.jsonPrimitive?.contentOrNull
                                val detail = content ?: enabled?.let { ctx.getString(R.string.lab_memory_enabled_state, it) } ?: ctx.getString(R.string.lab_memory_delete_note)
                                val body = ctx.getString(R.string.lab_memory_change_msg, action, args["id"]?.jsonPrimitive?.contentOrNull.orEmpty(), detail)
                                require(confirm(ctx.getString(R.string.lab_memory_change_title), body)) {
                                    ctx.getString(R.string.lab_memory_change_cancelled)
                                }
                            }
                            val method = when (op) {
                                "memory.list" -> "android/lab/memory/list"
                                "memory.change" -> "android/lab/memory/change"
                                "trace.snapshot" -> "android/lab/trace/snapshot"
                                else -> error(ctx.getString(R.string.lab_unsupported_op))
                            }
                            val engine = EntryPointAccessors.fromApplication(ctx.applicationContext, LabEngineEntryPoint::class.java).engine()
                            engine.control().request(method, args)
                        }
                    }
                }
                reply(id, result = result)
            } catch (_: TimeoutCancellationException) { reply(id, error = ctx.getString(R.string.lab_timeout_error)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { reply(id, error = e.message?.take(400) ?: ctx.getString(R.string.lab_generic_error)) }
            finally { busy = false }
        }
    }

    private suspend fun confirm(title: String, message: String): Boolean = suspendCancellableCoroutine { continuation ->
        var context: Context? = web.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        val activity = context as? Activity
        if (activity == null || activity.isFinishing || !web.isAttachedToWindow) { continuation.resume(false); return@suspendCancellableCoroutine }
        val dialog = AlertDialog.Builder(activity).setTitle(title).setMessage(message)
            .setPositiveButton(activity.getString(R.string.lab_confirm_ok)) { _, _ -> if (continuation.isActive) continuation.resume(true) }
            .setNegativeButton(activity.getString(R.string.lab_confirm_cancel)) { _, _ -> if (continuation.isActive) continuation.resume(false) }
            .create()
        dialog.setOnCancelListener { if (continuation.isActive) continuation.resume(false) }
        dialog.setOnDismissListener { if (continuation.isActive) continuation.resume(false) }
        continuation.invokeOnCancellation { web.post { dialog.dismiss() } }
        dialog.show()
    }

    private fun reply(id: String, result: kotlinx.serialization.json.JsonElement? = null, error: String? = null) {
        if (closed) return
        val payload = buildJsonObject { put("id", id); result?.let { put("result", it) }; error?.let { put("error", it) } }
        // JsonPrimitive quotes the *whole* JSON text before embedding it in JavaScript.
        val quoted = JsonPrimitive(payload.toString()).toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        web.evaluateJavascript("window.dispatchEvent(new CustomEvent('dsh-lab-response',{detail:JSON.parse($quoted)}));", null)
    }

    fun close() { closed = true; scope.cancel() }
}

internal object LabOperations {
    fun allowed(interaction: String, op: String): Boolean = when (interaction) {
        "lab-memory" -> op == "memory.list" || op == "memory.change"
        "lab-observer" -> op == "trace.snapshot"
        "lab-drawing" -> op == "drawing.save"
        else -> false
    }
}
