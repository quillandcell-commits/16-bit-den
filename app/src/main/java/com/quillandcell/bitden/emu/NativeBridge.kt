package com.quillandcell.bitden.emu

/**
 * Kotlin side of the JNI bridge (app/src/main/cpp/android/jni_bridge.cpp).
 *
 * Only [EmulatorSession] (and tests) should call these directly. Calls that touch the core are
 * marshalled onto the native emulation thread, so they are safe from any thread, but some
 * block briefly ([nativeLoadGame], [nativeSetPaused], [nativeFlushSram]): call those off the
 * main thread.
 */
object NativeBridge {
    /** File name of the emulator core library built by the :core-bsnes module. */
    const val CORE_LIBRARY = "libbsnes_libretro.so"

    init {
        System.loadLibrary("denfrontend")
    }

    // Core & game lifecycle. The String results are null on success, an error message otherwise.
    @JvmStatic external fun nativeInit(coreLibrary: String, systemDir: String, saveDir: String): String?
    @JvmStatic external fun nativeLoadGame(romPath: String): String?
    @JvmStatic external fun nativeUnloadGame()
    @JvmStatic external fun nativeStart()
    @JvmStatic external fun nativeStop()
    @JvmStatic external fun nativeSetPaused(paused: Boolean)
    @JvmStatic external fun nativeReset()
    @JvmStatic external fun nativeFlushSram(): Boolean
    @JvmStatic external fun nativeSetSpeed(multiplier: Int)
    @JvmStatic external fun nativeSetOption(key: String, value: String)
    @JvmStatic external fun nativeFps(): Double
    @JvmStatic external fun nativeSampleRate(): Double
    @JvmStatic external fun nativeFramesRun(): Long

    // Save states (file path), thumbnails, cheats.
    /** null on success, else an error message. */
    @JvmStatic external fun nativeSaveState(path: String): String?
    /** null on success, else an error message. Never overwrites a newer battery save. */
    @JvmStatic external fun nativeLoadState(path: String): String?
    /** [width, height, ARGB pixels...] of the last frame, or null. */
    @JvmStatic external fun nativeCaptureFrame(): IntArray?
    /** Replaces the active cheats. Codes must come from CheatCodes (normalised, one per entry). */
    @JvmStatic external fun nativeSetCheats(codes: Array<String>)

    // Rewind: hold to play backwards. History lives in a fixed memory budget.
    @JvmStatic external fun nativeSetRewinding(held: Boolean)
    @JvmStatic external fun nativeSetRewindEnabled(enabled: Boolean)
    @JvmStatic external fun nativeSetRewindConfig(budgetMb: Int, snapshotInterval: Int)
    @JvmStatic external fun nativeRewindSeconds(): Double
    @JvmStatic external fun nativeRewindCaptureMicros(): Int

    // Input: [mask] uses the SnesButton bits.
    @JvmStatic external fun nativeSetButtons(port: Int, mask: Int)
    /** PadBits that auto-fire while held (15 presses a second). */
    @JvmStatic external fun nativeSetTurbo(mask: Int)
    /** What's plugged into SNES port [port] (0/1): a libretro device id (PortDevice.nativeId). */
    @JvmStatic external fun nativeSetPortDevice(port: Int, device: Int)
    /** Super Scope aim (-0x7FFF..0x7FFF across the picture), screen touched, extra buttons. */
    @JvmStatic external fun nativeSetPointer(x: Int, y: Int, down: Boolean, buttons: Int)
    @JvmStatic external fun nativeAddMouseMotion(dx: Int, dy: Int)
    @JvmStatic external fun nativeSetMouseButtons(buttons: Int)
    /** Where the picture was last drawn on the surface: [x, y, width, height] in pixels. */
    @JvmStatic external fun nativeViewport(): IntArray

    // Video, called on the GLSurfaceView render thread.
    @JvmStatic external fun nativeSurfaceCreated()
    @JvmStatic external fun nativeSurfaceChanged(width: Int, height: Int)
    @JvmStatic external fun nativeDrawFrame()
    @JvmStatic external fun nativeSetAspectMode(mode: Int)
    @JvmStatic external fun nativeSetIntegerScale(enabled: Boolean)
    @JvmStatic external fun nativeSetShader(shader: Int)
    /** Picture size 50-100 % and position (0 top, 0.5 centre, 1 bottom). Any thread. */
    @JvmStatic external fun nativeSetPicturePlacement(sizePercent: Int, position: Float)

    // Audio
    @JvmStatic external fun nativeSetVolume(percent: Int)
    @JvmStatic external fun nativeSetLargeAudioBuffer(large: Boolean)

    // Test helpers (instrumented tests only; the emulation thread must be stopped).
    @JvmStatic external fun nativeRunFramesForTest(count: Int)
    /** [width, height, distinctColors, hash] of the newest frame. */
    @JvmStatic external fun nativeLatestFrameInfoForTest(): IntArray
    /** Needs a current GLES 3 context. Returns [programsOkMask (0b1111 = all 4), glError]. */
    @JvmStatic external fun nativeCompileShadersForTest(): IntArray
    /** Drains queued audio; returns [frames, rms]. */
    @JvmStatic external fun nativeDrainAudioForTest(): DoubleArray
}
