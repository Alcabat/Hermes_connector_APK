package com.alcabat.hermesconnector.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Libellé de l'état d'appel, comme dans Hermes Desktop. */
internal fun callPhaseLabel(c: ChatViewModel.CallState): String = when {
    c.muted && c.phase == ChatViewModel.CallPhase.LISTENING -> "Micro coupé"
    else -> when (c.phase) {
        ChatViewModel.CallPhase.CONNECTING -> "Connexion…"
        ChatViewModel.CallPhase.LISTENING -> "J'écoute"
        ChatViewModel.CallPhase.TRANSCRIBING -> "Je transcris…"
        ChatViewModel.CallPhase.THINKING -> "Je réponds"
        ChatViewModel.CallPhase.WAITING -> "Réponse attendue à l'écran"
        ChatViewModel.CallPhase.SPEAKING -> "Je parle"
    }
}

/**
 * Panneau flottant d'un appel vocal, en haut de la conversation : état, niveau du micro,
 * durée, dernière phrase comprise, et commandes (micro, haut-parleur, raccrocher).
 */
@Composable
fun CallPanel(
    agent: String, state: ChatViewModel.CallState, level: () -> Float,
    onMute: () -> Unit, onSpeaker: () -> Unit, onHangUp: () -> Unit, modifier: Modifier = Modifier,
) {
    val colors = Hermes.colors
    val shape = RoundedCornerShape(14.dp)
    // Durée mise à jour à la seconde ; niveau du micro et pulsation lus au dessin seulement
    // (pas de recomposition du panneau à chaque image ni à chaque mesure).
    var elapsed by remember { mutableLongStateOf(0L) }
    val lvl = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.startedAt) {
        while (true) { elapsed = (System.currentTimeMillis() - state.startedAt) / 1000 * 1000; lvl.floatValue = level(); delay(80) }
    }
    val listening = state.phase == ChatViewModel.CallPhase.LISTENING && !state.muted
    val speaking = state.phase == ChatViewModel.CallPhase.SPEAKING
    val pulse = rememberInfiniteTransition(label = "call").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse",
    )
    Column(
        modifier.fillMaxWidth().shadow(6.dp, shape, ambientColor = colors.border, spotColor = colors.border)
            .clip(shape).background(colors.card).border(0.5.dp, colors.border, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                // Halo : niveau du micro pendant l'écoute, pulsation pendant la lecture.
                Box(
                    Modifier.size(40.dp).graphicsLayer {
                        val ring = when {
                            listening -> 1f + lvl.floatValue * 0.45f
                            speaking -> 1f + pulse.value * 0.25f
                            else -> 1f
                        }
                        scaleX = ring; scaleY = ring
                    }
                        .clip(CircleShape).background(colors.brand.copy(alpha = if (listening || speaking) 0.35f else 0.12f)),
                )
                Avatar(agent, 34.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (listening) Box(Modifier.size(8.dp).graphicsLayer { alpha = pulse.value }.clip(CircleShape).background(colors.danger))
                    if (listening) Spacer(Modifier.width(6.dp))
                    Text(callPhaseLabel(state), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
                Text(
                    "$agent · ${duration(elapsed)} · ${if (state.speaker) "Haut-parleur" else "Écouteur"}",
                    style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val line = state.error ?: state.heard?.let { "« $it »" }
        if (line != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                line, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (state.error != null) colors.danger else colors.textSecondary,
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            CallButton(if (state.muted) Icons.Default.MicOff else Icons.Default.Mic, if (state.muted) "Réactiver le micro" else "Couper le micro", state.muted, onMute)
            CallButton(
                if (state.speaker) Icons.AutoMirrored.Filled.VolumeUp else Icons.Default.Hearing,
                if (state.speaker) "Passer à l'écouteur" else "Passer au haut-parleur", state.speaker, onSpeaker,
            )
            CallButton(Icons.Default.CallEnd, "Raccrocher", false, onHangUp, fill = colors.danger, tint = Color.White)
        }
    }
}

@Composable
private fun CallButton(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit, fill: Color? = null, tint: Color? = null) {
    val colors = Hermes.colors
    Box(
        Modifier.size(46.dp).clip(CircleShape)
            .background(fill ?: if (active) colors.ctaFill else colors.fill)
            .semantics { contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint ?: if (active) colors.ctaInk else colors.textSecondary, modifier = Modifier.size(22.dp))
    }
}

private fun duration(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
