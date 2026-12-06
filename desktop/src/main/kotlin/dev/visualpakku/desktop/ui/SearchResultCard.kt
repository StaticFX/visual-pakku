package dev.visualpakku.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.theme.AppTheme

/**
 * One search result (mod, resource pack, shader or modpack), shared by the mod search and the
 * import wizard. [action] is what the right side offers (add, choose, …); [onClick] makes the whole card clickable.
 */
@Composable
fun SearchResultCard(
    hit: SearchHit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    action: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val extra = AppTheme.extra
    // the icon carries the card; a click opens the project's page, which grows out of the card
    Row(
        modifier.fillMaxWidth()
            .cardSurface(interaction, lift = onClick != null)
            .then(if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = FocusRing, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProjectIcon(hit.iconUrl, hit.name, 60.dp, dev.visualpakku.desktop.theme.Radii.lg)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hit.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (hit.author.isNotBlank()) Text(tr("by ${hit.author}", "von ${hit.author}"), style = MaterialTheme.typography.bodySmall, color = extra.subtle, maxLines = 1)
            }
            Text(hit.summary, style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("${formatDownloads(hit.downloads)} downloads", "${formatDownloads(hit.downloads)} Downloads"), style = MaterialTheme.typography.labelSmall, color = extra.subtle)
                hit.categories.take(4).forEach { Pill(prettyCategory(it), extra.muted) }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { hit.slugs.keys.sortedBy { it.ordinal }.forEach { PlatformBadge(it) } }
            action()
        }
    }
}
