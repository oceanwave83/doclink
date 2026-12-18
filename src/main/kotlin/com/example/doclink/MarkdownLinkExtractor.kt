package com.example.doclink

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

object MarkdownLinkExtractor {
    fun extract(file: Path): List<Link> {
        val lines = Files.readAllLines(file, StandardCharsets.UTF_8)
        val definitions = mutableMapOf<String, String>()
        var inFence = false

        for (rawLine in lines) {
            val trimmed = rawLine.trimStart()
            if (isFence(trimmed)) {
                inFence = !inFence
                continue
            }
            if (inFence) {
                continue
            }
            parseDefinition(rawLine, definitions)
        }

        val links = mutableListOf<Link>()
        inFence = false

        lines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trimStart()
            if (isFence(trimmed)) {
                inFence = !inFence
                return@forEachIndexed
            }
            if (inFence) {
                return@forEachIndexed
            }

            val sanitized = blankInlineCode(rawLine)
            extractLinks(sanitized, rawLine, file, index + 1, links, definitions)
        }

        return links
    }

    private fun isFence(trimmed: String): Boolean {
        return trimmed.startsWith("```") || trimmed.startsWith("~~~")
    }

    private fun parseDefinition(line: String, definitions: MutableMap<String, String>) {
        val trimmed = line.trimStart()
        val indent = line.length - trimmed.length
        if (indent > 3 || !trimmed.startsWith("[")) {
            return
        }

        val close = findClosingBracket(trimmed, 0)
        if (close < 0) {
            return
        }

        val afterBracket = trimmed.substring(close + 1).trimStart()
        if (!afterBracket.startsWith(":")) {
            return
        }

        val rest = afterBracket.substring(1).trimStart()
        val label = normalizeLabel(trimmed.substring(1, close))
        if (label.isEmpty()) {
            return
        }

        val target = parseDefinitionDestination(rest) ?: return
        if (target.isBlank()) {
            return
        }
        definitions[label] = target.trim()
    }

    private fun parseDefinitionDestination(input: String): String? {
        var i = 0
        while (i < input.length && input[i].isWhitespace()) {
            i++
        }
        if (i >= input.length) {
            return null
        }

        return if (input[i] == '<') {
            val end = input.indexOf('>', i + 1)
            if (end < 0) null else input.substring(i + 1, end)
        } else {
            val builder = StringBuilder()
            var k = i
            while (k < input.length && !input[k].isWhitespace()) {
                builder.append(input[k])
                k++
            }
            if (builder.isEmpty()) null else builder.toString()
        }
    }

    private fun blankInlineCode(line: String): String {
        val chars = line.toCharArray()
        var i = 0
        val length = chars.size

        while (i < length) {
            if (chars[i] != '`') {
                i++
                continue
            }

            val openStart = i
            var openCount = 0
            while (i < length && chars[i] == '`') {
                openCount++
                i++
            }

            var j = i
            var closed = false
            while (j < length) {
                if (chars[j] == '`') {
                    var closeCount = 0
                    while (j + closeCount < length && chars[j + closeCount] == '`') {
                        closeCount++
                    }
                    if (closeCount == openCount) {
                        for (t in openStart until j + closeCount) {
                            chars[t] = ' '
                        }
                        i = j + closeCount
                        closed = true
                        break
                    }
                    j += if (closeCount > 0) closeCount else 1
                } else {
                    j++
                }
            }

            if (!closed) {
                i = openStart + 1
            }
        }

        return String(chars)
    }

    private fun extractLinks(
        line: String,
        originalLine: String,
        file: Path,
        lineNumber: Int,
        links: MutableList<Link>,
        definitions: Map<String, String>
    ) {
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

            if (j < line.length && line[j] == '(') {
                val parsed = parseDestination(line, j + 1)
                if (parsed != null) {
                    val (target, closeIndex) = parsed
                    links += Link(
                        file = file,
                        line = lineNumber,
                        target = target.trim(),
                        text = originalLine.substring(open + 1, textEnd)
                    )
                    i = closeIndex + 1
                    continue
                }
                i = textEnd + 1
                continue
            }

            if (j < line.length && line[j] == '[') {
                val labelOpen = j
                val labelClose = findClosingBracket(line, labelOpen)
                if (labelClose >= 0) {
                    val rawLabel = line.substring(labelOpen + 1, labelClose)
                    val label = if (rawLabel.trim().isEmpty()) {
                        line.substring(open + 1, textEnd)
                    } else {
                        rawLabel
                    }
                    val target = definitions[normalizeLabel(label)]
                    if (target != null) {
                        links += Link(
                            file = file,
                            line = lineNumber,
                            target = target.trim(),
                            text = originalLine.substring(open + 1, textEnd)
                        )
                    }
                    i = labelClose + 1
                    continue
                }
                i = textEnd + 1
                continue
            }

            if (j < line.length && line[j] == ']') {
                i = textEnd + 1
                continue
            }

            val shortcutLabel = normalizeLabel(line.substring(open + 1, textEnd))
            val shortcutTarget = definitions[shortcutLabel]
            if (shortcutTarget != null) {
                links += Link(
                    file = file,
                    line = lineNumber,
                    target = shortcutTarget.trim(),
                    text = originalLine.substring(open + 1, textEnd)
                )
                i = textEnd + 1
                continue
            }

            i = textEnd + 1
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

    private fun normalizeLabel(label: String): String {
        return label.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    }
}
