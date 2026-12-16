package com.clipvault.app.domain

import java.io.File

interface ImagePrivacyScanner {
    val isAvailable: Boolean
    suspend fun extractText(webpFile: File): String?
}

object NoOpImagePrivacyScanner : ImagePrivacyScanner {
    override val isAvailable: Boolean = false
    override suspend fun extractText(webpFile: File): String? = null
}
