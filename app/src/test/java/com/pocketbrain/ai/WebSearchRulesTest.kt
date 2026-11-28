package com.pocketbrain.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class WebSearchRulesTest {
    @Test
    fun interleavesProvidersInsteadOfReturningOnlyFirstSearchEngine() {
        val batches = listOf(
            listOf(source("bing-1", "Bing"), source("bing-2", "Bing")),
            listOf(source("ddg-1", "DuckDuckGo"), source("ddg-2", "DuckDuckGo")),
            listOf(source("wiki-1", "Wikipedia"))
        )
        assertEquals(
            listOf("bing-1", "ddg-1", "wiki-1", "bing-2", "ddg-2"),
            WebSearchRules.interleave(batches).map { it.title }
        )
    }

    @Test
    fun interleaveKeepsOrderWithinEachProvider() {
        val batches = listOf(
            listOf(source("a1", "A"), source("a2", "A")),
            listOf(source("b1", "B"))
        )
        assertEquals(listOf("a1", "b1", "a2"), WebSearchRules.interleave(batches).map { it.title })
    }


    @Test
    fun parsesSearchResultsRegardlessOfAttributeOrderAndDecodesEntities() {
        val html = """
            <a href="https://example.com/a?x=1&amp;y=2" class="result-link"><b>First &amp; best</b></a>
            <a class="ob" data-id="2" href="https://example.org/b">Second</a>
            <a class="result-link" href="javascript:alert(1)">Unsafe</a>
            <a class="navigation" href="https://example.net/">Navigation</a>
        """.trimIndent()

        val results = WebSearchRules.parseHtmlResults(html, "TestEngine", 10)

        assertEquals(listOf("First & best", "Second"), results.map { it.title })
        assertEquals("https://example.com/a?x=1&y=2", results.first().url)
        assertEquals(listOf("TestEngine", "TestEngine"), results.map { it.provider })
    }

    @Test
    fun htmlSearchParserHonorsResultLimitAndRejectsNonHttpsLinks() {
        val html = """
            <a class="result-link" href="http://insecure.example/">Insecure</a>
            <a class="result-link" href="//secure.example/path">Secure</a>
            <a class="result-title" href="https://third.example/">Third</a>
        """.trimIndent()

        val results = WebSearchRules.parseHtmlResults(html, "Mojeek", 1)

        assertEquals(1, results.size)
        assertEquals("https://secure.example/path", results.single().url)
    }

    private fun source(title: String, provider: String) =
        WebSource(title, "https://example.com/$title", "snippet", provider)
}
