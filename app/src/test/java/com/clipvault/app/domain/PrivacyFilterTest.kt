package com.clipvault.app.domain

import com.clipvault.app.data.preferences.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyFilterTest {

    private val defaultSettings = UserSettings()

    @Test
    fun blocksSystemSensitiveFlagEvenWhenPatternFilterDisabled() {
        val disabledFilterSettings = defaultSettings.copy(filterSensitivePatterns = false)
        val result = PrivacyFilter.checkText(
            text = "MyNormalLookingText",
            sourcePackage = "com.whatsapp",
            isSystemSensitive = true,
            settings = disabledFilterSettings
        )
        assertEquals(
            PrivacyCheckResult.Blocked(PrivacyBlockReason.SYSTEM_SENSITIVE_FLAG),
            result
        )
    }

    @Test
    fun blocksExcludedPackageWheneverAttributed() {
        val result = PrivacyFilter.checkText(
            text = "Account summary reference 12345",
            sourcePackage = "com.cib.cibmobile",
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(
            PrivacyCheckResult.Blocked(PrivacyBlockReason.EXCLUDED_APP),
            result
        )
    }

    @Test
    fun blocksValidLuhnCardAndAllowsNonCardNumbersAndLongIds() {
        val cardResult = PrivacyFilter.checkText(
            text = "Card 4111 1111 1111 1111",
            sourcePackage = "com.android.chrome",
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(
            PrivacyCheckResult.Blocked(PrivacyBlockReason.CREDIT_CARD_PATTERN),
            cardResult
        )

        val phoneResult = PrivacyFilter.checkText(
            text = "+201001234567",
            sourcePackage = "com.android.chrome",
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Allowed, phoneResult)

        // 24-digit tracking/reference ID must not split into a fake 13-19 digit card
        val longId = PrivacyFilter.checkText(
            text = "Ref 411111111111111111111111",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Allowed, longId)
    }

    @Test
    fun blocksArabicIndicSpacedAndLongMessageOtps() {
        val arabicIndic = PrivacyFilter.checkText(
            text = "كود التفعيل الخاص بك هو \u0664\u0668\u0662\u0669\u0661\u0660",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.OTP_PATTERN), arabicIndic)

        val rtlZeroWidth = PrivacyFilter.checkText(
            text = "\u200Fرمز التحقق: \u202A482910\u202C",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.OTP_PATTERN), rtlZeroWidth)

        val spaced = PrivacyFilter.checkText(
            text = "Your verification code is 4 8 2 9 1 0",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.OTP_PATTERN), spaced)

        val longMessage = "Hello user, " + "x".repeat(300) + " your OTP is 938471 valid for 5 min."
        val longResult = PrivacyFilter.checkText(
            text = longMessage,
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.OTP_PATTERN), longResult)
    }

    @Test
    fun allowsNormalProseWithPinSubstringOrDates() {
        val shipping = PrivacyFilter.checkText(
            text = "shipping 482910 arrived on 2026-12-16",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertTrue(shipping is PrivacyCheckResult.Allowed)

        val isoDateWithOtpWord = PrivacyFilter.checkText(
            text = "OTP audit meeting scheduled on 2026-12-16",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertTrue(isoDateWithOtpWord is PrivacyCheckResult.Allowed)

        val bearerProse = PrivacyFilter.checkText(
            text = "bearer share certificate issued",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertTrue(bearerProse is PrivacyCheckResult.Allowed)
    }

    @Test
    fun blocksModernApiKeysAndDbCredentials() {
        val openaiProj = PrivacyFilter.checkText(
            text = "sk-proj-abc1234567890XYZ_987654",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.SECRET_KEY_PATTERN), openaiProj)

        val aws = PrivacyFilter.checkText(
            text = "AKIAIOSFODNN7EXAMPLE",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.SECRET_KEY_PATTERN), aws)

        val dbUri = PrivacyFilter.checkText(
            text = "postgres://admin:superSecretPass@db.example.com:5432/prod",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.SECRET_KEY_PATTERN), dbUri)

        val bearerToken = PrivacyFilter.checkText(
            text = "Authorization: Bearer abcdefghij1234567890",
            sourcePackage = null,
            isSystemSensitive = false,
            settings = defaultSettings
        )
        assertEquals(PrivacyCheckResult.Blocked(PrivacyBlockReason.SECRET_KEY_PATTERN), bearerToken)
    }
}
