package com.example.doclink

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class MarkdownLinkExtractorTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun extractsInlineLinks() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "# Title\nSee [one](one.md) and [two](https://example.com/x \"title\").\n```\n[ignored](ignored.md)\n```\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(2, links.size)
        assertEquals("one.md", links[0].target)
        assertEquals(2, links[0].line)
        assertEquals("https://example.com/x", links[1].target)
    }

    @Test
    fun extractsLinksWithBalancedParentheses() {
        val file = directory.resolve("doc.md")
        Files.writeString(file, "[x](https://example.com/a_(b))\n")

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("https://example.com/a_(b)", links[0].target)
    }

    @Test
    fun extractsAngleBracketDestinations() {
        val file = directory.resolve("doc.md")
        Files.writeString(file, "[x](<a b>)\n")

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("a b", links[0].target)
    }
}
