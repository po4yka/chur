package dev.po4yka.chur.app.spirit

import android.content.Context
import android.content.pm.PackageManager
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES30
import com.google.android.filament.Engine

internal fun spiritBackend(context: Context): Engine.Backend? {
    val driver = glDriver ?: return null
    val vulkan11 = context.packageManager.hasSystemFeature(
        PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x00401000,
    )
    return driver.spiritBackend(vulkan11)
}

internal data class SpiritGlDriver(val renderer: String, val version: String, val vertexUniformVectors: Int) {
    fun spiritBackend(vulkan11: Boolean): Engine.Backend? {
        // SwiftShader 4 rejects base_lit_opaque at link time, on Filament's native render thread.
        // The same uniform limit is valid on other drivers; the shader uses uniform blocks.
        val rejectsMaterial = "SwiftShader 4." in version && vertexUniformVectors == 256
        val angleOverSwiftShader = "ANGLE" in renderer && "Vulkan" in renderer && "SwiftShader" in renderer
        return when {
            // With ANGLE over SwiftShader, use its Vulkan driver directly.
            vulkan11 && (rejectsMaterial || angleOverSwiftShader) -> Engine.Backend.VULKAN
            rejectsMaterial -> null
            else -> Engine.Backend.OPENGL
        }
    }
}

private val glDriver by lazy { readGlDriver() }

private fun readGlDriver(): SpiritGlDriver? {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, null, 0, null, 0)) return null
    val previousDisplay = EGL14.eglGetCurrentDisplay()
    val previousContext = EGL14.eglGetCurrentContext()
    val previousDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
    val previousRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
    var context = EGL14.EGL_NO_CONTEXT
    var surface = EGL14.EGL_NO_SURFACE
    var current = false
    try {
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val configAttrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
        if (!EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, 1, count, 0) || count[0] == 0) return null
        val config = configs[0] ?: return null
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        if (context == EGL14.EGL_NO_CONTEXT) return null
        surface = EGL14.eglCreatePbufferSurface(display, config,
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE) return null
        current = EGL14.eglMakeCurrent(display, surface, surface, context)
        if (!current) return null
        val renderer = GLES30.glGetString(GLES30.GL_RENDERER) ?: return null
        val version = GLES30.glGetString(GLES30.GL_VERSION) ?: return null
        val limit = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_VERTEX_UNIFORM_VECTORS, limit, 0)
        return if (limit[0] > 0) SpiritGlDriver(renderer, version, limit[0]) else null
    } finally {
        if (current) EGL14.eglMakeCurrent(
            if (previousDisplay == EGL14.EGL_NO_DISPLAY) display else previousDisplay,
            previousDraw, previousRead, previousContext,
        )
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
        EGL14.eglTerminate(display)
    }
}
