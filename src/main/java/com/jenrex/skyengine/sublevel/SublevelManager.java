package com.jenrex.skyengine.sublevel;

import com.jenrex.skyengine.SkyEngine;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SKY ENGINE — SublevelManager
 *
 * Registry for all active Sublevels.
 * Updated in Phase 5: addSublevel still works, but we also expose
 * trackSublevel() for cases where the body is registered separately
 * (e.g. via addBodyWithExtents for collision support).
 */
public class SublevelManager {

    private final CopyOnWriteArrayList<Sublevel> sublevels = new CopyOnWriteArrayList<>();

    public SublevelManager() {
        SkyEngine.LOGGER.info("SublevelManager initialized.");
    }

    // ─────────────────────────────────────────────────────────────────
    // MANAGEMENT
    // ─────────────────────────────────────────────────────────────────

    /**
     * Full add: registers body in physics world + spawns displays + tracks.
     * Use for simple cases where you don't need addBodyWithExtents.
     */
    public void addSublevel(Sublevel sublevel, ServerLevel level) {
        SkyEngine.PHYSICS_WORLD.addBody(sublevel.getBody());
        sublevel.spawnDisplays(level);
        sublevels.add(sublevel);
        SkyEngine.LOGGER.info("SublevelManager: Added sublevel {} | total: {}",
                sublevel.getId(), sublevels.size());
    }

    /**
     * Track-only: body and displays are already handled externally.
     * Use when you called addBodyWithExtents + spawnDisplays manually.
     */
    public void trackSublevel(Sublevel sublevel, ServerLevel level) {
        sublevels.add(sublevel);
        SkyEngine.LOGGER.info("SublevelManager: Tracking sublevel {} | total: {}",
                sublevel.getId(), sublevels.size());
    }

    /** Remove and destroy a specific sublevel */
    public void removeSublevel(Sublevel sublevel, ServerLevel level) {
        SkyEngine.PHYSICS_WORLD.removeBody(sublevel.getBody());
        sublevel.destroy(level);
        sublevels.remove(sublevel);
        SkyEngine.LOGGER.info("SublevelManager: Removed sublevel {} | remaining: {}",
                sublevel.getId(), sublevels.size());
    }

    /** Remove and destroy ALL sublevels */
    public void clearAll(ServerLevel level) {
        int count = sublevels.size();
        if (count == 0) {
            SkyEngine.LOGGER.info("SublevelManager: Nothing to clear.");
            return;
        }
        List<Sublevel> toRemove = new ArrayList<>(sublevels);
        for (Sublevel sublevel : toRemove) {
            SkyEngine.PHYSICS_WORLD.removeBody(sublevel.getBody());
            sublevel.destroy(level);
        }
        sublevels.clear();
        SkyEngine.LOGGER.info("SublevelManager: Cleared {} sublevel(s).", count);
    }

    // ─────────────────────────────────────────────────────────────────
    // SYNC
    // ─────────────────────────────────────────────────────────────────

    /** Sync all active sublevel display entities to physics positions. Called 20x/sec. */
    public void syncAll(ServerLevel level) {
        for (Sublevel sublevel : sublevels) {
            if (sublevel.isAlive()) sublevel.sync(level);
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // GETTERS
    // ─────────────────────────────────────────────────────────────────

    public Collection<Sublevel> getSublevels() {
        return Collections.unmodifiableCollection(sublevels);
    }

    public int getCount() { return sublevels.size(); }
}