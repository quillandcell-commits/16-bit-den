package com.quillandcell.bitden.covers

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * THE ONLY CODE IN THE APP THAT USES THE NETWORK (NetworkUseTest checks that).
 *
 * One plain HTTPS GET for one box-art picture. The request carries nothing but the picture's
 * address (which holds the game's No-Intro name): no cookies, no account, no IDs, no analytics.
 * Only addresses under [CoverNames.BASE_URL] are allowed, and redirects are not followed.
 */
internal object CoverDownloader {
    private const val MAX_BYTES = 4 * 1024 * 1024

    /** @return the picture's bytes, or null if the collection has no picture for that name. */
    @Throws(IOException::class)
    fun fetch(url: String): ByteArray? {
        if (!url.startsWith(CoverNames.BASE_URL)) throw IOException("Not a cover art address")
        val conn = URL(url).openConnection() as HttpsURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.setRequestProperty("User-Agent", "16-Bit Den")
        conn.setRequestProperty("Accept", "image/png")
        try {
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.use { readLimited(it) }
                404 -> null
                else -> throw IOException("Cover server answered $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("Cover picture too large")
        }
        return out.toByteArray()
    }
}
