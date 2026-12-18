package com.example.doclink

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

data class Options(
    val paths: List<String>,
    val timeoutMs: Int,
    val offline: Boolean
)

fun main(args: Array<String>) {
    val options = parseArgs(args)
    val files = collectMarkdownFiles(options.paths)

    if (files.isEmpty()) {
        println("No Markdown files found.")
        exitProcess(0)
    }

    var totalLinks = 0
    var brokenLinks = 0

    for (file in files) {
        val links = MarkdownLinkExtractor.extract(file)
        totalLinks += links.size

        for (link in links) {
            val result = LinkValidator.validate(link, options.offline, options.timeoutMs)
            if (!result.ok) {
                brokenLinks++
                val reason = result.message ?: "broken link"
                println("${link.file}:${link.line}: ${link.target} -> $reason")
            }
        }
    }

    println("Checked $totalLinks links in ${files.size} files; $brokenLinks broken.")
    exitProcess(if (brokenLinks > 0) 1 else 0)
}

fun parseArgs(args: Array<String>): Options {
    val paths = mutableListOf<String>()
    var timeoutMs = 5000
    var offline = false
    var index = 0

    while (index < args.size) {
        when (args[index]) {
            "--help", "-h" -> {
                printUsage()
                exitProcess(0)
            }
            "--offline" -> {
                offline = true
                index++
            }
            "--timeout" -> {
                if (index + 1 >= args.size) {
                    System.err.println("Missing value for --timeout")
                    exitProcess(2)
                }
                timeoutMs = args[index + 1].toIntOrNull() ?: run {
                    System.err.println("Invalid timeout value: ${args[index + 1]}")
                    exitProcess(2)
                }
                if (timeoutMs < 0) {
                    System.err.println("Invalid timeout value: ${args[index + 1]}")
                    exitProcess(2)
                }
                index += 2
            }
            else -> {
                paths += args[index]
                index++
            }
        }
    }

    if (paths.isEmpty()) {
        paths += "."
    }

    return Options(paths, timeoutMs, offline)
}

fun collectMarkdownFiles(paths: List<String>): List<Path> {
    val result = mutableListOf<Path>()

    for (pathText in paths) {
        val path = Paths.get(pathText)
        if (!Files.exists(path)) {
            System.err.println("Warning: path not found: $pathText")
            continue
        }

        if (Files.isRegularFile(path)) {
            if (isMarkdown(path)) {
                result += path
            }
        } else if (Files.isDirectory(path)) {
            Files.walk(path).use { stream ->
                stream.filter { Files.isRegularFile(it) && isMarkdown(it) }
                    .forEach { result += it }
            }
        }
    }

    return result.distinct().sorted()
}

fun isMarkdown(path: Path): Boolean {
    val fileName = path.fileName.toString().lowercase()
    val dotIndex = fileName.lastIndexOf('.')
    if (dotIndex < 0) {
        return false
    }
    return fileName.substring(dotIndex + 1) in MARKDOWN_EXTENSIONS
}

private val MARKDOWN_EXTENSIONS = setOf(
    "md",
    "markdown",
    "mdown",
    "mkd",
    "mkdn",
    "mdwn"
)

fun printUsage() {
    println("Usage: doclink [options] [path...]")
    println()
    println("Options:")
    println("  --offline          Skip HTTP and HTTPS checks")
    println("  --timeout <ms>     HTTP timeout in milliseconds (default: 5000)")
    println("  -h, --help         Show this help message")
    println()
    println("If no path is given, the current directory is scanned.")
}
