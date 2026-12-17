package com.example.doclink

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class LinkValidatorTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun validatesLocalLinks() {
        val markdown = directory.resolve("readme.md")
        Files.writeString(markdown, "")
        val existing = directory.resolve("ok.txt")
        Files.writeString(existing, "content")

        assertTrue(LinkValidator.validate(Link(markdown, 1, "ok.txt"), false, 1000).ok)
        assertFalse(LinkValidator.validate(Link(markdown, 2, "missing.txt"), false, 1000).ok)
    }

    @Test
    fun allowsAnchorsAndMailtoLinks() {
        val markdown = directory.resolve("readme.md")
        Files.writeString(markdown, "")

        assertTrue(LinkValidator.validate(Link(markdown, 1, "#section"), false, 1000).ok)
        assertTrue(LinkValidator.validate(Link(markdown, 1, "mailto:person@example.com"), false, 1000).ok)
    }

    @Test
    fun skipsHttpChecksInOfflineMode() {
        val markdown = directory.resolve("readme.md")
        Files.writeString(markdown, "")

        val result = LinkValidator.validate(Link(markdown, 1, "https://example.com"), true, 1000)

        assertTrue(result.ok)
        assertTrue(result.message?.contains("offline") == true)
    }

    @Test
    fun decodesPercentEncodedAndPlusPaths() {
        val markdown = directory.resolve("readme.md")
        Files.writeString(markdown, "")
        Files.writeString(directory.resolve("my file.txt"), "content")
        Files.writeString(directory.resolve("a+b.txt"), "content")

        assertTrue(LinkValidator.validate(Link(markdown, 1, "my%20file.txt"), false, 1000).ok)
        assertTrue(LinkValidator.validate(Link(markdown, 2, "a+b.txt"), false, 1000).ok)
    }
}
