package com.jenrex.skyengine.collision;

import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;

/**
 * SKY ENGINE — CollisionResolver
 *
 * Applies physics response to a merged collision manifold.
 *
 * PHASE 5 FIX — Why the old version caused explosions:
 *
 *   OLD: PhysicsWorld called resolve() once per manifold.
 *        A 3×3×3 cube on a flat floor = up to 9 manifolds (one per bottom block).
 *        Each manifold applied a full impulse.
 *        9 impulses × full force = 9× overcorrection → body launched into space.
 *
 *   NEW: PhysicsWorld merges all manifolds for one body into a SINGLE
 *        representative manifold (deepest penetration, averaged contact point).
 *        resolve() is called exactly ONCE per body per step.
 *        One impulse = correct response.
 *
 * IMPULSE FORMULA:
 *   j = -(1 + e) × (vRel · n)
 *       ─────────────────────────────────────────
 *       (1/mass) + n · ((I⁻¹ × (r × n)) × r)
 *
 *   Where:
 *     e    = restitution (bounciness)
 *     vRel = velocity at contact point along normal
 *     n    = collision normal (points away from surface, into body)
 *     r    = arm from center of mass to contact point
 *     I⁻¹  = world-space inverse inertia tensor
 */
public class CollisionResolver {

    /**
     * What fraction of penetration we correct per step.
     * 0.4 = correct 40% of overlap each step.
     * Lower = smoother but body sinks slightly into terrain.
     * Higher = snappier but can cause jitter.
     */
    private static final double CORRECTION_PERCENT = 0.4;

    /**
     * Minimum penetration before we bother correcting.
     * Prevents micro-jitter from floating point precision.
     * 0.02 = 2% of a block — invisible to the player.
     */
    private static final double SLOP = 0.02;

    /**
     * Maximum velocity correction applied in one step.
     * Prevents a deeply penetrating body from being launched at extreme speed.
     * Units: blocks per second.
     */
    private static final double MAX_IMPULSE_VELOCITY = 20.0;

    /**
     * Maximum linear speed a body can ever have.
     * Applied as a clamp after every resolution.
     * Prevents runaway velocity from compounding impulses.
     * Units: blocks per second.
     */
    private static final double MAX_LINEAR_SPEED = 50.0;

    /**
     * Resolve a single merged collision manifold.
     *
     * This is called ONCE per body per physics step (after manifold merging),
     * never once per block contact.
     *
     * @param manifold  The merged collision data for this body
     */
    public void resolve(CollisionManifold manifold) {
        RigidBody body    = manifold.bodyA;
        SkyVec3   normal  = manifold.normal;
        SkyVec3   contact = manifold.contactPoint;

        if (body.isStatic() || !body.isActive()) return;

        // ── 1. POSITIONAL CORRECTION ──────────────────────────────────
        // Push the body out of the terrain along the collision normal.
        // We correct a fraction (not all) to avoid jitter.
        //
        // correction = max(penetration - slop, 0) × percent × normal
        double correctionMag = Math.max(manifold.penetration - SLOP, 0.0)
                * CORRECTION_PERCENT;

        // Hard cap on correction distance per step — prevents teleporting
        correctionMag = Math.min(correctionMag, 0.5);

        SkyVec3 correction = normal.copy().scale(correctionMag);
        body.getPosition().add(correction);

        // Update snapshot after positional correction so display entities
        // immediately reflect the corrected position on next sync
        body.writeSnapshot();

        // ── 2. CHECK APPROACH VELOCITY ────────────────────────────────
        // Arm: center of mass → contact point
        SkyVec3 arm = contact.copy().sub(body.getPosition());

        // Velocity at the contact point
        // v_contact = v_linear + (angularVelocity × arm)
        SkyVec3 vContact = body.getVelocity().copy()
                .add(body.getAngularVelocity().cross(arm));

        // Relative velocity along normal
        // Negative = approaching (collision happening)
        // Positive = separating (already resolving itself, skip)
        double vRel = vContact.dot(normal);

        if (vRel > 0) return; // Already separating — no impulse needed

        // Safety clamp: if approaching too fast, cap the effective vRel
        // This prevents astronomically large impulses from deep penetrations
        vRel = Math.max(vRel, -MAX_IMPULSE_VELOCITY);

        // ── 3. IMPULSE CALCULATION ────────────────────────────────────
        double e        = body.getRestitution();
        SkyVec3 rxn     = arm.cross(normal);
        SkyVec3 iInvRxn = body.getWorldInverseInertiaTensor().transform(rxn);
        double angularDenom = iInvRxn.cross(arm).dot(normal);
        double denom        = body.getInverseMass() + angularDenom;

        if (Math.abs(denom) < 1e-10) return;

        double j = -(1.0 + e) * vRel / denom;

        // Additional safety: cap the impulse magnitude
        // j is in units of kg·blocks/s — cap relative to body mass
        double maxJ = body.getMass() * MAX_IMPULSE_VELOCITY;
        j = Math.max(-maxJ, Math.min(maxJ, j));

        SkyVec3 impulse = normal.copy().scale(j);

        // ── 4. APPLY NORMAL IMPULSE ───────────────────────────────────
        body.applyImpulse(impulse);
        body.applyAngularImpulse(arm.cross(impulse));

        // ── 5. CLAMP VELOCITY AFTER IMPULSE ──────────────────────────
        // Hard speed limit — prevents any explosion scenario
        SkyVec3 vel   = body.getVelocity();
        double  speed = vel.length();
        if (speed > MAX_LINEAR_SPEED) {
            vel.scale(MAX_LINEAR_SPEED / speed);
        }

        // ── 6. FRICTION ───────────────────────────────────────────────
        // Recalculate contact velocity after normal impulse
        SkyVec3 vContact2 = body.getVelocity().copy()
                .add(body.getAngularVelocity().cross(arm));

        // Tangential = full velocity minus the component along normal
        SkyVec3 vTangent = vContact2.copy()
                .sub(normal.copy().scale(vContact2.dot(normal)));

        if (vTangent.lengthSq() < 1e-8) return;

        SkyVec3 tangentDir = vTangent.copy().negate().normalize();

        SkyVec3 rxT     = arm.cross(tangentDir);
        SkyVec3 iInvRxT = body.getWorldInverseInertiaTensor().transform(rxT);
        double  tDenom  = body.getInverseMass() + iInvRxT.cross(arm).dot(tangentDir);

        if (Math.abs(tDenom) < 1e-10) return;

        double jFriction = -vTangent.length() / tDenom;
        double mu        = body.getFriction();
        // Coulomb friction: friction impulse can't exceed μ × normal impulse
        jFriction = Math.max(-mu * Math.abs(j), Math.min(mu * Math.abs(j), jFriction));

        SkyVec3 frictionImpulse = tangentDir.copy().scale(jFriction);
        body.applyImpulse(frictionImpulse);
        body.applyAngularImpulse(arm.cross(frictionImpulse));

        // Final velocity clamp after friction too
        double speed2 = body.getVelocity().length();
        if (speed2 > MAX_LINEAR_SPEED) {
            body.getVelocity().scale(MAX_LINEAR_SPEED / speed2);
        }
    }
}