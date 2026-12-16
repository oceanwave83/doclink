package com.example.doclink

import java.nio.file.Path

data class Link(
    val file: Path,
    val line: Int,
    val target: String,
    val text: String? = null
)

data class CheckResult(
    val ok: Boolean,
    val message: String? = null
)
