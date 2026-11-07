package com.alcabat.hermesconnector.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.util.Files

/** Bloc de contenu d'un message de l'assistant. */
sealed interface Block {
    data class Text(val text: String) : Block
    data class Code(val lang: String, val code: String) : Block
    data class Image(val alt: String, val url: String) : Block
    data class ServerFile(val path: String) : Block
}

private val fence = Regex("```([\\w+#.-]*)[^\\n]*\\n([\\s\\S]*?)(?:```|$)")
private val image = Regex("!\\[([^\\]]*)]\\(((?:data:[^)]+)|(?:https?://[^)\\s]+))\\)")
private val media = Regex("MEDIA:(\\S+)")

fun parseBlocks(src: String): List<Block> {
    val out = mutableListOf<Block>()
    var pos = 0
    for (m in fence.findAll(src)) {
        if (m.range.first > pos) parseInline(src.substring(pos, m.range.first), out)
        out += Block.Code(m.groupValues[1], m.groupValues[2].trimEnd('\n'))
        pos = m.range.last + 1
    }
    if (pos < src.length) parseInline(src.substring(pos), out)
    return out
}

private fun parseInline(text: String, out: MutableList<Block>) {
    data class Hit(val range: IntRange, val block: Block)
    val hits = image.findAll(text).map { Hit(it.range, Block.Image(it.groupValues[1], it.groupValues[2])) } +
        media.findAll(text).map { Hit(it.range, Block.ServerFile(it.groupValues[1])) }
    var pos = 0
    for (h in hits.sortedBy { it.range.first }) {
        if (h.range.first < pos) continue
        val before = text.substring(pos, h.range.first)
        if (before.isNotBlank()) out += Block.Text(before.trim('\n'))
        out += h.block
        pos = h.range.last + 1
    }
    val rest = text.substring(pos)
    if (rest.isNotBlank()) out += Block.Text(rest.trim('\n'))
}

/** Markdown minimal : titres, gras, italique, code en ligne, puces. */
fun markdownToAnnotated(text: String, codeBg: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    val lines = text.split('\n')
    lines.forEachIndexed { i, rawLine ->
        var line = rawLine
        val heading = Regex("^(#{1,6})\\s+(.*)").find(line)
        if (heading != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (20 - heading.groupValues[1].length * 1.5).sp)) {
                appendInline(heading.groupValues[2], codeBg)
            }
        } else {
            Regex("^(\\s*)[-*+]\\s+").find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
            appendInline(line, codeBg)
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private val inline = Regex("(\\*\\*[^*]+\\*\\*|__[^_]+__|`[^`]+`|\\*[^*\\s][^*]*\\*|\\[[^\\]]+]\\([^)]+\\))")

private fun AnnotatedString.Builder.appendInline(s: String, codeBg: androidx.compose.ui.graphics.Color) {
    var pos = 0
    for (m in inline.findAll(s)) {
        append(s.substring(pos, m.range.first))
        val t = m.value
        when {
            t.startsWith("**") || t.startsWith("__") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(t.drop(2).dropLast(2)) }
            t.startsWith("`") -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(t.drop(1).dropLast(1)) }
            t.startsWith("[") -> withStyle(SpanStyle(fontWeight = FontWeight.Medium, fontStyle = FontStyle.Italic)) {
                append(t.substringAfter('[').substringBefore("]("))
                append(" (" + t.substringAfter("](").dropLast(1) + ")")
            }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(t.drop(1).dropLast(1)) }
        }
        pos = m.range.last + 1
    }
    append(s.substring(pos))
}

/** Actions de fichiers reçus : enregistrer ou partager. */
class FileActions(
    val save: (name: String, mime: String, data: ByteArray) -> Unit,
    val share: (name: String, mime: String, data: ByteArray) -> Unit,
)

@Composable
fun AssistantContent(text: String, actions: FileActions) {
    val blocks = remember(text) { parseBlocks(text) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is Block.Text -> SelectionContainer { Text(markdownToAnnotated(b.text, codeBg), style = MaterialTheme.typography.bodyLarge) }
                is Block.Code -> CodeBlock(b, actions)
                is Block.Image -> ImageBlock(b, actions)
                is Block.ServerFile -> AssistChip(
                    onClick = {},
                    label = { Text("Fichier sur le serveur : ${b.path.substringAfterLast('/')}") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null) },
                )
            }
        }
    }
}

@Composable
private fun CodeBlock(b: Block.Code, actions: FileActions) {
    val clipboard = LocalClipboardManager.current
    val ext = b.lang.lowercase().let {
        mapOf("python" to "py", "kotlin" to "kt", "javascript" to "js", "typescript" to "ts", "bash" to "sh",
            "shell" to "sh", "markdown" to "md", "yaml" to "yml", "" to "txt")[it] ?: it
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(b.lang.ifBlank { "code" }, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { clipboard.setText(AnnotatedString(b.code)) }) { Icon(Icons.Default.ContentCopy, "Copier") }
            IconButton(onClick = { actions.save("hermes_${System.currentTimeMillis()}.$ext", "text/plain", b.code.toByteArray()) }) {
                Icon(Icons.Default.Download, "Enregistrer")
            }
        }
        SelectionContainer {
            Text(
                b.code, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
private fun ImageBlock(b: Block.Image, actions: FileActions) {
    val decoded = remember(b.url) { Files.decodeDataUrl(b.url) }
    if (decoded == null) {
        Text("🖼️ ${b.alt.ifBlank { "image" }} : ${b.url}", style = MaterialTheme.typography.bodyMedium)
        return
    }
    val (mime, bytes) = decoded
    val bmp = remember(b.url) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
    Column {
        if (bmp != null) {
            Image(
                bmp, b.alt, contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        Row {
            val name = "hermes_${System.currentTimeMillis()}.${Files.extensionFor(mime)}"
            IconButton(onClick = { actions.save(name, mime, bytes) }) { Icon(Icons.Default.Download, "Enregistrer") }
            IconButton(onClick = { actions.share(name, mime, bytes) }) { Icon(Icons.Default.Share, "Partager") }
        }
    }
}
