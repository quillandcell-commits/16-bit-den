package com.quillandcell.bitden.covers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The store listing and privacy policy promise that cover art is the ONLY thing that uses the
 * network. This fails the build if any other source file starts using it.
 */
class NetworkUseTest {
    private val networkApis = listOf(
        Regex("""java\.net\.URL\b(?!Encoder|Decoder)"""), Regex("""\bURL\("""), Regex("HttpURLConnection"),
        Regex("HttpsURLConnection"), Regex("java\\.net\\.Socket"), Regex("DatagramSocket"), Regex("java\\.net\\.http"),
        Regex("okhttp", RegexOption.IGNORE_CASE), Regex("\\bWebView\\b"), Regex("retrofit", RegexOption.IGNORE_CASE),
        Regex("ktor", RegexOption.IGNORE_CASE),
    )

    @Test fun onlyTheCoverDownloaderUsesTheNetwork() {
        val root = File("src")
        assertTrue("run from the app module", root.isDirectory)
        val offenders = root.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") && "/test/" !in it.invariantSeparatorsPath }
            .filter { it.name != "CoverDownloader.kt" }
            .filter { file -> val text = file.readText(); networkApis.any { it.containsMatchIn(text) } }
            .map { it.invariantSeparatorsPath }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test fun downloaderOnlyTalksToTheThumbnailCollection() {
        val text = File("src/main/java/com/quillandcell/bitden/covers/CoverDownloader.kt").readText()
        assertTrue(text.contains("startsWith(CoverNames.BASE_URL)"))
        assertTrue(CoverNames.BASE_URL.startsWith("https://raw.githubusercontent.com/libretro-thumbnails/"))
    }
}
