package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.visualpakku.core.configs.ConfigCatalog
import dev.visualpakku.core.configs.ConfigDoc
import dev.visualpakku.core.configs.ConfigEntry
import dev.visualpakku.core.configs.ConfigFile
import dev.visualpakku.core.configs.ConfigFormat
import dev.visualpakku.core.configs.ValueType
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** A config the linked instance has and the pack doesn't (made at the first game start): it can be taken into the pack. */
private data class InstanceOnly(val relPath: String, val path: Path)

/**
 * The Configs tab: the pack's config files on the left, grouped by the mod they belong to and
 * searchable by file, mod, option name and description; the chosen file on the right, as a form
 * (switches, numbers with their range, choices, text) or as plain text. Every edit goes into the
 * pack's change list (one entry per file): reviewed as a diff with the other changes, written on
 * apply, kept across restarts; syncing then brings it into the instance.
 */
@Composable
fun ConfigsTab(
    packDir: Path,
    projects: List<ProjectEntry>,
    /** Config files with an edit in the change list: relative path → the new text. */
    staged: Map<String, String>,
    /** Puts an edit of [file] into the change list ([text] null: drops it); [options] = how many options differ. */
    onStage: (file: ConfigFile, text: String?, options: Int) -> Unit,
    /** Opens the review of the pack's change list. */
    onReview: () -> Unit,
    /** Changes when the pack was reloaded (e.g. after applying): files are read again. */
    revision: Any?,
    /** Mod icons for the list. */
    meta: Map<String, dev.visualpakku.core.model.ProjectMeta>,
    loadModIds: suspend () -> Map<String, Set<String>>,
    /** Open with this project's first config file selected (right click → Edit config). */
    focusProject: String?,
    /** The linked instance's game folder, for configs only it has. */
    instanceDir: Path?,
    onSaved: () -> Unit,
) {
    val extra = AppTheme.extra
    val scope = rememberCoroutineScope()
    var reload by remember { mutableStateOf(0) }
    val files by produceState<List<ConfigFile>?>(null, packDir, projects, reload, revision) {
        value = withContext(Dispatchers.IO) { ConfigCatalog.list(packDir, projects, runCatching { loadModIds() }.getOrDefault(emptyMap())) }
    }
    // what each file contains, for searching option names and descriptions too
    val index by produceState<Map<String, String>>(emptyMap(), files) {
        val list = files ?: return@produceState
        value = withContext(Dispatchers.IO) {
            list.associate { f ->
                f.relPath to runCatching {
                    ConfigDoc.parse(f.format, Files.readString(f.path)).joinToString(" ") { it.key + " " + it.comment.orEmpty() }.lowercase()
                }.getOrDefault("")
            }
        }
    }
    val instanceOnly by produceState<List<InstanceOnly>>(emptyList(), files, instanceDir) {
        val have = files?.map { it.relPath }?.toSet() ?: return@produceState
        val dir = instanceDir ?: return@produceState
        value = withContext(Dispatchers.IO) {
            ConfigCatalog.folders.flatMap { folder ->
                val base = dir.resolve(folder)
                if (!Files.isDirectory(base)) emptyList()
                else Files.walk(base).use { s -> s.filter { Files.isRegularFile(it) && !it.fileName.toString().let { n -> n.startsWith('.') || n.endsWith(".bak") } }.toList() }
                    .map { InstanceOnly(dir.relativize(it).toString().replace('\\', '/'), it) }.filter { it.relPath !in have }
            }.sortedBy { it.relPath.lowercase() }
        }
    }
    var query by remember { mutableStateOf("") }
    var selected by remember(packDir) { mutableStateOf<String?>(null) }
    // right click → Edit config: that mod's first file
    LaunchedEffect(focusProject, files) {
        val f = files ?: return@LaunchedEffect
        if (focusProject != null) ConfigCatalog.of(f, focusProject).firstOrNull()?.let { selected = it.relPath; query = "" }
        else if (selected == null) selected = f.firstOrNull()?.relPath
    }
    val byId = remember(projects) { projects.associateBy { it.id } }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // -- the files --
        Column(Modifier.width(320.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SearchField(query, { query = it }, tr("Search configs and options", "Configs und Optionen suchen"), Modifier.fillMaxWidth(), leadingIcon = Icons.Search)
            val list = files
            if (list == null) Text(tr("Reading configs…", "Lese Configs…"), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            else {
                val q = query.trim().lowercase()
                fun matches(f: ConfigFile) = q.isEmpty() || q in f.relPath.lowercase() || (f.projectId?.let { byId[it]?.name?.lowercase()?.contains(q) } == true) ||
                    index[f.relPath]?.contains(q) == true
                val shown = list.filter(::matches)
                val groups = shown.groupBy { it.projectId }.entries
                    .sortedWith(compareBy({ it.key == null }, { byId[it.key]?.name?.lowercase() ?: "" }))
                val state = rememberLazyListState()
                LazyColumn(Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large).background(extra.card), state = state,
                    contentPadding = PaddingValues(vertical = 6.dp)) {
                    groups.forEach { (pid, fs) ->
                        item(key = "g:$pid") {
                            // the mod's icon and name, so mods stand apart in a long list
                            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val name = pid?.let { byId[it]?.name } ?: tr("Other", "Andere")
                                if (pid != null) ProjectIcon(meta[pid]?.iconUrl, name, size = 22.dp, corner = 5.dp)
                                else Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { AppIcon(Icons.Settings, extra.subtle, 14.dp) }
                                Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                if (fs.size > 1) Text("${fs.size}", style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                            }
                        }
                        items(fs, key = { it.relPath }) { f -> FileRow(f.relPath.removePrefix("config/"), f.relPath == selected, f.relPath in staged) { selected = f.relPath } }
                    }
                    val onlyThere = instanceOnly.filter { q.isEmpty() || q in it.relPath.lowercase() }
                    if (onlyThere.isNotEmpty()) {
                        item(key = "g:instance") {
                            Text(tr("Only in the instance", "Nur in der Instanz").uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.warning,
                                modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 2.dp))
                        }
                        items(onlyThere, key = { "i:" + it.relPath }) { f -> FileRow(f.relPath.substringAfter('/'), "i:" + f.relPath == selected, false, faded = true) { selected = "i:" + f.relPath } }
                    }
                    if (shown.isEmpty() && onlyThere.isEmpty()) item { Text(tr("Nothing found.", "Nichts gefunden."), style = MaterialTheme.typography.bodySmall,
                        color = extra.subtle, modifier = Modifier.padding(14.dp)) }
                }
                // keep the chosen file in view (e.g. after "Edit config")
                LaunchedEffect(selected, groups.size) {
                    var row = 0
                    for ((_, fs) in groups) { row++; val i = fs.indexOfFirst { it.relPath == selected }; if (i >= 0) { state.animateScrollToItem((row + i - 1).coerceAtLeast(0)); break }; row += fs.size }
                }
                Text(trn(list.size, "1 config file", "${list.size} config files", "1 Config-Datei", "${list.size} Config-Dateien") +
                    if (staged.isNotEmpty()) tr(" · ${staged.size} in the change list", " · ${staged.size} in der Änderungsliste") else "",
                    style = MaterialTheme.typography.bodySmall, color = if (staged.isNotEmpty()) extra.warning else extra.subtle)
            }
        }
        // -- the chosen file --
        Box(Modifier.weight(1f).fillMaxHeight()) {
            val sel = selected
            val file = files?.firstOrNull { it.relPath == sel }
            val other = instanceOnly.firstOrNull { "i:" + it.relPath == sel }
            when {
                file != null -> key(file.relPath) {
                    ConfigFileEditor(file, file.projectId?.let { byId[it]?.name }, staged[file.relPath], revision,
                        onStage = { t, n -> onStage(file, t, n) }, onReview = onReview)
                }
                other != null -> key(other.relPath) {
                    InstanceOnlyView(other.relPath, other.path) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                ConfigCatalog.takeFromInstance(packDir, other.relPath, other.path)
                            }
                            selected = other.relPath; reload++; onSaved()
                        }
                    }
                }
                files?.isEmpty() == true && instanceOnly.isEmpty() -> CenteredMessage(tr("No config files in this pack", "Keine Config-Dateien in diesem Pack"),
                    tr("Mods write their configs at the first game start. Start the game once, then take them from the instance here.",
                        "Mods schreiben ihre Configs beim ersten Spielstart. Starte das Spiel einmal und übernimm sie dann hier aus der Instanz."), icon = Icons.Settings)
                else -> CenteredMessage(tr("Pick a config file", "Wähle eine Config-Datei"), icon = Icons.Settings)
            }
        }
    }
}

@Composable
private fun FileRow(name: String, selected: Boolean, unsaved: Boolean, faded: Boolean = false, onClick: () -> Unit) {
    val extra = AppTheme.extra
    Row(
        Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.background.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(onClick = onClick).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent))
        // indented under the mod's icon
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (faded) extra.muted else if (selected) MaterialTheme.colorScheme.onSurface else extra.muted.copy(alpha = 0.95f),
            modifier = Modifier.weight(1f).padding(start = 41.dp, top = 5.dp, bottom = 5.dp, end = 8.dp))
        if (unsaved) Box(Modifier.padding(end = 12.dp).size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(extra.warning))
    }
}

/** A config of the instance that isn't in the pack yet: what's in it, and taking it into the pack. */
@Composable
private fun InstanceOnlyView(relPath: String, path: Path, onTake: () -> Unit) {
    val extra = AppTheme.extra
    val text by produceState("", path) { value = withContext(Dispatchers.IO) { runCatching { Files.readString(path) }.getOrDefault("") } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(relPath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(tr("Only in the instance: the mod wrote it at the game start. Take it into the pack to edit it and share it with the pack.",
                    "Nur in der Instanz: Die Mod hat sie beim Spielstart geschrieben. Übernimm sie ins Pack, um sie zu bearbeiten und mit dem Pack zu teilen."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Spacer(Modifier.width(12.dp))
            BlockButton(onClick = onTake) { IconLabel(Icons.FolderInput, tr("Take into pack", "Ins Pack übernehmen")) }
        }
        Text(text, style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp), color = extra.muted,
            modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(extra.card).verticalScroll(rememberScrollState()).padding(14.dp))
    }
}

/** One file: a header with Form / Text and its state in the change list, then the options or the text. */
@Composable
private fun ConfigFileEditor(file: ConfigFile, modName: String?, stagedText: String?, revision: Any?,
                             onStage: (text: String?, options: Int) -> Unit, onReview: () -> Unit) {
    val extra = AppTheme.extra
    var original by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(file.path, revision) { original = withContext(Dispatchers.IO) { runCatching { Files.readString(file.path) }.getOrDefault("") } }
    val base = original ?: return
    val text = stagedText ?: base
    val canForm = file.format != ConfigFormat.TEXT
    val baseEntries = remember(base, file.format) { ConfigDoc.parse(file.format, base) }
    fun update(t: String) {
        if (t == base) { onStage(null, 0); return }
        // how many options differ from the file, for the change list
        val now = ConfigDoc.parse(file.format, t).associate { it.id to it.raw }
        val n = baseEntries.count { now[it.id] != it.raw } + now.keys.count { id -> baseEntries.none { it.id == id } }
        onStage(t, n)
    }
    val entries = remember(text, file.format) { ConfigDoc.parse(file.format, text) }
    var asText by remember(file.relPath) { mutableStateOf(!canForm || entries.isEmpty()) }
    val dirty = stagedText != null

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(file.relPath, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(modName, if (canForm && entries.isNotEmpty()) trn(entries.size, "1 option", "${entries.size} options", "1 Option", "${entries.size} Optionen") else null)
                    .joinToString("  ·  ").ifEmpty { tr("Plain text", "Reiner Text") }, style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            if (canForm && entries.isNotEmpty()) Segmented(listOf(false, true), asText, { if (it) tr("Text", "Text") else tr("Form", "Formular") }, { asText = it })
            // edits go straight into the change list; reviewed and applied with the pack's other changes
            if (dirty) {
                Pill(tr("in the change list", "in der Änderungsliste"), extra.warning)
                TextLink(tr("Discard", "Verwerfen"), { onStage(null, 0) }, color = extra.muted)
            }
            BlockButton(enabled = dirty, onClick = onReview) { IconLabel(Icons.ListChecks, tr("Review changes", "Änderungen prüfen")) }
        }
        if (asText) TextEditor(text, ::update, Modifier.weight(1f).fillMaxWidth())
        else OptionsForm(file.format, text, entries, ::update, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun TextEditor(text: String, onChange: (String) -> Unit, modifier: Modifier) {
    val extra = AppTheme.extra
    Box(modifier.clip(MaterialTheme.shapes.large).background(extra.card)) {
        BasicTextField(text, onChange, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
    }
}

/** The options by section; a filter for long files; each with the control its type needs. */
@Composable
private fun OptionsForm(format: ConfigFormat, text: String, entries: List<ConfigEntry>, onChange: (String) -> Unit, modifier: Modifier) {
    val extra = AppTheme.extra
    var filter by remember { mutableStateOf("") }
    val q = filter.trim().lowercase()
    val shown = entries.filter { q.isEmpty() || q in it.key.lowercase() || q in humanize(it.key).lowercase() || it.comment?.lowercase()?.contains(q) == true }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (entries.size > 8) SearchField(filter, { filter = it }, tr("Filter options", "Optionen filtern"), Modifier.width(320.dp), leadingIcon = Icons.Search)
        LazyColumn(Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(extra.card), contentPadding = PaddingValues(vertical = 6.dp)) {
            var lastSection: List<String>? = null
            var row = 0
            shown.forEach { e ->
                if (e.section != lastSection && e.section.isNotEmpty()) {
                    val s = e.section
                    item(key = "s:" + s.joinToString("/") + ":" + e.id) {
                        Text(s.joinToString(" › ") { humanize(it) }.uppercase(), style = MaterialTheme.typography.labelSmall, color = extra.muted,
                            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
                    }
                }
                if (e.section != lastSection) row = 0
                lastSection = e.section
                // every other row a shade lighter, so a long list stays easy to follow across
                val striped = row++ % 2 == 1
                item(key = e.id) {
                    Box(Modifier.background(if (striped) Color.White.copy(alpha = 0.03f) else Color.Transparent)) {
                        OptionRow(e) { v -> onChange(ConfigDoc.set(format, text, e, v)) }
                    }
                }
            }
            if (shown.isEmpty()) item { Text(tr("No option matches.", "Keine Option passt."), style = MaterialTheme.typography.bodySmall, color = extra.subtle, modifier = Modifier.padding(16.dp)) }
        }
    }
}

@Composable
private fun OptionRow(e: ConfigEntry, onChange: (String) -> Unit) {
    val extra = AppTheme.extra
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(humanize(e.key), style = MaterialTheme.typography.bodyMedium)
                Text(e.key, style = MaterialTheme.typography.labelSmall, color = extra.subtle)
            }
            e.comment?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
            val hints = listOfNotNull(
                (e.min to e.max).let { (lo, hi) -> when { lo != null && hi != null -> "${fmt(lo)} – ${fmt(hi)}"; lo != null -> "≥ ${fmt(lo)}"; hi != null -> "≤ ${fmt(hi)}"; else -> null } },
                e.default?.let { tr("default $it", "Standard $it") },
            )
            if (hints.isNotEmpty()) Text(hints.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
        }
        if (e.changedFromDefault && e.type != ValueType.LIST) TextLink(tr("Reset", "Zurücksetzen"), { onChange(e.default!!.trim().trim('"')) }, color = extra.muted)
        Box(Modifier.widthIn(min = 64.dp), contentAlignment = Alignment.CenterEnd) { OptionControl(e, onChange) }
    }
}

/** The control for one option: a switch, a number field, a choice, a text field, or the raw value. */
@Composable
private fun OptionControl(e: ConfigEntry, onChange: (String) -> Unit) {
    when {
        e.type == ValueType.BOOL -> Switch(e.raw.trim() == "true", { onChange(it.toString()) })
        !e.allowed.isNullOrEmpty() -> Select(e.display, e.allowed!!, { it }, { onChange(it) }, Modifier.width(220.dp))
        else -> {
            // typed freely; written into the file as soon as it's a valid value
            var v by remember(e.id, e.raw) { mutableStateOf(e.display) }
            val problem = ConfigDoc.problem(e, v)
            val width = when (e.type) { ValueType.INT, ValueType.FLOAT -> 140.dp; ValueType.LIST, ValueType.OTHER -> 320.dp; else -> 260.dp }
            Column(horizontalAlignment = Alignment.End) {
                TextInput(v, { v = it; if (ConfigDoc.problem(e, it) == null) onChange(it) }, Modifier.width(width))
                problem?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

private fun fmt(d: Double) = if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

/** "growthAccelerator" / "directly_sample_heightmap" → "Growth accelerator" / "Directly sample heightmap". */
internal fun humanize(key: String): String {
    val spaced = key.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").replace('_', ' ').replace('-', ' ').replace('.', ' ').trim()
    return spaced.lowercase().replaceFirstChar { it.uppercase() }
}
