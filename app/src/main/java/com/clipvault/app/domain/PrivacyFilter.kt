package com.clipvault.app.domain

import com.clipvault.app.data.preferences.UserSettings

sealed interface PrivacyCheckResult {
    data object Allowed : PrivacyCheckResult
    data class Blocked(val reason: PrivacyBlockReason) : PrivacyCheckResult
}

enum class PrivacyBlockReason {
    SYSTEM_SENSITIVE_FLAG,
    EXCLUDED_APP,
    CREDIT_CARD_PATTERN,
    OTP_PATTERN,
    SECRET_KEY_PATTERN
}

object PrivacyFilter {

    private val excludedPackageKeywords = listOf(
        ".bank",
        "banking",
        "wallet",
        "instapay",
        "authenticator",
        "bitwarden",
        "1password",
        "onepassword",
        "lastpass",
        "keepass",
        "dashlane",
        "fawry",
        "vodafonecash"
    )

    private val invisibleFormatCharsRegex = Regex("""[\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]""")

    private val otpContextRegex = Regex(
        pattern = """(?i)(?:\b(?:otp|one[\s-]?time|verification\s*code|security\s*code|passcode|auth\s*code|pin|cvv|cvc|2fa|mfa)\b|رمز\s*التحقق|كود\s*التفعيل|كود\s*التأكيد|رمز\s*التأكيد|الرقم\s*السري|كلمة\s*المرور\s*المؤقتة|رمز\s*الأمان)"""
    )

    private val isoDateMaskRegex = Regex("""\b\d{4}[-/]\d{1,2}[-/]\d{1,2}\b""")
    private val dmyDateMaskRegex = Regex("""\b\d{1,2}[-/]\d{1,2}[-/]\d{2,4}\b""")
    private val intlPhoneMaskRegex = Regex("""\+\d[\d\s-]{6,15}\d""")
    private val otpWindowDigitsRegex = Regex("""(?<!\d)(?:\d ?){3,7}\d(?!\d)""")

    private val secretKeyRegex = Regex(
        pattern = """(?:-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----|sk-(?:proj-|svcacct-|ant-)?[0-9A-Za-z\-_]{20,}|AIza[0-9A-Za-z\-_]{30,}|(?:ghp|gho|ghu|ghs|ghr)_[0-9A-Za-z]{30,}|github_pat_[0-9A-Za-z_]{20,}|glpat-[0-9A-Za-z\-_]{20,}|hf_[0-9A-Za-z]{20,}|(?:AKIA|ASIA)[0-9A-Z]{16}|xox[baprs]-[0-9A-Za-z-]{10,}|[rs]k_(?:live|test)_[0-9A-Za-z]{16,}|eyJ[A-Za-z0-9_-]{10,}\.eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}|(?i)\bBearer\s+[A-Za-z0-9\-._~+/]{16,}=*|(?:https?|postgres(?:ql)?|mysql|mongodb(?:\+srv)?|redis)://[^\s:@/]+:[^\s@/]+@[^\s]+)"""
    )

    fun checkText(
        text: String,
        sourcePackage: String?,
        isSystemSensitive: Boolean,
        settings: UserSettings
    ): PrivacyCheckResult {
        // OS sensitive flag blocks unconditionally regardless of filter toggle.
        if (isSystemSensitive) {
            return PrivacyCheckResult.Blocked(PrivacyBlockReason.SYSTEM_SENSITIVE_FLAG)
        }

        // Excluded package attribution blocks unconditionally whenever sourcePackage is present.
        if (sourcePackage != null && isPackageExcluded(sourcePackage, settings.excludedPackages)) {
            return PrivacyCheckResult.Blocked(PrivacyBlockReason.EXCLUDED_APP)
        }

        if (!settings.filterSensitivePatterns) {
            return PrivacyCheckResult.Allowed
        }

        val normalized = normalizeForInspection(text)

        if (secretKeyRegex.containsMatchIn(normalized)) {
            return PrivacyCheckResult.Blocked(PrivacyBlockReason.SECRET_KEY_PATTERN)
        }

        if (containsValidCardNumber(normalized)) {
            return PrivacyCheckResult.Blocked(PrivacyBlockReason.CREDIT_CARD_PATTERN)
        }

        if (containsOtpInContext(normalized)) {
            return PrivacyCheckResult.Blocked(PrivacyBlockReason.OTP_PATTERN)
        }

        return PrivacyCheckResult.Allowed
    }

    fun isPackageExcluded(packageName: String?, excludedPackages: Set<String>): Boolean {
        if (packageName.isNullOrBlank()) return false
        val normalized = packageName.trim().lowercase()
        if (excludedPackages.any { it.equals(normalized, ignoreCase = true) }) {
            return true
        }
        return excludedPackageKeywords.any { keyword -> normalized.contains(keyword) }
    }

    internal fun normalizeForInspection(raw: String): String {
        val stripped = invisibleFormatCharsRegex.replace(raw, "")
        val sb = StringBuilder(stripped.length)
        for (ch in stripped) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun containsOtpInContext(normalizedText: String): Boolean {
        val matches = otpContextRegex.findAll(normalizedText).toList()
        if (matches.isEmpty()) return false

        for (match in matches) {
            val start = (match.range.first - 120).coerceAtLeast(0)
            val end = (match.range.last + 121).coerceAtMost(normalizedText.length)
            var window = normalizedText.substring(start, end)
            window = isoDateMaskRegex.replace(window, " ")
            window = dmyDateMaskRegex.replace(window, " ")
            window = intlPhoneMaskRegex.replace(window, " ")
            if (otpWindowDigitsRegex.containsMatchIn(window)) {
                return true
            }
        }
        return false
    }

    /**
     * Single-pass O(N) scanner extracting contiguous digit runs separated by at most
     * one space or hyphen, validating 13..19-digit runs via Luhn checksum.
     */
    internal fun containsValidCardNumber(normalizedText: String): Boolean {
        val digits = StringBuilder(20)
        var lastWasSeparator = false
        var prevCharWasWord = false
        var overflowing = false

        fun flushAndCheck(): Boolean {
            val len = digits.length
            val isCard = !overflowing && len in 13..19 && passesLuhnCheck(digits.toString())
            digits.setLength(0)
            lastWasSeparator = false
            return isCard
        }

        for (i in normalizedText.indices) {
            val ch = normalizedText[i]
            when {
                ch in '0'..'9' -> {
                    if (overflowing) {
                        prevCharWasWord = true
                        continue
                    }
                    if (digits.isEmpty() && prevCharWasWord) {
                        prevCharWasWord = true
                        continue
                    }
                    digits.append(ch)
                    lastWasSeparator = false
                    prevCharWasWord = true
                    if (digits.length > 19) {
                        overflowing = true
                        digits.setLength(0)
                    }
                }
                (ch == ' ' || ch == '-') && !overflowing && digits.isNotEmpty() && !lastWasSeparator -> {
                    lastWasSeparator = true
                    prevCharWasWord = false
                }
                else -> {
                    if (!overflowing && digits.length in 13..19 && !ch.isLetterOrDigit()) {
                        if (flushAndCheck()) return true
                    } else {
                        digits.setLength(0)
                        lastWasSeparator = false
                    }
                    overflowing = false
                    prevCharWasWord = ch.isLetterOrDigit() || ch == '_'
                }
            }
        }
        return !overflowing && digits.length in 13..19 && passesLuhnCheck(digits.toString())
    }

    internal fun passesLuhnCheck(digits: String): Boolean {
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (n !in 0..9) return false
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }
}
