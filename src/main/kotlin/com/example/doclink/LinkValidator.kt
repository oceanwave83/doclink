package com.example.doclink

import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

object LinkValidator {
    fun validate(link: Link, offline: Boolean, timeoutMs: Int): CheckResult {
        val target = link.target.trim()
        if (target.isEmpty()) {
            return CheckResult(false, "empty link target")
        }
        if (target.startsWith("#")) {
            return CheckResult(true, "anchor")
        }

        val scheme = schemeOf(target)
        return when (scheme) {
            "http", "https" -> {
                if (offline) {
                    CheckResult(true, "skipped (offline)")
                } else {
                    checkHttp(target, timeoutMs)
                }
            }
            "mailto", "tel", "javascript", "data", "ftp", "ftps" -> {
                CheckResult(true, "skipped ($scheme)")
            }
            "file" -> validateFileUri(target)
            null -> validateFileTarget(link, target)
            else -> CheckResult(false, "unsupported scheme: $scheme")
        }
    }

    private fun schemeOf(target: String): String? {
        return try {
            URI(target.replace(" ", "%20")).scheme?.lowercase()
        } catch (e: Exception) {
            null
        }
    }

    private fun validateFileUri(target: String): CheckResult {
        val uri = try {
            URI(target.replace(" ", "%20"))
        } catch (e: Exception) {
            return CheckResult(false, "invalid file URI: ${e.message ?: e.javaClass.simpleName}")
        }

        val scheme = uri.scheme?.lowercase() ?: "file"
        val fileUri = if (uri.rawPath != null) {
            URI(scheme, uri.rawAuthority, uri.rawPath, null, null)
        } else {
            uri
        }

        val path = try {
            Paths.get(fileUri)
        } catch (e: Exception) {
            return CheckResult(false, "invalid file URI: ${e.message ?: e.javaClass.simpleName}")
        }

        return try {
            if (Files.exists(path)) {
                CheckResult(true, null)
            } else {
                CheckResult(false, "file not found: $path")
            }
        } catch (e: Exception) {
            CheckResult(false, "error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun validateFileTarget(link: Link, target: String): CheckResult {
        return try {
            val (pathPart, _) = splitTarget(target)
            if (pathPart.isEmpty()) {
                return CheckResult(true, "anchor")
            }

            val decoded = decodePercent(pathPart)
            val base = link.file.parent ?: Paths.get(".")
            val candidate = Paths.get(decoded)
            val resolved = if (candidate.isAbsolute) {
                candidate.normalize()
            } else {
                base.resolve(decoded).normalize()
            }

            if (Files.exists(resolved)) {
                CheckResult(true, null)
            } else {
                CheckResult(false, "file not found: $resolved")
            }
        } catch (e: Exception) {
            CheckResult(false, "invalid file path: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun splitTarget(target: String): Pair<String, String?> {
        val hash = target.indexOf('#')
        val query = target.indexOf('?')
        var cut = target.length
        if (hash >= 0) cut = minOf(cut, hash)
        if (query >= 0) cut = minOf(cut, query)
        val path = target.substring(0, cut)
        val remainder = if (cut < target.length) target.substring(cut) else null
        return path to remainder
    }

    private fun decodePercent(value: String): String {
        val encoded = value.replace("+", "%2B")
        return try {
            URLDecoder.decode(encoded, StandardCharsets.UTF_8)
        } catch (e: Exception) {
            value
        }
    }

    private fun checkHttp(urlString: String, timeoutMs: Int): CheckResult {
        val requestUrl = urlString.substringBefore('#')
            .replaceFirst(Regex("^(https?):", RegexOption.IGNORE_CASE)) { it.value.lowercase() }
        return try {
            val first = request(requestUrl, "HEAD", timeoutMs)
            if (first in 200..399) {
                CheckResult(true, "HTTP $first")
            } else if (first == 405 || first == 403 || first == 400) {
                val second = request(requestUrl, "GET", timeoutMs)
                if (second in 200..399) {
                    CheckResult(true, "HTTP $second")
                } else {
                    CheckResult(false, "HTTP $second")
                }
            } else {
                CheckResult(false, "HTTP $first")
            }
        } catch (e: Exception) {
            CheckResult(false, "error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun request(urlString: String, method: String, timeoutMs: Int): Int {
        val connection = URL(urlString).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "doclink/0.1")
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
