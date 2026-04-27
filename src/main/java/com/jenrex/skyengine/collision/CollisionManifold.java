package com.jenrex.skyengine.collision;

import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;

/**
 * SKY ENGINE — CollisionManifold
 *
 * The "report card" that comes out of a collision detection check.
 *
 * Think of it like a doctor's diagnosis after examining two patients:
 *   "These two objects are touching. Here's the contact point,
 *    here's how deep they're overlapping, and here's which direction
 *    you need to push them to separate them."
 *
 * The resolver reads this and decides what impulse to apply.
 *
 * FIELDS EXPLAINED:
 *
 *   bodyA         = the dynamic body involved in the collision
 *   normal        = the direction to push bodyA OUT of the collision
 *                   Always points FROM bodyB TOWARD bodyA.
 *                   For a floor collision: normal = (0, +1, 0) (push up)
 *   penetration   = how deeply bodyA is inside bodyB (in blocks)
 *                   The resolver uses this to decide impulse magnitude.
 *   contactPoint  = where the collision occurred in world space
 *                   Used to calculate torque (spin on impact)
 */
public class CollisionManifold {

    /** The moving body that hit something */
    public final RigidBody bodyA;

    /**
     * Collision normal — the direction to push bodyA to resolve the overlap.
     * Always normalized (length = 1.0).
     * Points FROM the surface INTO bodyA's space.
     *
     * Examples:
     *   Floor hit from above: normal = (0, +1, 0)
     *   Wall hit from right:  normal = (-1, 0, 0)
     */
    public final SkyVec3 normal;

    /**
     * How much bodyA is overlapping with the terrain block.
     * Always positive.
     * The resolver pushes bodyA by this distance along the normal.
     */
    public final double penetration;

    /**
     * The contact point in world space.
     * Used to calculate the "arm" from center of mass to impact point,
     * which determines how much the collision spins the body.
     */
    public final SkyVec3 contactPoint;

    public CollisionManifold(RigidBody bodyA, SkyVec3 normal,
                             double penetration, SkyVec3 contactPoint) {
        this.bodyA        = bodyA;
        this.normal       = normal;
        this.penetration  = penetration;
        this.contactPoint = contactPoint;
    }

    @Override
    public String toString() {
        return String.format("Manifold[normal=%s, penetration=%.4f, contact=%s]",
                normal, penetration, contactPoint);
    }
}