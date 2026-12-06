package dev.visualpakku.desktop.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.studio.release.StudioReleases
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.studio.ModuleEntry
import dev.visualpakku.desktop.studio.ModuleLock
import dev.visualpakku.desktop.studio.ModuleRules
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection
import dev.visualpakku.desktop.ui.*

/** One of the pack's own pages, as a tile on the dashboard: what it is and how it stands. */
class DashPage(val key: String, val icon: ImageVector, val label: String, val status: String, val attention: Boolean = false)

const val OVERVIEW_PAGE = "__overview"

/**
 * A project's overview: what the next release will have, trying it in the game, what was edited,
 * and the modules (locked ones say what they need).
 */
@Composable
fun StudioOverview(host: StudioHost, onOpen: (String) -> Unit) {
    val extra = AppTheme.extra
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        host.releases?.let { NextVersionStrip(it, host) }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TestCard(host.test, Modifier.weight(1f).fillMaxHeight())
            EditsCard(host, Modifier.weight(1f).fillMaxHeight())
        }
        val modules = host.entries.filter { it.enabled }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("MODULES", "MODULE"), style = PixelSection, color = extra.base, modifier = Modifier.weight(1f))
                TextLink(tr("Manage modules", "Module verwalten"), { onOpen("studio:$MODULES_PAGE") }, Icons.Settings, color = extra.muted)
            }
            TileGrid(240.dp, modules.size) { i, m -> ModuleTile(modules[i], host, m) { onOpen("studio:${modules[i].id}") } }
        }
    }
}

@Composable
private fun TestCard(t: StudioTest, modifier: Modifier) {
    val extra = AppTheme.extra
    Column(modifier.panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("TEST", "TEST"), style = PixelSection, color = extra.muted)
        if (t.instance == null) {
            Text(tr("Choose a launcher instance to test in. Test copies your changes into it and starts the game.",
                "Wähle eine Launcher-Instanz zum Testen. Testen kopiert deine Änderungen hinein und startet das Spiel."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
            Spacer(Modifier.weight(1f))
            BlockButton(variant = BlockVariant.Secondary, onClick = t.setUp) { IconLabel(Icons.Plus, tr("Choose instance…", "Instanz wählen…")) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.Play, extra.muted, 14.dp)
                Text(t.instance, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextLink(tr("Change", "Ändern"), t.setUp, color = extra.subtle)
            }
            TestStateLine(t.state)
            Spacer(Modifier.weight(1f))
            TestButton(t)
        }
    }
}

@Composable
fun TestStateLine(state: TestState) {
    val extra = AppTheme.extra
    when (state) {
        TestState.Idle -> Text(tr("Not tested yet", "Noch nicht getestet"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        is TestState.Working -> CheckingLine(state.text)
        is TestState.Done -> Text("✓ " + state.text + " · " + clock(state.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        is TestState.Failed -> Text(state.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** ▶ Test: one click from working copy to the game. */
@Composable
fun TestButton(t: StudioTest, compact: Boolean = false) {
    val busy = t.state is TestState.Working
    WithTooltip(t.instance?.let { tr("Copy changes to $it and start", "Änderungen nach $it kopieren und starten") }
        ?: tr("Choose an instance to test in", "Instanz zum Testen wählen")) {
        BlockButton(variant = if (compact) BlockVariant.Secondary else BlockVariant.Primary, enabled = !busy, onClick = { if (t.instance == null) t.setUp() else t.run() }) {
            if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CheckingIndicator(14.dp, androidx.compose.material3.LocalContentColor.current); Text(tr("Testing …", "Teste …"))
            } else IconLabel(Icons.Play, tr("Test", "Testen"))
        }
    }
}

@Composable
private fun EditsCard(host: StudioHost, modifier: Modifier) {
    val extra = AppTheme.extra
    Column(modifier.panel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("RECENT EDITS", "LETZTE ÄNDERUNGEN"), style = PixelSection, color = extra.muted, modifier = Modifier.weight(1f))
            if (host.edits.isNotEmpty()) TextLink(tr("Undo", "Rückgängig"), host.onUndo, Icons.Undo2, color = extra.muted)
        }
        if (host.edits.isEmpty()) Text(tr("No changes yet. Changes are saved right away. Undo with ⌘Z / Ctrl+Z.",
            "Noch keine Änderungen. Sie werden sofort gespeichert. Rückgängig mit ⌘Z / Strg+Z."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        host.edits.asReversed().take(6).forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(clock(e.at), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                Text(e.label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun clock(at: Long) = java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(at))

@Composable
private fun ModuleTile(e: ModuleEntry, host: StudioHost, modifier: Modifier, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val locked = e.locks.isNotEmpty()
    Tile(modifier, striped = locked, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(32.dp).slot(), contentAlignment = Alignment.Center) { AppIcon(e.module.icon ?: Icons.Box, if (locked) extra.subtle else extra.base, 16.dp) }
            Text(e.module.descriptor.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (locked) AppIcon(Icons.Lock, extra.warning, 14.dp)
        }
        Text(e.module.descriptor.description, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f).heightIn(min = 6.dp))
        when {
            locked -> {
                val lock = e.locks.first()
                Text(lock.text, style = MaterialTheme.typography.bodySmall, color = extra.warning, maxLines = 2)
                when (lock) {
                    is ModuleLock.MissingMod -> lock.options.firstOrNull()?.let { r -> AddModButton(ModuleRules.core(r), host.onAddMod, primary = true) }
                    is ModuleLock.NeedsModule -> if (host.entries.any { it.id == lock.id })
                        BlockButton(variant = BlockVariant.Secondary, onClick = { host.onToggle(lock.id, true) }) { IconLabel(Icons.Check, tr("Turn on ${lock.name}", "${lock.name} einschalten")) }
                    else -> Unit
                }
            }
            host.staged(e.id) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIcon(Icons.Clock, extra.pending, 12.dp)
                Text(tr("Not applied", "Nicht übernommen"), style = MaterialTheme.typography.bodySmall, color = extra.pending)
            }
            else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary))
                Text(tr("Ready", "Bereit"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
        }
    }
}

/** What the next release will have, and what's still only planned. */
@Composable
private fun NextVersionStrip(r: ReleaseActions, host: StudioHost) {
    val extra = AppTheme.extra
    val last = r.releases.firstOrNull()
    val next = StudioReleases.suggestions(last?.version).first()
    val c = r.changes
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).panel().border(1.dp, extra.base.copy(alpha = 0.45f), MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column {
            Text(if (last == null) tr("FIRST RELEASE", "ERSTE VERSION") else tr("NEXT VERSION", "NÄCHSTE VERSION"), style = PixelSection, color = extra.base)
            Text("v$next", style = MaterialTheme.typography.titleLarge)
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            @Composable fun part(n: Int, glyph: String, color: Color, label: String) {
                if (n > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$glyph$n", color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    Text(label, style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            }
            when {
                last == null -> Text(tr("Everything in the pack", "Alles im Pack"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                c.isEmpty -> Text(tr("No changes since ${last.tag}", "Keine Änderungen seit ${last.tag}"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                else -> {
                    part(c.added.size, "+", MaterialTheme.colorScheme.secondary, tr("added", "neu"))
                    part(c.updated.size, "↑", MaterialTheme.colorScheme.primary, tr("updated", "aktualisiert"))
                    part(c.removed.size, "−", MaterialTheme.colorScheme.error, tr("removed", "entfernt"))
                    part(c.otherFiles, "", extra.muted, trn(c.otherFiles, "file changed", "files changed", "Datei geändert", "Dateien geändert"))
                }
            }
            if (r.plannedPending > 0) Text(trn(r.plannedPending, "1 not applied", "${r.plannedPending} not applied",
                "1 nicht übernommen", "${r.plannedPending} nicht übernommen"), style = MaterialTheme.typography.bodySmall, color = extra.pending)
        }
        if (r.plannedPending > 0) BlockButton(variant = BlockVariant.Secondary, onClick = host.showChanges) { IconLabel(Icons.Clock, tr("Apply…", "Übernehmen…")) }
    }
}

/** A dashboard tile: a block that opens something. [striped]: locked; [faint]: an "add more" tile. */
@Composable
private fun Tile(modifier: Modifier, striped: Boolean = false, faint: Boolean = false, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val extra = AppTheme.extra
    val stripe = extra.hairline.copy(alpha = 0.35f)
    Column(
        modifier.heightIn(min = 84.dp).clip(MaterialTheme.shapes.large)
            .then(if (faint) Modifier.border(1.dp, extra.hairline, MaterialTheme.shapes.large) else Modifier.panel())
            .then(if (striped) Modifier.drawBehind {
                val step = 14.dp.toPx(); val w = 5.dp.toPx()
                var x = -size.height
                while (x < size.width) { drawLine(stripe, Offset(x, size.height), Offset(x + size.height, 0f), w); x += step }
            } else Modifier)
            .clickable(onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
    )
}

/** [count] tiles in rows, as many per row as fit at [minWidth]; a row's tiles share its height. */
@Composable
private fun TileGrid(minWidth: Dp, count: Int, tile: @Composable (Int, Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = maxOf(1, (maxWidth / minWidth).toInt())
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (0 until count).chunked(cols).forEach { row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { i -> tile(i, Modifier.weight(1f).fillMaxHeight()) }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A tab in the title bar: the pack itself, or one of the modules. */
class StudioMode(val key: String, val icon: ImageVector, val label: String, val locked: Boolean = false)

/**
 * The editor's title bar: back to all projects, the project, the tool tabs, then the loop:
 * undo, apply, test, release.
 */
@Composable
fun StudioTitleBar(
    details: dev.visualpakku.core.model.PackDetails, host: StudioHost, modes: List<StudioMode>, current: String,
    onMode: (String) -> Unit, onBack: () -> Unit, onEditInfo: () -> Unit, onChangeIcon: () -> Unit,
) {
    val extra = AppTheme.extra
    val sum = details.summary
    var menu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var releasing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(46.dp).background(EditorColors.header).padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAction(Icons.ArrowLeft, tr("All projects", "Alle Projekte"), extra.muted, onClick = onBack)
        Box {
            Row(Modifier.clip(MaterialTheme.shapes.small).clickable { menu = true }.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PackAvatar(sum.id.path, sum.name, size = 24.dp, corner = dev.visualpakku.desktop.theme.Radii.sm)
                Text(sum.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
                AppIcon(Icons.ChevronDown, extra.subtle, 11.dp)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(tr("Name and version…", "Name und Version…")) }, leadingIcon = { AppIcon(Icons.FileDiff, extra.muted, 15.dp) }, onClick = { menu = false; onEditInfo() })
                DropdownMenuItem(text = { Text(tr("Change icon…", "Icon ändern…")) }, leadingIcon = { AppIcon(Icons.Image, extra.muted, 15.dp) }, onClick = { menu = false; onChangeIcon() })
                host.releases?.openInLibrary?.let { open ->
                    DropdownMenuItem(text = { Text(tr("Open in library", "In der Bibliothek öffnen")) }, leadingIcon = { AppIcon(Icons.House, extra.muted, 15.dp) }, onClick = { menu = false; open() })
                }
                DropdownMenuItem(text = { Text(tr("Remove from Studio…", "Aus dem Studio entfernen…")) }, leadingIcon = { AppIcon(Icons.X, extra.muted, 15.dp) }, onClick = { menu = false; confirmLeave = true })
            }
        }
        Spacer(Modifier.width(14.dp))
        // the tool tabs
        Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            modes.forEach { m -> ModeTab(m, m.key == current) { onMode(m.key) } }
            IconAction(Icons.Plus, tr("Modules", "Module"), extra.subtle) { onMode("studio:$MODULES_PAGE") }
        }
        WithTooltip(host.edits.lastOrNull()?.let { tr("Undo: ${it.label}", "Rückgängig: ${it.label}") } ?: tr("Nothing to undo", "Nichts rückgängig zu machen")) {
            IconAction(Icons.Undo2, tr("Undo", "Rückgängig"), if (host.edits.isEmpty()) extra.subtle.copy(alpha = 0.5f) else extra.muted) { if (host.edits.isNotEmpty()) host.onUndo() }
        }
        Spacer(Modifier.width(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (host.planned > 0) BlockButton(variant = BlockVariant.Warning, onClick = host.showChanges) { IconLabel(Icons.Clock, tr("Apply ${host.planned}", "${host.planned} übernehmen")) }
            TestButton(host.test, compact = true)
            host.releases?.let { r ->
                val next = dev.visualpakku.core.studio.release.StudioReleases.suggestions(r.releases.firstOrNull()?.version).first()
                BlockButton(onClick = { releasing = true }) { IconLabel(Icons.Upload, tr("Release v$next", "v$next veröffentlichen")) }
                if (releasing) ReleaseDialog(r) { releasing = false }
            }
        }
    }
    SeamH()
    if (confirmLeave) Modal({ confirmLeave = false }, width = 460.dp) {
        DialogTitle(tr("Remove ${sum.name} from Studio?", "${sum.name} aus dem Studio entfernen?"),
            tr("Nothing is deleted. The pack stays in your library.", "Nichts wird gelöscht. Das Pack bleibt in deiner Bibliothek."))
        DialogButtons(tr("Remove", "Entfernen"), { confirmLeave = false; host.onLeave() }, { confirmLeave = false }, destructive = true)
    }
}

@Composable
private fun ModeTab(m: StudioMode, active: Boolean, onClick: () -> Unit) {
    val extra = AppTheme.extra
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxHeight().background(if (active) EditorColors.panel else Color.Transparent)
            .drawBehind { if (active) drawRect(accent, Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, 2.dp.toPx())) }
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(m.icon, if (active) MaterialTheme.colorScheme.onSurface else if (m.locked) extra.subtle else extra.muted, 15.dp)
        Text(m.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
            color = if (active) MaterialTheme.colorScheme.onSurface else if (m.locked) extra.subtle else extra.muted,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
        if (m.locked) AppIcon(Icons.Lock, extra.warning, 10.dp)
    }
}

/** The Pack tab's outliner: the overview and the pack's own pages. */
@Composable
fun ColumnScope.PackOutliner(pages: List<DashPage>, current: String, onSelect: (String) -> Unit) {
    PanelSection(tr("Pack", "Pack"), Modifier.weight(1f)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
            OutlinerRow(Icons.Sparkles, tr("Overview", "Übersicht"), current == "studio:$OVERVIEW_PAGE") { onSelect("studio:$OVERVIEW_PAGE") }
            pages.forEach { p ->
                // only what needs a look (e.g. updates) shows next to a page
                OutlinerRow(p.icon, p.label, p.key == current, trailing = if (!p.attention) null else ({
                    Text(p.status.substringAfter(" · "), style = MaterialTheme.typography.labelSmall, color = AppTheme.extra.pending, maxLines = 1)
                })) { onSelect(p.key) }
            }
        }
    }
}

/** Along the bottom: what the pack runs on, where it's tested, what's unreleased, problems. */
@Composable
fun StudioStatusBar(details: dev.visualpakku.core.model.PackDetails, host: StudioHost) {
    val extra = AppTheme.extra
    val sum = details.summary
    SeamH()
    Row(Modifier.fillMaxWidth().height(26.dp).background(EditorColors.header).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        @Composable fun item(text: String, color: Color = extra.subtle, onClick: (() -> Unit)? = null) =
            Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
                modifier = if (onClick != null) Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else Modifier)
        item((sum.mcVersions.map { "Minecraft $it" } + sum.loaders.map { "${it.displayName} ${it.version}".trim() }).joinToString(" · "))
        item(host.test.instance?.let { tr("Test: $it", "Test: $it") } ?: tr("Test: not set up", "Test: nicht eingerichtet"), onClick = host.test.setUp)
        when (val st = host.test.state) {
            is TestState.Done -> item(tr("Last test ", "Letzter Test ") + clock(st.at), MaterialTheme.colorScheme.primary)
            is TestState.Failed -> item(tr("Last test failed", "Letzter Test fehlgeschlagen"), MaterialTheme.colorScheme.error)
            else -> Unit
        }
        Spacer(Modifier.weight(1f))
        host.releases?.let { r ->
            val last = r.releases.firstOrNull()
            val n = r.changes.let { it.added.size + it.removed.size + it.updated.size + it.otherFiles }
            item(when {
                last == null -> tr("Not released yet", "Noch nicht veröffentlicht")
                n == 0 -> tr("No changes since ${last.tag}", "Keine Änderungen seit ${last.tag}")
                else -> trn(n, "1 change since ${last.tag}", "$n changes since ${last.tag}", "1 Änderung seit ${last.tag}", "$n Änderungen seit ${last.tag}")
            }, if (last != null && n > 0) extra.pending else extra.subtle)
        }
        if (host.problems > 0) item(trn(host.problems, "1 problem", "${host.problems} problems", "1 Problem", "${host.problems} Probleme"), extra.warning, host.onProblems)
    }
}

/** Release notes as players read them: headings, bullet points and text (the Markdown the notes are written in). */
@Composable
fun ReleaseNotes(md: String, modifier: Modifier = Modifier) {
    val extra = AppTheme.extra
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        md.lines().forEach { raw ->
            val l = raw.trim()
            when {
                l.isEmpty() -> Spacer(Modifier.height(2.dp))
                l.startsWith("#") -> Text(l.trimStart('#').trim(), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                l.startsWith("- ") || l.startsWith("* ") -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", color = extra.subtle); Text(l.drop(2), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                else -> Text(l, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
}
