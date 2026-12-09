package com.quillandcell.bitden.rom

import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

class RomArchiveTest {
    private val testRom = File("src/main/assets/testrom/den_test_pattern.sfc").readBytes()

    private fun sevenZ(method: SevenZMethod, vararg files: Pair<String, ByteArray>): ByteArray {
        val f = File.createTempFile("den", ".7z")
        try {
            SevenZOutputFile(f).use { out ->
                out.setContentCompression(method)
                for ((name, data) in files) {
                    val entry = out.createArchiveEntry(File(name), name)
                    out.putArchiveEntry(entry)
                    out.write(data)
                    out.closeArchiveEntry()
                }
            }
            return f.readBytes()
        } finally {
            f.delete()
        }
    }

    @Test
    fun readsTheGameInsideA7zWithLzma2AndLzma() {
        for (method in listOf(SevenZMethod.LZMA2, SevenZMethod.LZMA, SevenZMethod.DEFLATE, SevenZMethod.COPY)) {
            val archive = sevenZ(method, "readme.txt" to "hello".toByteArray(), "Folder/Den Test.sfc" to testRom)
            val payload = RomReader.read(ByteArrayInputStream(archive), "Den Test.7z")!!
            assertEquals("Den Test.sfc", payload.romName)
            assertTrue("$method", payload.bytes.contentEquals(testRom))
            assertTrue("header parsed from the unpacked ROM", payload.header != null)
        }
    }

    @Test
    fun a7zWithoutAGameIsNotAGame() {
        val archive = sevenZ(SevenZMethod.LZMA2, "notes.txt" to "nothing here".toByteArray())
        assertNull(RomReader.read(ByteArrayInputStream(archive), "notes.7z"))
    }

    @Test
    fun damaged7zGivesAClearError() {
        val archive = sevenZ(SevenZMethod.LZMA2, "Den Test.sfc" to testRom)
        val broken = archive.copyOf(archive.size / 2)
        try {
            RomReader.read(ByteArrayInputStream(broken), "broken.7z")
            throw AssertionError("damaged archive accepted")
        } catch (e: IOException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test
    fun copierExtensionsAndArchivesAreRecognised() {
        for (name in listOf("a.sfc", "b.SMC", "c.fig", "d.swc", "e.zip", "f.7z")) assertTrue(name, RomFormats.isSupported(name))
        for (name in listOf("g.rar", "h.txt", "i.srm")) assertTrue(name, !RomFormats.isSupported(name))
        assertTrue(RomReader.read(ByteArrayInputStream(testRom), "Old Dump.swc")!!.bytes.contentEquals(testRom))
    }
}
