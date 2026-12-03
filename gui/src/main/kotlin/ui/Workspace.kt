package archx.gui.ui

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
import archx.gui.ui.theme.Palette

/**
 * Hauptfenster: Workspace-Leiste links, Layout in der Mitte, Kommandozeile unten.
 * [modeLabel] steht nur im Status (z. B. "Demo").
 */
@Composable
fun Workspace(
    model: FaderPanelModel,
    version: Int,
    workspaces: List<WorkspaceDef> = DefaultWorkspaces.all,
    modeLabel: String? = null,
) {
    val selection = remember { SelectionModel() }
    val groups = remember { GroupStore() }
    val toasts = remember { ToastState() }
    val fractions = remember { mutableStateMapOf<String, Float>() }
    var active by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }

    val ctx = ModuleContext(model, version, selection, groups, toasts)
    val ready = ctx.connected && ctx.fixtures.isNotEmpty()

    // neue Show: weggefallene Fixtures aus Auswahl und Gruppen werfen
    LaunchedEffect(version) {
        val valid = model.fixtures.map { it.patchId }.toSet()
        selection.retain(valid)
        groups.retain(valid)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .focusRequester(focus)
            .focusTarget()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val idx = when (e.key) {
                    Key.F1 -> 0
                    Key.F2 -> 1
                    Key.F3 -> 2
                    Key.F4 -> 3
                    else -> -1
                }
                if (idx in workspaces.indices) { active = idx; true } else false
            },
    ) {
        Crossfade(ready, animationSpec = tween(400)) { isReady ->
            if (!isReady) {
                LoadingScreen(ctx.connected)
            } else {
                Row(Modifier.fillMaxSize()) {
                    Rail(workspaces, active, { active = it }, ctx.connected, modeLabel)
                    Column(Modifier.weight(1f).fillMaxHeight().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            LayoutHost(workspaces[active.coerceIn(workspaces.indices)].layout, "$active", ctx, fractions)
                        }
                        CommandLine(ctx)
                    }
                }
            }
        }
        ToastHost(toasts, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 64.dp))
    }
}

@Composable
private fun LayoutHost(layout: Layout, path: String, ctx: ModuleContext, fractions: MutableMap<String, Float>) {
    when (layout) {
        is Layout.Leaf -> {
            val m = Modules.byId(layout.moduleId)
            if (m != null) m.Content(ctx) else Text("Modul \"${layout.moduleId}\" gibt es nicht", color = Palette.Accent, fontSize = 12.sp)
        }
        is Layout.Split -> SplitPane(
            horizontal = layout.horizontal,
            fraction = fractions[path] ?: layout.fraction,
            onFractionChange = { fractions[path] = it },
            first = { LayoutHost(layout.first, "$path.0", ctx, fractions) },
            second = { LayoutHost(layout.second, "$path.1", ctx, fractions) },
        )
    }
}

@Composable
private fun Rail(workspaces: List<WorkspaceDef>, active: Int, onSelect: (Int) -> Unit, connected: Boolean, modeLabel: String?) {
    Column(
        Modifier.width(132.dp).fillMaxHeight().background(Palette.Strip).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("ArchX", color = Palette.TextHi, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 14.dp))
        workspaces.forEachIndexed { i, w ->
            val on = i == active
            val shape = RoundedCornerShape(5.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (on) Palette.Select.copy(alpha = 0.3f) else Palette.Strip)
                    .border(1.dp, if (on) Palette.Select else Palette.Strip, shape)
                    .semantics { role = Role.Tab; selected = on }
                    .clickable { onSelect(i) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(w.name, color = if (on) Palette.TextHi else Palette.TextMid, fontSize = 13.sp)
                Text("F${i + 1}", color = Palette.TextLo, fontSize = 10.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        if (modeLabel != null) StatusChip(modeLabel, Palette.Warn)
        Spacer(Modifier.height(4.dp))
        StatusChip(if (connected) "Verbunden" else "Getrennt", if (connected) Palette.Ok else Palette.Accent)
    }
}
