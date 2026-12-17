package com.example.doclink

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

object MarkdownLinkExtractor {
    fun extract(file: Path): List<Link> {
        val links = mutableListOf<Link>()
        var inFence = false

        Files.readAllLines(file, StandardCharsets.UTF_8).forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trimStart()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) {
                return@forEachIndexed
            }

            extractLinks(rawLine, file, index + 1, links)
        }

        return links
    }

    private fun extractLinks(line: String, file: Path, lineNumber: Int, links: MutableList<Link>) {
        var i = 0
        while (i < line.length) {
            val open = line.indexOf('[', i)
            if (open < 0) {
                break
            }

            val textEnd = findClosingBracket(line, open)
            if (textEnd < 0) {
                i = open + 1
                continue
            }

            var j = textEnd + 1
            while (j < line.length && line[j].isWhitespace()) {
                j++
            }
            if (j >= line.length || line[j] != '(') {
                i = textEnd + 1
                continue
            }

            val parsed = parseDestination(line, j + 1)
            if (parsed == null) {
                i = textEnd + 1
                continue
            }

            val (target, closeIndex) = parsed
            links += Link(
                file = file,
                line = lineNumber,
                target = target.trim(),
                text = line.substring(open + 1, textEnd)
            )
            i = closeIndex + 1
        }
    }

    private fun findClosingBracket(line: String, open: Int): Int {
        var depth = 1
        var i = open + 1
        while (i < line.length) {
            val char = line[i]
            if (char == '\\') {
                i += 2
                continue
            }
            when (char) {
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) {
                        return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun parseDestination(line: String, start: Int): Pair<String, Int>? {
        var i = start
        while (i < line.length && line[i].isWhitespace()) {
            i++
        }
        if (i >= line.length) {
            return null
        }

        return if (line[i] == '<') {
            val end = line.indexOf('>', i + 1)
            if (end < 0) {
                null
            } else {
                val destination = line.substring(i + 1, end)
                var k = end + 1
                while (k < line.length && line[k].isWhitespace()) {
                    k++
                }
                if (k < line.length && (line[k] == '"' || line[k] == '\'' || line[k] == '(')) {
                    val next = skipTitle(line, k)
                    if (next == null) {
                        return null
                    }
                    k = next
                    while (k < line.length && line[k].isWhitespace()) {
                        k++
                    }
                }
                if (k >= line.length || line[k] != ')') {
                    null
                } else {
                    destination to k
                }
            }
        } else {
            val builder = StringBuilder()
            var depth = 0
            var k = i
            while (k < line.length) {
                val char = line[k]
                if (char == ')' && depth == 0) {
                    break
                }
                if (char.isWhitespace() && depth == 0) {
                    break
                }
                if (char == '(') {
                    depth++
                } else if (char == ')') {
                    depth--
                }
                builder.append(char)
                k++
            }

            val destination = builder.toString()
            var t = k
            while (t < line.length && line[t].isWhitespace()) {
                t++
            }
            if (t < line.length && (line[t] == '"' || line[t] == '\'' || line[t] == '(')) {
                val next = skipTitle(line, t)
                if (next == null) {
                    return null
                }
                t = next
                while (t < line.length && line[t].isWhitespace()) {
                    t++
                }
            }
            if (t >= line.length || line[t] != ')') {
                null
            } else {
                destination to t
            }
        }
    }

    private fun skipTitle(line: String, start: Int): Int? {
        var i = start
        while (i < line.length && line[i].isWhitespace()) {
            i++
        }
        if (i >= line.length) {
            return null
        }
        return when (line[i]) {
            '"' -> {
                var j = i + 1
                while (j < line.length) {
                    if (line[j] == '\\') {
                        j += 2
                        continue
                    }
                    if (line[j] == '"') {
                        break
                    }
                    j++
                }
                if (j >= line.length) null else j + 1
            }
            '\'' -> {
                var j = i + 1
                while (j < line.length) {
                    if (line[j] == '\\') {
                        j += 2
                        continue
                    }
                    if (line[j] == '\'') {
                        break
                    }
                    j++
                }
                if (j >= line.length) null else j + 1
            }
            '(' -> {
                var depth = 0
                var j = i
                while (j < line.length) {
                    when (line[j]) {
                        '(' -> depth++
                        ')' -> {
                            depth--
                            if (depth == 0) {
                                return j + 1
                            }
                        }
                    }
                    j++
                }
                null
            }
            else -> i
        }
    }
}
