package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageReaderRulesTest {
    @Test fun extractsTitleAndVisibleTextWithoutScriptNoise() {
        val html = "<html><head><title>Example &amp; Test</title></head><body><nav>Menu</nav><main><p>Hello world</p><script>secret()</script><p>Useful details</p></main></body></html>"
        assertEquals("Example & Test", WebPageReaderRules.extractTitle(html))
        val text = WebPageReaderRules.extractText(html)
        assertTrue(text.contains("Hello world"))
        assertTrue(text.contains("Useful details"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("Menu"))
    }

    @Test fun recognizesOnlyTikTokVideoUrls() {
        assertTrue(WebPageReaderRules.isTikTokUrl("https://www.tiktok.com/@creator/video/123456"))
        assertFalse(WebPageReaderRules.isTikTokUrl("https://tiktok.com.evil.example/@creator/video/123"))
        assertFalse(WebPageReaderRules.isTikTokUrl("https://www.tiktok.com/@creator"))
        assertFalse(WebPageReaderRules.isTikTokUrl("http://www.tiktok.com/@creator/video/123"))
    }

    @Test fun extractsStartpageAndEcosiaStyleResultAnchors() {
        val html = "<a class='w-gl__result-title' href='https://example.com/a'>Startpage result</a>" +
            "<a class='result-title-a' href='https://example.org/b'>Ecosia result</a>"
        val results = WebSearchRules.parseHtmlResults(html, "test", 5)
        assertEquals(2, results.size)
        assertEquals("Startpage result", results[0].title)
        assertEquals("Ecosia result", results[1].title)
    }

    @Test fun detectsExplicitWebSearchIntentAndSiteRequests() {
        assertTrue(WebSearch.shouldSearch("Найди свежие новости на TikTok"))
        assertTrue(WebSearch.shouldSearch("Проверь сайт GitHub"))
        assertTrue(WebSearch.targetQuery("Найди видео в TikTok").contains("site:tiktok.com"))
        assertTrue(WebSearch.targetQuery("Проверь developer.mozilla.org").contains("site:developer.mozilla.org"))
        assertTrue(WebSearch.targetQuery("Найди на Hugging Face").contains("site:huggingface.co"))
        assertFalse(WebSearch.shouldSearch("Сколько будет 2 + 2?"))
    }
}
