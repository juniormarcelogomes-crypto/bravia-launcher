package com.joao.bravialauncher

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object TvImageCache {

    private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024

    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt().coerceAtLeast(16 * 1024)

    val posters: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(maxKb / 10) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    val blurs: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(maxKb / 24) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    val logos: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(maxKb / 16) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun clearAll() {
        posters.evictAll()
        blurs.evictAll()
        logos.evictAll()
    }

    fun fetchText(rawUrl: String, timeoutMs: Int = 8000): String {
        val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BraviaLauncher/1.1")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code ao acessar $rawUrl")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun fetchBitmap(rawUrl: String, maxSidePx: Int = 512, timeoutMs: Int = 8000): Bitmap? {
        if (!rawUrl.startsWith("https://") && !rawUrl.startsWith("http://")) return null
        val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BraviaLauncher/1.1")
        }
        return try {
            if (conn.responseCode !in 200..299) return null
            if (conn.contentLength > MAX_IMAGE_BYTES) return null
            val bytes = readLimitedBytes(conn.inputStream, MAX_IMAGE_BYTES) ?: return null
            if (bytes.isEmpty()) return null
            decodeSampled(bytes, maxSidePx)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimitedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray? {
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
            return out.toByteArray()
        }
    }

    private fun decodeSampled(bytes: ByteArray, maxSidePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > maxSidePx * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val maxDim = maxOf(decoded.width, decoded.height)
        if (maxDim <= maxSidePx) return decoded
        val scale = maxSidePx.toFloat() / maxDim.toFloat()
        val resized = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        )
        if (resized !== decoded) decoded.recycle()
        return resized
    }
}
