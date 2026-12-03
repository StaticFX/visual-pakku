package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.importing.ModpackVersion
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons
import dev.visualpakku.desktop.theme.PixelSection

/*
 * A pack based on a public modpack wears the base's colour (amethyst, AppTheme.extra.base) and the
 * layers mark wherever the base shows: a strip above the pack card, its own section in the mod list,
 * a mark on every mod that came from it, the changes it brings in.
 */

/** What the pack screen shows about the modpack the pack is based on. */
data class BaseView(
    val name: String,
    val version: String,
    val iconUrl: String?,
    /** Pack entries that came from the modpack. */
    val entryIds: Set<String>,
    /** Newer versions, newest first; null while checking (or when the check failed: [checkError]). */
    val newer: List<ModpackVersion>?,
    val checkError: String? = null,
    val pageUrl: String?,
    /** An update of the base is already in the planned changes. */
    val planned: String? = null,
    /** How the pack differs from the modpack; null while it's worked out. */
    val drift: dev.visualpakku.core.base.BaseDrift? = null,
    /** Changes wait for the user to confirm customizing (unmodified and not confirmed yet). */
    val locked: Boolean = false,
    val onCustomize: () -> Unit = {},
    /** Goes up each time the user confirms customizing: the lock plays its opening. */
    val unlockTick: Int = 0,
    val onReview: () -> Unit = {},
    val onCheck: () -> Unit = {},
    val onOpenPage: () -> Unit = {},
    val onUnlink: () -> Unit = {},
)

val LocalBase = staticCompositionLocalOf<BaseView?> { null }

/** The layers mark in the base's colour: "this came from the modpack". */
@Composable
fun BaseMark(size: Dp = 14.dp, tooltip: String? = null) {
    val mark = @Composable { AppIcon(Icons.Layers, AppTheme.extra.base, size) }
    if (tooltip != null) WithTooltip(tooltip) { mark() } else mark()
}

/**
 * Whether the pack is still the modpack as it is: "Unmodified · locked  Customize…", "Unmodified", or
 * "Modified: 3 added · 2 changed" with the names on hover.
 */
@Composable
fun ModifiedState(b: BaseView, showCustomize: Boolean = true) {
    val extra = AppTheme.extra
    val d = b.drift ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            b.locked -> {
                WithTooltip(tr("The pack is exactly ${b.name} ${b.version}. Changing it needs a confirmation first.",
                    "Das Pack ist genau ${b.name} ${b.version}. Es zu ändern braucht erst eine Bestätigung.")) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        AppIcon(Icons.Lock, extra.muted, 13.dp)
                        Text(tr("Unmodified · locked", "Unverändert · gesperrt"), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
                    }
                }
                if (showCustomize) TextLink(tr("Customize…", "Anpassen…"), b.onCustomize)
            }
            d.isEmpty -> {
                AppIcon(Icons.Check, extra.muted, 13.dp)
                Text(tr("Unmodified", "Unverändert"), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1)
            }
            else -> WithTooltip(driftDetails(d)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    AppIcon(Icons.Pencil, extra.pending, 13.dp)
                    Text(tr("Modified", "Angepasst"), style = MaterialTheme.typography.bodySmall, color = extra.pending, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(driftSummary(d), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun driftSummary(d: dev.visualpakku.core.base.BaseDrift) = listOfNotNull(
    d.added.size.takeIf { it > 0 }?.let { tr("$it added", "$it hinzugefügt") },
    d.removed.size.takeIf { it > 0 }?.let { tr("$it removed", "$it entfernt") },
    d.changed.size.takeIf { it > 0 }?.let { tr("$it other version", "$it andere Version") },
    d.files.size.takeIf { it > 0 }?.let { trn(it, "1 file edited", "$it files edited", "1 Datei bearbeitet", "$it Dateien bearbeitet") },
    d.settings.size.takeIf { it > 0 }?.let { tr("versions changed", "Versionen geändert") },
).joinToString(" · ")

private fun driftDetails(d: dev.visualpakku.core.base.BaseDrift): String {
    fun block(title: String, names: List<String>) = if (names.isEmpty()) null else
        "$title\n" + names.take(8).joinToString("\n") { "  $it" } + if (names.size > 8) tr("\n  and ${names.size - 8} more", "\n  und ${names.size - 8} weitere") else ""
    return listOfNotNull(
        block(tr("Added by you", "Von dir hinzugefügt"), d.added),
        block(tr("Removed", "Entfernt"), d.removed),
        block(tr("In another version", "In anderer Version"), d.changed),
        block(tr("Files edited", "Dateien bearbeitet"), d.files),
        block(tr("Versions", "Versionen"), d.settings),
    ).joinToString("\n\n")
}

/**
 * Where a lock stands: shown, and how far it has opened (0 closed … 1 gone). It opens only right
 * after the user confirmed customizing ([BaseView.unlockTick] went up); a pack that simply isn't
 * locked (another pack, already customized) shows no lock and no animation.
 */
class LockState(val shown: Boolean, val opening: Float, val base: BaseView?)

@Composable
fun rememberLockState(base: BaseView?): LockState {
    val locked = base?.locked == true
    var shown by remember { mutableStateOf(locked) }
    var card by remember { mutableStateOf(base) }
    val opening = remember { androidx.compose.animation.core.Animatable(0f) }
    val tick = base?.unlockTick ?: 0
    var seen by remember { mutableStateOf(tick) }
    LaunchedEffect(locked, tick) {
        when {
            locked -> { card = base; opening.snapTo(0f); shown = true }
            shown && tick != seen -> {
                opening.animateTo(1f, androidx.compose.animation.core.tween(1300, easing = androidx.compose.animation.core.LinearEasing))
                shown = false
            }
            else -> shown = false
        }
        seen = tick
    }
    if (locked) card = base
    return LockState(shown, opening.value, card)
}

/**
 * A tab that changes the pack (mods, resources, configs, loader) while the pack is still locked to its
 * modpack: its whole content blurred and not reacting, the [LockCard] floating in the middle.
 */
@Composable
fun LockedSection(base: BaseView?, content: @Composable () -> Unit) {
    val lock = rememberLockState(base)
    Box(Modifier.fillMaxSize()) {
        LockBlur(lock, Modifier.fillMaxSize()) { content() }
        if (lock.shown) lock.base?.let { b -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LockCard(b, lock.opening) } }
    }
}

/**
 * [content] blurred, with a transparent layer on top that takes every click, hover and scroll: the
 * topmost layer is the only one that gets them, so nothing underneath can be used. While the lock
 * opens, the blur clears in the second half of the animation.
 */
@Composable
fun LockBlur(lock: LockState, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val clear = ((lock.opening - 0.45f) / 0.55f).coerceIn(0f, 1f)
    val radius = if (lock.shown) (6f * (1f - clear)).dp else 0.dp
    Box(modifier) {
        Box(if (radius > 0.dp) Modifier.blur(radius) else Modifier) { content() }
        if (lock.shown) Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        })
    }
}

/**
 * Floats over the blurred section of a pack that's still locked to its modpack: a padlock bobbing in
 * whole-pixel steps, what it's locked to, and the way to unlock it. [opening] (0..1) plays the unlock:
 * the shackle lifts pixel by pixel and swings open, the lock turns green, then the card fades away.
 */
@Composable
fun LockCard(b: BaseView, opening: Float = 0f) {
    val extra = AppTheme.extra
    val t = androidx.compose.animation.core.rememberInfiniteTransition()
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)))
    // hovering: up and down by a few pixels, snapped to 2dp steps like the rest of the pixel art (still while opening)
    val bob = if (opening > 0f) 0.dp else ((kotlin.math.sin(phase) * 4f / 2f).toInt() * 2).dp
    val iconSize = 32.dp
    val px = iconSize / 16 // one pixel of the icon's grid
    // the unlock, in steps: shackle up one pixel, two, then swung open; then the card goes
    val open = opening >= 0.30f
    val lift = when { opening < 0.06f -> 0; opening < 0.14f -> 2; opening < 0.22f -> 4; open -> 2; else -> 4 }
    val ink = if (open) MaterialTheme.colorScheme.primary else extra.base
    val fade = ((opening - 0.55f) / 0.45f).coerceIn(0f, 1f)
    Column(
        Modifier.width(380.dp)
            .graphicsLayer { alpha = 1f - fade; scaleX = 1f + 0.06f * fade; scaleY = 1f + 0.06f * fade }
            .panel(extra.elevated, corner = 4.dp)
            .drawBehind { drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.45f), androidx.compose.ui.geometry.Offset(4.dp.toPx(), 4.dp.toPx()), size) }
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.offset(y = bob).size(56.dp).slot(border = ink.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(iconSize)) {
                    AppIcon(Icons.LockBody, ink, iconSize)
                    Box(Modifier.offset(y = -px * lift)) { AppIcon(if (open) Icons.LockShackleOpen else Icons.LockShackle, ink, iconSize) }
                }
            }
        }
        Text(if (open) tr("Unlocked", "Entsperrt") else tr("Locked to ${b.name} ${b.version}", "Gesperrt auf ${b.name} ${b.version}"),
            style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(if (open) tr("Change its mods, configs and loader as you like. ${b.name}'s updates still come in.",
                "Ändere Mods, Configs und Loader, wie du willst. Die Updates von ${b.name} kommen weiter.")
            else tr("The pack is exactly the modpack, so its updates come in cleanly. Customize it to change its mods, configs or loader.",
            "Das Pack ist genau das Modpack, deshalb kommen dessen Updates sauber an. Passe es an, um Mods, Configs oder den Loader zu ändern."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        BlockButton(onClick = b.onCustomize, enabled = opening == 0f) { IconLabel(Icons.Pencil, tr("Customize…", "Anpassen…")) }
    }
}

/** "Customize <modpack>?": asked before the first change to a pack that's still exactly its modpack. */
@Composable
fun CustomizeDialog(base: String, version: String, change: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    Modal(onDismiss, width = 540.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Lock, extra.base, 20.dp)
            Text(tr("Customize your copy of $base?", "Deine Kopie von $base anpassen?"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Text(tr("Right now the pack is exactly $base $version, so its updates come in without any questions.",
            "Gerade ist das Pack genau $base $version, deshalb kommen dessen Updates ohne Rückfragen."),
            style = MaterialTheme.typography.bodyMedium)
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(extra.warning.copy(alpha = 0.08f))
            .border(1.dp, extra.warning.copy(alpha = 0.4f), MaterialTheme.shapes.medium).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Icons.TriangleAlert, extra.warning, 16.dp)
                Text(tr("Future updates may cause conflicts", "Künftige Updates können Konflikte verursachen"), fontWeight = FontWeight.SemiBold)
            }
            Text(tr("You'll still get $base's updates. But where you and $base change the same mod or file, you'll have to decide which one to keep.",
                "Du bekommst weiter die Updates von $base. Wo du und $base aber denselben Mod oder dieselbe Datei ändern, musst du entscheiden, was bleibt."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        change?.let { Text(tr("Waiting: $it", "Wartet: $it"), style = MaterialTheme.typography.bodySmall, color = extra.subtle) }
        DialogButtons(tr("Customize the pack", "Pack anpassen"), onConfirm, onDismiss)
    }
}

/** "Unlink from <modpack>?": the pack keeps everything, it just stops being based on the modpack. */
@Composable
fun UnlinkDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    Modal(onDismiss, width = 480.dp) {
        DialogTitle(tr("Unlink from $name?", "Von $name lösen?"),
            tr("The pack stays as it is, with all its mods. It just won't offer $name's updates anymore, and its mods count as your own. You can link it again later.",
                "Das Pack bleibt, wie es ist, mit allen Mods. Es bietet nur keine Updates von $name mehr an, und dessen Mods zählen als deine eigenen. Du kannst es später wieder verknüpfen."))
        DialogButtons(tr("Unlink", "Lösen"), onConfirm, onDismiss, destructive = true)
    }
}

/** What linking a pack to a modpack needs from the app: finding modpacks, their versions, and linking. */
class ModpackLinking(
    val search: suspend (String) -> List<dev.visualpakku.core.model.SearchHit>,
    val versions: suspend (dev.visualpakku.core.model.SearchHit) -> List<ModpackVersion>,
    /** Links the open pack; returns why it didn't work, or null. */
    val link: suspend (dev.visualpakku.core.model.SearchHit, ModpackVersion) -> String?,
)

val LocalModpackLinking = staticCompositionLocalOf<ModpackLinking?> { null }

/**
 * "Link to a modpack": find the modpack the pack is (or should be) based on, pick the version it
 * matches, and link. From then on the pack shows what it changed against that version and gets
 * the modpack's updates. Versions for the pack's Minecraft version come first.
 */
@Composable
fun LinkModpackDialog(packName: String, mcVersion: String?, linking: ModpackLinking, onDone: () -> Unit, onDismiss: () -> Unit) {
    val extra = AppTheme.extra
    var query by remember { mutableStateOf(packName) }
    var hits by remember { mutableStateOf<List<dev.visualpakku.core.model.SearchHit>?>(null) }
    var picked by remember { mutableStateOf<dev.visualpakku.core.model.SearchHit?>(null) }
    var versions by remember { mutableStateOf<List<ModpackVersion>?>(null) }
    var version by remember { mutableStateOf<ModpackVersion?>(null) }
    var linking_ by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(300)
        hits = null
        hits = runCatching { linking.search(query) }.getOrDefault(emptyList())
    }
    LaunchedEffect(picked) {
        val p = picked ?: return@LaunchedEffect
        versions = null; version = null
        val list = runCatching { linking.versions(p) }.getOrDefault(emptyList())
        // the pack's Minecraft version first
        versions = list.sortedByDescending { mcVersion != null && mcVersion in it.gameVersions }
        version = versions?.firstOrNull()
    }
    Modal(onDismiss, width = 620.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppIcon(Icons.Layers, extra.base, 20.dp)
            Text(tr("Link to a modpack", "Mit einem Modpack verknüpfen"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Text(tr("Pick the modpack and the version this pack is based on. Visual Pakku then shows what you changed against it and offers its updates.",
            "Wähle das Modpack und die Version, auf der dieses Pack basiert. Visual Pakku zeigt dann, was du daran geändert hast, und bietet dessen Updates an."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted)
        val p = picked
        if (p == null) {
            SearchField(query, { query = it }, tr("Search modpacks …", "Modpacks suchen …"), Modifier.fillMaxWidth(), leadingIcon = Icons.Search)
            Column(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    hits == null -> CheckingLine(tr("Searching …", "Suche …"), Modifier.padding(8.dp))
                    hits!!.isEmpty() -> Text(tr("No modpack found.", "Kein Modpack gefunden."), color = extra.muted, modifier = Modifier.padding(8.dp))
                    else -> hits!!.forEach { h ->
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { picked = h }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ProjectIcon(h.iconUrl, h.name, 32.dp, 6.dp)
                            Column(Modifier.weight(1f)) {
                                Text(h.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(h.author, style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
                            }
                            AppIcon(Icons.ChevronRight, extra.muted, 14.dp)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProjectIcon(p.iconUrl, p.name, 28.dp, 6.dp)
                Text(p.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextLink(tr("Other modpack", "Anderes Modpack"), { picked = null; error = null })
            }
            FieldLabel(tr("The version your pack is based on", "Die Version, auf der dein Pack basiert"))
            when (val vs = versions) {
                null -> CheckingLine(tr("Loading versions …", "Lade Versionen …"))
                else -> if (vs.isEmpty()) Text(tr("No downloadable versions.", "Keine ladbaren Versionen."), color = extra.muted)
                    else Select(version, vs, { v -> v.versionNumber + (v.gameVersions.firstOrNull()?.let { "  ·  Minecraft $it" } ?: "") }, { version = it }, Modifier.fillMaxWidth())
            }
            error?.let { WarningText(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (linking_) CheckingLine(tr("Reading ${p.name} …", "Lese ${p.name} …"))
                BlockButton(variant = BlockVariant.Secondary, onClick = onDismiss) { Text(tr("Cancel", "Abbrechen")) }
                BlockButton(enabled = version != null && !linking_, onClick = {
                    val v = version ?: return@BlockButton
                    linking_ = true; error = null
                    scope.launch {
                        val problem = linking.link(p, v)
                        linking_ = false
                        if (problem == null) onDone() else error = problem
                    }
                }) { IconLabel(Icons.Layers, tr("Link", "Verknüpfen")) }
            }
        }
    }
}
