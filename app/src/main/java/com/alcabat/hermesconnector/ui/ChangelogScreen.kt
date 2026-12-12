package com.alcabat.hermesconnector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alcabat.hermesconnector.data.Changelog

/** Paramètres › Nouveautés : ce qui a changé à chaque version. */
@Composable
fun ChangelogScreen(installed: String, onBack: () -> Unit) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Crumbs("Paramètres", "Nouveautés", onBack, onParent = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(Changelog.releases, key = { it.version }) { r ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.card)
                        .border(0.5.dp, colors.border, RoundedCornerShape(10.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Version ${r.version}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (r.version == installed) { Spacer(Modifier.width(8.dp)); Pill("Installée") }
                        Spacer(Modifier.weight(1f))
                        Text(r.date, style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
                    }
                    r.changes.forEach { c ->
                        Row {
                            Text("•", style = MaterialTheme.typography.bodySmall, color = colors.brandInk)
                            Spacer(Modifier.width(8.dp))
                            Text(c, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}
