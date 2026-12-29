package com.example.doclink

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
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

    @Test
    fun ignoresInlineCodeSpans() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "# Title\n[real](missing.md)\n`[ignored](ignored.md)`\n``code with [also-ignored](also-missing.md)``\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("missing.md", links[0].target)
    }

    @Test
    fun extractsReferenceLinks() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "[first][ref]\n[collapsed][]\n[shortcut]\n\n[ref]: missing.md\n[collapsed]: also-missing.md\n[shortcut]: third-missing.md\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(3, links.size)
        assertEquals("missing.md", links[0].target)
        assertEquals(1, links[0].line)
        assertEquals("also-missing.md", links[1].target)
        assertEquals(2, links[1].line)
        assertEquals("third-missing.md", links[2].target)
        assertEquals(3, links[2].line)
    }

    @Test
    fun usesFirstMatchingReferenceDefinition() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "[link][ref]\n\n[ref]: first.md\n[ref]: second.md\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("first.md", links[0].target)
    }

    @Test
    fun ignoresLinksInMismatchedFencedBlocks() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "~~~\n[ignored](ignored.md)\n```\n[still-ignored](still-missing.md)\n~~~\n[real](missing.md)\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("missing.md", links[0].target)
    }

    @Test
    fun extractsAutolinks() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "See <https://example.com/x> and <person@example.com>.\n<br>\n[real](missing.md)\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(3, links.size)
        assertEquals("https://example.com/x", links[0].target)
        assertEquals("mailto:person@example.com", links[1].target)
        assertEquals("missing.md", links[2].target)
    }

    @Test
    fun extractsReferenceLinksWithWhitespaceBeforeLabel() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "[first] [ref]\n\n[ref]: missing.md\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("missing.md", links[0].target)
        assertEquals(1, links[0].line)
    }

    @Test
    fun ignoresEscapedLinkSyntax() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "\\[not a link](missing.md)\n[real](other.md)\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("other.md", links[0].target)
        assertEquals(2, links[0].line)
    }

    @Test
    fun ignoresLinksInThreeSpaceIndentedFencedBlocks() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "   ```\n[ignored](ignored.md)\n   ```\n[real](missing.md)\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("missing.md", links[0].target)
    }

    @Test
    fun resolvesReferenceDefinitionsIndentedByThreeSpaces() {
        val file = directory.resolve("doc.md")
        Files.writeString(
            file,
            "[link][ref]\n\n   [ref]: missing.md\n"
        )

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("missing.md", links[0].target)
    }

    @Test
    fun preservesBackslashesBeforeNonPunctuationInDestinations() {
        val file = directory.resolve("doc.md")
        Files.writeString(file, "[x](a\\b.md)\n")

        val links = MarkdownLinkExtractor.extract(file)

        assertEquals(1, links.size)
        assertEquals("a\\b.md", links[0].target)
    }
}
