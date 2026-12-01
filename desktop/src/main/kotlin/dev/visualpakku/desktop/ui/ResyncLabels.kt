package dev.visualpakku.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.visualpakku.core.model.Origin
import dev.visualpakku.core.resync.ResyncFinding
import dev.visualpakku.core.resync.ResyncResult
import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.desktop.i18n.trn
import dev.visualpakku.desktop.theme.AppTheme
import dev.visualpakku.desktop.theme.Icons

fun resyncLabel(f: ResyncFinding): String = when (f) {
    is ResyncFinding.LocalFileOnPlatform ->
        if (f.byName) tr("Replace ${f.fileName} with ${f.name} from ${f.platforms.joinToString(" / ") { it.displayName }}", "${f.fileName} durch ${f.name} von ${f.platforms.joinToString(" / ") { it.displayName }} ersetzen")
        else tr("Link ${f.fileName} to ${f.name}", "${f.fileName} mit ${f.name} verknüpfen")
    is ResyncFinding.AlsoOnPlatform -> tr("Add ${f.platform.displayName} as a source for ${f.name}", "${f.platform.displayName} als Quelle für ${f.name} ergänzen")
}
