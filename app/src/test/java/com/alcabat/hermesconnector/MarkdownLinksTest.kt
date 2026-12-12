package com.alcabat.hermesconnector

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import com.alcabat.hermesconnector.ui.linkify
import com.alcabat.hermesconnector.ui.markdownToAnnotated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MarkdownLinksTest {
    private fun urls(s: androidx.compose.ui.text.AnnotatedString) =
        s.getLinkAnnotations(0, s.length).map { (it.item as LinkAnnotation.Url).url }

    @Test fun markdownLinkShowsLabelAndOpensUrl() {
        val a = markdownToAnnotated("Liens : [14] *[Michaud N168 – 93,75 €](https://exemple.fr/p-1.html)* · fin", Color.Gray)
        assertEquals(listOf("https://exemple.fr/p-1.html"), urls(a))
        assertFalse(a.text.contains("https://"))
        assertEquals("Liens : [14] Michaud N168 – 93,75 € · fin", a.text)
    }

    @Test fun bareUrlsAreClickableWithoutTrailingPunctuation() {
        val a = markdownToAnnotated("Voir https://a.fr/x_(y). Puis (https://b.fr/notice.pdf), et **https://c.fr**", Color.Gray)
        assertEquals(listOf("https://a.fr/x_(y)", "https://b.fr/notice.pdf"), urls(a).take(2))
    }

    @Test fun onlyWebSchemesBecomeLinks() {
        val a = markdownToAnnotated("[clic](javascript:alert(1)) et [f](file:///etc/passwd)", Color.Gray)
        assertEquals(emptyList<String>(), urls(a))
        assertEquals(listOf("http://192.168.1.50:9119/"), urls(linkify("ouvre http://192.168.1.50:9119/ stp", Color.Gray)))
    }
}
