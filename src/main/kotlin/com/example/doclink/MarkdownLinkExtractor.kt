package com.example.doclink

import java.nio.file.Files
import java.nio.file.Path

object MarkdownLinkExtractor {
    private val linkRegex = Regex("""\[([^\]]*)\]\(([^)\s]+)(?:\s+"[^"]*")?\)""")

    fun extract(file: Path): List<Link> {
        val links = mutableListOf<Link>()
        var inFence = false

        Files.readAllLines(file).forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) {
                return@forEachIndexed
            }

            linkRegex.findAll(rawLine).forEach { match ->
                links += Link(
                    file = file,
                    line = index + 1,
                    target = match.groupValues[2].trim(),
                    text = match.groupValues[1]
                )
            }
        }

        return links
    }
}
