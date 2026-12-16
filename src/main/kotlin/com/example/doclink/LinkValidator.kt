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
            "file" -> {
                val path = try {
                    Paths.get(URI(target))
                } catch (e: Exception) {
                    return CheckResult(false, "invalid file URI: ${e.message}")
                }
                if (Files.exists(path)) {
                    CheckResult(true, null)
                } else {
                    CheckResult(false, "file not found: $path")
                }
            }
            null -> validateFileTarget(link, target)
            else -> CheckResult(false, "unsupported scheme: $scheme")
        }
    }

    private fun schemeOf(target: String): String? {
        return try {
            URI(target).scheme?.lowercase()
        } catch (e: Exception) {
            null
        }
    }

    private fun validateFileTarget(link: Link, target: String): CheckResult {
        val (pathPart, _) = splitTarget(target)
        if (pathPart.isEmpty()) {
            return CheckResult(true, "anchor")
        }

        val decoded = try {
            URLDecoder.decode(pathPart, StandardCharsets.UTF_8)
        } catch (e: Exception) {
            pathPart
        }

        val base = link.file.parent ?: Paths.get(".")
        val resolved = if (decoded.startsWith("/") || decoded.startsWith("\\")) {
            Paths.get(decoded)
        } else {
            base.resolve(decoded).normalize()
        }

        return if (Files.exists(resolved)) {
            CheckResult(true, null)
        } else {
            CheckResult(false, "file not found: $resolved")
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

    private fun checkHttp(urlString: String, timeoutMs: Int): CheckResult {
        return try {
            val first = request(urlString, "HEAD", timeoutMs)
            if (first in 200..399) {
                CheckResult(true, "HTTP $first")
            } else if (first == 405 || first == 403 || first == 400) {
                val second = request(urlString, "GET", timeoutMs)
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
        connection.requestMethod = method
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        connection.instanceFollowRedirects = true
        val code = connection.responseCode
        connection.disconnect()
        return code
    }
}
