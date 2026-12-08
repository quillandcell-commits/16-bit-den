package com.quillandcell.bitden.emu

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import kotlin.math.abs

/**
 * Phase 1 acceptance test, on a real device or the Android Studio emulator:
 * the bsnes core loads through the JNI bridge, boots our homebrew ROM, and produces
 * video, audio and a battery save. (Same checks as native-tests/, but on Android/ARM.)
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class BootTestRomTest {

    companion object {
        private lateinit var saveDir: File

        @BeforeClass
        @JvmStatic
        fun bootCore() {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            saveDir = File(context.cacheDir, "test-saves").apply { deleteRecursively(); mkdirs() }
            val systemDir = File(context.cacheDir, "test-system").apply { mkdirs() }
            val rom = File(context.cacheDir, "den_test_pattern.sfc")
            context.assets.open("testrom/den_test_pattern.sfc").use { input ->
                rom.outputStream().use { input.copyTo(it) }
            }
            assertNull(NativeBridge.nativeInit(NativeBridge.CORE_LIBRARY, systemDir.absolutePath, saveDir.absolutePath))
            assertNull(NativeBridge.nativeLoadGame(rom.absolutePath))
        }
    }

    @Test
    fun a_reportsNtscTiming() {
        assertEquals(60.0988, NativeBridge.nativeFps(), 0.01)
        assertTrue(NativeBridge.nativeSampleRate() > 30000)
    }

    @Test
    fun b_producesMovingVideo() {
        NativeBridge.nativeRunFramesForTest(120)
        val (w, h, colors, hash1) = NativeBridge.nativeLatestFrameInfoForTest().toList()
        assertTrue("frame ${w}x$h", w >= 256 && h >= 224)
        assertTrue("only $colors colors - picture is blank", colors >= 4)
        NativeBridge.nativeRunFramesForTest(1)
        val hash2 = NativeBridge.nativeLatestFrameInfoForTest()[3]
        assertNotEquals("frames stopped changing", hash1, hash2)
    }

    @Test
    fun c_producesAudibleSound() {
        NativeBridge.nativeDrainAudioForTest()
        var frames = 0.0
        var sumSq = 0.0
        repeat(60) { // one emulated second, drained every frame like the audio thread would
            NativeBridge.nativeRunFramesForTest(1)
            val (n, rms) = NativeBridge.nativeDrainAudioForTest().toList()
            frames += n
            sumSq += rms * rms * n
        }
        val rms = kotlin.math.sqrt(sumSq / frames)
        val expected = NativeBridge.nativeSampleRate() * 60 / NativeBridge.nativeFps()
        assertTrue("got $frames audio frames, expected ~$expected", abs(frames - expected) < expected * 0.05)
        assertTrue("rms $rms - silent", rms > 1000)
    }

    @Test
    fun d_writesBatterySave() {
        assertTrue(NativeBridge.nativeFlushSram())
        val srm = File(saveDir, "den_test_pattern.srm")
        assertTrue("no .srm in $saveDir", srm.exists())
        assertEquals("DEN!", String(srm.readBytes().copyOfRange(0, 4), Charsets.US_ASCII))
    }

    @Test
    fun e_rewindsOnDeviceWithinFrameBudget() {
        NativeBridge.nativeSetRewindConfig(32, 2)
        NativeBridge.nativeSetRewindEnabled(true)
        NativeBridge.nativeStart() // real emulation thread + audio
        try {
            Thread.sleep(2000)
            val history = NativeBridge.nativeRewindSeconds()
            val captureMicros = NativeBridge.nativeRewindCaptureMicros()
            Log.i("BootTestRomTest", "rewind: %.2f s history, capture %d us per snapshot".format(history, captureMicros))
            assertTrue("history $history s after 2 s of play", history in 1.5..2.2)
            // One snapshot every 2nd frame must cost far less than a frame (16.6 ms).
            assertTrue("capture takes $captureMicros us", captureMicros < 4000)

            NativeBridge.nativeSetRewinding(true)
            Thread.sleep(600)
            val during = NativeBridge.nativeRewindSeconds()
            NativeBridge.nativeSetRewinding(false)
            assertTrue("rewind didn't go back ($history -> $during)", during < history - 0.5)
            Thread.sleep(300)
            assertTrue("recording didn't resume", NativeBridge.nativeRewindSeconds() > during)
        } finally {
            NativeBridge.nativeSetRewinding(false)
            NativeBridge.nativeStop()
        }
    }

    @Test
    fun f_saveStatesThumbnailsAndCheats() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = File(context.cacheDir, "test-slot1.state")
        NativeBridge.nativeRunFramesForTest(5)
        assertNull(NativeBridge.nativeSaveState(state.absolutePath))
        assertTrue("state file is ${state.length()} bytes", state.length() > 100_000)
        val frame = NativeBridge.nativeCaptureFrame()!!
        assertEquals(256, frame[0])
        assertEquals(224, frame[1])
        assertEquals(2 + 256 * 224, frame.size)
        NativeBridge.nativeRunFramesForTest(30)
        assertNull(NativeBridge.nativeLoadState(state.absolutePath))
        assertTrue(NativeBridge.nativeLoadState(File(context.cacheDir, "missing.state").absolutePath) != null)

        // PAR cheat freezes the test ROM's frame counter: two frames in a row look the same.
        NativeBridge.nativeSetCheats(arrayOf("7e001000"))
        NativeBridge.nativeRunFramesForTest(2)
        val a = NativeBridge.nativeLatestFrameInfoForTest()[3]
        NativeBridge.nativeRunFramesForTest(1)
        assertEquals(a, NativeBridge.nativeLatestFrameInfoForTest()[3])
        NativeBridge.nativeSetCheats(emptyArray())
        NativeBridge.nativeRunFramesForTest(2)
        val b = NativeBridge.nativeLatestFrameInfoForTest()[3]
        NativeBridge.nativeRunFramesForTest(1)
        assertNotEquals(b, NativeBridge.nativeLatestFrameInfoForTest()[3])
    }

    @Test
    fun g_unloads() {
        NativeBridge.nativeUnloadGame()
    }
}
