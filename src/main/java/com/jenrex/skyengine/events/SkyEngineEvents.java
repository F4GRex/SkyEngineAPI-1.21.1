package com.jenrex.skyengine.events;

import com.jenrex.skyengine.SkyEngine;
import com.jenrex.skyengine.collision.CollisionManifold;
import com.jenrex.skyengine.collision.CollisionResolver;
import com.jenrex.skyengine.collision.TerrainCollider;
import com.jenrex.skyengine.commands.SkyEngineCommand;
import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Collection;
import java.util.List;

/**
 * SKY ENGINE — SkyEngineEvents
 *
 * Hooks Sky Engine into Minecraft's server lifecycle.
 *
 * PHASE 5 FIX — Main thread collision:
 *
 *   Every server tick (20Hz), AFTER physics has integrated 3 steps at 60Hz,
 *   we run terrain collision detection HERE on the main thread.
 *
 *   This is the ONLY place level.getBlockState() is called.
 *   It is perfectly safe here — we're on the same thread as Minecraft.
 *
 * TICK ORDER each server tick:
 *   1. PhysicsThread has already run ~3 integration steps (60Hz background)
 *   2. onServerTickPost fires (main thread)
 *   3. Run collision detection against world (safe — main thread)
 *   4. Resolve collisions (apply impulses to bodies)
 *   5. Sync physics positions → display entities
 */
@EventBusSubscriber(modid = SkyEngine.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public class SkyEngineEvents {

    private static final int LOG_INTERVAL_TICKS = 100;
    private static int tickCounter = 0;
    private static ServerLevel cachedLevel = null;

    /** Shared resolver — stateless, safe to reuse */
    private static final CollisionResolver resolver = new CollisionResolver();

    // ─────────────────────────────────────────
    // COMMAND REGISTRATION
    // ─────────────────────────────────────────

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        SkyEngineCommand.register(event.getDispatcher());
    }

    // ─────────────────────────────────────────
    // SERVER LIFECYCLE
    // ─────────────────────────────────────────

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        SkyEngine.LOGGER.info("[Sky Engine] Server starting...");
        cachedLevel = event.getServer().overworld();
        SkyEngine.PHYSICS_THREAD.startSimulation();
        SkyEngine.LOGGER.info("[Sky Engine] Physics ONLINE. " +
                "Integration=60Hz (background) | Collision=20Hz (main thread)");
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SkyEngine.LOGGER.info("[Sky Engine] Server stopping...");

        if (cachedLevel != null) {
            SkyEngine.SUBLEVEL_MANAGER.clearAll(cachedLevel);
        }

        SkyEngine.PHYSICS_THREAD.stopSimulation();
        SkyEngine.PHYSICS_WORLD.clear();
        cachedLevel = null;

        SkyEngine.LOGGER.info("[Sky Engine] Physics OFFLINE.");
    }

    // ─────────────────────────────────────────────────────────────────
    // SERVER TICK — Main thread, 20Hz
    // ─────────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onServerTickPost(ServerTickEvent.Post event) {
        if (cachedLevel == null) return;

        // ── 1. COLLISION DETECTION + RESOLUTION ──────────────────────
        // Safe here — main thread owns the world.
        // Physics thread only touches body velocity/position fields.
        int totalCollisions = runCollision(cachedLevel);
        SkyEngine.PHYSICS_WORLD.reportCollisions(totalCollisions);

        // ── 2. SYNC PHYSICS → DISPLAY ENTITIES ───────────────────────
        if (SkyEngine.SUBLEVEL_MANAGER.getCount() > 0) {
            SkyEngine.SUBLEVEL_MANAGER.syncAll(cachedLevel);
        }

        // ── 3. STATUS LOG every 5 seconds ────────────────────────────
        tickCounter++;
        if (tickCounter >= LOG_INTERVAL_TICKS) {
            tickCounter = 0;
            if (SkyEngine.PHYSICS_WORLD.getBodyCount() > 0) {
                SkyEngine.PHYSICS_WORLD.logStatus();
                SkyEngine.LOGGER.info(
                        "[Sky Engine] Thread | avgStep={}ms | overruns={}",
                        String.format("%.3f", SkyEngine.PHYSICS_THREAD.getAvgStepMs()),
                        SkyEngine.PHYSICS_THREAD.getOverrunCount()
                );
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // COLLISION — Runs on main thread every tick
    // ─────────────────────────────────────────────────────────────────

    /**
     * Detect and resolve terrain collisions for all active bodies.
     *
     * This runs on the MAIN SERVER THREAD — the only thread where
     * level.getBlockState() is safe to call.
     *
     * For each body:
     *   1. Build AABB envelope around it
     *   2. Scan nearby solid blocks (TerrainCollider)
     *   3. Merge all contacts into one manifold
     *   4. Resolve with one impulse call
     *
     * @param level  The server world — safe to read on main thread
     * @return       Total number of block contacts detected this tick
     */
    private static int runCollision(ServerLevel level) {
        Collection<RigidBody> bodies = SkyEngine.PHYSICS_WORLD.getBodies();
        int totalContacts = 0;

        for (RigidBody body : bodies) {
            if (!body.isActive() || body.isStatic() || body.isSleeping()) continue;

            SkyVec3 halfExtents = SkyEngine.PHYSICS_WORLD.getHalfExtents(body.getId());
            if (halfExtents == null) continue;

            // Detect all block contacts — safe on main thread
            TerrainCollider collider = new TerrainCollider(halfExtents, level);
            List<CollisionManifold> manifolds = collider.detect(body);

            if (manifolds.isEmpty()) continue;

            totalContacts += manifolds.size();

            // Merge into one manifold and resolve once
            CollisionManifold merged = mergeManifolds(manifolds);
            resolver.resolve(merged);
        }

        return totalContacts;
    }

    /**
     * Merge all collision manifolds for one body into a single representative one.
     *
     * Uses the deepest penetration normal, averaged contact point.
     * This prevents applying multiple full impulses for multi-block contact.
     */
    private static CollisionManifold mergeManifolds(List<CollisionManifold> manifolds) {
        CollisionManifold deepest = manifolds.get(0);
        double sumX = 0, sumY = 0, sumZ = 0;
        int count = manifolds.size();

        for (CollisionManifold m : manifolds) {
            if (m.penetration > deepest.penetration) {
                deepest = m;
            }
            sumX += m.contactPoint.x;
            sumY += m.contactPoint.y;
            sumZ += m.contactPoint.z;
        }

        return new CollisionManifold(
                deepest.bodyA,
                deepest.normal,
                deepest.penetration,
                new SkyVec3(sumX / count, sumY / count, sumZ / count)
        );
    }
}