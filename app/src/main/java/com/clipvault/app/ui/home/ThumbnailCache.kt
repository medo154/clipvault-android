package com.clipvault.app.ui.home

import android.graphics.Bitmap
import android.util.LruCache
import java.io.File

class ThumbnailCache(
    maxBytes: Int = DEFAULT_MAX_BYTES
) {
    private val cache = object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    fun get(path: String): Bitmap? {
        val key = cacheKey(path) ?: return null
        return cache.get(key)?.takeIf { !it.isRecycled }
    }

    fun put(path: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        val key = cacheKey(path) ?: return
        cache.put(key, bitmap)
    }

    fun evictByPath(path: String) {
        val prefix = "$path:"
        cache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { cache.remove(it) }
    }

    fun clear() {
        cache.evictAll()
    }

    fun trimToSize(maxBytes: Int) {
        cache.trimToSize(maxBytes.coerceAtLeast(0))
    }

    private fun cacheKey(path: String): String? {
        val file = File(path)
        if (!file.exists()) return null
        return "$path:${file.lastModified()}"
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 16 * 1024 * 1024 // 16 MiB
    }
}
