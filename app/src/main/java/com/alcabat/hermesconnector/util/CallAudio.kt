package com.alcabat.hermesconnector.util

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

/**
 * Audio d'un appel vocal avec l'agent, en semi-duplex : le micro n'est ouvert que pendant
 * l'écoute, jamais pendant que la réponse est lue (l'appli ne peut donc pas retranscrire sa
 * propre voix). L'audio capté reste en mémoire le temps d'un tour puis est abandonné.
 *
 * Mode « téléphone » : son dans l'écouteur, écran coupé à l'oreille (capteur de proximité).
 * Mode « haut-parleur » : mains libres, écran allumé.
 */
class CallAudio(private val context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private val pm = context.getSystemService(PowerManager::class.java)
    private var proximity: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null
    @Volatile private var player: MediaPlayer? = null
    @Volatile var level = 0f; private set

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun begin(speaker: Boolean) {
        if (Build.VERSION.SDK_INT >= 26) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build()
                .also { runCatching { am.requestAudioFocus(it) } }
        }
        runCatching { am.mode = AudioManager.MODE_IN_COMMUNICATION }
        route(speaker)
    }

    /** Haut-parleur ou écouteur ; un casque ou une oreillette branchés restent prioritaires en mode écouteur. */
    fun route(speaker: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            val devices = runCatching { am.availableCommunicationDevices }.getOrDefault(emptyList())
            val headset = devices.firstOrNull {
                it.type in setOf(
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
                )
            }
            val wanted = if (speaker) devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            else headset ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            if (wanted != null) runCatching { am.setCommunicationDevice(wanted) } else runCatching { am.clearCommunicationDevice() }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.isSpeakerphoneOn = speaker }
        }
        // À l'oreille, l'écran s'éteint quand le téléphone est contre le visage.
        if (speaker) releaseProximity() else acquireProximity()
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireProximity() {
        if (proximity?.isHeld == true) return
        if (pm?.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) != true) return
        proximity = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "hermes:call").also { runCatching { it.acquire() } }
    }

    private fun releaseProximity() {
        proximity?.let { if (it.isHeld) runCatching { it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) } }
        proximity = null
    }

    fun end() {
        stopPlayback()
        releaseProximity()
        if (Build.VERSION.SDK_INT >= 31) runCatching { am.clearCommunicationDevice() }
        else @Suppress("DEPRECATION") runCatching { am.isSpeakerphoneOn = false }
        runCatching { am.mode = AudioManager.MODE_NORMAL }
        if (Build.VERSION.SDK_INT >= 26) focus?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        focus = null
        level = 0f
    }

    /**
     * Écoute un tour de parole : attend que l'utilisateur parle, puis s'arrête après [silenceMs]
     * de silence. Renvoie un WAV 16 kHz mono, ou null si rien d'audible n'a été dit avant
     * [idleMs] (le tour est alors simplement relancé, sans message vide).
     * [muted] coupe la prise de son sans fermer le micro.
     */
    @SuppressLint("MissingPermission")
    suspend fun listen(muted: () -> Boolean, silenceMs: Long = 1_300, idleMs: Long = 30_000, maxMs: Long = 60_000): ByteArray? =
        withContext(Dispatchers.IO) {
            val rate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) throw IllegalStateException("Micro indisponible")
            // VOICE_COMMUNICATION active l'annulation d'écho et la réduction de bruit du téléphone.
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
            if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("Micro indisponible") }
            val frame = ShortArray(rate / 50) // 20 ms
            val pcm = ByteArrayOutputStream()
            val preroll = ArrayDeque<ShortArray>() // 300 ms avant le début de la parole
            var floor = 0.01f
            var speechMs = 0L; var silence = 0L; var elapsed = 0L; var started = false
            try {
                rec.startRecording()
                while (true) {
                    ensureActive()
                    val n = rec.read(frame, 0, frame.size)
                    if (n <= 0) continue
                    elapsed += 20
                    var sum = 0.0
                    for (i in 0 until n) { val v = frame[i] / 32768.0; sum += v * v }
                    val rms = if (muted()) 0f else sqrt(sum / n).toFloat()
                    level = (rms * 8).coerceIn(0f, 1f)
                    // Bruit de fond : suit lentement le niveau quand personne ne parle.
                    val threshold = maxOf(0.012f, floor * 2.8f)
                    val loud = rms > threshold
                    if (!started) {
                        if (!loud) floor = floor * 0.95f + rms * 0.05f
                        preroll.addLast(frame.copyOf(n)); if (preroll.size > 15) preroll.removeFirst()
                        speechMs = if (loud) speechMs + 20 else 0
                        if (speechMs >= 120) { started = true; preroll.forEach { pcm.writeShorts(it) }; preroll.clear(); silence = 0 }
                        else if (elapsed >= idleMs) return@withContext null
                    } else {
                        pcm.writeShorts(frame.copyOf(n))
                        silence = if (loud) 0 else silence + 20
                        if (silence >= silenceMs || pcm.size() >= rate * 2 * (maxMs / 1000)) break
                    }
                }
            } finally {
                level = 0f
                runCatching { rec.stop() }
                rec.release()
            }
            wav(pcm.toByteArray(), rate)
        }

    private fun ByteArrayOutputStream.writeShorts(s: ShortArray) {
        val b = ByteBuffer.allocate(s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        s.forEach { b.putShort(it) }
        write(b.array())
    }

    /** Lit un clip audio (réponse synthétisée) jusqu'au bout ; l'annulation coupe la lecture. */
    suspend fun play(bytes: ByteArray) {
        val mp = MediaPlayer()
        player = mp
        try {
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { runCatching { mp.stop() } }
                try {
                    mp.setAudioAttributes(attrs)
                    mp.setDataSource(BytesSource(bytes))
                    mp.setOnCompletionListener { if (cont.isActive) cont.resume(Unit) }
                    mp.setOnErrorListener { _, what, _ ->
                        if (cont.isActive) cont.resumeWithException(IllegalStateException("Lecture impossible ($what)")); true
                    }
                    mp.setOnPreparedListener { it.start() }
                    mp.prepareAsync()
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        } finally {
            player = null
            runCatching { mp.release() }
        }
    }

    fun stopPlayback() { player?.let { runCatching { it.stop() } } }

    private class BytesSource(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val n = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }
        override fun getSize() = data.size.toLong()
        override fun close() {}
    }

    companion object {
        fun wav(pcm: ByteArray, rate: Int): ByteArray {
            val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()); b.putInt(36 + pcm.size); b.put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
            b.putInt(rate); b.putInt(rate * 2); b.putShort(2); b.putShort(16)
            b.put("data".toByteArray()); b.putInt(pcm.size); b.put(pcm)
            return b.array()
        }
    }
}
