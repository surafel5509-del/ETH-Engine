package nexus.core.physics

import nexus.core.math.Vec3
import kotlin.math.sqrt

enum class CollisionShape { SPHERE, BOX }

/** Simple rigid body. Enough for the offline physics module: gravity, ground plane, sphere-sphere impulses. */
class RigidBody(
    var shape: CollisionShape = CollisionShape.SPHERE,
    var position: Vec3,
    var velocity: Vec3 = Vec3.ZERO,
    var mass: Float = 1f,
    var restitution: Float = 0.5f,   // bounciness 0..1
    var friction: Float = 0.4f,
    var radius: Float = 0.5f,        // sphere radius / box half-extent (cube)
    var halfExtents: Vec3 = Vec3(0.5f, 0.5f, 0.5f),
    var isStatic: Boolean = false
) {
    fun kineticEnergy(): Float = if (isStatic) 0f else 0.5f * mass * velocity.lengthSquared()
}

class PhysicsWorld(var gravity: Vec3 = Vec3(0f, -9.81f, 0f)) {
    val bodies = mutableListOf<RigidBody>()
    var groundY: Float = 0f
    var groundFriction: Float = 0.8f

    fun step(dt: Float) {
        require(dt > 0f && dt < 1f) { "dt out of range" }
        // integrate
        for (b in bodies) {
            if (b.isStatic) continue
            b.velocity = b.velocity + gravity * dt
            b.position = b.position + b.velocity * dt
        }
        // ground collision
        for (b in bodies) {
            if (b.isStatic) continue
            val bottom = when (b.shape) {
                CollisionShape.SPHERE -> b.position.y - b.radius
                CollisionShape.BOX -> b.position.y - b.halfExtents.y
            }
            if (bottom < groundY) {
                val penetration = groundY - bottom
                b.position = Vec3(b.position.x, b.position.y + penetration, b.position.z)
                if (b.velocity.y < 0f) {
                    val vy = -b.velocity.y * b.restitution
                    // ground friction damps horizontal motion on impact
                    val appliedFriction = b.friction * groundFriction
                    b.velocity = Vec3(b.velocity.x * (1f - appliedFriction * 0.1f), if (vy < 0.4f) 0f else vy, b.velocity.z * (1f - appliedFriction * 0.1f))
                }
            }
        }
        // sphere-sphere collision (impulse resolution along the contact normal)
        for (i in bodies.indices) {
            val a = bodies[i]
            if (a.shape != CollisionShape.SPHERE) continue
            for (j in i + 1 until bodies.size) {
                val b = bodies[j]
                if (b.shape != CollisionShape.SPHERE) continue
                val delta = b.position - a.position
                val dist = delta.length()
                val minDist = a.radius + b.radius
                if (dist >= minDist || dist < 1e-8f) continue
                val n = delta * (1f / dist)
                val overlap = minDist - dist
                val invMassA = if (a.isStatic) 0f else 1f / a.mass
                val invMassB = if (b.isStatic) 0f else 1f / b.mass
                val invSum = invMassA + invMassB
                if (invSum <= 0f) continue
                // positional correction
                a.position = a.position - n * (overlap * (invMassA / invSum))
                b.position = b.position + n * (overlap * (invMassB / invSum))
                // impulse
                val relVel = b.velocity - a.velocity
                val velAlongNormal = relVel.dot(n)
                if (velAlongNormal > 0f) continue
                val e = minOf(a.restitution, b.restitution)
                val impulse = -(1f + e) * velAlongNormal / invSum
                if (!a.isStatic) a.velocity = a.velocity - n * (impulse * invMassA)
                if (!b.isStatic) b.velocity = b.velocity + n * (impulse * invMassB)
            }
        }
    }
}
