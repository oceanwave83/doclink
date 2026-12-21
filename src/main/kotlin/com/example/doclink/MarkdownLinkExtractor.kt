package com.example.doclink

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

object MarkdownLinkExtractor {
    fun extract(file: Path): List<Link> {
        val lines = Files.readAllLines(file, StandardCharsets.UTF_8)
        val definitions = collectDefinitions(lines)
        val result = mutableListOf<Link>()

        var inFence = false
        var fenceChar: Char? = null
        var fenceLen = 0

        for ((index, line) in lines.withIndex()) {
            val fence = parseFence(line)
            if (fence != null) {
                if (!inFence) {
                    inFence = true
                    fenceChar = fence.first
                    fenceLen = fence.second
                    continue
                }
                if (fence.first == fenceChar &&
                    fence.second >= fenceLen &&
                    fence.third.isEmpty()
                ) {
                    inFence = false
                    fenceChar = null
                    fenceLen = 0
                    continue
                }
            }
            if (inFence) continue
            result += extractLine(file, index + 1, line, definitions)
        }

        return result
    }

    private fun collectDefinitions(lines: List<String>): Map<String, String> {
        val definitions = linkedMapOf<String, String>()

        var inFence = false
        var fenceChar: Char? = null
        var fenceLen = 0

        for (line in lines) {
            val fence = parseFence(line)
            if (fence != null) {
                if (!inFence) {
                    inFence = true
                    fenceChar = fence.first
                    fenceLen = fence.second
                    continue
                }
                if (fence.first == fenceChar &&
                    fence.second >= fenceLen &&
                    fence.third.isEmpty()
                ) {
                    inFence = false
                    fenceChar = null
                    fenceLen = 0
                    continue
                }
            }
            if (inFence) continue

            val match = Regex("^ {0,3}\\[([^\\]]+)\\]:[ \\t]*(.*)$").find(line) ?: continue
            val label = normalizeLabel(match.groupValues[1])
            if (label in definitions) continue

            val destination = parseDefinitionDestination(match.groupValues[2].trim())
            if (destination != null) {
                definitions[label] = destination
            }
        }

        return definitions
    }

    private fun parseDefinitionDestination(rest: String): String? {
        if (rest.isEmpty()) return null
        return if (rest.startsWith("<")) {
            val end = rest.indexOf('>')
            if (end > 0) rest.substring(1, end) else null
        } else {
            val whitespace = rest.indexOfFirst { it.isWhitespace() }
            val destination = if (whitespace >= 0) rest.substring(0, whitespace) else rest
            destination.trim().ifEmpty { null }
        }
    }

    private fun extractLine(
        file: Path,
        lineNumber: Int,
        line: String,
        definitions: Map<String, String>
    ): List<Link> {
        val result = mutableListOf<Link>()
        var i = 0
        val n = line.length

        while (i < n) {
            when {
                line[i] == '`' -> {
                    val end = skipCodeSpan(line, i)
                    i = end ?: (i + 1)
                }
                line[i] == '[' -> {
                    val parsed = parseLinkAt(line, i, file, lineNumber, definitions)
                    if (parsed != null) {
                        result += parsed.link
                        i = parsed.nextIndex
                    } else {
                        i++
                    }
                }
                line[i] == '<' -> {
                    val parsed = parseAutolinkAt(line, i, file, lineNumber)
                    if (parsed != null) {
                        result += parsed.link
                        i = parsed.nextIndex
                    } else {
                        i++
                    }
                }
                else -> i++
            }
        }

        return result
    }

    private fun skipCodeSpan(line: String, start: Int): Int? {
        val count = line.substring(start).takeWhile { it == '`' }.length
        var i = start + count
        while (i < line.length) {
            if (line[i] == '`') {
                val run = line.substring(i).takeWhile { it == '`' }.length
                if (run == count) return i + count
                i += run
            } else {
                i++
            }
        }
        return null
    }

    private fun parseLinkAt(
        line: String,
        start: Int,
        file: Path,
        lineNumber: Int,
        definitions: Map<String, String>
    ): ParsedLink? {
        val n = line.length
        var i = start + 1
        val textStart = i
        var depth = 0

        while (i < n) {
            val c = line[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '[') {
                depth++
            } else if (c == ']') {
                if (depth == 0) break
                depth--
            }
            i++
        }
        if (i >= n) return null

        val text = line.substring(textStart, i)
        val bracketClose = i
        var after = bracketClose + 1

        if (after < n && line[after] == '(') {
            var cursor = after + 1
            while (cursor < n && line[cursor].isWhitespace()) cursor++

            if (cursor < n && line[cursor] == '<') {
                cursor++
                val contentStart = cursor
                while (cursor < n && line[cursor] != '>') cursor++
                if (cursor >= n) return null
                val target = line.substring(contentStart, cursor)
                cursor++
                while (cursor < n && line[cursor].isWhitespace()) cursor++
                if (cursor >= n || line[cursor] != ')') return null
                return ParsedLink(Link(file, lineNumber, target, text), cursor + 1)
            }

            var parenDepth = 0
            var destEnd = -1
            var q = cursor
            while (q < n) {
                val c = line[q]
                if (c == '\\') {
                    q += 2
                    continue
                }
                if (c == '(') {
                    parenDepth++
                } else if (c == ')') {
                    if (parenDepth == 0) {
                        destEnd = q
                        break
                    }
                    parenDepth--
                }
                q++
            }
            if (destEnd < 0) return null

            val rawDestination = line.substring(cursor, destEnd).trim()
            val whitespace = rawDestination.indexOfFirst { it.isWhitespace() }
            val target = if (whitespace >= 0) {
                rawDestination.substring(0, whitespace)
            } else {
                rawDestination
            }

            return ParsedLink(Link(file, lineNumber, target, text), destEnd + 1)
        }

        val refBracket = skipWhitespace(line, after)
        if (refBracket < n && line[refBracket] == '[') {
            var j = refBracket + 1
            val labelStart = j
            while (j < n && line[j] != ']') j++
            if (j >= n) return null

            val labelRaw = line.substring(labelStart, j)
            val label = normalizeLabel(
                if (labelRaw.trim().isEmpty()) text else labelRaw
            )
            val target = definitions[label] ?: return null
            return ParsedLink(Link(file, lineNumber, target, text), j + 1)
        }

        val label = normalizeLabel(text)
        val target = definitions[label] ?: return null
        return ParsedLink(Link(file, lineNumber, target, text), bracketClose + 1)
    }

    private fun parseAutolinkAt(
        line: String,
        start: Int,
        file: Path,
        lineNumber: Int
    ): ParsedLink? {
        val n = line.length
        if (start >= n || line[start] != '<') return null

        var i = start + 1
        val contentStart = i
        while (i < n && line[i] != '>' && !line[i].isWhitespace()) i++
        if (i >= n || line[i] != '>') return null

        val content = line.substring(contentStart, i)
        if (content.isEmpty() || content.contains('<')) return null

        val target = if (content.contains('@')) {
            val atIndex = content.indexOf('@')
            if (content.contains(':') || atIndex <= 0 || atIndex == content.length - 1) {
                val colon = content.indexOf(':')
                if (colon <= 0) return null
                val scheme = content.substring(0, colon)
                if (!scheme.matches(Regex("[A-Za-z][A-Za-z0-9+.-]*"))) return null
                content
            } else {
                "mailto:$content"
            }
        } else {
            val colon = content.indexOf(':')
            if (colon <= 0) return null
            val scheme = content.substring(0, colon)
            if (!scheme.matches(Regex("[A-Za-z][A-Za-z0-9+.-]*"))) return null
            content
        }

        return ParsedLink(Link(file, lineNumber, target, content), i + 1)
    }

    private fun skipWhitespace(line: String, start: Int): Int {
        var i = start
        while (i < line.length && line[i].isWhitespace()) i++
        return i
    }

    private fun normalizeLabel(label: String): String {
        return label.trim().replace(Regex("\\s+"), " ").lowercase()
    }

    private data class ParsedLink(val link: Link, val nextIndex: Int)

    private fun parseFence(line: String): Triple<Char, Int, String>? {
        var indent = 0
        while (indent < 3 && indent < line.length && line[indent] == ' ') indent++
        if (indent >= line.length) return null

        val marker = line[indent]
        if (marker != '`' && marker != '~') return null

        var length = 0
        while (indent + length < line.length && line[indent + length] == marker) length++
        if (length < 3) return null

        val info = line.substring(indent + length).trim()
        return Triple(marker, length, info)
    }
}
