package nexus.core.anim

import nexus.core.math.Vec3
import nexus.core.scene.Scene
import nexus.core.scene.SceneNodeType
import kotlin.math.abs
import kotlin.math.pow

enum class Interpolation { CONSTANT, LINEAR, BEZIER, EASE_IN, EASE_OUT, EASE_IN_OUT }

/** One key on a curve. [value] length = number of channels (1 for scalars, 3 for vectors). */
class KeyFrame(
    var frame: Double,
    var value: DoubleArray,
    var interpolation: Interpolation = Interpolation.BEZIER
) {
    fun clone() = KeyFrame(frame, value.copyOf(), interpolation)

    /** Auto (Catmull-Rom -> Bezier) slope at this key, in value-per-frame units. Ends are one-sided. */
    fun autoOutHandle(prev: KeyFrame?, next: KeyFrame?, channels: Int): DoubleArray {
        val slopes = DoubleArray(channels)
        for (c in 0 until channels) {
            val dNext = if (next != null) (next.value[c] - value[c]) / maxOf(next.frame - frame, 1e-6)
                        else if (prev != null) (value[c] - prev.value[c]) / maxOf(frame - prev.frame, 1e-6)
                        else 0.0
            val dPrev = if (prev != null) (value[c] - prev.value[c]) / maxOf(frame - prev.frame, 1e-6) else dNext
            slopes[c] = (dPrev + dNext) / 2.0
        }
        return slopes
    }
}

/** F-Curve: N keyed channels evaluated at arbitrary frames. */
class FCurve(val path: String, val channels: Int = 3) {
    val keys = mutableListOf<KeyFrame>()

    fun sort() { keys.sortBy { it.frame } }

    fun addKey(frame: Double, value: DoubleArray, interp: Interpolation = Interpolation.BEZIER): KeyFrame {
        require(value.size == channels)
        val existing = keys.find { abs(it.frame - frame) < 1e-6 }
        return if (existing != null) {
            existing.value = value.copyOf(); existing.interpolation = interp; existing
        } else {
            val k = KeyFrame(frame, value.copyOf(), interp)
            keys.add(k); sort(); k
        }
    }

    fun removeKey(key: KeyFrame) { keys.remove(key) }

    /** Evaluate the curve at [frame]. Result length = [channels]. */
    fun evaluate(frame: Double): DoubleArray {
        sort()
        if (keys.isEmpty()) return DoubleArray(channels)
        if (frame <= keys.first().frame) return keys.first().value.copyOf()
        if (frame >= keys.last().frame) return keys.last().value.copyOf()
        var i = 0
        while (i < keys.size - 1 && keys[i + 1].frame < frame) i++
        val a = keys[i]; val b = keys[i + 1]
        val span = maxOf(b.frame - a.frame, 1e-9)
        var t = ((frame - a.frame) / span).coerceIn(0.0, 1.0)
        if (a.interpolation == Interpolation.CONSTANT) return a.value.copyOf()
        t = when (a.interpolation) {
            Interpolation.LINEAR -> t
            Interpolation.EASE_IN -> easeIn(t)
            Interpolation.EASE_OUT -> easeOut(t)
            Interpolation.EASE_IN_OUT -> easeInOut(t)
            Interpolation.BEZIER, Interpolation.CONSTANT -> cubicBezierPosition(a, b, t, channels = channels, index = i).let { return it }
        }
        return DoubleArray(channels) { c -> a.value[c] + (b.value[c] - a.value[c]) * t }
    }

    private fun easeIn(t: Double) = t * t * t
    private fun easeOut(t: Double) = 1.0 - (1.0 - t).pow(3.0)
    private fun easeInOut(t: Double) = if (t < 0.5) 4.0 * t * t * t else 1.0 - (-2.0 * t + 2.0).pow(3.0) / 2.0

    /** Auto-tangent cubic Bezier segment evaluation (Hermite form derived from Catmull-Rom slopes). */
    private fun cubicBezierPosition(a: KeyFrame, b: KeyFrame, t: Double, channels: Int, index: Int): DoubleArray {
        val prev = if (index > 0) keys[index - 1] else null
        val span = maxOf(b.frame - a.frame, 1e-9)
        val outSlopes = a.autoOutHandle(prev, b, channels)
        // tangent at the END of the segment derived from the segment itself / neighbours (not the next segment)
        val bOutSlopes = b.autoOutHandle(a, if (index + 2 < keys.size) keys[index + 2] else null, channels)
        val t2 = t * t; val t3 = t2 * t
        val h00 = 2 * t3 - 3 * t2 + 1
        val h10 = t3 - 2 * t2 + t
        val h01 = -2 * t3 + 3 * t2
        val h11 = t3 - t2
        return DoubleArray(channels) { c ->
            val m0 = outSlopes[c] * span
            val m1 = bOutSlopes[c] * span
            h00 * a.value[c] + h10 * m0 + h01 * b.value[c] + h11 * m1
        }
    }

    fun clone(): FCurve {
        val c = FCurve(path, channels)
        keys.forEach { c.keys.add(it.clone()) }
        return c
    }
}

enum class AnimatedProperty(val suffix: String, val channels: Int) {
    LOCATION("location", 3),
    ROTATION("rotation", 3),
    SCALE("scale", 3),
    VISIBILITY("visible", 1),
    CAMERA_FOV("cameraFov", 1),
    CAMERA_DOF("cameraDof", 1),
    LIGHT_INTENSITY("lightIntensity", 1),
    LIGHT_COLOR("lightColor", 3),
    EMISSION_STRENGTH("emissionStrength", 1)
}

/** An animation clip = set of F-curves applied to a scene. Multiple clips per project are supported. */
class AnimationClip(var name: String = "Action") {
    val curves = mutableListOf<FCurve>()
    var fps: Int = 30
    var frameStart: Int = 0
    var frameEnd: Int = 250

    fun curveFor(objectId: String, prop: AnimatedProperty, create: Boolean = true): FCurve? {
        val path = "$objectId.${prop.suffix}"
        return curves.find { it.path == path }
            ?: if (create) FCurve(path, prop.channels).also { curves.add(it) } else null
    }

    fun clone(): AnimationClip {
        val c = AnimationClip(name + " copy")
        curves.forEach { c.curves.add(it.clone()) }
        c.fps = fps; c.frameStart = frameStart; c.frameEnd = frameEnd
        return c
    }
}

/** Applies evaluated clip channels back onto scene objects. Returns true when anything changed. */
object AnimationPlayer {

    fun apply(scene: Scene, clip: AnimationClip, frame: Double): Boolean {
        var changed = false
        for (curve in clip.curves) {
            val dot = curve.path.indexOf('.')
            if (dot <= 0) continue
            val objectId = curve.path.substring(0, dot)
            val prop = curve.path.substring(dot + 1)
            val obj = scene.findObject(objectId) ?: continue
            val v = curve.evaluate(frame)
            when (prop) {
                "location" -> { obj.transform.position = Vec3(v[0].toFloat(), v[1].toFloat(), v[2].toFloat()); changed = true }
                "rotation" -> { obj.transform.rotationDeg = Vec3(v[0].toFloat(), v[1].toFloat(), v[2].toFloat()); changed = true }
                "scale" -> { obj.transform.scale = Vec3(v[0].toFloat(), v[1].toFloat(), v[2].toFloat()); changed = true }
                "visible" -> { obj.visible = v[0] >= 0.5; changed = true }
                "cameraFov" -> obj.camera?.let { // focal length derived from fov
                    it.focalLengthMm = (12.0 / kotlin.math.tan(Math.toRadians(v[0]) / 2.0)).toFloat(); changed = true }
                "cameraDof" -> obj.camera?.let { it.focusDistance = v[0].toFloat(); changed = true }
                "lightIntensity" -> obj.light?.let { it.intensity = v[0].toFloat(); changed = true }
                "lightColor" -> obj.light?.let { it.color = Vec3(v[0].toFloat(), v[1].toFloat(), v[2].toFloat()); changed = true }
                "emissionStrength" -> {
                    for (slotId in obj.materialSlots) {
                        scene.findMaterial(slotId)?.emissionStrength = v[0].toFloat()
                    }
                    changed = true
                }
            }
        }
        return changed
    }

    /** Insert current object state as keys on [frame] for the given properties. */
    fun keyframe(scene: Scene, clip: AnimationClip, objectId: String, frame: Double, props: List<AnimatedProperty>) {
        val obj = scene.findObject(objectId) ?: return
        for (prop in props) {
            val curve = clip.curveFor(objectId, prop)!!
            when (prop) {
                AnimatedProperty.LOCATION -> curve.addKey(frame, doubleArrayOf(obj.transform.position.x.toDouble(), obj.transform.position.y.toDouble(), obj.transform.position.z.toDouble()))
                AnimatedProperty.ROTATION -> curve.addKey(frame, doubleArrayOf(obj.transform.rotationDeg.x.toDouble(), obj.transform.rotationDeg.y.toDouble(), obj.transform.rotationDeg.z.toDouble()))
                AnimatedProperty.SCALE -> curve.addKey(frame, doubleArrayOf(obj.transform.scale.x.toDouble(), obj.transform.scale.y.toDouble(), obj.transform.scale.z.toDouble()))
                AnimatedProperty.VISIBILITY -> curve.addKey(frame, doubleArrayOf(if (obj.visible) 1.0 else 0.0))
                AnimatedProperty.CAMERA_FOV -> obj.camera?.let { curve.addKey(frame, doubleArrayOf(it.fovDeg.toDouble())) }
                AnimatedProperty.CAMERA_DOF -> obj.camera?.let { curve.addKey(frame, doubleArrayOf(it.focusDistance.toDouble())) }
                AnimatedProperty.LIGHT_INTENSITY -> obj.light?.let { curve.addKey(frame, doubleArrayOf(it.intensity.toDouble())) }
                AnimatedProperty.LIGHT_COLOR -> obj.light?.let { curve.addKey(frame, doubleArrayOf(it.color.x.toDouble(), it.color.y.toDouble(), it.color.z.toDouble())) }
                AnimatedProperty.EMISSION_STRENGTH -> {
                    val v = obj.materialSlots.firstNotNullOfOrNull { scene.findMaterial(it)?.emissionStrength } ?: 1f
                    curve.addKey(frame, doubleArrayOf(v.toDouble()))
                }
            }
        }
    }
}
