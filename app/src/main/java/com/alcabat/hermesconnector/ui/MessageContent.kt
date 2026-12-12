package com.alcabat.hermesconnector.ui

import android.graphics.BitmapFactory
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.produceState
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import kotlinx.coroutines.launch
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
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
/** Image ou lien Markdown pointant vers un chemin du serveur. */
private val mdServerLink = Regex("!?\\[([^\\]]*)]\\(((?:file://)?/[^)\\s]+)\\)")
private val atFile = Regex("@file:(\\S+)")
private val backtickPath = Regex("`((?:file://)?/[^`\\n]+\\.[A-Za-z0-9]{1,8})`")
private val barePath = Regex("(?<![\\w/.:~-])/(?:[^\\s/`'\"<>()\\[\\]]+/)+[^\\s/`'\"<>()\\[\\]]+\\.[A-Za-z0-9]{1,8}\\b(?!/)")

private fun cleanPath(p: String) = p.removePrefix("file://").trimEnd('.', ',', ';', ':', '!', '?', ')', '"', '\'')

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
        media.findAll(text).map { Hit(it.range, Block.ServerFile(cleanPath(it.groupValues[1]))) } +
        mdServerLink.findAll(text).map { Hit(it.range, Block.ServerFile(cleanPath(it.groupValues[2]))) } +
        atFile.findAll(text).map { Hit(it.range, Block.ServerFile(cleanPath(it.groupValues[1]))) } +
        backtickPath.findAll(text).map { Hit(it.range, Block.ServerFile(cleanPath(it.groupValues[1]))) } +
        barePath.findAll(text).map { Hit(it.range, Block.ServerFile(cleanPath(it.value))) }
    var pos = 0
    for (h in hits.sortedWith(compareBy<Hit> { it.range.first }.thenByDescending { it.range.last })) {
        if (h.range.first < pos) continue
        val before = text.substring(pos, h.range.first)
        if (meaningful(before)) out += Block.Text(before.trim('\n'))
        out += h.block
        pos = h.range.last + 1
    }
    val rest = text.substring(pos)
    if (meaningful(rest)) out += Block.Text(rest.trim('\n'))
}

/** Ignore les restes de ponctuation (« . », « ) : ») laissés autour d'un fichier extrait. */
private fun meaningful(s: String) = s.any { it.isLetterOrDigit() }

/** Markdown minimal : titres, gras, italique, code en ligne, puces. */
fun markdownToAnnotated(
    text: String, codeBg: androidx.compose.ui.graphics.Color,
    linkColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(0xFF8585FF),
): AnnotatedString = buildAnnotatedString {
    val links = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
    val lines = text.split('\n')
    lines.forEachIndexed { i, rawLine ->
        var line = rawLine
        val heading = mdHeading.find(line)
        if (heading != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (20 - heading.groupValues[1].length * 1.5).sp)) {
                appendInline(heading.groupValues[2], codeBg, links)
            }
        } else {
            mdBullet.find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
            appendInline(line, codeBg, links)
        }
        if (i < lines.lastIndex) append('\n')
    }
}

private val mdHeading = Regex("^(#{1,6})\\s+(.*)")
private val mdBullet = Regex("^(\\s*)[-*+]\\s+")
private val inline = Regex("(\\*\\*[^*]+\\*\\*|__[^_]+__|`[^`]+`|\\*[^*\\s][^*]*\\*|\\[[^\\]]+]\\([^)]+\\))")

/** URL nue dans le texte (http/https seulement : aucun autre schéma n'est rendu cliquable). */
private val bareUrl = Regex("https?://[^\\s<>\"'`]+", RegexOption.IGNORE_CASE)

internal fun safeUrl(u: String): String? = u.trim().takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }

/** Ajoute du texte en rendant les URL nues cliquables (ponctuation finale exclue). */
internal fun AnnotatedString.Builder.appendLinkified(s: String, links: TextLinkStyles) {
    var pos = 0
    for (m in bareUrl.findAll(s)) {
        var url = m.value.trimEnd('.', ',', ';', ':', '!', '?', '»', '*', '_')
        // Parenthèse fermante finale : seulement si elle n'est pas ouverte dans l'URL.
        while (url.endsWith(")") && url.count { it == '(' } < url.count { it == ')' }) url = url.dropLast(1)
        append(s.substring(pos, m.range.first))
        withLink(LinkAnnotation.Url(url, links)) { append(url) }
        pos = m.range.first + url.length
    }
    append(s.substring(pos))
}

/** Texte brut (messages de l'utilisateur) avec liens cliquables. */
fun linkify(text: String, linkColor: androidx.compose.ui.graphics.Color): AnnotatedString = buildAnnotatedString {
    appendLinkified(text, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))
}

private fun AnnotatedString.Builder.appendInline(s: String, codeBg: androidx.compose.ui.graphics.Color, links: TextLinkStyles) {
    var pos = 0
    for (m in inline.findAll(s)) {
        appendLinkified(s.substring(pos, m.range.first), links)
        val t = m.value
        when {
            t.startsWith("**") || t.startsWith("__") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(t.drop(2).dropLast(2), codeBg, links) }
            t.startsWith("`") -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(t.drop(1).dropLast(1)) }
            t.startsWith("[") -> {
                val label = t.substringAfter('[').substringBefore("](")
                val url = safeUrl(t.substringAfter("](").dropLast(1).substringBefore(' '))
                if (url != null) withLink(LinkAnnotation.Url(url, links)) { append(label) }
                else append(label + " (" + t.substringAfter("](").dropLast(1) + ")")
            }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(t.drop(1).dropLast(1), codeBg, links) }
        }
        pos = m.range.last + 1
    }
    appendLinkified(s.substring(pos), links)
}

/** Actions de fichiers reçus : enregistrer ou partager. */
class FileActions(
    val save: (name: String, mime: String, data: ByteArray) -> Unit,
    val share: (name: String, mime: String, data: ByteArray) -> Unit,
    val open: (name: String, mime: String, data: ByteArray) -> Unit = share,
    /** Téléchargement d'un fichier du serveur (type Hermes Web) ; null si indisponible. */
    val loadRemote: (suspend (path: String) -> Pair<String, ByteArray>)? = null,
)

@Composable
fun AssistantContent(text: String, actions: FileActions, live: Boolean = false) {
    val blocks = remember(text) { parseBlocks(text) }
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is Block.Text -> {
                    val linkColor = Hermes.colors.brandInk
                    val annotated = remember(b.text, codeBg, linkColor) { markdownToAnnotated(b.text, codeBg, linkColor) }
                    SelectionContainer { Text(annotated, style = MaterialTheme.typography.bodyLarge) }
                }
                is Block.Code -> CodeBlock(b, actions)
                is Block.Image -> ImageBlock(b, actions)
                is Block.ServerFile -> ServerFileBlock(b.path, actions, live)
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
    val bmp by produceState<ImageBitmap?>(null, b.url) { value = withContext(Dispatchers.Default) { Files.decodeForDisplay(bytes)?.asImageBitmap() } }
    Column {
        bmp?.let { img ->
            Image(
                img, b.alt, contentScale = ContentScale.FillWidth,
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


private val imageExt = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

/** Fichier produit par l'agent sur le serveur : aperçu (images) et boutons Enregistrer / Ouvrir / Partager. */
@Composable
private fun ServerFileBlock(path: String, actions: FileActions, live: Boolean = false) {
    val name = path.substringAfterLast('/').ifBlank { "fichier" }
    val ext = name.substringAfterLast('.', "").lowercase()
    val loader = actions.loadRemote
    if (loader == null) {
        AssistChip(onClick = {}, label = { Text("Fichier sur le serveur : $name") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null) })
        return
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var data by androidx.compose.runtime.remember(path) { androidx.compose.runtime.mutableStateOf<Pair<String, ByteArray>?>(null) }
    var loading by androidx.compose.runtime.remember(path) { androidx.compose.runtime.mutableStateOf(false) }
    var error by androidx.compose.runtime.remember(path) { androidx.compose.runtime.mutableStateOf<String?>(null) }

    fun withData(action: (String, ByteArray) -> Unit) {
        data?.let { (m, d) -> action(m, d); return }
        if (loading) return
        loading = true; error = null
        scope.launch {
            try {
                val r = loader(path)
                data = r
                action(r.first, r.second)
            } catch (e: Exception) {
                error = e.message ?: "Téléchargement impossible"
            } finally { loading = false }
        }
    }

    // Pendant le streaming, le chemin peut être incomplet : on attend la fin pour télécharger.
    if (ext in imageExt && !live) {
        androidx.compose.runtime.LaunchedEffect(path) { if (data == null) withData { _, _ -> } }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp)
    ) {
        val bmp by produceState<ImageBitmap?>(null, data) {
            value = data?.takeIf { it.first.startsWith("image/") || ext in imageExt }?.second?.let { withContext(Dispatchers.Default) { Files.decodeForDisplay(it)?.asImageBitmap() } }
        }
        bmp?.let { img ->
            Image(img, name, contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(8.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                val sub = when {
                    loading -> "Téléchargement…"
                    error != null -> error!!
                    data != null -> "${data!!.second.size / 1024} Ko"
                    else -> "Fichier sur le serveur"
                }
                Text(sub, style = MaterialTheme.typography.labelSmall,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { withData { m, d -> actions.save(name, m, d) } }) { Icon(Icons.Default.Download, "Enregistrer") }
            IconButton(onClick = { withData { m, d -> actions.open(name, m, d) } }) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, "Ouvrir")
            }
            IconButton(onClick = { withData { m, d -> actions.share(name, m, d) } }) { Icon(Icons.Default.Share, "Partager") }
        }
    }
}
