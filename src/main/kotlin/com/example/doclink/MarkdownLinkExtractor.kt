package com.example.doclink

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

object MarkdownLinkExtractor {
    fun extract(file: Path): List<Link> {
        val lines = Files.readAllLines(file, StandardCharsets.UTF_8)
        val codeLines = fencedCodeLines(lines)
        val definitionLines = BooleanArray(lines.size)
        val definitions = mutableMapOf<String, String>()

        for (index in lines.indices) {
            if (codeLines[index]) continue
            if (parseReferenceDefinition(lines[index], definitions)) {
                definitionLines[index] = true
            }
        }

        val result = mutableListOf<Link>()
        for (index in lines.indices) {
            if (codeLines[index] || definitionLines[index]) continue
            parseInlineLinks(file, index + 1, lines[index], definitions, result)
        }
        return result
    }

    private fun fencedCodeLines(lines: List<String>): BooleanArray {
        val result = BooleanArray(lines.size)
        var fenceChar: Char? = null
        var fenceLength = 0

        for (index in lines.indices) {
            val line = lines[index]
            val indent = leadingSpaces(line)
            val content = line.drop(indent)

            if (fenceChar == null) {
                if (indent <= 3 && content.length >= 3 && (content[0] == '`' || content[0] == '~')) {
                    val marker = content[0]
                    var length = 0
                    while (length < content.length && content[length] == marker) length++
                    if (length >= 3) {
                        fenceChar = marker
                        fenceLength = length
                        result[index] = true
                    }
                }
            } else {
                result[index] = true
                if (indent <= 3 && content.startsWith(fenceChar.toString().repeat(fenceLength))) {
                    var length = 0
                    while (length < content.length && content[length] == fenceChar) length++
                    if (length >= fenceLength && content.drop(length).trim().isEmpty()) {
                        fenceChar = null
                        fenceLength = 0
                    }
                }
            }
        }
        return result
    }

    private fun leadingSpaces(line: String): Int {
        var index = 0
        while (index < line.length && line[index] == ' ') index++
        return index
    }

    private fun parseReferenceDefinition(line: String, definitions: MutableMap<String, String>): Boolean {
        var index = 0
        while (index < line.length && line[index] == ' ') index++
        if (index > 3 || index >= line.length || line[index] != '[') return false

        val close = findMatchingBracket(line, index)
        if (close < 0) return false
        val label = line.substring(index + 1, close)

        var cursor = close + 1
        if (cursor >= line.length || line[cursor] != ':') return false
        cursor++

        val whitespaceStart = cursor
        while (cursor < line.length && (line[cursor] == ' ' || line[cursor] == '\t')) cursor++
        val hadWhitespace = cursor > whitespaceStart
        if (cursor >= line.length) return false

        val destinationResult = parseDestination(line, cursor) ?: return false
        val destination = destinationResult.first
        cursor = destinationResult.second

        val whitespaceBeforeTitle = cursor < line.length && (line[cursor] == ' ' || line[cursor] == '\t')
        if (whitespaceBeforeTitle) {
            while (cursor < line.length && (line[cursor] == ' ' || line[cursor] == '\t')) cursor++
        }

        if (cursor < line.length && (line[cursor] == '"' || line[cursor] == '\'' || line[cursor] == '(')) {
            if (whitespaceBeforeTitle) {
                val titleEnd = parseTitle(line, cursor)
                if (titleEnd == null) return false
                cursor = titleEnd
            }
        }

        while (cursor < line.length && (line[cursor] == ' ' || line[cursor] == '\t')) cursor++
        if (cursor != line.length) return false

        val normalized = normalizeLabel(label)
        if (normalized.isNotEmpty() && !definitions.containsKey(normalized)) {
            definitions[normalized] = destination
        }
        return true
    }

    private fun parseDestination(input: String, start: Int): Pair<String, Int>? {
        var index = start
        if (index >= input.length) return null

        if (input[index] == '<') {
            val close = input.indexOf('>', index + 1)
            if (close < 0) return null
            return input.substring(index + 1, close) to (close + 1)
        }

        val begin = index
        while (index < input.length && !input[index].isWhitespace()) index++
        if (index == begin) return null
        return input.substring(begin, index) to index
    }

    private fun parseTitle(input: String, start: Int): Int? {
        val closing = if (input[start] == '(') ')' else input[start]
        var index = start + 1
        while (index < input.length) {
            if (input[index] == '\\') {
                index += 2
                continue
            }
            if (input[index] == closing) return index + 1
            index++
        }
        return null
    }

    private fun normalizeLabel(label: String): String {
        return label.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    }

    private fun parseInlineLinks(
        file: Path,
        lineNumber: Int,
        text: String,
        definitions: Map<String, String>,
        result: MutableList<Link>
    ) {
        var index = 0
        val length = text.length

        while (index < length) {
            if (text[index] == '`') {
                val end = skipCodeSpan(text, index)
                if (end != null) {
                    index = end
                    continue
                }
                index++
                continue
            }

            if (text[index] == '\\') {
                index = minOf(index + 2, length)
                continue
            }

            if (text[index] == '<') {
                val close = text.indexOf('>', index + 1)
                if (close > index) {
                    val content = text.substring(index + 1, close)
                    if (isAutolink(content)) {
                        val target = if (content.contains('@') && !content.contains(':')) {
                            "mailto:$content"
                        } else {
                            content
                        }
                        result.add(Link(file, lineNumber, target))
                        index = close + 1
                        continue
                    }
                }
                index++
                continue
            }

            if (text[index] == '[') {
                val close = findMatchingBracket(text, index)
                if (close > index) {
                    val linkText = text.substring(index + 1, close)
                    var cursor = close + 1
                    val whitespaceStart = cursor
                    while (cursor < length && (text[cursor] == ' ' || text[cursor] == '\t')) cursor++

                    var consumed = false
                    if (cursor < length && text[cursor] == '(') {
                        val parsed = parseInlineDestination(text, cursor)
                        if (parsed != null) {
                            val (destination, end) = parsed
                            result.add(Link(file, lineNumber, destination.trim()))
                            index = end + 1
                            consumed = true
                        }
                    } else if (cursor < length && text[cursor] == '[') {
                        val labelClose = findMatchingBracket(text, cursor)
                        if (labelClose > cursor) {
                            val label = text.substring(cursor + 1, labelClose)
                            val resolved = resolveReference(label, linkText, definitions)
                            if (resolved != null) {
                                result.add(Link(file, lineNumber, resolved))
                            }
                            index = labelClose + 1
                            consumed = true
                        }
                    } else {
                        val resolved = definitions[normalizeLabel(linkText)]
                        if (resolved != null) {
                            result.add(Link(file, lineNumber, resolved))
                        }
                        index = close + 1
                        consumed = true
                    }

                    if (!consumed) {
                        index = close + 1
                    }
                    continue
                }
                index++
                continue
            }

            index++
        }
    }

    private fun resolveReference(label: String, linkText: String, definitions: Map<String, String>): String? {
        val key = if (label.trim().isEmpty()) normalizeLabel(linkText) else normalizeLabel(label)
        return definitions[key]
    }

    private fun parseInlineDestination(input: String, openParen: Int): Pair<String, Int>? {
        var index = openParen + 1
        val length = input.length
        while (index < length && (input[index] == ' ' || input[index] == '\t')) index++

        val destination: String
        if (index < length && input[index] == '<') {
            val close = input.indexOf('>', index + 1)
            if (close < 0) return null
            destination = input.substring(index + 1, close)
            index = close + 1
        } else {
            val start = index
            var depth = 0
            while (index < length) {
                val char = input[index]
                if (char == '\\') {
                    index += 2
                    continue
                }
                if (char == '(') {
                    depth++
                    index++
                    continue
                }
                if (char == ')') {
                    if (depth == 0) break
                    depth--
                    index++
                    continue
                }
                if (char.isWhitespace()) break
                index++
            }
            if (index == start) return null
            destination = input.substring(start, index).trim()
        }

        while (index < length && (input[index] == ' ' || input[index] == '\t')) index++
        if (index < length && (input[index] == '"' || input[index] == '\'' || input[index] == '(')) {
            val titleEnd = parseTitle(input, index)
            if (titleEnd == null) return null
            index = titleEnd
            while (index < length && (input[index] == ' ' || input[index] == '\t')) index++
        }

        if (index >= length || input[index] != ')') return null
        return destination to index
    }

    private fun skipCodeSpan(text: String, start: Int): Int? {
        var count = 0
        while (start + count < text.length && text[start + count] == '`') count++
        var index = start + count
        while (index < text.length) {
            if (text[index] == '`') {
                var run = 0
                while (index + run < text.length && text[index + run] == '`') run++
                if (run == count) return index + run
                index += run
            } else if (text[index] == '\\') {
                index += 2
            } else {
                index++
            }
        }
        return null
    }

    private fun findMatchingBracket(text: String, start: Int): Int {
        var depth = 0
        var index = start
        while (index < text.length) {
            if (text[index] == '\\') {
                index += 2
                continue
            }
            if (text[index] == '`') {
                val end = skipCodeSpan(text, index)
                if (end != null) {
                    index = end
                    continue
                }
                index++
                continue
            }
            if (text[index] == '[') {
                depth++
                index++
            } else if (text[index] == ']') {
                depth--
                if (depth == 0) return index
                index++
            } else {
                index++
            }
        }
        return -1
    }

    private fun isAutolink(content: String): Boolean {
        if (content.isEmpty() || content.contains(' ')) return false
        val atIndex = content.indexOf('@')
        if (atIndex > 0 && atIndex == content.lastIndexOf('@') && !content.contains(':')) {
            val local = content.substring(0, atIndex)
            val domain = content.substring(atIndex + 1)
            return local.isNotEmpty() &&
                domain.contains('.') &&
                !domain.startsWith('.') &&
                !domain.endsWith('.')
        }

        val colon = content.indexOf(':')
        if (colon > 0) {
            val scheme = content.substring(0, colon)
            return scheme[0].isLetter() &&
                scheme.all { it.isLetterOrDigit() || it == '+' || it == '.' || it == '-' }
        }
        return false
    }
}
