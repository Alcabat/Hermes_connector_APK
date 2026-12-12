package com.alcabat.hermesconnector.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.alcabat.hermesconnector.data.Attachment
import java.io.ByteArrayOutputStream
import java.io.File

object Files {
    /** Limite par fichier texte (Hermes plafonne chaque partie texte à 64 Ko). */
    const val MAX_TEXT_BYTES = 60 * 1024
    /** Taille cible max d'une image encodée (la requête entière est limitée à 10 Mo). */
    private const val MAX_IMAGE_BYTES = 3 * 1024 * 1024
    private const val MAX_IMAGE_SIDE = 2048

    private val textMimes = setOf(
        "application/json", "application/xml", "application/javascript", "application/x-yaml",
        "application/yaml", "application/x-sh", "application/sql", "application/toml", "application/csv",
    )
    private val textExt = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml", "toml", "ini", "conf", "cfg",
        "log", "py", "kt", "kts", "java", "js", "ts", "tsx", "jsx", "html", "htm", "css", "sh", "bash",
        "zsh", "c", "h", "cpp", "hpp", "rs", "go", "rb", "php", "sql", "swift", "dart", "lua", "r", "env",
        "gradle", "properties", "tex", "srt", "vtt",
    )

    class AttachmentException(message: String) : Exception(message)

    fun displayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { return it }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "fichier"
    }

    /** Image source avant réduction (une photo dépasse rarement 30 Mo). */
    private const val MAX_IMAGE_INPUT_BYTES = 40 * 1024 * 1024

    /** Lit au plus [cap] + 1 octets (le dépassement est ainsi détecté sans tout charger). */
    private fun readCapped(input: java.io.InputStream, cap: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() <= cap) {
            val n = input.read(buf, 0, minOf(buf.size, cap + 1 - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Taille max d'un fichier téléversé vers le serveur web Hermes. */
    const val MAX_UPLOAD_BYTES = 15 * 1024 * 1024

    /**
     * @param allowBinary true pour le serveur web Hermes (téléversement réel via file.attach) :
     *   tout fichier est accepté et encodé en data URL.
     */
    fun readAttachment(context: Context, uri: Uri, allowBinary: Boolean = false): Attachment {
        val name = displayName(context, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = context.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
        // Lecture plafonnée : un fichier énorme (ou un flux sans fin) ne peut pas saturer la mémoire.
        val cap = if (mime.startsWith("image/")) MAX_IMAGE_INPUT_BYTES else MAX_UPLOAD_BYTES
        val bytes = context.contentResolver.openInputStream(uri)?.use { readCapped(it, cap) }
            ?: throw AttachmentException("Impossible de lire $name")
        if (bytes.size > cap) throw AttachmentException("« $name » est trop volumineux (max ${cap / 1024 / 1024} Mo).")

        if (mime.startsWith("image/")) {
            val (outMime, data) = encodeImage(bytes, mime)
            return Attachment(
                name = name, mime = outMime, size = data.size.toLong(),
                payload = "data:$outMime;base64," + Base64.encodeToString(data, Base64.NO_WRAP),
                isImage = true,
            )
        }
        val isText = mime.startsWith("text/") || mime in textMimes || ext in textExt
        if (allowBinary && (!isText || bytes.size > MAX_TEXT_BYTES)) {
            if (bytes.size > MAX_UPLOAD_BYTES) {
                throw AttachmentException("« $name » est trop volumineux (${bytes.size / 1024 / 1024} Mo, max ${MAX_UPLOAD_BYTES / 1024 / 1024} Mo).")
            }
            return Attachment(name, mime, bytes.size.toLong(), "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP), isImage = false)
        }
        if (!isText) {
            throw AttachmentException(
                "« $name » ($mime) ne peut pas être envoyé : l'API Hermes n'accepte que les images " +
                    "et le contenu texte. Convertissez le fichier en texte ou en image."
            )
        }
        if (bytes.size > MAX_TEXT_BYTES) {
            throw AttachmentException("« $name » est trop volumineux (${bytes.size / 1024} Ko, max ${MAX_TEXT_BYTES / 1024} Ko).")
        }
        return Attachment(name, mime, bytes.size.toLong(), String(bytes, Charsets.UTF_8), isImage = false)
    }

    /**
     * Décodage pour l'affichage, réduit à [maxSide] px (puissance de 2) : une photo de 12 Mpx
     * occuperait ~48 Mo en mémoire décodée pour un aperçu de quelques centaines de pixels.
     */
    fun decodeForDisplay(bytes: ByteArray, maxSide: Int = 1440): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Réduit et recompresse l'image si nécessaire ; formats exotiques convertis en JPEG. */
    private fun encodeImage(bytes: ByteArray, mime: String): Pair<String, ByteArray> {
        val passthrough = mime in setOf("image/png", "image/jpeg", "image/gif", "image/webp")
        if (passthrough && bytes.size <= MAX_IMAGE_BYTES) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (maxOf(bounds.outWidth, bounds.outHeight) <= MAX_IMAGE_SIDE) return mime to bytes
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw AttachmentException("Image illisible")
        val scale = minOf(1f, MAX_IMAGE_SIDE.toFloat() / maxOf(bmp.width, bmp.height))
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        var quality = 90
        var out: ByteArray
        do {
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, bos)
            out = bos.toByteArray()
            quality -= 15
        } while (out.size > MAX_IMAGE_BYTES && quality > 20)
        return "image/jpeg" to out
    }

    /** Octets bruts d'une pièce jointe (data URL décodée ou texte UTF-8). */
    fun attachmentBytes(a: Attachment): ByteArray =
        if (a.payload.startsWith("data:")) decodeDataUrl(a.payload)?.second ?: ByteArray(0) else a.payload.toByteArray(Charsets.UTF_8)

    /** Décode une data URL (data:<mime>;base64,<données>). */
    fun decodeDataUrl(url: String): Pair<String, ByteArray>? {
        if (!url.startsWith("data:")) return null
        val comma = url.indexOf(',')
        if (comma < 0) return null
        val meta = url.substring(5, comma)
        val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
        val payload = url.substring(comma + 1)
        return try {
            mime to if (meta.endsWith(";base64")) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun extensionFor(mime: String): String =
        MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: when (mime) {
            "text/markdown" -> "md"
            else -> "bin"
        }

    /** Enregistre des octets dans Téléchargements/Hermes. Retourne l'URI créée. */
    fun saveToDownloads(context: Context, fileName: String, mime: String, data: ByteArray): Uri {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Hermes")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Création du fichier impossible")
            resolver.openOutputStream(uri)?.use { it.write(data) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Hermes").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(data)
        return Uri.fromFile(file)
    }

    /** Écrit vers un URI choisi par l'utilisateur (sélecteur « Enregistrer sous »). */
    fun writeTo(context: Context, uri: Uri, data: ByteArray) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(data) }
            ?: throw IllegalStateException("Écriture impossible")
    }

    fun share(context: Context, fileName: String, mime: String, data: ByteArray) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
        file.writeBytes(data)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Ouvre le fichier avec l'application adaptée du téléphone. */
    fun open(context: Context, fileName: String, mime: String, data: ByteArray) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_"))
        file.writeBytes(data)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val type = if (mime == "application/octet-stream") {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(fileName.substringAfterLast('.', "").lowercase()) ?: mime
        } else mime
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Ouvrir avec").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun readText(context: Context, uri: Uri): String =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
}
