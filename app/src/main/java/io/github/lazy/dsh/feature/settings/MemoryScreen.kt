package io.github.lazy.dsh.feature.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.lazy.dsh.MainActivity
import io.github.lazy.dsh.R
import io.github.lazy.dsh.core.data.SettingsRepository
import io.github.lazy.dsh.core.designsystem.*
import io.github.lazy.dsh.core.memory.ChatMemory
import io.github.lazy.dsh.core.memory.ConversationMemory
import io.github.lazy.dsh.core.model.ToolGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class MemoryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val memory: ConversationMemory,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state = memory.state
    val notice = MutableStateFlow<String?>(memory.errorMessage)
    val noticeIsError = MutableStateFlow(memory.errorMessage != null)
    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
                notice.value = null
                noticeIsError.value = false
            } catch (e: Exception) {
                notice.value = e.message
                noticeIsError.value = true
            }
        }
    }
    fun enable(on: Boolean) = run { settings.setGroupEnabled(ToolGroup.Memory, on); memory.setEnabled(on) }
    fun accept(id: String) = run { memory.update(id, approved = true, enabled = true) }
    fun toggle(id: String, on: Boolean) = run { memory.update(id, enabled = on) }
    fun edit(id: String, text: String) = run { memory.update(id, text = text) }
    fun remove(id: String) = run { memory.remove(id) }
    fun importOld() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val count = memory.importPlugin()
                val msg = if (count > 0) appContext.getString(R.string.memory_import_done, count)
                else appContext.getString(R.string.memory_import_empty)
                notice.value = msg
                noticeIsError.value = false
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                notice.value = e.message
                noticeIsError.value = true
            }
        }
    }
}

@Composable
fun MemoryScreen(onBack: () -> Unit, vm: MemoryViewModel = hiltViewModel()) {
    val c = Dsh.colors
    val state by vm.state.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val noticeIsError by vm.noticeIsError.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var source by remember { mutableStateOf<ChatMemory?>(null) }
    var editing by remember { mutableStateOf<ChatMemory?>(null) }
    var deleting by remember { mutableStateOf<ChatMemory?>(null) }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        DTopBar(stringResource(R.string.memory_title), onBack, glass = true)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                SettingsCard {
                    SettingsRow(
                        title = stringResource(R.string.memory_mode),
                        description = stringResource(R.string.memory_mode_desc),
                        divider = false,
                        leading = {
                            Box(
                                Modifier.size(32.dp).clip(Radius.sm).background(c.businessTertiary),
                                contentAlignment = Alignment.Center,
                            ) {
                                DIcon(R.drawable.dsw_memory_outline, size = 16.dp, tint = c.business)
                            }
                        },
                        trailing = { DSwitch(state.enabled, vm::enable) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.memory_review_hint), style = DshType.xs13, color = c.labelSecondary)
            }
            item {
                Box(contentAlignment = Alignment.CenterEnd) {
                    DInput(query, { query = it }, placeholder = stringResource(R.string.memory_search))
                    if (query.isNotEmpty()) {
                        IconBtn(
                            res = R.drawable.dsw_close_circle_fill,
                            onClick = { query = "" },
                            size = 36.dp,
                            iconSize = 14.dp,
                            tint = c.labelTertiary,
                            contentDescription = stringResource(R.string.memory_close),
                        )
                    } else {
                        Box(Modifier.padding(end = 12.dp)) {
                            DIcon(R.drawable.dsw_search_outline, size = 15.dp, tint = c.labelTertiary)
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DIcon(R.drawable.dsw_checklist_outline, size = 14.dp, tint = c.labelTertiary)
                    Text(
                        stringResource(
                            R.string.memory_counts,
                            state.items.count { !it.approved },
                            state.items.count { it.approved && it.enabled },
                            state.items.size,
                        ),
                        style = DshType.xs13,
                        color = c.labelSecondary,
                    )
                }
            }
            if (notice != null) {
                item {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(Radius.md)
                            .background(if (noticeIsError) c.hoverDanger else c.businessTertiary)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DIcon(
                            if (noticeIsError) R.drawable.dsw_warning_outline else R.drawable.dsw_info_outline,
                            size = 14.dp,
                            tint = if (noticeIsError) c.error else c.business,
                        )
                        Text(
                            notice.orEmpty(),
                            color = if (noticeIsError) c.error else c.business,
                            style = DshType.xs13,
                        )
                    }
                }
            }
            val filtered = state.items
                .filter { query.isBlank() || it.text.contains(query, true) || it.quote.contains(query, true) }
                .sortedWith(compareBy<ChatMemory> { it.approved }.thenByDescending { it.updatedAt })
            if (filtered.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.memory_empty),
                        Modifier.padding(vertical = 20.dp),
                        style = DshType.s14,
                        color = c.labelSecondary,
                    )
                }
            }
            items(filtered, key = { it.id }) { memory ->
                SettingsCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val statusLabel = stringResource(
                                if (!memory.approved) R.string.memory_candidate
                                else if (memory.enabled) R.string.memory_active
                                else R.string.memory_disabled,
                            )
                            val statusIcon = if (!memory.approved) R.drawable.dsw_sparkle
                            else if (memory.enabled) R.drawable.dsw_check_circle_outline
                            else R.drawable.dsw_pause_outline
                            val statusTone = if (!memory.approved) Tone.Info else if (memory.enabled) Tone.Success else Tone.Neutral
                            Tag(statusLabel, statusTone, icon = { DIcon(statusIcon, size = 11.dp) })
                            if (memory.edited) {
                                Tag(stringResource(R.string.memory_edited), Tone.Neutral, icon = { DIcon(R.drawable.dsw_edit_outline, size = 11.dp) })
                            }
                        }
                        Text(memory.text, style = DshType.s14, color = c.labelPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!memory.approved) {
                                DButton(
                                    stringResource(R.string.memory_accept),
                                    { vm.accept(memory.id) },
                                    size = BtnSize.Sm,
                                    icon = R.drawable.dsw_check_outline,
                                )
                            } else {
                                DButton(
                                    stringResource(if (memory.enabled) R.string.memory_disable else R.string.memory_enable),
                                    { vm.toggle(memory.id, !memory.enabled) },
                                    variant = BtnVariant.Ghost,
                                    size = BtnSize.Sm,
                                    icon = if (memory.enabled) R.drawable.dsw_pause_outline else R.drawable.dsw_play_outline,
                                )
                            }
                            DButton(
                                stringResource(R.string.memory_edit),
                                { editing = memory },
                                variant = BtnVariant.Ghost,
                                size = BtnSize.Sm,
                                icon = R.drawable.dsw_edit_outline,
                            )
                            DButton(
                                stringResource(R.string.memory_delete),
                                { deleting = memory },
                                variant = BtnVariant.Ghost,
                                size = BtnSize.Sm,
                                icon = R.drawable.dsw_trash_outline,
                            )
                        }
                        DButton(
                            stringResource(R.string.memory_source),
                            { source = memory },
                            variant = BtnVariant.Ghost,
                            size = BtnSize.Sm,
                            icon = R.drawable.dsw_link_outline,
                        )
                    }
                }
            }
            item {
                DButton(
                    stringResource(R.string.memory_import_old),
                    vm::importOld,
                    variant = BtnVariant.Ghost,
                    icon = R.drawable.dsw_download_outline,
                )
            }
        }
    }
    source?.let { memory ->
        DDialog(onDismiss = { source = null }, title = stringResource(R.string.memory_source), buttons = {
            DButton(stringResource(R.string.memory_close), { source = null }, variant = BtnVariant.Ghost)
            DButton(
                stringResource(R.string.memory_open_chat),
                {
                    source = null
                    context.startActivity(Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_SESSION, memory.sourceSession))
                },
                icon = R.drawable.dsw_right_up_outline,
            )
        }) {
            Text(memory.quote, style = DshType.s14, color = c.labelPrimary)
            Text(stringResource(R.string.memory_source_seq, memory.sourceSeq), style = DshType.xs13, color = c.labelSecondary)
        }
    }
    editing?.let { memory ->
        var text by remember(memory.id) { mutableStateOf(memory.text) }
        DDialog(onDismiss = { editing = null }, title = stringResource(R.string.memory_edit), buttons = {
            DButton(stringResource(R.string.memory_cancel), { editing = null }, variant = BtnVariant.Ghost)
            DButton(
                stringResource(R.string.memory_save),
                { vm.edit(memory.id, text); editing = null },
                enabled = text.isNotBlank() && text.length <= 800,
                icon = R.drawable.dsw_check_outline,
            )
        }) { DInput(text, { if (it.length <= 800) text = it }, singleLine = false, minHeight = 120.dp) }
    }
    deleting?.let { memory ->
        DDialog(onDismiss = { deleting = null }, title = stringResource(R.string.memory_delete_title), buttons = {
            DButton(stringResource(R.string.memory_cancel), { deleting = null }, variant = BtnVariant.Ghost)
            DButton(
                stringResource(R.string.memory_delete),
                { vm.remove(memory.id); deleting = null },
                variant = BtnVariant.Danger,
                icon = R.drawable.dsw_trash_outline,
            )
        }) { Text(stringResource(R.string.memory_delete_hint), style = DshType.s14, color = c.labelSecondary) }
    }
}
