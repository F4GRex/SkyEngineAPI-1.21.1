package com.jenrex.skyengine.physics;

import com.jenrex.skyengine.SkyEngine;
import com.jenrex.skyengine.math.SkyMatrix3;
import com.jenrex.skyengine.math.SkyQuat;
import com.jenrex.skyengine.math.SkyVec3;

/**
 * SKY ENGINE — RigidBody
 *
 * A single simulated physics object.
 *
 * KEY DESIGN: Snapshot system for thread safety.
 *   Physics thread writes to position/rotation 60x per second.
 *   Sync thread reads snapshots 20x per second.
 *   Snapshots are volatile doubles — written atomically at end of each step.
 *   writeSnapshot() is also called by CollisionResolver after positional
 *   correction so display entities reflect the corrected position immediately.
 */
public class RigidBody {

    // ─────────────────────────────────────────────────────────────────
    // IDENTITY
    // ─────────────────────────────────────────────────────────────────

    private final long id;
    private static long nextId = 0;
    private String debugName;

    // ─────────────────────────────────────────────────────────────────
    // MASS PROPERTIES
    // ─────────────────────────────────────────────────────────────────

    private double mass;
    private double inverseMass;

    private final SkyMatrix3 localInertiaTensor        = new SkyMatrix3();
    private final SkyMatrix3 localInertiaTensorInverse = new SkyMatrix3();

    // ─────────────────────────────────────────────────────────────────
    // LIVE PHYSICS STATE — Written by physics thread only
    // ─────────────────────────────────────────────────────────────────

    private final SkyVec3 position         = new SkyVec3();
    private final SkyVec3 velocity         = new SkyVec3();
    private final SkyVec3 accumulatedForce = new SkyVec3();

    private final SkyQuat rotation          = new SkyQuat();
    private final SkyVec3 angularVelocity   = new SkyVec3();
    private final SkyVec3 accumulatedTorque = new SkyVec3();

    private final SkyVec3 previousPosition  = new SkyVec3();
    private final SkyQuat previousRotation  = new SkyQuat();

    // ─────────────────────────────────────────────────────────────────
    // SNAPSHOT STATE — Safe to read from any thread
    //
    // volatile = Java memory model guarantees the reading thread
    // always sees the latest written value, never a cached stale one.
    // Written via writeSnapshot() at the end of each step.
    // ─────────────────────────────────────────────────────────────────

    private volatile double snapX, snapY, snapZ;
    private volatile double snapQW = 1.0, snapQX, snapQY, snapQZ;

    // ─────────────────────────────────────────────────────────────────
    // MATERIAL PROPERTIES
    // ─────────────────────────────────────────────────────────────────

    private double linearDamping  = 0.01;
    private double angularDamping = 0.05;
    private double restitution    = 0.3;
    private double friction       = 0.5;

    // ─────────────────────────────────────────────────────────────────
    // FLAGS
    // ─────────────────────────────────────────────────────────────────

    private boolean isStatic   = false;
    private boolean isActive   = true;
    private boolean isSleeping = false;

    private double sleepTimer = 0.0;
    private static final double SLEEP_VELOCITY_THRESHOLD = 0.005;
    private static final double SLEEP_TIME_REQUIRED      = 1.5;

    // ─────────────────────────────────────────────────────────────────
    // WORLD-SPACE INERTIA TENSOR
    // ─────────────────────────────────────────────────────────────────

    private final SkyMatrix3 worldInverseInertiaTensor = new SkyMatrix3();

    // ─────────────────────────────────────────────────────────────────
    // CONSTRUCTOR
    // ─────────────────────────────────────────────────────────────────

    public RigidBody(double mass, SkyVec3 halfExtents,
                     SkyVec3 initialPos, String debugName) {
        this.id        = nextId++;
        this.debugName = debugName;

        position.set(initialPos);
        previousPosition.set(initialPos);

        // Initialise snapshot to starting position
        snapX = initialPos.x;
        snapY = initialPos.y;
        snapZ = initialPos.z;
        snapQW = 1.0;

        setMass(mass);

        double w = halfExtents.x * 2.0;
        double h = halfExtents.y * 2.0;
        double d = halfExtents.z * 2.0;
        SkyMatrix3 inertia = SkyMatrix3.boxInertia(mass, w, h, d);
        localInertiaTensor.set(inertia);
        localInertiaTensorInverse.set(inertia.inverse());

        SkyEngine.LOGGER.debug("RigidBody '{}' created | mass={} | pos={}",
                debugName, mass, initialPos);
    }

    // ─────────────────────────────────────────────────────────────────
    // PHYSICS STEP
    // ─────────────────────────────────────────────────────────────────

    /**
     * Advance simulation by one timestep.
     * writeSnapshot() is called at the very end so the sync thread
     * always reads a fully-integrated state.
     */
    public void step(double dt) {
        if (isStatic || !isActive) return;

        previousPosition.set(position);
        previousRotation.set(rotation);

        // ── Sleeping ─────────────────────────────────────────────────
        if (isSleeping) {
            boolean woken = !accumulatedForce.isZero(1e-6)
                    || !accumulatedTorque.isZero(1e-6);
            if (woken) {
                isSleeping = false;
                sleepTimer = 0.0;
            } else {
                accumulatedForce.zero();
                accumulatedTorque.zero();
                return;
            }
        }

        // ── World-space inertia tensor ────────────────────────────────
        worldInverseInertiaTensor.set(
                SkyMatrix3.rotateInertiaTensor(localInertiaTensorInverse, rotation)
        );

        // ── Linear integration ────────────────────────────────────────
        SkyVec3 linearAccel = accumulatedForce.copy().scale(inverseMass);
        velocity.addScaled(linearAccel, dt);
        velocity.scale(Math.max(0.0, 1.0 - linearDamping * dt));
        position.addScaled(velocity, dt);

        // ── Angular integration ───────────────────────────────────────
        SkyVec3 angularAccel = worldInverseInertiaTensor.transform(accumulatedTorque);
        angularVelocity.addScaled(angularAccel, dt);
        angularVelocity.scale(Math.max(0.0, 1.0 - angularDamping * dt));
        rotation.integrateAngularVelocity(angularVelocity, dt);

        // ── Reset accumulators ────────────────────────────────────────
        accumulatedForce.zero();
        accumulatedTorque.zero();

        // ── Sleep check ───────────────────────────────────────────────
        double threshold = SLEEP_VELOCITY_THRESHOLD * SLEEP_VELOCITY_THRESHOLD;
        if (velocity.lengthSq() < threshold && angularVelocity.lengthSq() < threshold) {
            sleepTimer += dt;
            if (sleepTimer >= SLEEP_TIME_REQUIRED) {
                isSleeping = true;
                velocity.zero();
                angularVelocity.zero();
                SkyEngine.LOGGER.debug("RigidBody '{}' sleeping.", debugName);
            }
        } else {
            sleepTimer = 0.0;
        }

        // ── Write snapshot ────────────────────────────────────────────
        writeSnapshot();
    }

    // ─────────────────────────────────────────────────────────────────
    // SNAPSHOT
    // ─────────────────────────────────────────────────────────────────

    /**
     * Write current position and rotation into the volatile snapshot fields.
     *
     * Called automatically at the end of step().
     * Also called by CollisionResolver after positional correction
     * so display entities reflect the fixed position on the next sync.
     *
     * Public so the collision system can trigger a snapshot update
     * after moving the body out of terrain.
     */
    public void writeSnapshot() {
        snapX  = position.x;
        snapY  = position.y;
        snapZ  = position.z;
        snapQW = rotation.w;
        snapQX = rotation.x;
        snapQY = rotation.y;
        snapQZ = rotation.z;
    }

    /** Get snapshot position — safe to read from any thread */
    public SkyVec3 getSnapPosition() {
        return new SkyVec3(snapX, snapY, snapZ);
    }

    /** Get snapshot rotation — safe to read from any thread */
    public SkyQuat getSnapRotation() {
        return new SkyQuat(snapQW, snapQX, snapQY, snapQZ);
    }

    // ─────────────────────────────────────────────────────────────────
    // FORCE APPLICATION
    // ─────────────────────────────────────────────────────────────────

    public void applyForce(SkyVec3 force) {
        if (isStatic) return;
        accumulatedForce.add(force);
        wakeUp();
    }

    public void applyImpulse(SkyVec3 impulse) {
        if (isStatic) return;
        velocity.addScaled(impulse, inverseMass);
        wakeUp();
    }

    public void applyForceAtPoint(SkyVec3 force, SkyVec3 worldPoint) {
        if (isStatic) return;
        accumulatedForce.add(force);
        SkyVec3 arm    = worldPoint.copy().sub(position);
        SkyVec3 torque = arm.cross(force);
        accumulatedTorque.add(torque);
        wakeUp();
    }

    public void applyAngularImpulse(SkyVec3 angularImpulse) {
        if (isStatic) return;
        SkyVec3 delta = worldInverseInertiaTensor.transform(angularImpulse);
        angularVelocity.add(delta);
        wakeUp();
    }

    public void applyGravity(SkyVec3 gravityAccel) {
        if (isStatic) return;
        accumulatedForce.addScaled(gravityAccel, mass);
    }

    // ─────────────────────────────────────────────────────────────────
    // UTILITY
    // ─────────────────────────────────────────────────────────────────

    public SkyVec3 localToWorld(SkyVec3 localOffset) {
        return rotation.rotate(localOffset).add(position);
    }

    public SkyVec3 getVelocityAtPoint(SkyVec3 worldPoint) {
        SkyVec3 arm = worldPoint.copy().sub(position);
        return velocity.copy().add(angularVelocity.cross(arm));
    }

    public void wakeUp() {
        if (isSleeping) {
            isSleeping = false;
            sleepTimer = 0.0;
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // SETTERS
    // ─────────────────────────────────────────────────────────────────

    public void setMass(double mass) {
        this.mass        = mass;
        this.inverseMass = (mass > 0.0) ? 1.0 / mass : 0.0;
    }

    public void setPosition(SkyVec3 pos) {
        position.set(pos);
        previousPosition.set(pos);
        writeSnapshot();
    }

    public void setRotation(SkyQuat rot) {
        rotation.set(rot);
        previousRotation.set(rot);
        writeSnapshot();
    }

    public void setVelocity(SkyVec3 vel)         { velocity.set(vel); }
    public void setAngularVelocity(SkyVec3 avel) { angularVelocity.set(avel); }
    public void setStatic(boolean v)             { this.isStatic = v; }
    public void setActive(boolean v)             { this.isActive = v; }
    public void setLinearDamping(double d)       { this.linearDamping  = Math.max(0, d); }
    public void setAngularDamping(double d)      { this.angularDamping = Math.max(0, d); }
    public void setRestitution(double r)         { this.restitution = Math.clamp(r,0,1); }
    public void setFriction(double f)            { this.friction = Math.max(0, f); }
    public void setDebugName(String name)        { this.debugName = name; }

    // ─────────────────────────────────────────────────────────────────
    // GETTERS
    // ─────────────────────────────────────────────────────────────────

    public long       getId()                        { return id; }
    public String     getDebugName()                 { return debugName; }
    public double     getMass()                      { return mass; }
    public double     getInverseMass()               { return inverseMass; }
    public SkyVec3    getPosition()                  { return position; }
    public SkyVec3    getVelocity()                  { return velocity; }
    public SkyQuat    getRotation()                  { return rotation; }
    public SkyVec3    getAngularVelocity()           { return angularVelocity; }
    public SkyVec3    getPreviousPosition()          { return previousPosition; }
    public SkyQuat    getPreviousRotation()          { return previousRotation; }
    public double     getRestitution()               { return restitution; }
    public double     getFriction()                  { return friction; }
    public boolean    isStatic()                     { return isStatic; }
    public boolean    isActive()                     { return isActive; }
    public boolean    isSleeping()                   { return isSleeping; }
    public SkyMatrix3 getWorldInverseInertiaTensor() { return worldInverseInertiaTensor; }

    @Override
    public String toString() {
        return String.format("RigidBody[%d '%s' | pos=%s | vel=%s | sleeping=%b]",
                id, debugName, position, velocity, isSleeping);
    }
}