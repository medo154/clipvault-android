package com.clipvault.app.sync

import com.clipvault.app.data.local.ClipCategory
import com.clipvault.app.data.local.ClipItemEntity
import com.clipvault.app.data.local.ClipItemType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DriveAppsScriptClientTest {

    private val client = DriveAppsScriptClient()

    @Test
    fun buildsExpectedTextPayloadJson() {
        val item = ClipItemEntity(
            id = 1L,
            idempotencyKey = "key-123",
            partitionMonth = "2026-12",
            type = ClipItemType.TEXT,
            category = ClipCategory.LINK,
            textContent = "https://example.com",
            contentHash = "hash1",
            sourceApp = "com.android.chrome",
            createdAt = 1_765_884_000_000L,
            updatedAt = 1_765_884_000_000L
        )
        val raw = client.buildPayloadJson("secret-tok", item)
        val json = JSONObject(raw)
        assertEquals("secret-tok", json.getString("token"))
        assertEquals("key-123", json.getString("idempotencyKey"))
        assertEquals("2026-12", json.getString("partitionMonth"))
        assertEquals("TEXT", json.getString("type"))
        assertEquals("LINK", json.getString("category"))
        assertEquals("https://example.com", json.getString("textContent"))
        assertEquals("com.android.chrome", json.getString("sourceApp"))
    }

    @Test
    fun buildsBase64ImagePayloadWhenWebpExists() {
        val tmp = File.createTempFile("clip_test_", ".webp").apply {
            writeBytes(byteArrayOf(0x52, 0x49, 0x46, 0x46))
        }
        val item = ClipItemEntity(
            id = 2L,
            idempotencyKey = "img-key-1",
            partitionMonth = "2026-12",
            type = ClipItemType.IMAGE,
            category = ClipCategory.IMAGE,
            imageLocalPath = tmp.absolutePath,
            contentHash = "hash2",
            createdAt = 1_765_884_000_000L,
            updatedAt = 1_765_884_000_000L
        )
        val json = JSONObject(client.buildPayloadJson("tok", item))
        tmp.delete()
        assertEquals("IMAGE", json.getString("type"))
        assertTrue(json.getString("imageBase64").isNotBlank())
        assertEquals(tmp.name, json.getString("imageFileName"))
    }

    @Test
    fun parsesSuccessUnauthorizedAndTransientResponses() {
        val ok = client.parseAppsScriptResponse("""{"ok":true,"fileId":"f1","fileUrl":"https://drive.google.com/f1"}""")
        assertEquals(UploadResult.Success("f1", "https://drive.google.com/f1"), ok)

        val unauth = client.parseAppsScriptResponse("""{"ok":false,"error":"Unauthorized"}""")
        assertTrue(unauth is UploadResult.FatalError)

        val transient = client.parseAppsScriptResponse("""{"ok":false,"error":"Lock timeout"}""")
        assertTrue(transient is UploadResult.TransientError)
    }
}
