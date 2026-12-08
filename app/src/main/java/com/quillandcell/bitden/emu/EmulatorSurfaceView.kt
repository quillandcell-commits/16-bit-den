package com.quillandcell.bitden.emu

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * OpenGL ES 3.0 surface that shows the game. All drawing happens in native code
 * (gl_renderer.cpp); this class just forwards the render thread's callbacks.
 * It redraws once per display refresh (vsync) and always shows the newest emulated frame.
 */
@SuppressLint("ViewConstructor")
class EmulatorSurfaceView(context: Context) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = NativeBridge.nativeSurfaceCreated()
            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) = NativeBridge.nativeSurfaceChanged(width, height)
            override fun onDrawFrame(gl: GL10?) = NativeBridge.nativeDrawFrame()
        })
        renderMode = RENDERMODE_CONTINUOUSLY
        keepScreenOn = true
    }
}
