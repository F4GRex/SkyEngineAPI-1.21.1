package com.jenrex.skyengine.sublevel;

import com.jenrex.skyengine.SkyEngine;
import com.jenrex.skyengine.math.SkyQuat;
import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;
import com.mojang.math.Transformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * SKY ENGINE — Sublevel
 *
 * A physics-simulated structure.
 *
 * PHASE 5 FIXES:
 *
 *   1. BLACK FACES — BlockDisplay entities get dark faces because
 *      Minecraft doesn't re-compute face lighting for Display entities
 *      that have non-identity transformations.
 *      Fix: set brightness to full (15, 15) via reflection so the block
 *      always renders at full brightness regardless of lighting state.
 *
 *   2. SNAPSHOT READS — sync() reads from getSnapPosition() /
 *      getSnapRotation() which are volatile and written once per complete
 *      physics step. Never catches a half-written value.
 *
 *   3. INTERPOLATION — setInterpolationDuration(2) via reflection makes
 *      the client animate display entity movement at its own framerate
 *      instead of snapping to new positions every server tick.
 */
public class Sublevel {

    // ─────────────────────────────────────────
    // REFLECTION — looked up once, cached forever
    // ─────────────────────────────────────────

    private static final Method SET_INTERPOLATION_DELAY;
    private static final Method SET_INTERPOLATION_DURATION;
    private static final Method SET_BRIGHTNESS;

    static {
        Method delay    = null;
        Method duration = null;
        Method bright   = null;

        // Interpolation delay
        for (String name : new String[]{
                "setInterpolationDelay", "setInterpolationStartDeltaTicks", "m_277361_"}) {
            try {
                delay = Display.class.getDeclaredMethod(name, int.class);
                delay.setAccessible(true);
                SkyEngine.LOGGER.info("[Sky Engine] Reflection: delay='{}'", name);
                break;
            } catch (NoSuchMethodException ignored) {}
        }

        // Interpolation duration
        for (String name : new String[]{
                "setInterpolationDuration", "m_277247_"}) {
            try {
                duration = Display.class.getDeclaredMethod(name, int.class);
                duration.setAccessible(true);
                SkyEngine.LOGGER.info("[Sky Engine] Reflection: duration='{}'", name);
                break;
            } catch (NoSuchMethodException ignored) {}
        }

        // Brightness — fixes black face rendering
        // setBrightnessOverride takes a packed int: (blockLight << 4) | (skyLight << 20)
        for (String name : new String[]{
                "setBrightnessOverride", "setGlow", "m_277259_", "m_277696_"}) {
            try {
                bright = Display.class.getDeclaredMethod(name, Integer.class);
                bright.setAccessible(true);
                SkyEngine.LOGGER.info("[Sky Engine] Reflection: brightness='{}'", name);
                break;
            } catch (NoSuchMethodException e) {
                try {
                    // Some versions use primitive int
                    bright = Display.class.getDeclaredMethod(name, int.class);
                    bright.setAccessible(true);
                    SkyEngine.LOGGER.info("[Sky Engine] Reflection: brightness='{}'(int)", name);
                    break;
                } catch (NoSuchMethodException ignored) {}
            }
        }

        if (delay    == null) SkyEngine.LOGGER.warn("[Sky Engine] Interpolation delay not found — will snap");
        if (duration == null) SkyEngine.LOGGER.warn("[Sky Engine] Interpolation duration not found — will snap");
        if (bright   == null) SkyEngine.LOGGER.warn("[Sky Engine] Brightness override not found — may show dark faces");

        SET_INTERPOLATION_DELAY    = delay;
        SET_INTERPOLATION_DURATION = duration;
        SET_BRIGHTNESS             = bright;
    }

    // ─────────────────────────────────────────
    // SETTINGS
    // ─────────────────────────────────────────

    private static final int INTERPOLATION_DURATION = 2;
    private static final int INTERPOLATION_DELAY    = 0;

    /**
     * Full brightness packed value for BlockDisplay.
     * Format: (blockLight & 0xF) << 4 | (skyLight & 0xF) << 20
     * Block=15, Sky=15 → 0x00F000F0
     */
    private static final int FULL_BRIGHT = (15 << 4) | (15 << 20);

    // ─────────────────────────────────────────
    // IDENTITY
    // ─────────────────────────────────────────

    private final long id;
    private static long nextId = 0;

    // ─────────────────────────────────────────
    // CORE DATA
    // ─────────────────────────────────────────

    private final RigidBody        body;
    private final List<VoxelEntry> voxels;
    private final List<UUID>       displayEntityIds = new ArrayList<>();
    private boolean                alive            = true;

    private static final SkyVec3 BLOCK_HALF = new SkyVec3(0.5, 0.5, 0.5);

    // ─────────────────────────────────────────
    // CONSTRUCTOR
    // ─────────────────────────────────────────

    public Sublevel(RigidBody body, List<VoxelEntry> voxels) {
        this.id     = nextId++;
        this.body   = body;
        this.voxels = new ArrayList<>(voxels);
    }

    // ─────────────────────────────────────────────────────────────────
    // SPAWN
    // ─────────────────────────────────────────────────────────────────

    public void spawnDisplays(ServerLevel level) {
        SkyQuat        rotation = body.getSnapRotation();
        SkyVec3        position = body.getSnapPosition();
        Transformation xform    = buildTransformation(rotation);

        for (VoxelEntry voxel : voxels) {
            SkyVec3 cornerOffset  = voxel.localOffset.copy().sub(BLOCK_HALF);
            SkyVec3 rotatedCorner = rotation.rotate(cornerOffset);
            SkyVec3 worldCorner   = position.copy().add(rotatedCorner);

            Display.BlockDisplay display = new Display.BlockDisplay(
                    EntityType.BLOCK_DISPLAY, level
            );

            display.setPos(worldCorner.x, worldCorner.y, worldCorner.z);
            display.setPosRaw(worldCorner.x, worldCorner.y, worldCorner.z);
            display.setOldPosAndRot();

            display.setBlockState(voxel.blockState);
            display.setTransformation(xform);

            applyInterpolation(display);
            applyBrightness(display);

            level.addFreshEntity(display);
            displayEntityIds.add(display.getUUID());
        }

        SkyEngine.LOGGER.info("Sublevel {}: Spawned {} displays at {}",
                id, voxels.size(), position);
    }

    // ─────────────────────────────────────────────────────────────────
    // SYNC — 20x per second, main thread
    // ─────────────────────────────────────────────────────────────────

    public void sync(ServerLevel level) {
        if (!alive) return;

        SkyQuat        rotation = body.getSnapRotation();
        SkyVec3        position = body.getSnapPosition();
        Transformation xform    = buildTransformation(rotation);

        for (int i = 0; i < voxels.size(); i++) {
            if (i >= displayEntityIds.size()) break;

            UUID uuid = displayEntityIds.get(i);
            net.minecraft.world.entity.Entity raw = level.getEntity(uuid);
            if (!(raw instanceof Display.BlockDisplay display)) continue;

            VoxelEntry voxel = voxels.get(i);

            SkyVec3 cornerOffset  = voxel.localOffset.copy().sub(BLOCK_HALF);
            SkyVec3 rotatedCorner = rotation.rotate(cornerOffset);
            SkyVec3 worldCorner   = position.copy().add(rotatedCorner);

            display.setPos(worldCorner.x, worldCorner.y, worldCorner.z);
            display.setTransformation(xform);
            applyInterpolation(display);
            // Brightness only needs setting on spawn — skip here for performance
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // DESTROY
    // ─────────────────────────────────────────────────────────────────

    public void destroy(ServerLevel level) {
        alive = false;
        int removed = 0;
        for (UUID uuid : displayEntityIds) {
            net.minecraft.world.entity.Entity entity = level.getEntity(uuid);
            if (entity != null) {
                entity.discard();
                removed++;
            }
        }
        displayEntityIds.clear();
        SkyEngine.LOGGER.info("Sublevel {}: Destroyed ({} removed).", id, removed);
    }

    // ─────────────────────────────────────────────────────────────────
    // HELPERS
    // ─────────────────────────────────────────────────────────────────

    private Transformation buildTransformation(SkyQuat q) {
        Quaternionf jomlQuat = new Quaternionf(
                (float) q.x,
                (float) q.y,
                (float) q.z,
                (float) q.w   // w LAST in JOML
        );
        return new Transformation(
                new Vector3f(0f, 0f, 0f),
                jomlQuat,
                new Vector3f(1f, 1f, 1f),
                new Quaternionf(0f, 0f, 0f, 1f)
        );
    }

    private void applyInterpolation(Display.BlockDisplay display) {
        try {
            if (SET_INTERPOLATION_DELAY    != null)
                SET_INTERPOLATION_DELAY.invoke(display, INTERPOLATION_DELAY);
            if (SET_INTERPOLATION_DURATION != null)
                SET_INTERPOLATION_DURATION.invoke(display, INTERPOLATION_DURATION);
        } catch (Exception ignored) {}
    }

    /**
     * Set full brightness on the display entity.
     *
     * BlockDisplay with a transformation loses its normal face shading
     * because Minecraft doesn't re-compute lighting for transformed entities.
     * Setting brightness to (15, 15) overrides this to always render bright.
     *
     * The packed format: (blockLight << 4) | (skyLight << 20)
     * Both at 15 = fully lit in all lighting conditions.
     */
    private void applyBrightness(Display.BlockDisplay display) {
        try {
            if (SET_BRIGHTNESS != null) {
                SET_BRIGHTNESS.invoke(display, FULL_BRIGHT);
            }
        } catch (Exception ignored) {}
    }

    // ─────────────────────────────────────────
    // GETTERS
    // ─────────────────────────────────────────

    public long             getId()         { return id; }
    public RigidBody        getBody()       { return body; }
    public boolean          isAlive()       { return alive; }
    public int              getVoxelCount() { return voxels.size(); }
    public List<VoxelEntry> getVoxels()     { return voxels; }

    @Override
    public String toString() {
        return String.format("Sublevel[id=%d, voxels=%d, alive=%b]",
                id, voxels.size(), alive);
    }
}