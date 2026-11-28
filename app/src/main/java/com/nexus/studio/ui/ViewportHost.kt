package com.nexus.studio.ui

import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import nexus.core.math.Vec3
import com.nexus.studio.gl.GlViewportView
import com.nexus.studio.render.ViewportRenderer
import com.nexus.studio.ui.theme.NexusColors
import nexus.core.scene.ActiveTool
import com.nexus.studio.viewmodel.EditorMode
import com.nexus.studio.viewmodel.EditorViewModel

/**
 * Hosts the GL viewport inside Compose. Owns no state: every gesture mutates the ViewModel,
 * and every recomposition pushes a fresh deep snapshot to the GL thread (RENDERMODE_WHEN_DIRTY).
 */
@Composable
fun ViewportHost(
    vm: EditorViewModel,
    renderer: ViewportRenderer,
    modifier: Modifier = Modifier,
    orbitSensitivity: Float = 1f
) {
    // If GL initialisation fails on this GPU/driver, show a message instead of killing the app.
    var glError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        var polls = 0
        while (polls < 150) {   // stop after ~30s; GL either worked by then or will via try/catch logs
            val e = renderer.initError
            if (e != null) { glError = e; break }
            delay(200); polls++
        }
    }

    SideEffect {
        renderer.pushSnapshot(vm.buildSnapshot())
    }

    val errorText = glError
    if (errorText != null) {
        Box(modifier = modifier.background(NexusColors.Background).padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("3D VIEWPORT UNAVAILABLE", color = NexusColors.Accent, fontSize = 14.sp)
                Text(errorText, color = NexusColors.TextDim, fontSize = 12.sp)
                Text("The rest of the studio (projects, settings, import/export of files) still works. Update your GPU driver, or try on a device with OpenGL ES 3.0 support.", color = NexusColors.TextFaint, fontSize = 11.sp)
            }
        }
        return
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                GlViewportView(context).apply {
                    initRenderer(renderer)
                    setOnTouchListener { view, event ->
                        handleTouch(view.width, view.height, event, vm, orbitSensitivity)
                        true
                    }
                }
            },
            update = { view ->
                renderer.pushSnapshot(vm.buildSnapshot())
                view.requestDraw()
            }
        )

        // On-device GL diagnostics (toggle the "i" button in the tool rail).
        if (vm.showStats) {
            var tick by remember { mutableStateOf(0L) }
            LaunchedEffect(Unit) {
                while (vm.showStats) { delay(500); tick++ }
            }
            @Suppress("UNUSED_VARIABLE") val t = tick
            Box(
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.TopStart)
                    .background(Color(0xCC000000))
                    .padding(6.dp)
            ) {
                Text(
                    buildString {
                        append("NEXUS GL viewport\n")
                        append(renderer.glRendererInfo.ifEmpty { "gl info pending…" }).append('\n')
                        append("frames ").append(renderer.framesRendered)
                            .append("  draws ").append(renderer.drawCalls)
                            .append("  ").append("%.1f".format(renderer.lastFrameMs)).append("ms\n")
                        append(renderer.lastFrameError?.let { "last error: $it" } ?: "last frame: ok")
                    },
                    color = NexusColors.Accent,
                    fontSize = 9.sp
                )
            }
        }
    }
}

// --------------------------------------------------------------------------
// Gesture state machine (single object per touch session, mutated in place)
// --------------------------------------------------------------------------

private class TouchState {
    var lastX = 0f
    var lastY = 0f
    var movedPx = 0f
    var downTimeMs = 0L
    var dragUndoPushed = false
    var strokeActive = false          // sculpt stroke in progress
    var prevSpan = 0f                 // two-finger pinch baseline
    var prevCentroidX = 0f
    var prevCentroidY = 0f
    // MOVE tool: previous ground-plane hit so we can emit deltas
    var hasPlaneHit = false
    var prevPlaneHitX = 0f
    var prevPlaneHitY = 0f
    var prevPlaneHitZ = 0f
    var rebaseline = false            // set on pointer transitions to skip one delta
}

private val touchState = TouchState()

private fun handleTouch(width: Int, height: Int, event: MotionEvent, vm: EditorViewModel, orbitSensitivity: Float) {
    if (width == 0 || height == 0) return
    val aspect = width.toFloat() / height.toFloat()

    fun pointerSpan(): Float {
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    fun pointerCentroidX(): Float = (event.getX(0) + event.getX(1)) * 0.5f
    fun pointerCentroidY(): Float = (event.getY(0) + event.getY(1)) * 0.5f

    when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            touchState.lastX = event.getX(0); touchState.lastY = event.getY(0)
            touchState.movedPx = 0f
            touchState.downTimeMs = event.eventTime
            touchState.dragUndoPushed = false
            touchState.rebaseline = false
            touchState.hasPlaneHit = false
            touchState.strokeActive = false
            if (vm.editorMode == EditorMode.SCULPT) {
                val ndc = ndc(event.getX(0), event.getY(0), width, height)
                val hit = vm.pickSurfacePoint(ndc.first, ndc.second, aspect)
                if (hit != null) {
                    touchState.strokeActive = true
                    vm.sculptAt(hit, vm.viewForward(), isStrokeStart = true)
                }
            }
        }

        MotionEvent.ACTION_POINTER_DOWN -> {
            // second finger landed: freeze any single-pointer gesture, begin pinch/pan
            touchState.strokeActive = false
            if (event.pointerCount >= 2) {
                touchState.prevSpan = pointerSpan()
                touchState.prevCentroidX = pointerCentroidX()
                touchState.prevCentroidY = pointerCentroidY()
            }
            touchState.rebaseline = true
        }

        MotionEvent.ACTION_MOVE -> {
            when {
                event.pointerCount >= 2 -> {
                    val span = pointerSpan()
                    if (touchState.prevSpan > 1f && span > 1f) {
                        val zoom = touchState.prevSpan / span
                        vm.orbitDistance = (vm.orbitDistance * zoom).coerceIn(1.2f, 60f)
                    }
                    val cx = pointerCentroidX(); val cy = pointerCentroidY()
                    val dx = cx - touchState.prevCentroidX
                    val dy = cy - touchState.prevCentroidY
                    if (!vm.cameraViewActive) panTarget(vm, dx, dy)
                    touchState.prevSpan = span
                    touchState.prevCentroidX = cx; touchState.prevCentroidY = cy
                    touchState.movedPx += kotlin.math.abs(dx) + kotlin.math.abs(dy)
                }

                touchState.rebaseline -> {
                    touchState.lastX = event.getX(0); touchState.lastY = event.getY(0)
                    touchState.rebaseline = false
                }

                vm.editorMode == EditorMode.SCULPT && touchState.strokeActive -> {
                    val ndc = ndc(event.getX(0), event.getY(0), width, height)
                    val hit = vm.pickSurfacePoint(ndc.first, ndc.second, aspect)
                    if (hit != null) {
                        vm.sculptAt(hit, vm.viewForward(), isStrokeStart = false)
                        touchState.movedPx += 8f
                    }
                }

                vm.editorMode == EditorMode.OBJECT && vm.activeTool == ActiveTool.MOVE && vm.activeObject != null ->
                    moveOnGroundPlane(event, width, height, aspect, vm)

                vm.editorMode == EditorMode.OBJECT && vm.activeTool == ActiveTool.ROTATE && vm.activeObject != null -> {
                    ensureUndo(vm)
                    val dx = event.getX(0) - touchState.lastX
                    val dy = event.getY(0) - touchState.lastY
                    vm.transformSelection(deltaRotationDeg = Vec3(dy * 0.45f, dx * 0.45f, 0f))
                    touchState.movedPx += kotlin.math.abs(dx) + kotlin.math.abs(dy)
                }

                vm.editorMode == EditorMode.OBJECT && vm.activeTool == ActiveTool.SCALE && vm.activeObject != null -> {
                    ensureUndo(vm)
                    val dx = event.getX(0) - touchState.lastX
                    val factor = (1f + dx * 0.006f).coerceIn(0.85f, 1.18f)
                    vm.transformSelection(factorScale = Vec3(factor, factor, factor))
                    touchState.movedPx += kotlin.math.abs(dx)
                }

                else -> {
                    // camera orbit (SELECT tool, Edit mode, or sculpt fallback)
                    val dx = event.getX(0) - touchState.lastX
                    val dy = event.getY(0) - touchState.lastY
                    val gain = 0.35f * orbitSensitivity
                    vm.orbitYawDeg -= dx * gain
                    vm.orbitPitchDeg = (vm.orbitPitchDeg + dy * gain).coerceIn(-89f, 89f)
                    touchState.movedPx += kotlin.math.abs(dx) + kotlin.math.abs(dy)
                }
            }
            if (event.pointerCount == 1) {
                touchState.lastX = event.getX(0); touchState.lastY = event.getY(0)
            }
        }

        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            val dt = event.eventTime - touchState.downTimeMs
            if (touchState.strokeActive) {
                touchState.strokeActive = false
            } else if (touchState.movedPx < 14f && dt < 350L && event.actionMasked == MotionEvent.ACTION_UP) {
                val ndc = ndc(event.getX(0), event.getY(0), width, height)
                vm.handleViewportTap(ndc.first, ndc.second, aspect)
            }
            touchState.hasPlaneHit = false
            touchState.rebaseline = true
        }

        MotionEvent.ACTION_POINTER_UP -> {
            touchState.rebaseline = true
        }
    }
}

private fun ensureUndo(vm: EditorViewModel) {
    if (!touchState.dragUndoPushed) {
        vm.pushUndo()
        touchState.dragUndoPushed = true
    }
}

private fun ndc(x: Float, y: Float, width: Int, height: Int): Pair<Float, Float> {
    val nx = 2f * x / width - 1f
    val ny = 1f - 2f * y / height
    return nx to ny
}

/** Intersect the pointer ray with the horizontal plane through the object; emit the delta. */
private fun moveOnGroundPlane(event: MotionEvent, width: Int, height: Int, aspect: Float, vm: EditorViewModel) {
    val obj = vm.activeObject ?: return
    val ndc = ndc(event.getX(0), event.getY(0), width, height)
    val ray = vm.screenRay(ndc.first, ndc.second, aspect)
    val planeY = obj.transform.position.y
    val denom = ray.direction.y
    if (kotlin.math.abs(denom) < 1e-5f) return
    val t = (planeY - ray.origin.y) / denom
    if (t <= 0f) return
    val p = ray.pointAt(t)
    if (touchState.hasPlaneHit) {
        ensureUndo(vm)
        val delta = Vec3(p.x - touchState.prevPlaneHitX, p.y - touchState.prevPlaneHitY, p.z - touchState.prevPlaneHitZ)
        vm.transformSelection(deltaPosition = delta)
        touchState.movedPx += delta.length() * 40f
    }
    touchState.prevPlaneHitX = p.x; touchState.prevPlaneHitY = p.y; touchState.prevPlaneHitZ = p.z
    touchState.hasPlaneHit = true
}

/** Two-finger drag pans the orbit target in the camera plane. */
private fun panTarget(vm: EditorViewModel, dx: Float, dy: Float) {
    val yaw = Math.toRadians(vm.orbitYawDeg.toDouble())
    val pitch = Math.toRadians(vm.orbitPitchDeg.toDouble())
    val dist = vm.orbitDistance
    // camera forward (eye -> target) basis, matching the renderer's orbit math
    val fx = -(Math.sin(yaw) * Math.cos(pitch)).toFloat()
    val fy = -Math.sin(pitch).toFloat()
    val fz = -(Math.cos(yaw) * Math.cos(pitch)).toFloat()
    val forward = Vec3(fx, fy, fz).normalized()
    var right = forward.cross(Vec3.UP)
    right = if (right.length() < 1e-5f) Vec3(1f, 0f, 0f) else right.normalized()
    val up = right.cross(forward).normalized()
    val scale = dist * 0.0016f
    vm.orbitTarget = vm.orbitTarget + right * (-dx * scale) + up * (dy * scale)
    vm.sceneVersionBump()
}
