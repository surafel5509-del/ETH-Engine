package com.nexus.studio.render

import android.graphics.Bitmap
import android.opengl.GLES30
import com.nexus.studio.gl.Frustum
import com.nexus.studio.gl.ShaderProgram
import nexus.core.math.BoundingBox
import nexus.core.math.Mat4
import nexus.core.math.Vec3
import nexus.core.scene.ShadingMode
import nexus.core.scene.ViewPreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.sin

/**
 * OpenGL ES 3.0 viewport renderer. All GL calls happen on the host's GL thread
 * (see [GlViewportView]). State arrives via [pushSnapshot] (deep copy); GPU buffers
 * rebuild only when an object's geometryVersion changes. Transforms/selection/materials
 * are pure uniforms.
 *
 * Lifecycle (called by the host, never concurrently):
 *   onSurfaceCreated() -> onSurfaceChanged(w, h) -> onDrawFrame()* -> done
 */
class ViewportRenderer {

    /** Set by the hosting view (GLSurfaceView::requestRender). Required for captures to run. */
    @Volatile var onRequestRender: (() -> Unit)? = null

    /** Non-null when the GL context could not be initialised (shader compile, OOM, ...). */
    @Volatile var initError: String? = null; private set

    // --- on-screen diagnostics (shown when the user toggles viewport stats) ---
    @Volatile var framesRendered: Long = 0; private set
    @Volatile var drawCalls: Long = 0; private set
    @Volatile var lastFrameError: String? = null; private set
    @Volatile var glRendererInfo: String = ""; private set
    @Volatile var lastFrameMs: Float = 0f; private set
    private var frameDrawCalls = 0
    private fun countDraw() { frameDrawCalls++ }

    /** Invoked on the GL thread the first time initialisation fails. */
    var onInitError: ((String) -> Unit)? = null
    private var initErrorReported = false

    fun reportInitError(message: String, t: Throwable) {
        initError = message
        android.util.Log.e("ViewportRenderer", message, t)
        if (!initErrorReported) {
            initErrorReported = true
            try { onInitError?.invoke("$message (${t.message})") } catch (_: Throwable) {}
        }
    }

    @Volatile private var snapshot: ViewportSnapshot? = null
    @Volatile private var captureRequest: CaptureRequest? = null

    private class CaptureRequest(
        val width: Int, val height: Int, val transparent: Boolean,
        val latch: CountDownLatch, val out: AtomicReference<Bitmap?>
    )

    private val gpuObjects = HashMap<String, GpuMesh>()

    private var objectProgram: ShaderProgram? = null
    private var shadowProgram: ShaderProgram? = null
    private var unlitProgram: ShaderProgram? = null
    private var particleProgram: ShaderProgram? = null

    private var gridVbo = 0
    private var gridLineCount = 0
    private var axisVbo = 0
    private var circleVbo = 0
    private var coneVbo = 0
    private var coneVertexCount = 0
    private var shaftVbo = 0

    private var particleVbo = 0

    private var shadowFbo = 0
    private var shadowTex = 0
    private var shadowDepth = 0
    private val shadowSize = 1024

    private var width = 1
    private var height = 1

    fun pushSnapshot(s: ViewportSnapshot) {
        snapshot = s
    }

    /** Render the current scene at [w]x[h] and return a Bitmap, or null on failure. Blocks the caller briefly. */
    fun captureFrame(w: Int, h: Int, transparent: Boolean): Bitmap? {
        val latch = CountDownLatch(1)
        val out = AtomicReference<Bitmap?>(null)
        captureRequest = CaptureRequest(w.coerceIn(64, 4096), h.coerceIn(64, 4096), transparent, latch, out)
        onRequestRender?.invoke()
        latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
        return out.get()
    }

    // ---------------------------------------------------------- surface lifecycle

    fun onSurfaceCreated() {
        try {
            glRendererInfo = listOfNotNull(
                GLES30.glGetString(GLES30.GL_RENDERER),
                GLES30.glGetString(GLES30.GL_VERSION)
            ).joinToString(" · ")
            GLES30.glClearColor(0.082f, 0.094f, 0.118f, 1f)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)

            objectProgram = ShaderProgram(Shaders.OBJECT_VERTEX, Shaders.OBJECT_FRAGMENT)
            shadowProgram = ShaderProgram(Shaders.SHADOW_VERTEX, Shaders.SHADOW_FRAGMENT)
            unlitProgram = ShaderProgram(Shaders.UNLIT_VERTEX, Shaders.UNLIT_FRAGMENT)
            particleProgram = ShaderProgram(Shaders.PARTICLE_VERTEX, Shaders.PARTICLE_FRAGMENT)

            buildGrid()
            buildAxes()
            buildCircle()
            buildCone()
            buildShaft()
            buildParticleVbo()
            buildShadowFbo()
        } catch (t: Throwable) {
            // A GL initialisation failure must never kill the process (driver-dependent).
            reportInitError("3D engine failed to start on this GPU/driver", t)
        }
    }

    fun onSurfaceChanged(w: Int, h: Int) {
        try {
            width = w.coerceAtLeast(1); height = h.coerceAtLeast(1)
            GLES30.glViewport(0, 0, width, height)
        } catch (t: Throwable) {
            reportInitError("Viewport failed to resize GL surfaces", t)
        }
    }

    // ---------------------------------------------------------- static geometry

    private fun makeStaticVbo(data: FloatArray): Int {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0])
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data); buf.flip()
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
        return ids[0]
    }

    private fun buildGrid() {
        val lines = mutableListOf<Float>()
        val extent = 20
        var i = -extent
        while (i <= extent) {
            val major = i % 5 == 0
            val alpha = if (major) 0.5f else 0.22f
            lines.addAll(listOf(i.toFloat(), 0f, -extent.toFloat(), alpha, i.toFloat(), 0f, extent.toFloat(), alpha))
            lines.addAll(listOf(-extent.toFloat(), 0f, i.toFloat(), alpha, extent.toFloat(), 0f, i.toFloat(), alpha))
            i++
        }
        gridLineCount = lines.size / 4
        gridVbo = makeStaticVbo(lines.toFloatArray())
    }

    private fun buildAxes() {
        // X red, Y green, Z blue — long axis lines through origin
        axisVbo = makeStaticVbo(floatArrayOf(
            -20f, 0f, 0f, 1f, 0f, 0f,  20f, 0f, 0f, 1f, 0f, 0f,
            0f, -20f, 0f, 0f, 1f, 0f,  0f, 20f, 0f, 0f, 1f, 0f,
            0f, 0f, -20f, 0f, 0f, 1f,  0f, 0f, 20f, 0f, 0f, 1f
        ))
    }

    private fun buildCircle() {
        val segments = 48
        val pts = mutableListOf<Float>()
        for (i in 0 until segments) {
            val a0 = 2.0 * Math.PI * i / segments
            val a1 = 2.0 * Math.PI * (i + 1) / segments
            pts.addAll(listOf(cos(a0).toFloat(), sin(a0).toFloat(), 0f, cos(a1).toFloat(), sin(a1).toFloat(), 0f))
        }
        circleVbo = makeStaticVbo(pts.toFloatArray())
    }

    private fun buildCone() {
        // cone pointing +X: tip at (1.15, 0, 0), base circle radius 0.055 at x = 0.88
        val segments = 14
        val pts = mutableListOf<Float>()
        val tip = floatArrayOf(1.15f, 0f, 0f)
        for (i in 0 until segments) {
            val a0 = 2.0 * Math.PI * i / segments
            val a1 = 2.0 * Math.PI * (i + 1) / segments
            val b0 = floatArrayOf(0.88f, (0.055 * cos(a0)).toFloat(), (0.055 * sin(a0)).toFloat())
            val b1 = floatArrayOf(0.88f, (0.055 * cos(a1)).toFloat(), (0.055 * sin(a1)).toFloat())
            pts.addAll(tip.toList()); pts.addAll(b0.toList()); pts.addAll(b1.toList())
        }
        coneVertexCount = pts.size / 3
        coneVbo = makeStaticVbo(pts.toFloatArray())
    }

    private fun buildShaft() {
        shaftVbo = makeStaticVbo(floatArrayOf(0f, 0f, 0f, 0.86f, 0f, 0f))
    }

    private fun buildParticleVbo() {
        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        particleVbo = ids[0]
    }

    private fun buildShadowFbo() {
        val tex = IntArray(1)
        GLES30.glGenTextures(1, tex, 0)
        shadowTex = tex[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, shadowSize, shadowSize, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        // GL_CLAMP_TO_BORDER needs OES_texture_border_clamp (optional on ES3); GL_CLAMP_TO_EDGE is guaranteed
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        val fbo = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        shadowFbo = fbo[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    // ---------------------------------------------------------- buffer sync

    private fun syncGpuBuffers(snap: ViewportSnapshot) {
        val alive = HashSet<String>()
        for (obj in snap.objects) {
            alive.add(obj.id)
            var mesh = gpuObjects[obj.id]
            if (mesh == null) {
                mesh = GpuMesh()
                gpuObjects[obj.id] = mesh
            }
            if (mesh.geometryVersion != obj.geometryVersion) {
                mesh.build(obj.positions, obj.normals, obj.uvs, obj.triIndices, obj.wireIndices, obj.geometryVersion)
            }
        }
        val iter = gpuObjects.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.key !in alive) { entry.value.delete(); iter.remove() }
        }
    }

    // ---------------------------------------------------------- camera helpers

    private fun orbitViewProjection(snap: ViewportSnapshot, aspect: Float): Pair<Mat4, Mat4> {
        val target = snap.orbitTarget
        val yaw = Math.toRadians(snap.orbitYawDeg.toDouble())
        val pitch = Math.toRadians(snap.orbitPitchDeg.toDouble())
        val dist = snap.orbitDistance.coerceAtLeast(0.25f)
        val eye = target + Vec3(
            (dist * cos(pitch) * sin(yaw)).toFloat(),
            (dist * sin(pitch)).toFloat(),
            (dist * cos(pitch) * cos(yaw)).toFloat()
        )
        val view = Mat4.lookAt(eye, target, Vec3.UP)
        val proj = Mat4.perspective(snap.orbitFovDeg, aspect, 0.1f, 500f)
        return view to proj
    }

    private fun Mat4.toNormalMatrix3(): FloatArray {
        val inv = this.invert()
        // normal matrix = transpose(inverse(upper 3x3))
        return floatArrayOf(
            inv[0, 0], inv[0, 1], inv[0, 2],
            inv[1, 0], inv[1, 1], inv[1, 2],
            inv[2, 0], inv[2, 1], inv[2, 2]
        )
    }

    private fun worldBounds(snap: ViewportSnapshot): BoundingBox {
        var bb = BoundingBox.empty()
        for (o in snap.objects) {
            if (!o.visible) continue
            val corners = listOf(
                Vec3(o.boundsMin.x, o.boundsMin.y, o.boundsMin.z), Vec3(o.boundsMax.x, o.boundsMin.y, o.boundsMin.z),
                Vec3(o.boundsMin.x, o.boundsMax.y, o.boundsMin.z), Vec3(o.boundsMax.x, o.boundsMax.y, o.boundsMin.z),
                Vec3(o.boundsMin.x, o.boundsMin.y, o.boundsMax.z), Vec3(o.boundsMax.x, o.boundsMin.y, o.boundsMax.z),
                Vec3(o.boundsMin.x, o.boundsMax.y, o.boundsMax.z), Vec3(o.boundsMax.x, o.boundsMax.y, o.boundsMax.z)
            ).map { o.model.transformPoint(it) }
            bb = bb + BoundingBox.ofPoints(corners)
        }
        return if (bb.isEmpty()) BoundingBox(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f)) else bb
    }

    private fun directionalShadowMatrix(snap: ViewportSnapshot, light: LightSnapshot): Mat4 {
        val bb = worldBounds(snap)
        val center = bb.center
        val extent = maxOf(bb.extents.x, maxOf(bb.extents.y, bb.extents.z)).coerceAtLeast(2f)
        val dir = light.direction.normalized()
        val lightPos = center - dir * (extent * 3f + 10f)
        val up = if (kotlin.math.abs(dir.y) > 0.95f) Vec3(1f, 0f, 0f) else Vec3.UP
        val view = Mat4.lookAt(lightPos, center, up)
        val proj = Mat4.orthographic(extent * 2.4f, extent * 2.4f, 0.1f, extent * 6f + 20f)
        return proj * view
    }

    // ---------------------------------------------------------- frame render

    fun onDrawFrame() {
        if (initError != null) {
            val capture0 = captureRequest
            if (capture0 != null) { capture0.latch.countDown(); captureRequest = null }
            return   // keep the process alive; the host shows an error panel
        }
        val snap = snapshot
        val capture = captureRequest
        if (snap == null) {
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            framesRendered++
            if (capture != null) { capture.latch.countDown(); captureRequest = null }
            return
        }
        frameDrawCalls = 0
        val t0 = System.nanoTime()
        try {
            syncGpuBuffers(snap)

            if (capture != null) {
                renderIntoCapture(snap, capture)
                captureRequest = null
                framesRendered++
                return
            }

            GLES30.glViewport(0, 0, width, height)
            val aspect = width.toFloat() / height.toFloat()
            drawScene(snap, aspect, width, height, transparentBackground = false)
            lastFrameError = null
        } catch (t: Throwable) {
            // GL driver exceptions must not tear down the whole app.
            lastFrameError = (t::class.simpleName ?: "Error") + ": " + (t.message ?: "unknown error")
            android.util.Log.e("ViewportRenderer", "Draw frame failed", t)
            if (capture != null) { capture.latch.countDown(); captureRequest = null }
        } finally {
            drawCalls += frameDrawCalls
            framesRendered++
            lastFrameMs = (System.nanoTime() - t0) / 1_000_000f
        }
    }

    private fun renderIntoCapture(snap: ViewportSnapshot, capture: CaptureRequest) {
        val fbo = IntArray(1); val tex = IntArray(1); val depth = IntArray(1)
        GLES30.glGenFramebuffers(1, fbo, 0)
        GLES30.glGenTextures(1, tex, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, capture.width, capture.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glGenRenderbuffers(1, depth, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depth[0])
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, capture.width, capture.height)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex[0], 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depth[0])
        GLES30.glViewport(0, 0, capture.width, capture.height)

        drawScene(snap, capture.width.toFloat() / capture.height.toFloat(), capture.width, capture.height, capture.transparent)

        // read pixels
        val buf = ByteBuffer.allocateDirect(capture.width * capture.height * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(0, 0, capture.width, capture.height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
        buf.rewind()
        val bitmap = Bitmap.createBitmap(capture.width, capture.height, Bitmap.Config.ARGB_8888)
        // GL rows are bottom-up: flip
        val row = capture.width * 4
        val bytes = ByteArray(buf.remaining())
        buf.get(bytes)
        val flipped = ByteArray(bytes.size)
        for (y in 0 until capture.height) {
            System.arraycopy(bytes, (capture.height - 1 - y) * row, flipped, y * row, row)
        }
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(flipped))

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glDeleteFramebuffers(1, fbo, 0)
        GLES30.glDeleteTextures(1, tex, 0)
        GLES30.glDeleteRenderbuffers(1, depth, 0)
        GLES30.glViewport(0, 0, width, height)

        capture.out.set(bitmap)
        capture.latch.countDown()
    }

    private fun drawScene(snap: ViewportSnapshot, aspect: Float, viewportW: Int, viewportH: Int, transparentBackground: Boolean) {
        // clear
        if (transparentBackground) {
            GLES30.glClearColor(0f, 0f, 0f, 0f)
        } else {
            when (snap.shadingMode) {
                ShadingMode.WIREFRAME -> GLES30.glClearColor(0.055f, 0.06f, 0.075f, 1f)
                else -> GLES30.glClearColor(0.082f, 0.094f, 0.118f, 1f)
            }
        }
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val (view, proj) = if (snap.useOrbitCamera) orbitViewProjection(snap, aspect)
        else snap.cameraView to snap.cameraProjection
        val viewProj = proj * view
        val cameraEyeExact = if (snap.useOrbitCamera) {
            val target = snap.orbitTarget
            val yaw = Math.toRadians(snap.orbitYawDeg.toDouble())
            val pitch = Math.toRadians(snap.orbitPitchDeg.toDouble())
            val dist = snap.orbitDistance.toDouble()
            target + Vec3((dist * cos(pitch) * sin(yaw)).toFloat(), (dist * sin(pitch)).toFloat(), (dist * cos(pitch) * cos(yaw)).toFloat())
        } else {
            val inv = view.invert()
            Vec3(inv[3, 0], inv[3, 1], inv[3, 2])
        }

        // shadow pass
        val shadowLightIndex = snap.lights.indexOfFirst { it.type == 0 && it.castShadows }
        val shadowActive = snap.qualityShadows && shadowLightIndex >= 0 && snap.shadingMode != ShadingMode.WIREFRAME && !transparentBackground
        var lightSpace = Mat4.identity()
        if (shadowActive) {
            lightSpace = directionalShadowMatrix(snap, snap.lights[shadowLightIndex])
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, shadowSize, shadowSize)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glColorMask(false, false, false, false)
            shadowProgram!!.use()
            for (obj in snap.objects) {
                if (!obj.visible) continue
                shadowProgram!!.setMat4("uModel", obj.model.elements)
                shadowProgram!!.setMat4("uLightSpace", lightSpace.elements)
                gpuObjects[obj.id]?.let { countDraw(); it.drawDepthOnly() }
            }
            GLES30.glColorMask(true, true, true, true)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewportW, viewportH)
        }

        // main opaque pass
        val useShadow = shadowActive
        objectProgram!!.use()
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)

        val frustum = Frustum(viewProj)
        val objectsToDraw = snap.objects.filter { it.visible }
        for (obj in objectsToDraw) {
            val bb = BoundingBox(obj.boundsMin, obj.boundsMax)
            val corners = listOf(
                Vec3(bb.min.x, bb.min.y, bb.min.z), Vec3(bb.max.x, bb.min.y, bb.min.z),
                Vec3(bb.min.x, bb.max.y, bb.min.z), Vec3(bb.max.x, bb.max.y, bb.min.z),
                Vec3(bb.min.x, bb.min.y, bb.max.z), Vec3(bb.max.x, bb.min.y, bb.max.z),
                Vec3(bb.min.x, bb.max.y, bb.max.z), Vec3(bb.max.x, bb.max.y, bb.max.z)
            ).map { obj.model.transformPoint(it) }
            if (!frustum.intersects(BoundingBox.ofPoints(corners))) continue

            val mesh = gpuObjects[obj.id] ?: continue
            val p = objectProgram!!
            p.setMat4("uModel", obj.model.elements)
            p.setMat4("uNormalMatrix", obj.model.toNormalMatrix3())
            p.setMat4("uViewProj", viewProj.elements)
            p.setMat4("uLightSpace", lightSpace.elements)
            p.setVec3("uViewPos", cameraEyeExact.x, cameraEyeExact.y, cameraEyeExact.z)
            p.setVec3("uBaseColor", obj.material.baseColor.x, obj.material.baseColor.y, obj.material.baseColor.z)
            p.setFloat("uMetallic", obj.material.metallic)
            p.setFloat("uRoughness", obj.material.roughness)
            p.setFloat("uSpecular", obj.material.specular)
            p.setVec3("uEmission", obj.material.emission.x, obj.material.emission.y, obj.material.emission.z)
            p.setFloat("uEmissionStrength", obj.material.emissionStrength)
            p.setFloat("uAlpha", obj.material.alpha)
            p.setFloat("uSelected", if (obj.selected) 1f else 0f)
            p.setVec3("uAmbient", snap.ambient.x, snap.ambient.y, snap.ambient.z)
            p.setInt("uShadingMode", when (snap.shadingMode) {
                ShadingMode.SOLID -> 0; ShadingMode.MATERIAL_PREVIEW -> 1; ShadingMode.RENDERED -> 2; ShadingMode.WIREFRAME -> 3
            })
            // lights
            p.setInt("uLightCount", snap.lights.size.coerceAtMost(8))
            for (i in 0 until 8) {
                if (i < snap.lights.size) {
                    val L = snap.lights[i]
                    p.setVec4("uLightPosDir[$i]",
                        if (L.type == 0) L.direction.x else L.position.x,
                        if (L.type == 0) L.direction.y else L.position.y,
                        if (L.type == 0) L.direction.z else L.position.z,
                        L.type.toFloat())
                    p.setVec4("uLightColor[$i]", L.color.x, L.color.y, L.color.z, L.intensity)
                    p.setVec4("uSpotParams[$i]", L.cosInner, L.cosOuter, L.range, if (L.castShadows) 1f else 0f)
                    p.setVec3("uSpotDir[$i]", L.direction.x, L.direction.y, L.direction.z)
                }
            }
            p.setInt("uUseShadow", if (useShadow) shadowLightIndex else -1)
            if (useShadow) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
                p.setInt("uShadowMap", 0)
            }
            if (obj.material.doubleSided) GLES30.glDisable(GLES30.GL_CULL_FACE) else GLES30.glEnable(GLES30.GL_CULL_FACE)
            if (obj.material.alpha < 0.999f) {
                GLES30.glEnable(GLES30.GL_BLEND)
                GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
                GLES30.glDepthMask(false)
            } else {
                GLES30.glDisable(GLES30.GL_BLEND)
                GLES30.glDepthMask(true)
            }
            countDraw()
            if (snap.shadingMode == ShadingMode.WIREFRAME) {
                // dark unlit base so wires read
                drawUnlit(viewProj * obj.model, obj.model, Vec3(0.09f, 0.095f, 0.11f), 1f, mesh, triangles = true)
            } else {
                mesh.drawTriangles()
            }
            GLES30.glDepthMask(true)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glDisable(GLES30.GL_BLEND)
        }

        // wireframe overlay for selected objects / all in wireframe mode
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        if (snap.shadingMode == ShadingMode.WIREFRAME) {
            for (obj in objectsToDraw) {
                gpuObjects[obj.id]?.let { mesh ->
                    drawWire(viewProj * obj.model, obj.model, mesh, Vec3(0.62f, 0.66f, 0.72f), 0.9f)
                }
            }
        } else {
            for (obj in objectsToDraw) {
                if (!obj.selected) continue
                gpuObjects[obj.id]?.let { mesh ->
                    drawWire(viewProj * obj.model, obj.model, mesh, Vec3(0.24f, 0.86f, 0.59f), 1f)
                }
            }
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        if (snap.showGrid && !transparentBackground) drawGridAndAxes(viewProj)

        // particles (additive)
        if (snap.particles.isNotEmpty()) drawParticles(snap, viewProj, viewportH)

        if (snap.showGizmo && !transparentBackground) drawGizmo(snap, viewProj)
    }

    private fun drawUnlit(mvp: Mat4, model: Mat4, color: Vec3, alpha: Float, mesh: GpuMesh, triangles: Boolean) {
        // draws filled mesh via unlit program (used for wireframe-mode base)
        // reuse drawWirepath by temporarily swapping program state
        val p = unlitProgram!!
        // need a VAO with positions; GpuMesh draws with bound VAO — unlit uses attrib 0 only, compatible
        // We bind manually:
        p.use()
        p.setMat4("uMvp", mvp.elements)
        p.setVec4("uColor", color.x, color.y, color.z, alpha)
        mesh.drawTriangles()
    }

    private fun drawWire(mvp: Mat4, model: Mat4, mesh: GpuMesh, color: Vec3, alpha: Float) {
        val p = unlitProgram!!
        p.use()
        p.setMat4("uMvp", mvp.elements)
        p.setVec4("uColor", color.x, color.y, color.z, alpha)
        mesh.drawWireframe()
    }

    private fun drawGridAndAxes(viewProj: Mat4) {
        val p = unlitProgram!!
        p.use()
        p.setMat4("uMvp", viewProj.elements)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 16, 0)   // position (w/ alpha in w? we packed 4 floats: xyz + alpha)
        // grid lines carry per-vertex alpha in 4th component; split manual draws
        // Simpler: draw minor+axes with vertex colors packed in vec4 at stride 16
        // Draw grid as single color (alpha baked per-vertex ignored): use two passes? Keep single draw with color 0.28 gray.
        p.setVec4("uColor", 0.30f, 0.33f, 0.38f, 1f)
        countDraw()
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, gridLineCount)

        // axes
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, axisVbo)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 0)
        // draw each axis separately with its color (offset by 2 floats color)
        p.setVec4("uColor", 0.90f, 0.29f, 0.31f, 1f)
        countDraw()
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 48)
        p.setVec4("uColor", 0.24f, 0.86f, 0.59f, 1f)
        countDraw()
        GLES30.glDrawArrays(GLES30.GL_LINES, 2, 2)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 24, 96)
        p.setVec4("uColor", 0.25f, 0.56f, 0.88f, 1f)
        countDraw()
        GLES30.glDrawArrays(GLES30.GL_LINES, 4, 2)
    }

    private fun drawParticles(snap: ViewportSnapshot, viewProj: Mat4, viewportH: Int) {
        val p = particleProgram!!
        p.use()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)

        var total = 0
        for (ps in snap.particles) total += ps.count
        if (total == 0) return

        // interleave [pos(3), color(3), size(1)] into one buffer
        val inter = FloatArray(total * 7)
        var offset = 0
        for (ps in snap.particles) {
            for (i in 0 until ps.count) {
                inter[offset++] = ps.positions[i * 3]
                inter[offset++] = ps.positions[i * 3 + 1]
                inter[offset++] = ps.positions[i * 3 + 2]
                inter[offset++] = ps.colors[i * 3]
                inter[offset++] = ps.colors[i * 3 + 1]
                inter[offset++] = ps.colors[i * 3 + 2]
                inter[offset++] = ps.sizes[i]
            }
        }
        val buf = ByteBuffer.allocateDirect(inter.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(inter); buf.flip()
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, inter.size * 4, buf, GLES30.GL_DYNAMIC_DRAW)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)   // additive
        GLES30.glDepthMask(false)
        p.setMat4("uViewProj", viewProj.elements)
        p.setFloat("uViewportHeight", viewportH.toFloat())
        p.setFloat("uPixelRatio", 1f)
        // attributes: location 0 pos(3), 1 color(3), 2 size(1); stride 28
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 28, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 28, 12)
        GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, 28, 24)
        countDraw()
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, total)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
    }

    private fun drawGizmo(snap: ViewportSnapshot, viewProj: Mat4) {
        val center = snap.gizmoCenter
        val target = if (snap.useOrbitCamera) snap.orbitTarget else center
        val dist = (if (snap.useOrbitCamera) snap.orbitDistance else 6f).coerceAtLeast(0.5f)
        val scale = dist * 0.16f
        val translate = Mat4.translation(center) * Mat4.scale(Vec3(scale, scale, scale))

        val p = unlitProgram!!
        p.use()
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        val rotations = arrayOf(
            Mat4.identity(),                                       // +X
            Mat4.rotationZ((Math.PI / 2.0).toFloat()),             // +Y (maps +X to +Y)
            Mat4.rotationY((-Math.PI / 2.0).toFloat())             // +Z (maps +X to +Z)
        )
        val colors = arrayOf(
            Vec3(0.90f, 0.29f, 0.31f),
            Vec3(0.24f, 0.86f, 0.59f),
            Vec3(0.25f, 0.56f, 0.88f)
        )

        if (snap.gizmoMode == GizmoMode.MOVE || snap.gizmoMode == GizmoMode.SCALE) {
            for (axis in 0 until 3) {
                val model = translate * rotations[axis]
                val mvp = viewProj * model
                p.setMat4("uMvp", mvp.elements)
                p.setVec4("uColor", colors[axis].x, colors[axis].y, colors[axis].z, 1f)
                // shaft line
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, shaftVbo)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
                if (snap.gizmoMode == GizmoMode.MOVE) {
                    // cone head
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, coneVbo)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, coneVertexCount)
                } else {
                    // scale cube head (draw cone too but smaller look) — reuse cone for simplicity
                    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, coneVbo)
                    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
                    GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, coneVertexCount)
                }
            }
        } else if (snap.gizmoMode == GizmoMode.ROTATE) {
            val ringRotations = arrayOf(
                Mat4.rotationY((Math.PI / 2.0).toFloat()),  // ring in YZ plane (normal X)
                Mat4.rotationX((Math.PI / 2.0).toFloat()),  // ring in XZ plane (normal Y)
                Mat4.identity()                              // ring in XY plane (normal Z)
            )
            for (axis in 0 until 3) {
                val model = translate * ringRotations[axis]
                val mvp = viewProj * model
                p.setMat4("uMvp", mvp.elements)
                p.setVec4("uColor", colors[axis].x, colors[axis].y, colors[axis].z, 1f)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, circleVbo)
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 0, 0)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, 96)
            }
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }
}
