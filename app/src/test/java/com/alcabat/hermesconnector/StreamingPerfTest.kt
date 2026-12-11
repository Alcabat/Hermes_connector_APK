package com.alcabat.hermesconnector

import androidx.compose.ui.graphics.Color
import com.alcabat.hermesconnector.ui.markdownToAnnotated
import com.alcabat.hermesconnector.ui.parseBlocks
import com.alcabat.hermesconnector.ui.Block
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Mesure (pas une assertion) du coût de rendu d'une réponse streamée : à chaque rafraîchissement,
 * l'écran re-découpe le texte complet et reconstruit le Markdown. Lancer avec PERF=1.
 */
class StreamingPerfTest {
    private val reply = buildString {
        repeat(12) { i ->
            append("## Étape $i\n\nJ'ai vérifié **le conteneur** `hermes-$i` et le fichier /home/u/out/rapport-$i.md.\n")
            append("- point *important* numéro $i\n- voir [la doc](https://exemple.fr/$i)\n\n")
            append("```bash\npodman restart hermes-$i\nsystemctl --user status hermes@$i\n```\n\n")
            append("Résultat : tout est OK, aucune erreur dans les journaux de la nuit dernière. ".repeat(3)).append("\n\n")
        }
    }

    private fun render(text: String): Int {
        var n = 0
        for (b in parseBlocks(text)) if (b is Block.Text) n += markdownToAnnotated(b.text, Color.Gray).length
        return n
    }

    private fun simulate(chunk: Int, renderEvery: Int): Pair<Int, Long> {
        val t0 = System.nanoTime()
        var renders = 0
        var i = 0
        var sinceRender = 0
        while (i < reply.length) {
            i = minOf(reply.length, i + chunk)
            sinceRender++
            if (sinceRender >= renderEvery || i == reply.length) { render(reply.substring(0, i)); renders++; sinceRender = 0 }
        }
        return renders to (System.nanoTime() - t0) / 1_000_000
    }

    @Test fun streamingCost() {
        assumeTrue(System.getenv("PERF") != null)
        repeat(3) { simulate(4, 1) } // chauffe JIT
        val (r1, ms1) = simulate(chunk = 4, renderEvery = 1)
        // ~80 fragments/s regroupés toutes les 50 ms ≈ 1 rendu pour 4 fragments
        val (r2, ms2) = simulate(chunk = 4, renderEvery = 4)
        val one = System.nanoTime().let { t -> repeat(20) { render(reply) }; (System.nanoTime() - t) / 20_000 }
        println("PERF reply=${reply.length} chars ; rendu complet = ${one} µs")
        println("PERF à chaque fragment : $r1 rendus, $ms1 ms")
        println("PERF regroupé 50 ms    : $r2 rendus, $ms2 ms")
    }
}
