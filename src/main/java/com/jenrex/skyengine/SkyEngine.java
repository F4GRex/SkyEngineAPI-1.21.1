package com.jenrex.skyengine;

import com.jenrex.skyengine.physics.PhysicsThread;
import com.jenrex.skyengine.physics.PhysicsWorld;
import com.jenrex.skyengine.sublevel.SublevelManager;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

/**
 * SKY ENGINE — Main Mod Class
 *
 * Three global singletons power the entire engine:
 *
 *   PHYSICS_WORLD    — Holds all RigidBodies, runs the simulation math
 *   PHYSICS_THREAD   — Drives PHYSICS_WORLD.step() at 60Hz in the background
 *   SUBLEVEL_MANAGER — Tracks all visual physics objects, syncs to Minecraft
 *
 * They are public static so any class (or API consumer) can access them:
 *   SkyEngine.PHYSICS_WORLD.addBody(myShip);
 *   SkyEngine.SUBLEVEL_MANAGER.addSublevel(myShip, level);
 */
@Mod(SkyEngine.MOD_ID)
public class SkyEngine {

    public static final String MOD_ID = "skyengine";
    public static final Logger LOGGER  = LogUtils.getLogger();

    // ─────────────────────────────────────────────────────────────────
    // GLOBAL SINGLETONS — Created at mod load, alive for entire game session
    // ─────────────────────────────────────────────────────────────────

    /** The physics simulation world — holds all RigidBodies */
    public static final PhysicsWorld    PHYSICS_WORLD    = new PhysicsWorld();

    /** The background physics thread — steps the world at 60Hz */
    public static final PhysicsThread   PHYSICS_THREAD   = new PhysicsThread(PHYSICS_WORLD);

    /** The sublevel registry — manages all visual physics objects */
    public static final SublevelManager SUBLEVEL_MANAGER = new SublevelManager();

    // ─────────────────────────────────────────────────────────────────
    // CONSTRUCTOR
    // ─────────────────────────────────────────────────────────────────

    public SkyEngine(IEventBus modEventBus) {
        modEventBus.addListener(this::onSetup);

        LOGGER.info("╔══════════════════════════════════════════╗");
        LOGGER.info("║   SKY ENGINE — Loading...                ║");
        LOGGER.info("║   Physics:  {}Hz background thread      ║", (int) PhysicsWorld.PHYSICS_HZ);
        LOGGER.info("║   Renderer: BlockDisplay entities        ║");
        LOGGER.info("║   Math:     Quaternion (no gimbal lock)  ║");
        LOGGER.info("╚══════════════════════════════════════════╝");
    }

    private void onSetup(FMLCommonSetupEvent event) {
        LOGGER.info("[Sky Engine] Setup complete.");
        LOGGER.info("[Sky Engine] PhysicsWorld    ✓");
        LOGGER.info("[Sky Engine] PhysicsThread   ✓  (standing by for server start)");
        LOGGER.info("[Sky Engine] SublevelManager ✓");
    }
}