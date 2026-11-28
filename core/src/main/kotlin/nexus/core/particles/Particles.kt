package nexus.core.particles

import nexus.core.math.Vec3
import java.util.Random

enum class ParticlePreset { FIRE, SMOKE, RAIN, SNOW, SPARKS, DUST }

class ParticleSystem(
    val preset: ParticlePreset,
    var maxParticles: Int = 400,
    var lifetime: Float = 2.0f,       // seconds
    var initialSpeed: Float = 2.5f,
    var gravity: Float = -3.5f,
    var size: Float = 0.12f,
    var sizeEnd: Float = 0.02f,
    var spread: Float = 0.35f,        // cone half-angle-ish randomisation
    var colorStart: Vec3 = Vec3(1f, 0.75f, 0.25f),
    var colorEnd: Vec3 = Vec3(0.6f, 0.1f, 0.02f),
    var direction: Vec3 = Vec3(0f, 1f, 0f),
    var spawnRate: Float = 120f       // particles per second
) {
    // structure-of-arrays for cache-friendly updates
    val positions = FloatArray(maxParticles * 3)
    val velocities = FloatArray(maxParticles * 3)
    val ages = FloatArray(maxParticles) { Float.MAX_VALUE }
    val lifetimes = FloatArray(maxParticles) { lifetime }
    val sizes = FloatArray(maxParticles)
    val colors = FloatArray(maxParticles * 3)
    var count = 0        // number of live slots tracked
    var time = 0f
    private val random = Random(42)
    private var spawnAccumulator = 0f

    /** Advance simulation by dt; kills dead particles, spawns new ones. Deterministic with seed 42. */
    fun update(dt: Float, origin: Vec3 = Vec3.ZERO) {
        time += dt
        // age + integrate (explicit loop: slots are swapped on death)
        var i = 0
        while (i < count) {
            ages[i] += dt
            val tNorm = ages[i] / lifetimes[i]
            if (tNorm >= 1f) { kill(i); continue }  // re-examine swapped slot
            velocities[i * 3 + 1] += gravity * dt
            positions[i * 3] += velocities[i * 3] * dt
            positions[i * 3 + 1] += velocities[i * 3 + 1] * dt
            positions[i * 3 + 2] += velocities[i * 3 + 2] * dt
            sizes[i] = size + (sizeEnd - size) * tNorm
            colors[i * 3] = colorStart.x + (colorEnd.x - colorStart.x) * tNorm
            colors[i * 3 + 1] = colorStart.y + (colorEnd.y - colorStart.y) * tNorm
            colors[i * 3 + 2] = colorStart.z + (colorEnd.z - colorStart.z) * tNorm
            i++
        }
        // spawn
        spawnAccumulator += spawnRate * dt
        while (spawnAccumulator >= 1f && count < maxParticles) {
            spawnAccumulator -= 1f
            spawn(origin)
        }
    }

    private fun spawn(origin: Vec3) {
        val i = count++
        positions[i * 3] = origin.x; positions[i * 3 + 1] = origin.y; positions[i * 3 + 2] = origin.z
        val dir = direction.normalized()
        val v = Vec3(
            dir.x + (random.nextFloat() - 0.5f) * spread * 2f,
            dir.y + (random.nextFloat() - 0.5f) * spread * 2f,
            dir.z + (random.nextFloat() - 0.5f) * spread * 2f
        ).normalized() * (initialSpeed * (0.7f + random.nextFloat() * 0.6f))
        velocities[i * 3] = v.x; velocities[i * 3 + 1] = v.y; velocities[i * 3 + 2] = v.z
        ages[i] = 0f
        lifetimes[i] = lifetime * (0.7f + random.nextFloat() * 0.6f)
        sizes[i] = size
        colors[i * 3] = colorStart.x; colors[i * 3 + 1] = colorStart.y; colors[i * 3 + 2] = colorStart.z
    }

    private fun kill(i: Int) {
        val last = count - 1
        if (i != last) {
            positions[i * 3] = positions[last * 3]; positions[i * 3 + 1] = positions[last * 3 + 1]; positions[i * 3 + 2] = positions[last * 3 + 2]
            velocities[i * 3] = velocities[last * 3]; velocities[i * 3 + 1] = velocities[last * 3 + 1]; velocities[i * 3 + 2] = velocities[last * 3 + 2]
            ages[i] = ages[last]; lifetimes[i] = lifetimes[last]; sizes[i] = sizes[last]
            colors[i * 3] = colors[last * 3]; colors[i * 3 + 1] = colors[last * 3 + 1]; colors[i * 3 + 2] = colors[last * 3 + 2]
        }
        count--
    }

    companion object {
        fun preset(preset: ParticlePreset): ParticleSystem = when (preset) {
            ParticlePreset.FIRE -> ParticleSystem(preset, 500, lifetime = 1.4f, initialSpeed = 2.6f, gravity = 1.2f, size = 0.22f, sizeEnd = 0.03f, spread = 0.32f, colorStart = Vec3(1f, 0.8f, 0.25f), colorEnd = Vec3(0.75f, 0.08f, 0.02f), direction = Vec3(0f, 1f, 0f), spawnRate = 180f)
            ParticlePreset.SMOKE -> ParticleSystem(preset, 350, lifetime = 3.2f, initialSpeed = 1.4f, gravity = 0.4f, size = 0.35f, sizeEnd = 0.9f, spread = 0.45f, colorStart = Vec3(0.35f, 0.35f, 0.37f), colorEnd = Vec3(0.12f, 0.12f, 0.13f), direction = Vec3(0f, 1f, 0f), spawnRate = 80f)
            ParticlePreset.RAIN -> ParticleSystem(preset, 800, lifetime = 1.6f, initialSpeed = 9f, gravity = -18f, size = 0.05f, sizeEnd = 0.05f, spread = 0.06f, colorStart = Vec3(0.6f, 0.7f, 0.9f), colorEnd = Vec3(0.6f, 0.7f, 0.9f), direction = Vec3(0f, -1f, 0f), spawnRate = 400f)
            ParticlePreset.SNOW -> ParticleSystem(preset, 600, lifetime = 4.0f, initialSpeed = 1.2f, gravity = -0.6f, size = 0.07f, sizeEnd = 0.07f, spread = 0.5f, colorStart = Vec3(0.95f, 0.95f, 1f), colorEnd = Vec3(0.95f, 0.95f, 1f), direction = Vec3(0f, -1f, 0f), spawnRate = 200f)
            ParticlePreset.SPARKS -> ParticleSystem(preset, 450, lifetime = 0.9f, initialSpeed = 6.5f, gravity = -7f, size = 0.05f, sizeEnd = 0.01f, spread = 0.9f, colorStart = Vec3(1f, 0.9f, 0.4f), colorEnd = Vec3(1f, 0.35f, 0.05f), direction = Vec3(0f, 0.6f, 0f), spawnRate = 260f)
            ParticlePreset.DUST -> ParticleSystem(preset, 300, lifetime = 3.5f, initialSpeed = 0.8f, gravity = -0.25f, size = 0.28f, sizeEnd = 0.5f, spread = 0.8f, colorStart = Vec3(0.62f, 0.55f, 0.45f), colorEnd = Vec3(0.4f, 0.36f, 0.3f), direction = Vec3(0f, 0.35f, 0f), spawnRate = 60f)
        }
    }
}
