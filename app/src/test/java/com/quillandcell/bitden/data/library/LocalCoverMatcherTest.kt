package com.quillandcell.bitden.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCoverMatcherTest {
    private fun f(uri: String, name: String) = DocEntry(uri, name, isDirectory = false, size = 1, lastModified = 1)

    @Test fun sameFolderThenCoversSubfolderThenAnyCoversFolder() {
        val a = f("a", "Bramble Run.sfc")
        val b = f("b", "Comet Courier.zip")
        val c = f("c", "Gem Garden.smc")
        val d = f("d", "Lantern Hollow.sfc")
        val roms = listOf(a to "root", b to "root/sub", c to "root/sub", d to "root")
        val images = listOf(
            f("ia", "bramble run.PNG") to "root",
            f("ib", "Comet Courier.webp") to "root/sub/covers",
            f("ib2", "Comet Courier.jpg") to "root/covers", // a farther "covers" folder: loses
            f("ic", "Gem Garden.jpeg") to "root/covers",
            f("x", "Unrelated.png") to "root",
        )
        val covers = mapOf("root/sub/covers" to "root/sub", "root/covers" to "root")
        val out = LocalCoverMatcher.match(roms, images, covers)
        assertEquals("ia", out["a"]?.uri)
        assertEquals("ib", out["b"]?.uri)
        assertEquals("ic", out["c"]?.uri)
        assertFalse("d" in out)
    }

    @Test fun onlyImageExtensions() {
        assertTrue(LocalCoverMatcher.isImage("x.WEBP"))
        assertTrue(LocalCoverMatcher.isImage("x.jpeg"))
        assertFalse(LocalCoverMatcher.isImage("x.gif"))
        assertFalse(LocalCoverMatcher.isImage("x.sfc"))
    }
}
