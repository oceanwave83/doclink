package com.example.doclink

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

object MarkdownLinkExtractor {
    fun extract(file: Path): List<Link> {
        val lines = Files.readAllLines(file, StandardCharsets.UTF_8)
        val (definitions, definitionLines) = collectDefinitions(lines)
        val result = mutableListOf<Link>()

        var inFence = false
        var fenceChar: Char? = null
        var fenceLen = 0

        for ((index, line) in lines.withIndex()) {
            if (index in definitionLines) continue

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

    private fun collectDefinitions(lines: List<String>): Pair<Map<String, String>, Set<Int>> {
        val definitions = linkedMapOf<String, String>()
        val consumed = mutableSetOf<Int>()

        var inFence = false
        var fenceChar: Char? = null
        var fenceLen = 0

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = parseFence(line)
            if (fence != null) {
                if (!inFence) {
                    inFence = true
                    fenceChar = fence.first
                    fenceLen = fence.second
                } else if (fence.first == fenceChar &&
                    fence.second >= fenceLen &&
                    fence.third.isEmpty()
                ) {
                    inFence = false
                    fenceChar = null
                    fenceLen = 0
                }
                i++
                continue
            }
            if (inFence) {
                i++
                continue
            }

            val header = parseDefinitionHeader(line)
            if (header == null) {
                i++
                continue
            }

            val label = header.first
            val consumedLines = mutableListOf(i)
            var rest = header.second
            var lastConsumed = i
            var titleConsumedIndex: Int? = null

            if (rest.trim().isEmpty()) {
                val nextIndex = i + 1
                if (nextIndex < lines.size) {
                    val nextLine = lines[nextIndex]
                    if (parseFence(nextLine) == null &&
                        nextLine.trim().isNotEmpty() &&
                        !isTitleStart(nextLine)
                    ) {
                        rest = nextLine.trim()
                        consumedLines += nextIndex
                        lastConsumed = nextIndex

                        val titleIndex = nextIndex + 1
                        if (titleIndex < lines.size &&
                            parseFence(lines[titleIndex]) == null &&
                            isTitleStart(lines[titleIndex]) &&
                            !hasTitleOnSameLine(rest)
                        ) {
                            consumedLines += titleIndex
                            lastConsumed = titleIndex
                            titleConsumedIndex = titleIndex
                        }
                    }
                }
            } else {
                val titleIndex = i + 1
                if (titleIndex < lines.size &&
                    parseFence(lines[titleIndex]) == null &&
                    isTitleStart(lines[titleIndex]) &&
                    !hasTitleOnSameLine(rest.trim())
                ) {
                    consumedLines += titleIndex
                    lastConsumed = titleIndex
                    titleConsumedIndex = titleIndex
                }
            }

            val destination = parseDefinitionDestination(rest.trim())
            val validDefinition = destination != null && if (titleConsumedIndex == null) {
                isValidDefinitionRest(rest.trim())
            } else {
                hasOnlyDestination(rest.trim()) && isValidTitleLine(lines[titleConsumedIndex!!])
            }

            if (validDefinition && label !in definitions) {
                definitions[label] = destination
            }

            if (validDefinition) {
                consumed += consumedLines
                i = lastConsumed + 1
            } else {
                i++
            }
        }

        return definitions to consumed
    }

    private fun parseDefinitionHeader(line: String): Pair<String, String>? {
        var indent = 0
        while (indent < 3 && indent < line.length && line[indent] == ' ') indent++
        if (indent >= line.length || line[indent] != '[') return null

        var i = indent + 1
        val labelStart = i
        var depth = 0
        val n = line.length

        while (i < n) {
            val c = line[i]
            if (c == '\\') {
                i = minOf(i + 2, n)
                continue
            }
            if (c == '`') {
                val codeEnd = skipCodeSpan(line, i)
                if (codeEnd != null) {
                    i = codeEnd
                    continue
                }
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

        val labelRaw = line.substring(labelStart, i)
        val label = normalizeLabel(labelRaw)
        if (label.isEmpty()) return null

        i++ // Skip the closing bracket.
        if (i >= n || line[i] != ':') return null
        i++
        while (i < n && (line[i] == ' ' || line[i] == '\t')) i++

        return label to line.substring(i)
    }

    private fun hasTitleOnSameLine(rest: String): Boolean {
        val trimmed = rest.trim()
        if (trimmed.isEmpty()) return false
        return trimmed.substring(destinationEndIndex(trimmed)).trim().isNotEmpty()
    }

    private fun destinationEndIndex(rest: String): Int {
        val trimmed = rest.trim()
        if (trimmed.startsWith("<")) {
            val end = trimmed.indexOf('>')
            return if (end > 0) end + 1 else trimmed.length
        }
        val whitespace = trimmed.indexOfFirst { it.isWhitespace() }
        return if (whitespace >= 0) whitespace else trimmed.length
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

    private fun isValidDefinitionRest(rest: String): Boolean {
        val trimmed = rest.trim()
        if (trimmed.isEmpty()) return false
        val destination = parseDefinitionDestination(trimmed) ?: return false
        val end = destinationEndIndex(trimmed)
        val afterDestination = trimmed.substring(end)
        val remainder = afterDestination.trim()
        return remainder.isEmpty() ||
            (afterDestination.trimStart() != afterDestination &&
                skipTitle(remainder, 0) == remainder.length)
    }

    private fun hasOnlyDestination(rest: String): Boolean {
        val trimmed = rest.trim()
        if (trimmed.isEmpty()) return false
        val destination = parseDefinitionDestination(trimmed) ?: return false
        val end = destinationEndIndex(trimmed)
        return trimmed.substring(end).trim().isEmpty()
    }

    private fun isValidTitleLine(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.isNotEmpty() && skipTitle(trimmed, 0) == trimmed.length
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
                line[i] == '\\' -> {
                    i = minOf(i + 2, n)
                }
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
            if (c == '`') {
                val codeEnd = skipCodeSpan(line, i)
                if (codeEnd != null) {
                    i = codeEnd
                    continue
                }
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
                val whitespaceStart = cursor
                while (cursor < n && line[cursor].isWhitespace()) cursor++
                val titleSeparated = cursor > whitespaceStart
                if (cursor < n && line[cursor] == ')') {
                    return ParsedLink(Link(file, lineNumber, target, text), cursor + 1)
                }
                if (!titleSeparated) return null
                val titleEnd = skipTitle(line, cursor) ?: return null
                cursor = titleEnd
                while (cursor < n && line[cursor].isWhitespace()) cursor++
                if (cursor >= n || line[cursor] != ')') return null
                return ParsedLink(Link(file, lineNumber, target, text), cursor + 1)
            }

            var parenDepth = 0
            var q = cursor
            while (q < n) {
                val c = line[q]
                if (c == '\\') {
                    q += 2
                    continue
                }
                if (c.isWhitespace()) break
                if (c == '(') {
                    parenDepth++
                } else if (c == ')') {
                    if (parenDepth == 0) break
                    parenDepth--
                }
                q++
            }

            val rawDestination = line.substring(cursor, q).trim()
            val whitespaceStart = q
            while (q < n && line[q].isWhitespace()) q++
            val titleSeparated = q > whitespaceStart

            if (q < n && line[q] == ')') {
                return ParsedLink(Link(file, lineNumber, rawDestination, text), q + 1)
            }

            if (!titleSeparated) return null
            val titleEnd = skipTitle(line, q) ?: return null
            q = titleEnd
            while (q < n && line[q].isWhitespace()) q++
            if (q >= n || line[q] != ')') return null

            return ParsedLink(Link(file, lineNumber, rawDestination, text), q + 1)
        }

        val refBracket = skipWhitespace(line, after)
        if (refBracket < n && line[refBracket] == '[') {
            var j = refBracket + 1
            val labelStart = j
            var depth = 0
            while (j < n) {
                if (line[j] == '\\') {
                    j += 2
                    continue
                }
                if (line[j] == '`') {
                    val codeEnd = skipCodeSpan(line, j)
                    if (codeEnd != null) {
                        j = codeEnd
                        continue
                    }
                }
                if (line[j] == '[') {
                    depth++
                } else if (line[j] == ']') {
                    if (depth == 0) break
                    depth--
                }
                j++
            }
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
        val unescaped = unescapeBackslashes(label)
        return unescaped.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    }

    private fun unescapeBackslashes(value: String): String {
        val result = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            if (value[i] == '\\' && i + 1 < value.length && value[i + 1].isAsciiPunctuation()) {
                result.append(value[i + 1])
                i += 2
            } else {
                result.append(value[i])
                i++
            }
        }
        return result.toString()
    }

    private fun Char.isAsciiPunctuation(): Boolean =
        this in '!'.. '/' ||
            this in ':'.. '@' ||
            this in '['.. '`' ||
            this in '{'.. '~'

    private fun skipTitle(line: String, start: Int): Int? {
        val n = line.length
        var c = start
        if (c >= n) return null
        return when (line[c]) {
            '"', '\'' -> {
                val quote = line[c]
                c++
                while (c < n) {
                    if (line[c] == '\\') {
                        c += 2
                        continue
                    }
                    if (line[c] == quote) {
                        return c + 1
                    }
                    c++
                }
                null
            }
            '(' -> {
                var depth = 0
                while (c < n) {
                    val ch = line[c]
                    if (ch == '\\') {
                        c += 2
                        continue
                    }
                    if (ch == '(') {
                        depth++
                    } else if (ch == ')') {
                        depth--
                        if (depth == 0) return c + 1
                    }
                    c++
                }
                null
            }
            else -> null
        }
    }

    private fun isTitleStart(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith("\"") ||
            trimmed.startsWith("'") ||
            trimmed.startsWith("(")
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
