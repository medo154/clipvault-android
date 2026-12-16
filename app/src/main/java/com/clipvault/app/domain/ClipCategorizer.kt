package com.clipvault.app.domain

import com.clipvault.app.data.local.ClipCategory

object ClipCategorizer {

    private const val MAX_JSON_DEPTH = 64

    private val urlRegex = Regex(
        pattern = """^(?:https?://|www\.)\S+$""",
        option = RegexOption.IGNORE_CASE
    )

    private val containsUrlRegex = Regex(
        pattern = """(?:https?://|www\.)\S+""",
        option = RegexOption.IGNORE_CASE
    )

    private val emailRegex = Regex(
        pattern = """^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$"""
    )

    private val phoneRegex = Regex(
        pattern = """^\+?[0-9][0-9\s\-().]{6,18}[0-9]$"""
    )

    private val multiDotNumericRegex = Regex("""^\d+(?:\.\d+){2,}$""")
    private val isoDateRegex = Regex("""^\d{4}[-/]\d{1,2}[-/]\d{1,2}$""")
    private val dmyDateRegex = Regex("""^\d{1,2}[-/]\d{1,2}[-/]\d{2,4}$""")
    private val unformattedDigitsRegex = Regex("""^\d{8,10}$""")

    private val wordBoundaryCodeRegex = Regex(
        pattern = """(?i)\b(?:fun|val|var|class|interface|import|package|def|async|await|const|let|function|return|SELECT|INSERT|UPDATE|DELETE|sudo|git|docker|adb)\b|#!/|<\?php|<html\b|<div\b"""
    )

    fun categorizeText(rawText: String): ClipCategory {
        val text = rawText.trim()
        if (text.isEmpty()) return ClipCategory.NOTE

        if (urlRegex.matches(text)) return ClipCategory.LINK
        if (emailRegex.matches(text)) return ClipCategory.EMAIL

        val normalizedForPhone = normalizeDigits(text)
        if (looksLikePhone(normalizedForPhone)) {
            return ClipCategory.PHONE
        }

        if (looksLikeCode(text)) return ClipCategory.CODE

        if (containsUrlRegex.containsMatchIn(text) && text.length <= 280 && text.lineSequence().take(4).count() <= 3) {
            return ClipCategory.LINK
        }

        return ClipCategory.NOTE
    }

    private fun looksLikePhone(normalized: String): Boolean {
        if (!phoneRegex.matches(normalized)) return false
        if (multiDotNumericRegex.matches(normalized)) return false
        if (isoDateRegex.matches(normalized) || dmyDateRegex.matches(normalized)) return false

        val digitsOnly = normalized.filter { it.isDigit() }
        if (digitsOnly.length !in 7..15) return false

        if (unformattedDigitsRegex.matches(normalized) && !digitsOnly.startsWith("0")) {
            return false
        }

        return true
    }

    private fun looksLikeCode(text: String): Boolean {
        if (isValidJsonStructure(text)) return true

        val hasWordIndicator = wordBoundaryCodeRegex.containsMatchIn(text)
        val hasCodeSyntax = text.contains("{") ||
            text.contains(";") ||
            text.contains("=>") ||
            text.startsWith("#!/") ||
            text.contains("()")

        if (hasWordIndicator && (hasCodeSyntax || text.contains("(") || text.contains("="))) {
            return true
        }

        val lower = text.lowercase()
        if ((lower.startsWith("git ") || lower.startsWith("docker ") || lower.startsWith("adb ") || lower.startsWith("sudo ")) &&
            text.lineSequence().take(6).count() <= 5
        ) {
            return true
        }

        var codePunctuationLines = 0
        for (line in text.lineSequence().take(50)) {
            val t = line.trim()
            if (t.endsWith(";") || t.endsWith("{") || t.endsWith("}") || t.contains("=>")) {
                codePunctuationLines++
                if (codePunctuationLines >= 2) return true
            }
        }

        return false
    }

    private fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun isValidJsonStructure(input: String): Boolean {
        val s = input.trim()
        if (s.length < 2) return false
        if (!(s.startsWith("{") && s.endsWith("}")) && !(s.startsWith("[") && s.endsWith("]"))) {
            return false
        }
        val parser = JsonScanner(s)
        return parser.parseValue(0) && parser.isAtEnd()
    }

    private class JsonScanner(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean {
            skipWhitespace()
            return pos == src.length
        }

        fun parseValue(depth: Int): Boolean {
            if (depth > MAX_JSON_DEPTH) return false
            skipWhitespace()
            if (pos >= src.length) return false
            return when (src[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> parseString()
                't', 'f', 'n' -> parseLiteral()
                '-', in '0'..'9' -> parseNumber()
                else -> false
            }
        }

        private fun parseObject(depth: Int): Boolean {
            if (depth > MAX_JSON_DEPTH) return false
            pos++
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return true
            }
            while (pos < src.length) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"' || !parseString()) return false
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') return false
                pos++
                if (!parseValue(depth)) return false
                skipWhitespace()
                if (pos >= src.length) return false
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return true
                    }
                    else -> return false
                }
            }
            return false
        }

        private fun parseArray(depth: Int): Boolean {
            if (depth > MAX_JSON_DEPTH) return false
            pos++
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return true
            }
            while (pos < src.length) {
                if (!parseValue(depth)) return false
                skipWhitespace()
                if (pos >= src.length) return false
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return true
                    }
                    else -> return false
                }
            }
            return false
        }

        private fun parseString(): Boolean {
            if (pos >= src.length || src[pos] != '"') return false
            pos++
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '\\') {
                    if (pos >= src.length) return false
                    pos++
                } else if (c == '"') {
                    return true
                } else if (c < ' ') {
                    return false
                }
            }
            return false
        }

        private fun parseLiteral(): Boolean {
            val literals = listOf("true", "false", "null")
            for (lit in literals) {
                if (src.startsWith(lit, pos)) {
                    pos += lit.length
                    return true
                }
            }
            return false
        }

        private fun parseNumber(): Boolean {
            val start = pos
            if (src[pos] == '-') pos++
            if (pos >= src.length || src[pos] !in '0'..'9') return false
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos < src.length && src[pos] == '.') {
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') return false
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') return false
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            return pos > start
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
