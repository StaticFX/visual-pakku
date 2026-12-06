package dev.visualpakku.desktop.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import dev.visualpakku.core.config.CurseForgeKey
import dev.visualpakku.desktop.i18n.trn

import dev.visualpakku.desktop.i18n.tr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.visualpakku.core.catalog.LoaderKind
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import dev.visualpakku.desktop.state.NewPackForm
import dev.visualpakku.desktop.state.NewPackViewModel
import dev.visualpakku.desktop.state.Remote
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import java.awt.Frame
import java.nio.file.Path

@Composable
internal fun DialogTitle(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppTheme.extra.muted)
    }
}

@Composable
internal fun DialogButtons(
    confirm: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
    busy: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        BlockButton(variant = BlockVariant.Secondary, onClick = onCancel) { Text(tr("Cancel", "Abbrechen")) }
        Spacer(Modifier.width(8.dp))
        BlockButton(
            onClick = onConfirm, enabled = enabled && !busy,
            variant = if (destructive) BlockVariant.Danger else BlockVariant.Primary,
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(confirm)
        }
    }
}

// -- NEW PACK --

@Composable
fun NewPackDialog(vm: NewPackViewModel, window: Frame?, onDismiss: () -> Unit) {
    val f by vm.form.collectAsState()
    Modal(onDismiss, width = 560.dp) {
        DialogTitle(tr("New pack", "Neues Pack"))

        FieldLabel(tr("Name", "Name"))
        TextInput(f.name, vm::setName, placeholder = tr("My modpack", "Mein Modpack"))

        FieldLabel(tr("Folder name", "Ordnername"))
        TextInput(f.folderName, vm::setFolderName, placeholder = tr("folder-name", "ordner-name"))
        FieldLabel(tr("Location", "Speicherort"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                f.parentDir.resolve(f.folderName.ifBlank { "…" }).toString(),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
            )
            TextButton(onClick = { FolderPicker.pick(tr("Choose location", "Speicherort wählen"), window, f.parentDir)?.let(vm::setParentDir) }) {
                Text(tr("Change …", "Ändern …"))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Minecraft version", "Minecraft-Version"))
                McVersionSelect(f, vm)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.showSnapshots, vm::setShowSnapshots, Modifier.size(28.dp))
                    Text(tr("Show snapshots", "Snapshots anzeigen"), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FieldLabel(tr("Loader version", "Loader-Version"))
                when (val lv = f.loaderVersions) {
                    Remote.Loading -> Select(null, emptyList<String>(), { it }, {}, placeholder = tr("Loading …", "Lädt …"), enabled = false)
                    is Remote.Failed -> Text(lv.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    is Remote.Ready -> if (lv.value.isEmpty())
                        Text(tr("No version for ${f.mcVersion}", "Keine Version für ${f.mcVersion}"), color = AppTheme.extra.warning, style = MaterialTheme.typography.bodySmall)
                    else Select(f.loaderVersion, lv.value, { it }, vm::setLoaderVersion)
                }
            }
        }

        FieldLabel(tr("Loader", "Loader"))
        Segmented(LoaderKind.entries, f.loader, { it.displayName }, vm::setLoader)

        FieldLabel(tr("Platform", "Plattform"))
        Segmented(
            PackTarget.entries, f.target, { it.displayName }, vm::setTarget,
            enabled = { !it.needsCurseForgeKey || f.hasCurseForgeKey },
        )
        if (!f.hasCurseForgeKey) {
            Text(
                tr("CurseForge needs an API key (Settings). Without a key only Modrinth packs are possible.", "CurseForge braucht einen API-Key (Einstellungen). Ohne Key sind nur Modrinth-Packs möglich."),
                style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle,
            )
        }

        f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        DialogButtons(tr("Create", "Erstellen"), vm::submit, onDismiss, enabled = f.canSubmit, busy = f.submitting)
    }
}

@Composable
private fun McVersionSelect(f: NewPackForm, vm: NewPackViewModel) {
    when (val mc = f.mcVersions) {
        Remote.Loading -> Select(null, emptyList<String>(), { it }, {}, placeholder = tr("Loading …", "Lädt …"), enabled = false)
        is Remote.Failed -> Text(mc.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        is Remote.Ready -> Select(f.mcVersion, f.visibleMcVersions.map { it.id }, { it }, vm::setMcVersion)
    }
}

// -- REMOVAL --

@Composable
fun RemovalDialog(plan: RemovalPlan, onConfirm: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    val deps = plan.orphanedDependencies
    var alsoRemove by remember(plan) { mutableStateOf(emptySet<String>()) }
    Modal(onDismiss, width = 560.dp) {
        DialogTitle(tr("Remove ${plan.target.name}?", "${plan.target.name} entfernen?"))
        if (plan.target.isLocal) {
            Text(tr("The file will be deleted from the pack folder.", "Die Datei wird aus dem Pack-Ordner gelöscht."), style = MaterialTheme.typography.bodyMedium, color = extra.muted)
        }
        if (plan.requiredBy.isNotEmpty()) {
            WarningText(plan.requiredBy.joinToString(", ") { it.name }.let { names ->
                trn(plan.requiredBy.size, "$names needs this mod. It won't start without it.", "$names need this mod. They won't start without it.",
                    "$names braucht diese Mod. Ohne sie startet sie nicht.", "$names brauchen diese Mod. Ohne sie starten sie nicht.")
            })
        }
        if (deps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr("Also remove the mods it needs?", "Auch die Mods entfernen, die sie braucht?"), style = MaterialTheme.typography.titleSmall)
                Text(tr("No other mod in the pack needs these.", "Keine andere Mod im Pack braucht diese."), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
            }
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.slot)) {
                if (deps.size > 1) {
                    val all = alsoRemove.size == deps.size
                    Row(Modifier.fillMaxWidth().clickable { alsoRemove = if (all) emptySet() else deps.map { it.id }.toSet() }.padding(horizontal = 6.dp)
                        .testTag("deps-all"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(all, null, partial = alsoRemove.isNotEmpty() && !all)
                        Text(tr("Select all", "Alle auswählen"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(tr("${alsoRemove.size} of ${deps.size} selected", "${alsoRemove.size} von ${deps.size} ausgewählt"),
                            Modifier.padding(end = 6.dp), style = MaterialTheme.typography.bodySmall, color = extra.subtle)
                    }
                    androidx.compose.material3.HorizontalDivider(color = extra.subtle.copy(alpha = 0.2f))
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    deps.forEach { dep ->
                        Row(Modifier.fillMaxWidth().clickable { alsoRemove = if (dep.id in alsoRemove) alsoRemove - dep.id else alsoRemove + dep.id }
                            .padding(horizontal = 6.dp).testTag("dep:${dep.id}"), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(dep.id in alsoRemove, null)
                            Text(dep.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // a dependency of a dependency: say which one needed it
                            plan.neededFor[dep.id]?.filter { it != plan.target.name }?.takeIf { it.isNotEmpty() }?.let { by ->
                                Text(tr("Needed by ${by.joinToString()}", "Gebraucht von ${by.joinToString()}"), Modifier.padding(start = 10.dp, end = 6.dp),
                                    style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (plan.keptDependencies.isNotEmpty()) {
            val shown = plan.keptDependencies.take(4).joinToString(", ") { (d, by) ->
                d.name + (by.firstOrNull()?.let { tr(" (needed by ${it.name}${if (by.size > 1) " and ${by.size - 1} more" else ""})", " (gebraucht von ${it.name}${if (by.size > 1) " und ${by.size - 1} weiteren" else ""})") } ?: "")
            }
            val more = plan.keptDependencies.size - 4
            Text(tr("These stay because other mods need them: $shown${if (more > 0) ", and $more more" else ""}.",
                "Diese bleiben, weil andere Mods sie brauchen: $shown${if (more > 0) " und $more weitere" else ""}."),
                style = MaterialTheme.typography.bodySmall, color = extra.subtle)
        }
        val n = alsoRemove.size + 1
        DialogButtons(if (n == 1) tr("Remove", "Entfernen") else tr("Remove $n mods", "$n Mods entfernen"), { onConfirm(alsoRemove + plan.target.id) }, onDismiss, destructive = true)
    }
}

// -- LOCAL FILE --

@Composable
fun AddLocalFileDialog(file: Path, onConfirm: (ProjectKind, Side) -> Unit, onDismiss: () -> Unit) {
    val guessed = if (file.toString().lowercase().endsWith(".jar")) ProjectKind.MOD else ProjectKind.RESOURCE_PACK
    var kind by remember(file) { mutableStateOf(guessed) }
    var side by remember(file) { mutableStateOf(Side.BOTH) }
    val kinds = listOf(ProjectKind.MOD, ProjectKind.RESOURCE_PACK, ProjectKind.SHADER, ProjectKind.DATA_PACK)
    val sideMatters = kind == ProjectKind.MOD || kind == ProjectKind.DATA_PACK

    Modal(onDismiss) {
        DialogTitle(tr("Add local file", "Lokale Datei hinzufügen"), file.fileName.toString())
        Text(
            tr("The file is copied into the pack folder.", "Die Datei wird in den Pack-Ordner kopiert."),
            style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.muted,
        )
        FieldLabel(tr("Type", "Typ"))
        Segmented(kinds, kind, ::kindLabel, { kind = it })
        FieldLabel(tr("Side", "Seite"))
        Segmented(
            Side.entries, if (sideMatters) side else Side.CLIENT, ::sideLabel, { side = it },
            enabled = { sideMatters }, color = { sideColor(it) },
        )
        if (!sideMatters) Text(tr("Resource packs and shaders only exist on the client.", "Resource Packs und Shader gibt es nur auf dem Client."), style = MaterialTheme.typography.bodySmall, color = AppTheme.extra.subtle)
        DialogButtons(tr("Add", "Hinzufügen"), { onConfirm(kind, side) }, onDismiss)
    }
}

