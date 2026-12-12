package com.alcabat.hermesconnector.ui

import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.alcabat.hermesconnector.util.Files

/**
 * Aperçus des images jointes : décodés une fois, hors du thread d'affichage, et gardés en
 * mémoire (8 Mo max) pour ne pas redécoder à chaque passage dans la liste.
 */
internal object Thumbs {
    sealed interface State
    data object Loading : State
    data object Failed : State
    class Ready(val image: ImageBitmap) : State

    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().byteCount
    }
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())

    fun peek(payload: String): State = cache.get(payload)?.let(::Ready) ?: if (payload in failed) Failed else Loading

    /** Décodage (à appeler hors du thread principal). */
    fun load(payload: String): State {
        cache.get(payload)?.let { return Ready(it) }
        val img = Files.decodeDataUrl(payload)?.second?.let { Files.decodeForDisplay(it, maxSide = 512)?.asImageBitmap() }
        return if (img != null) { cache.put(payload, img); Ready(img) } else { failed += payload; Failed }
    }
}
