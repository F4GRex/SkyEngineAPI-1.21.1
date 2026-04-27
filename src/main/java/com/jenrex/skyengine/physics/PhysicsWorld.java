package com.jenrex.skyengine.physics;

import com.jenrex.skyengine.SkyEngine;
import com.jenrex.skyengine.math.SkyVec3;
import net.minecraft.server.level.ServerLevel;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SKY ENGINE — PhysicsWorld
 *
 * Holds all RigidBodies and drives integration at 60Hz.
 *
 * PHASE 5 THREAD SAFETY FIX:
 *
 *   OLD (broken): Physics thread called level.getBlockState() to detect
 *   collisions. Minecraft's ServerLevel is NOT thread-safe — reading it
 *   from a background thread returns garbage or air, so blocks don't
 *   exist from the physics thread's perspective → body falls through.
 *
 *   NEW (correct): Physics thread does ONLY math — gravity + integration.
 *   Collision detection runs on the MAIN SERVER THREAD (20Hz) where
 *   reading the world is perfectly safe. Impulses are written back into
 *   the body's velocity directly from the main thread.
 *
 *   This separation is actually how professional physics engines work:
 *   simulation (integration) is decoupled from collision querying.
 */
public class PhysicsWorld {

    // ─────────────────────────────────────────
    // TIMING
    // ─────────────────────────────────────────

    public static final double PHYSICS_HZ = 60.0;
    public static final double PHYSICS_DT = 1.0 / PHYSICS_HZ;

    // ─────────────────────────────────────────
    // STATE
    // ─────────────────────────────────────────

    private final Map<Long, RigidBody> bodies          = new ConcurrentHashMap<>();
    private final Map<Long, SkyVec3>   bodyHalfExtents = new ConcurrentHashMap<>();

    /** Bodies that fell out of bounds — removed after current step */
    private final Set<Long> removalQueue =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private final SkyVec3 gravity = new SkyVec3(0.0, -9.8, 0.0);

    /** Y coordinate below which bodies are auto-removed */
    private static final double VOID_Y = -100.0;

    // ─────────────────────────────────────────
    // STATS
    // ─────────────────────────────────────────

    private volatile int  activeBodyCount    = 0;
    private volatile int  sleepingBodyCount  = 0;
    private volatile int  lastCollisionCount = 0;
    private volatile long totalSteps         = 0;

    // ─────────────────────────────────────────
    // CONSTRUCTOR
    // ─────────────────────────────────────────

    public PhysicsWorld() {
        SkyEngine.LOGGER.info("PhysicsWorld initialized | gravity={} | {}Hz",
                gravity, PHYSICS_HZ);
    }

    // ─────────────────────────────────────────
    // BODY MANAGEMENT
    // ─────────────────────────────────────────

    public void addBody(RigidBody body) {
        bodies.put(body.getId(), body);
        SkyEngine.LOGGER.debug("PhysicsWorld: Added '{}' | total: {}",
                body.getDebugName(), bodies.size());
    }

    public void addBodyWithExtents(RigidBody body, SkyVec3 halfExtents) {
        bodies.put(body.getId(), body);
        bodyHalfExtents.put(body.getId(), halfExtents.copy());
        SkyEngine.LOGGER.debug("PhysicsWorld: Added '{}' extents={} | total: {}",
                body.getDebugName(), halfExtents, bodies.size());
    }

    public void removeBody(long bodyId) {
        RigidBody removed = bodies.remove(bodyId);
        bodyHalfExtents.remove(bodyId);
        if (removed != null) {
            SkyEngine.LOGGER.debug("PhysicsWorld: Removed '{}' | remaining: {}",
                    removed.getDebugName(), bodies.size());
        }
    }

    public void removeBody(RigidBody body)      { removeBody(body.getId()); }
    public RigidBody getBody(long id)           { return bodies.get(id); }
    public SkyVec3 getHalfExtents(long bodyId)  { return bodyHalfExtents.get(bodyId); }

    public Collection<RigidBody> getBodies() {
        return Collections.unmodifiableCollection(bodies.values());
    }

    // ─────────────────────────────────────────────────────────────────
    // PHYSICS STEP — Runs on PhysicsThread at 60Hz
    // ONLY does math — no world/level access at all
    // ─────────────────────────────────────────────────────────────────

    /**
     * Integrate all bodies forward by PHYSICS_DT seconds.
     *
     * This method must NEVER touch ServerLevel or any Minecraft world state.
     * It does only: gravity accumulation, force integration, sleep detection.
     * Collision is handled separately on the main thread.
     */
    public void step() {
        int active   = 0;
        int sleeping = 0;

        for (RigidBody body : bodies.values()) {
            if (!body.isActive()) continue;
            if (body.isStatic())  continue;

            // Out-of-bounds check — schedule removal, skip integration
            if (body.getPosition().y < VOID_Y) {
                SkyEngine.LOGGER.warn(
                        "[Sky Engine] Body '{}' fell below void (y={}). Removing.",
                        body.getDebugName(),
                        String.format("%.1f", body.getPosition().y)
                );
                removalQueue.add(body.getId());
                continue;
            }

            if (body.isSleeping()) {
                sleeping++;
                continue;
            }

            active++;

            // Apply gravity and integrate — pure math, no world access
            body.applyGravity(gravity);
            body.step(PHYSICS_DT);
        }

        // Flush removal queue
        for (long id : removalQueue) {
            removeBody(id);
        }
        removalQueue.clear();

        activeBodyCount   = active;
        sleepingBodyCount = sleeping;
        totalSteps++;
    }

    // ─────────────────────────────────────────────────────────────────
    // COLLISION COUNT — Written from main thread, read for status display
    // ─────────────────────────────────────────────────────────────────

    /** Called from main thread after collision resolution to update stats */
    public void reportCollisions(int count) {
        lastCollisionCount = count;
    }

    // ─────────────────────────────────────────
    // LIFECYCLE
    // ─────────────────────────────────────────

    public void clear() {
        int count = bodies.size();
        bodies.clear();
        bodyHalfExtents.clear();
        removalQueue.clear();
        SkyEngine.LOGGER.info("PhysicsWorld cleared. Removed {} bodies.", count);
    }

    public void logStatus() {
        SkyEngine.LOGGER.info(
                "[Sky Engine] bodies={} | active={} | sleeping={} | collisions={} | steps={}",
                bodies.size(), activeBodyCount, sleepingBodyCount,
                lastCollisionCount, totalSteps
        );
    }

    // ─────────────────────────────────────────
    // GETTERS
    // ─────────────────────────────────────────

    public int     getBodyCount()            { return bodies.size(); }
    public int     getActiveBodyCount()      { return activeBodyCount; }
    public int     getSleepingBodyCount()    { return sleepingBodyCount; }
    public int     getLastCollisionCount()   { return lastCollisionCount; }
    public long    getTotalSteps()           { return totalSteps; }
    public SkyVec3 getGravity()              { return gravity; }

    public void setGravity(double x, double y, double z) {
        gravity.set(x, y, z);
        SkyEngine.LOGGER.info("PhysicsWorld: Gravity → {}", gravity);
    }

    // No setLevel/clearLevel needed anymore — main thread owns world access
}