package archx.gui.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import archx.gui.ui.components.LocalPaneChrome
import archx.gui.ui.components.PaneChrome
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import archx.gui.panel.FaderPanelModel
import archx.gui.panel.GroupStore
import archx.gui.panel.SelectionModel
import archx.gui.ui.components.LoadingScreen
import archx.gui.ui.components.SplitPane
import archx.gui.ui.components.StatusChip
import archx.gui.ui.components.ToastHost
import archx.gui.ui.components.ToastState
import archx.gui.ui.modules.ModuleContext
import archx.gui.ui.modules.Modules
import archx.gui.ui.theme.ArchXTheme
import archx.gui.ui.theme.Palette

/**
 * Hauptfenster: Workspace-Leiste links, Layout in der Mitte, Kommandozeile unten.
 * Layouts lassen sich im Fenster umbauen (Modul wechseln, teilen, schließen) und werden gespeichert.
 * [modeLabel] steht nur im Status (z. B. "Demo").
 */
@OptIn(FlowPreview::class)
@Composable
fun Workspace(
    model: FaderPanelModel,
    version: Int,
    store: WorkspaceStore,
    modeLabel: String? = null,
) {
    val selection = remember { SelectionModel() }
    val groups = remember { GroupStore() }
    val toasts = remember { ToastState() }
    var active by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val items = store.items
    val idx = active.coerceIn(0, items.lastIndex)

    val ctx = remember(version) { ModuleContext(model, version, selection, groups, toasts) }
    // nach dem ersten Mal bleibt die Oberfläche stehen, auch wenn die Verbindung abreißt
    var everReady by remember { mutableStateOf(false) }
    val ready = everReady || (ctx.connected && ctx.fixtures.isNotEmpty())
    SideEffect { if (ready) everReady = true }

    // neue Show: weggefallene Fixtures aus Auswahl und Gruppen werfen
    LaunchedEffect(version) {
        val valid = model.fixtures.map { it.patchId }.toSet()
        selection.retain(valid)
        groups.retain(valid)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(store) {
        snapshotFlow { LayoutCodec.encode(store.items.toList()) }.drop(1).debounce(400).collect { store.save() }
    }

    val hotkeys = listOf(Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6, Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12)
    ArchXTheme { Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .focusRequester(focus)
            .focusTarget()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val i = hotkeys.indexOf(e.key)
                if (i in items.indices) { active = i; true } else false
            },
    ) {
        Crossfade(ready, animationSpec = tween(400)) { isReady ->
            if (!isReady) {
                LoadingScreen(ctx.connected)
            } else {
                Row(Modifier.fillMaxSize()) {
                    Rail(
                        items.map { it.name }, idx, { active = it }, ctx.connected, modeLabel,
                        onAdd = { items.add(WorkspaceDef("Workspace ${items.size + 1}", Layout.Leaf("fixtures"))); active = items.lastIndex },
                        onRename = { i, n -> items[i] = items[i].copy(name = n.ifBlank { items[i].name }) },
                    )
                    Column(Modifier.weight(1f).fillMaxHeight().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val def = items[idx]
                            fun edit(f: (Layout) -> Layout) { items[idx] = def.copy(layout = f(def.layout)) }
                            LayoutHost(
                                def.layout, emptyList(), ctx,
                                onModule = { p, id -> edit { it.setModule(p, id) } },
                                onSplit = { p, h -> edit { it.splitAt(p, h, "fixtures") } },
                                onFraction = { p, f -> edit { it.setFraction(p, f) } },
                                onClose = { p ->
                                    val next = def.layout.removeAt(p)
                                    when {
                                        next != null -> edit { next }
                                        items.size > 1 -> { items.removeAt(idx); active = (idx - 1).coerceAtLeast(0) }
                                        else -> edit { Layout.Leaf("fixtures") }
                                    }
                                },
                                lastWorkspace = items.size == 1,
                            )
                        }
                        CommandLine(ctx)
                    }
                }
            }
        }
        ToastHost(toasts, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 64.dp))
    } }
}

private val moduleNames = Modules.all.map { it.id to it.title }

@Composable
private fun LayoutHost(
    layout: Layout,
    path: Path,
    ctx: ModuleContext,
    onModule: (Path, String) -> Unit,
    onSplit: (Path, Boolean) -> Unit,
    onFraction: (Path, Float) -> Unit,
    onClose: (Path) -> Unit,
    lastWorkspace: Boolean,
) {
    when (layout) {
        is Layout.Leaf -> {
            val m = Modules.byId(layout.moduleId)
            val chrome = PaneChrome(
                layout.moduleId, moduleNames,
                pick = { onModule(path, it) },
                split = { onSplit(path, it) },
                close = { onClose(path) },
                closeLabel = when {
                    path.isNotEmpty() -> "Feld schließen"
                    lastWorkspace -> "Zurücksetzen"
                    else -> "Workspace löschen"
                },
            )
            CompositionLocalProvider(LocalPaneChrome provides chrome) {
                if (m != null) m.Content(ctx) else Text("Modul \"${layout.moduleId}\" gibt es nicht", color = Palette.Accent, fontSize = 12.sp)
            }
        }
        is Layout.Split -> SplitPane(
            horizontal = layout.horizontal,
            fraction = layout.fraction,
            onFractionChange = { onFraction(path, it) },
            first = { LayoutHost(layout.first, path + 0, ctx, onModule, onSplit, onFraction, onClose, lastWorkspace) },
            second = { LayoutHost(layout.second, path + 1, ctx, onModule, onSplit, onFraction, onClose, lastWorkspace) },
        )
    }
}

@Composable
private fun Rail(
    names: List<String>,
    active: Int,
    onSelect: (Int) -> Unit,
    connected: Boolean,
    modeLabel: String?,
    onAdd: () -> Unit,
    onRename: (Int, String) -> Unit,
) {
    var editing by remember { mutableIntStateOf(-1) }
    Column(
        Modifier.width(150.dp).fillMaxHeight().padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(Palette.Brand))
            Text("ArchX", color = Palette.TextHi, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        names.forEachIndexed { i, name ->
            val on = i == active
            val shape = RoundedCornerShape(8.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (on) Palette.Strip else Color.Transparent)
                    .semantics { role = Role.Tab; selected = on }
                    .clickable { if (i == active) editing = i else onSelect(i) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (editing == i) {
                    var text by remember { mutableStateOf(name) }
                    val fr = remember { FocusRequester() }
                    LaunchedEffect(Unit) { fr.requestFocus() }
                    BasicTextField(
                        text, { text = it.take(24) },
                        singleLine = true,
                        textStyle = TextStyle(color = Palette.TextHi, fontSize = 13.sp),
                        cursorBrush = SolidColor(Palette.Brand),
                        modifier = Modifier.weight(1f).focusRequester(fr).onPreviewKeyEvent {
                            if (it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.Escape)) {
                                if (it.key == Key.Enter) onRename(i, text.trim())
                                editing = -1
                                true
                            } else false
                        },
                    )
                } else {
                    Text(name, color = if (on) Palette.TextHi else Palette.TextMid, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (i < 12) Text("F${i + 1}", color = Palette.TextLo, fontSize = 10.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onAdd).padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { Text("+", color = Palette.TextLo, fontSize = 13.sp); Text("Neu", color = Palette.TextLo, fontSize = 13.sp) }
        Spacer(Modifier.weight(1f))
        if (modeLabel != null) StatusChip(modeLabel, Palette.Warn)
        Spacer(Modifier.height(4.dp))
        StatusChip(if (connected) "Verbunden" else "Getrennt", if (connected) Palette.Ok else Palette.Accent)
    }
}
