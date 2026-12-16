package com.clipvault.app.domain

import com.clipvault.app.data.local.ClipCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipCategorizerTest {

    @Test
    fun categorizesUrlsIncludingWwwMultilineAsLink() {
        assertEquals(ClipCategory.LINK, ClipCategorizer.categorizeText("https://developer.android.com/jetpack"))
        assertEquals(ClipCategory.LINK, ClipCategorizer.categorizeText("www.google.com"))
        assertEquals(
            ClipCategory.LINK,
            ClipCategorizer.categorizeText("Check this article\nwww.example.com/post")
        )
    }

    @Test
    fun categorizesEmailsAndPhonesIncludingArabicIndicAndLocalZeroPrefix() {
        assertEquals(ClipCategory.EMAIL, ClipCategorizer.categorizeText("mohamed.user@example.com"))
        assertEquals(ClipCategory.PHONE, ClipCategorizer.categorizeText("+20 100 123 4567"))
        assertEquals(ClipCategory.PHONE, ClipCategorizer.categorizeText("01012345678"))
        assertEquals(ClipCategory.PHONE, ClipCategorizer.categorizeText("0223456789"))
        assertEquals(ClipCategory.PHONE, ClipCategorizer.categorizeText("0501234567"))
        assertEquals(
            ClipCategory.PHONE,
            ClipCategorizer.categorizeText("\u0660\u0661\u0660\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668")
        )
    }

    @Test
    fun rejectsIpVersionDatesAndTimestampsFromPhoneCategory() {
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText("192.168.1.1"))
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText("10.0.19045.1"))
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText("2026-12-16"))
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText("16/12/2026"))
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText("1765884000"))
    }

    @Test
    fun categorizesValidJsonObjectsAndArraysAsCodeWhileBracketedNotesStayNotes() {
        assertEquals(
            ClipCategory.CODE,
            ClipCategorizer.categorizeText("""{"name":"ClipVault","offline":true}""")
        )
        assertEquals(
            ClipCategory.CODE,
            ClipCategorizer.categorizeText("""["alpha", "beta", 42]""")
        )
        assertEquals(
            ClipCategory.NOTE,
            ClipCategorizer.categorizeText("[Note: call Ahmed]")
        )
        assertEquals(
            ClipCategory.NOTE,
            ClipCategorizer.categorizeText("Please return the signed drawing -> office")
        )
    }

    @Test
    fun categorizesCodeFunctionsAndCliCommands() {
        assertEquals(
            ClipCategory.CODE,
            ClipCategorizer.categorizeText("fun greet(name: String) {\n    println(name)\n}")
        )
        assertEquals(
            ClipCategory.CODE,
            ClipCategorizer.categorizeText("git status --short")
        )
    }

    @Test
    fun capsDeeplyNestedJsonAtDepth64WithoutStackOverflow() {
        val deepJson = "[".repeat(100) + "1" + "]".repeat(100)
        assertEquals(ClipCategory.NOTE, ClipCategorizer.categorizeText(deepJson))
    }
}
