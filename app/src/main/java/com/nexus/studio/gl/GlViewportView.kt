package com.nexus.studio.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.TextureView
import com.nexus.studio.render.ViewportRenderer

/**
 * OpenGL ES 3.0 viewport rendered into a [TextureView].
 *
 * Why not GLSurfaceView: GLSurfaceView composites through a separate Surface
 * punched underneath the window. On some devices that hole/size interplay
 * leaves large regions of the window uncomposited (black), and the GL surface
 * itself can end up showing only a stale frame. A TextureView is an ordinary
 * view: its GL output is drawn into the same hardware layer as everything
 * else, so the toolbar, tool rail and panels can never be eaten by surface
 * punch-through or z-order artifacts, and dialogs/overlays sit above the
 * viewport naturally.
 *
 * Threading: all EGL/GL calls happen on this view's private GL thread.
 * [requestDraw] is WHEN_DIRTY semantics — coalesced, callable from any thread.
 */
class GlViewportView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private var renderer: ViewportRenderer? = null
    private var glThread: GlThread? = null
    private val lock = Object()

    @Volatile private var frameRequested = false
    @Volatile private var running = false
    @Volatile private var pendingWidth = 0
    @Volatile private var pendingHeight = 0
    @Volatile private var sizeChanged = false

    init {
        surfaceTextureListener = this
    }

    /** Bind the renderer once. Must be called before the surface becomes available. */
    fun initRenderer(renderer: ViewportRenderer) {
        check(this.renderer == null) { "initRenderer called twice" }
        this.renderer = renderer
        renderer.onRequestRender = { requestDraw() }
    }

    /** WHEN_DIRTY: schedule a single frame. Safe from any thread, coalesces bursts. */
    fun requestDraw() {
        synchronized(lock) {
            frameRequested = true
            lock.notifyAll()
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        startGlThread(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        synchronized(lock) {
            pendingWidth = width
            pendingHeight = height
            sizeChanged = true
            frameRequested = true
            lock.notifyAll()
        }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopGlThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun startGlThread(surface: SurfaceTexture, width: Int, height: Int) {
        val r = renderer ?: return
        stopGlThread()
        running = true
        frameRequested = true
        glThread = GlThread(r, surface, width, height).also {
            it.name = "NexusGlThread"
            it.start()
        }
    }

    private fun stopGlThread() {
        if (glThread == null) return
        running = false
        synchronized(lock) { lock.notifyAll() }
        try {
            glThread?.join(2000)
        } catch (_: InterruptedException) {
            // keep teardown best-effort; EGL teardown happens on the GL thread
        }
        glThread = null
    }

    override fun onDetachedFromWindow() {
        stopGlThread()
        super.onDetachedFromWindow()
    }

    private inner class GlThread(
        private val renderer: ViewportRenderer,
        private val surface: SurfaceTexture,
        startWidth: Int,
        startHeight: Int
    ) : Thread() {

        @Volatile private var w = startWidth.coerceAtLeast(1)
        @Volatile private var h = startHeight.coerceAtLeast(1)

        override fun run() {
            var display = EGL14.EGL_NO_DISPLAY
            var context = EGL14.EGL_NO_CONTEXT
            var eglSurface = EGL14.EGL_NO_SURFACE
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
                val ver = IntArray(2)
                check(EGL14.eglInitialize(display, ver, 0, ver, 1)) { "eglInitialize failed" }

                val configAttribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, 0x00000040,  // EGL_OPENGL_ES3_BIT (EGL 1.5)
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 24,
                    EGL14.EGL_STENCIL_SIZE, 8,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val num = IntArray(1)
                check(EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
                    "No EGL ES3 config available"
                }
                val config = configs[0]!!

                val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
                check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed (error ${EGL14.eglGetError()})" }

                surface.setDefaultBufferSize(w, h)
                val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, surfaceAttribs, 0)
                check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed (error ${EGL14.eglGetError()})" }

                check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
                    "eglMakeCurrent failed (error ${EGL14.eglGetError()})"
                }

                renderer.onSurfaceCreated()
                renderer.onSurfaceChanged(w, h)

                while (running) {
                    val shouldDraw = synchronized(lock) {
                        while (running && !frameRequested) {
                            try {
                                lock.wait(33)
                            } catch (_: InterruptedException) {
                                // fall through to re-check the loop condition
                            }
                        }
                        if (!running) {
                            false
                        } else {
                            frameRequested = false
                            if (sizeChanged) {
                                w = pendingWidth.coerceAtLeast(1)
                                h = pendingHeight.coerceAtLeast(1)
                                sizeChanged = false
                                surface.setDefaultBufferSize(w, h)
                                renderer.onSurfaceChanged(w, h)
                            }
                            true
                        }
                    }
                    if (!shouldDraw) break
                    renderer.onDrawFrame()
                    EGL14.eglSwapBuffers(display, eglSurface)
                }
            } catch (t: Throwable) {
                // Report to the renderer so the host can show a proper message instead of a void.
                renderer.reportInitError("3D viewport failed to start on this device", t)
            } finally {
                try {
                    if (display != EGL14.EGL_NO_DISPLAY) {
                        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                        EGL14.eglTerminate(display)
                    }
                } catch (_: Throwable) {
                    // teardown must never crash the process
                }
            }
        }
    }
}
