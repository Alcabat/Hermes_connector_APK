package com.alcabat.hermesconnector.util

/**
 * Texte lu à voix haute pendant un appel : la réponse Markdown de l'agent, débarrassée de ce qui
 * ne se prononce pas (code, URL, symboles), découpée en phrases pour commencer à parler tôt.
 */
object SpeechText {
    private val codeFence = Regex("```[\\s\\S]*?(```|$)")
    private val mdLink = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val url = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s*")
    private val bullet = Regex("(?m)^\\s*(?:[-*+•]|\\d+[.)])\\s+")
    private val quote = Regex("(?m)^\\s*>\\s?")
    private val table = Regex("(?m)^\\s*\\|?\\s*:?-{3,}.*$")
    private val citation = Regex("\\[\\d+(?:[,\\s]+\\d+)*]")
    private val symbols = Regex("[*_`~|#]+")
    private val spaces = Regex("[ \\t]+")
    private val emoji = Regex("[\\p{So}\\uFE0F\\u200D]")

    /** Version prononçable d'un texte Markdown (éventuellement incomplet, en cours de rédaction). */
    fun speakable(md: String): String = md
        .replace(codeFence) { " (le code est affiché à l'écran) " }
        .replace(mdLink) { it.groupValues[1] }
        .replace(url, "")
        .replace(table, "")
        .replace(heading, "")
        .replace(bullet, "")
        .replace(quote, "")
        .replace(citation, "")
        .replace(symbols, " ")
        .replace(emoji, "")
        .replace(spaces, " ")
        .lines().joinToString("\n") { it.trim() }
        .replace(Regex("\n{2,}"), "\n")
        .trim()

    /**
     * Découpe ce qui est prêt à être dit dans [text] à partir de [from] : des phrases complètes
     * (ou des paragraphes), regroupées jusqu'à ~[minChars] caractères pour éviter un débit haché.
     * [final] = la réponse est terminée : le reste est rendu tel quel.
     * Renvoie les morceaux et la position atteinte.
     */
    fun chunks(text: String, from: Int, final: Boolean, minChars: Int = 60): Pair<List<String>, Int> {
        val out = mutableListOf<String>()
        var start = from
        var i = from
        val buf = StringBuilder()
        while (i < text.length) {
            val c = text[i]
            val end = c == '\n' || ((c == '.' || c == '!' || c == '?' || c == '…' || c == ';' || c == ':') &&
                (i + 1 >= text.length || text[i + 1].isWhitespace()) && !(c == '.' && i > 0 && text[i - 1].isDigit() && i + 1 < text.length && text[i + 1].isDigit()))
            // Une ponctuation en toute fin de texte encore en cours peut être suivie d'autre chose (« 3.5 », « ... »).
            if (end && (i + 1 < text.length || final)) {
                buf.append(text, start, i + 1)
                start = i + 1
                if (buf.trim().length >= minChars || c == '\n' && buf.isNotBlank()) {
                    buf.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
                    buf.clear()
                }
            }
            i++
        }
        if (final) {
            buf.append(text, start, text.length); start = text.length
            buf.toString().trim().takeIf { it.isNotEmpty() }?.let(out::add)
        } else if (buf.isNotEmpty()) {
            // Phrases trop courtes : on attend la suite plutôt que de les dire seules.
            start -= buf.length
        }
        return out to start
    }

    /**
     * Garde anti-écho (portage de speech/voice_mode_transcript.is_tts_echo) : une transcription
     * qui ressemble à ce que l'appli vient de dire est sa propre voix captée, pas l'utilisateur.
     */
    fun isEcho(transcript: String, spoken: String, threshold: Double = 0.6): Boolean {
        val t = norm(transcript)
        val s = norm(spoken)
        if (t.length < 10 || s.isEmpty()) return false
        if (s.contains(t)) return true
        val w = t.length
        if (s.length <= w) return ratio(t, s) >= threshold
        var best = 0.0
        var k = 0
        val step = maxOf(1, w / 4)
        while (k + w <= s.length) { best = maxOf(best, ratio(t, s.substring(k, k + w))); k += step }
        best = maxOf(best, ratio(t, s.takeLast(w)))
        return best >= threshold
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ").trim()

    /** Similarité 2·M/T à la manière de difflib (plus longues sous-chaînes communes, récursif). */
    private fun ratio(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        fun matches(alo: Int, ahi: Int, blo: Int, bhi: Int): Int {
            if (alo >= ahi || blo >= bhi) return 0
            var bi = alo; var bj = blo; var size = 0
            val len = IntArray(bhi - blo + 1)
            for (i in alo until ahi) {
                var prev = 0
                for (j in blo until bhi) {
                    val cur = len[j - blo + 1]
                    len[j - blo + 1] = if (a[i] == b[j]) prev + 1 else 0
                    if (len[j - blo + 1] > size) { size = len[j - blo + 1]; bi = i - size + 1; bj = j - size + 1 }
                    prev = cur
                }
            }
            if (size == 0) return 0
            return size + matches(alo, bi, blo, bj) + matches(bi + size, ahi, bj + size, bhi)
        }
        return 2.0 * matches(0, a.length, 0, b.length) / (a.length + b.length)
    }
}
