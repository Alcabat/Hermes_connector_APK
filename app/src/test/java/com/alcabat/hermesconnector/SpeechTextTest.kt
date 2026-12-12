package com.alcabat.hermesconnector

import com.alcabat.hermesconnector.util.CallAudio
import com.alcabat.hermesconnector.util.SpeechText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextTest {
    @Test fun speakableDropsWhatCannotBeSaid() {
        val md = "## Mon choix\n**N168** si tes gaines sont en Ø32/40 [10].\n- Voir [la notice](https://ex.fr/n.pdf) ou https://ex.fr/x\n```bash\nrm -rf /\n```\n⚠️ Fini 📬"
        val s = SpeechText.speakable(md)
        assertFalse(s, s.contains("http") || s.contains("*") || s.contains("#") || s.contains("rm -rf") || s.contains("[10]"))
        assertTrue(s, s.contains("Mon choix") && s.contains("N168 si tes gaines") && s.contains("Voir la notice"))
        assertTrue(s, s.contains("le code est affiché à l'écran"))
        assertTrue(s, s.endsWith("Fini"))
    }

    @Test fun chunksWaitForCompleteSentencesWhileStreaming() {
        val partial = "Bonjour, je regarde ça pour toi tout de suite. Le coffret S20 est plus gr"
        val (a, pos) = SpeechText.chunks(partial, 0, final = false, minChars = 20)
        assertEquals(listOf("Bonjour, je regarde ça pour toi tout de suite."), a)
        val full = partial + "and. Voilà."
        val (b, end) = SpeechText.chunks(full, pos, final = true, minChars = 20)
        assertEquals(listOf("Le coffret S20 est plus grand.", "Voilà."), b)
        assertEquals(full.length, end)
        // Un nombre décimal ne coupe pas la phrase.
        val (c, _) = SpeechText.chunks("Il coûte 93.75 euros ce matin. Ok", 0, final = false, minChars = 5)
        assertEquals(listOf("Il coûte 93.75 euros ce matin."), c)
    }

    @Test fun echoGuard() {
        val said = "Le coffret Michaud N168 coûte environ quatre-vingt-treize euros, la notice ne documente que le diamètre trente-deux."
        assertTrue(SpeechText.isEcho("la notice ne documente que le diamètre", said))
        assertTrue(SpeechText.isEcho("le coffret michaud n168 coute environ", said))
        assertFalse(SpeechText.isEcho("Et pour une gaine de soixante-trois ?", said))
        assertFalse(SpeechText.isEcho("oui", said))
    }

    @Test fun wavHeader() {
        val w = CallAudio.wav(ByteArray(3200), 16_000)
        assertEquals(44 + 3200, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals("WAVE", String(w, 8, 4)); assertEquals("data", String(w, 36, 4))
    }
}
