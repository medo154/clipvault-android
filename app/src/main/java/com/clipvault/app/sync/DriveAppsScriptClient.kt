package com.clipvault.app.sync

import android.util.Base64
import com.clipvault.app.data.local.ClipItemEntity
import com.clipvault.app.data.local.ClipItemType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

sealed interface UploadResult {
    data class Success(val fileId: String?, val fileUrl: String?) : UploadResult
    data class TransientError(val message: String) : UploadResult
    data class FatalError(val message: String) : UploadResult
}

interface SyncUploader {
    suspend fun uploadClip(
        endpointUrl: String,
        token: String,
        item: ClipItemEntity
    ): UploadResult
}

class DriveAppsScriptClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 45_000
) : SyncUploader {

    override suspend fun uploadClip(
        endpointUrl: String,
        token: String,
        item: ClipItemEntity
    ): UploadResult = withContext(ioDispatcher) {
        if (!endpointUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext UploadResult.FatalError("Endpoint must use https://")
        }

        val payload = try {
            buildPayloadJson(token, item)
        } catch (e: Exception) {
            return@withContext UploadResult.FatalError(e.message ?: "Failed to prepare clip payload")
        }

        var postConn: HttpURLConnection? = null
        var redirectConn: HttpURLConnection? = null
        try {
            val url = URL(endpointUrl)
            postConn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }

            postConn.outputStream.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            }

            val status = postConn.responseCode
            val responseBody = if (status in 300..399) {
                val location = postConn.getHeaderField("Location")
                if (location.isNullOrBlank() || !location.startsWith("https://", ignoreCase = true)) {
                    return@withContext UploadResult.TransientError("Invalid Apps Script redirect ($status)")
                }
                redirectConn = (URL(location).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("Accept", "application/json")
                }
                val redirectCode = redirectConn.responseCode
                if (redirectCode !in 200..299) {
                    return@withContext UploadResult.TransientError("Redirect HTTP $redirectCode")
                }
                redirectConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else if (status in 200..299) {
                postConn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else if (status == 429 || status >= 500) {
                return@withContext UploadResult.TransientError("HTTP $status")
            } else {
                return@withContext UploadResult.FatalError("HTTP $status")
            }

            parseAppsScriptResponse(responseBody)
        } catch (e: Exception) {
            UploadResult.TransientError(e.message ?: "Network error")
        } finally {
            redirectConn?.disconnect()
            postConn?.disconnect()
        }
    }

    internal fun buildPayloadJson(token: String, item: ClipItemEntity): String {
        val timestampIso = DateTimeFormatter.ISO_INSTANT
            .withZone(ZoneOffset.UTC)
            .format(Instant.ofEpochMilli(item.createdAt))

        val json = JSONObject().apply {
            put("token", token)
            put("idempotencyKey", item.idempotencyKey)
            put("partitionMonth", item.partitionMonth)
            put("type", item.type.name)
            put("category", item.category.name)
            put("timestampIso", timestampIso)
            if (!item.sourceApp.isNullOrBlank()) {
                put("sourceApp", item.sourceApp)
            }
            if (!item.textContent.isNullOrBlank()) {
                put("textContent", item.textContent)
            }
            if (item.type == ClipItemType.IMAGE && !item.imageLocalPath.isNullOrBlank()) {
                val file = File(item.imageLocalPath)
                if (!file.exists()) {
                    throw IllegalStateException("Local WebP image missing: ${file.name}")
                }
                val bytes = file.readBytes()
                put("imageBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                put("imageFileName", file.name)
            }
        }
        return json.toString()
    }

    internal fun parseAppsScriptResponse(body: String): UploadResult {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            return UploadResult.TransientError("Empty Apps Script response")
        }
        return try {
            val json = JSONObject(trimmed)
            val ok = json.optBoolean("ok", false)
            if (ok) {
                UploadResult.Success(
                    fileId = json.optString("fileId").takeIf { it.isNotBlank() },
                    fileUrl = json.optString("fileUrl").takeIf { it.isNotBlank() }
                )
            } else {
                val err = json.optString("error", "Unknown Apps Script error")
                if (err.contains("Unauthorized", ignoreCase = true)) {
                    UploadResult.FatalError(err)
                } else {
                    UploadResult.TransientError(err)
                }
            }
        } catch (e: Exception) {
            UploadResult.TransientError("Non-JSON Apps Script response")
        }
    }
}
