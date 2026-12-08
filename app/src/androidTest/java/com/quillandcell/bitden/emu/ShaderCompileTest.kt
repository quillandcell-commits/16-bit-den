package com.quillandcell.bitden.emu

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compiles and draws with every shader (Pixel, Sharp Bilinear, CRT, LCD) on this device's real
 * GPU, using an off-screen OpenGL ES 3 context. Catches GLSL problems specific to Mali / Adreno
 * / PowerVR drivers before a player ever sees a black screen.
 */
@RunWith(AndroidJUnit4::class)
class ShaderCompileTest {

    @Test
    fun allShadersCompileAndDraw() {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        assertTrue(EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1))
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val attribs = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_NONE,
        )
        assertTrue(EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) && count[0] > 0)
        val config = configs[0]!!
        val context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        val surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 512, EGL14.EGL_HEIGHT, 448, EGL14.EGL_NONE), 0)
        try {
            assertTrue(EGL14.eglMakeCurrent(display, surface, surface, context))
            val (okMask, glError) = NativeBridge.nativeCompileShadersForTest().toList()
            assertEquals("shader programs that compiled (bit per shader; logcat tag 16BitDen has the errors)", 0b1111, okMask)
            assertEquals("GL error while drawing", 0, glError)
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
    }
}
