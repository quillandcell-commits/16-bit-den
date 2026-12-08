package com.quillandcell.bitden.rom

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** cache/run/ never holds more than the one active ROM copy, named after the save. */
@RunWith(AndroidJUnit4::class)
class RomImporterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val importer = RomImporter(context)
    private val runDir = File(context.cacheDir, "run")

    @Test
    fun keepsOnlyOneActiveCopyNamedAfterTheSave() = runTest {
        val first = importer.prepareFromAsset("testrom/den_test_pattern.sfc", "Game One", "One")
        assertEquals("Game One.sfc", first.file.name)
        assertEquals("DEN TEST PATTERN", first.header?.title)

        val second = importer.prepareFromAsset("testrom/den_test_pattern.sfc", "Game Two [1A2B3C4D]", "Two")
        assertEquals(listOf("Game Two [1A2B3C4D].sfc"), runDir.listFiles()!!.map { it.name })
        assertTrue(second.file.exists())

        importer.clearRunDir()
        assertTrue(runDir.listFiles().isNullOrEmpty())
    }
}
