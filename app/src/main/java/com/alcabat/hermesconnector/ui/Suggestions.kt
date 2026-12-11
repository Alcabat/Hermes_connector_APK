package com.alcabat.hermesconnector.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alcabat.hermesconnector.data.Suggestion

/**
 * Raccourcis de l'accueil : une ligne de texte chacun (3 au plus). Un toucher envoie le message,
 * un appui long le modifie.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SuggestionGrid(
    suggestions: List<Suggestion>,
    onSend: (Suggestion) -> Unit,
    onChange: (List<Suggestion>) -> Unit,
) {
    val colors = Hermes.colors
    var editing by remember { mutableStateOf<Int?>(null) } // -1 = nouveau
    val shown = suggestions.take(Suggestion.MAX)
    Column(Modifier.widthIn(max = 340.dp).fillMaxWidth()) {
        shown.forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .combinedClickable(onClick = { onSend(s) }, onLongClick = { editing = i })
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = colors.brandInk, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(10.dp))
                Text(s.label, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (shown.size < Suggestion.MAX) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).combinedClickable(onClick = { editing = -1 })
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Add, null, tint = colors.textTertiary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(10.dp))
                Text("Ajouter un raccourci", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
            }
        }
    }
    editing?.let { i ->
        SuggestionDialog(
            initial = shown.getOrNull(i),
            onDismiss = { editing = null },
            onSave = { s -> onChange(if (i < 0) shown + s else shown.toMutableList().also { it[i] = s }); editing = null },
            onDelete = if (i >= 0) ({ onChange(shown.filterIndexed { j, _ -> j != i }); editing = null }) else null,
        )
    }
}

@Composable
fun SuggestionDialog(
    initial: Suggestion?, onDismiss: () -> Unit, onSave: (Suggestion) -> Unit, onDelete: (() -> Unit)?,
) {
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var prompt by remember { mutableStateOf(initial?.prompt.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Hermes.colors.card,
        title = { Text(if (initial == null) "Nouveau raccourci" else "Modifier le raccourci") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    label, { label = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Titre affiché") }, placeholder = { Text("📅 Résumer mon agenda") },
                )
                OutlinedTextField(
                    prompt, { prompt = it }, minLines = 3, maxLines = 8, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Message envoyé à l'agent") },
                    placeholder = { Text("Résume mon agenda des 7 prochains jours…") },
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, null, tint = Hermes.colors.danger, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Supprimer", color = Hermes.colors.danger)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(Suggestion(label.trim().ifEmpty { prompt.trim().take(30) }, prompt.trim())) },
                enabled = prompt.isNotBlank(),
            ) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Gestion des raccourcis dans l'écran d'édition du profil. */
@Composable
fun SuggestionEditor(suggestions: List<Suggestion>, onChange: (List<Suggestion>) -> Unit) {
    val colors = Hermes.colors
    var editing by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        suggestions.take(Suggestion.MAX).forEachIndexed { i, s ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.card)
                    .border(0.5.dp, colors.border, RoundedCornerShape(8.dp)).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(s.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.prompt, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { editing = i }) { Icon(Icons.Default.Edit, "Modifier", tint = colors.textSecondary, modifier = Modifier.size(18.dp)) }
                IconButton(onClick = { onChange(suggestions.filterIndexed { j, _ -> j != i }) }) {
                    Icon(Icons.Default.Delete, "Supprimer", tint = colors.textTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
        Row {
            if (suggestions.size < Suggestion.MAX) TextButton(onClick = { editing = -1 }) { Text("+ Ajouter") }
            if (suggestions != Suggestion.defaults) TextButton(onClick = { onChange(Suggestion.defaults) }) { Text("Rétablir les exemples") }
        }
    }
    editing?.let { i ->
        Box {
            SuggestionDialog(
                initial = suggestions.getOrNull(i),
                onDismiss = { editing = null },
                onSave = { s -> onChange(if (i < 0) suggestions + s else suggestions.toMutableList().also { it[i] = s }); editing = null },
                onDelete = null,
            )
        }
    }
}
