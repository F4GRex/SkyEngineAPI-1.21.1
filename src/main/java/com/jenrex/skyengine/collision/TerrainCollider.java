package com.jenrex.skyengine.collision;

import com.jenrex.skyengine.math.SkyQuat;
import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * SKY ENGINE — TerrainCollider
 *
 * Tests a RigidBody against all solid Minecraft blocks in its vicinity.
 *
 * HOW IT WORKS — TWO PHASES:
 *
 *   BROAD PHASE:
 *     Build an AABB that wraps the entire rotating body (worst case).
 *     Scan every Minecraft block position within that AABB.
 *     Skip air and non-solid blocks immediately.
 *     This is cheap: just iterating block positions.
 *
 *   NARROW PHASE:
 *     For each solid block found in the broad phase, build its AABB.
 *     Test it against the body's AABB.
 *     If overlapping, compute penetration depth and collision normal.
 *     Generate a CollisionManifold for the resolver to use.
 *
 * WHY NOT GJK/EPA YET?
 *   GJK/EPA works on arbitrary convex shapes. Our rotating bodies are OBBs
 *   (Oriented Bounding Boxes). For Phase 5 we use AABB vs AABB which is
 *   fast and good enough. Phase 5.5 will upgrade to OBB vs terrain using
 *   Separating Axis Theorem (SAT), giving pixel-perfect rotated collisions.
 *
 * NOTE ON THREAD SAFETY:
 *   This class reads from the Minecraft world (level.getBlockState).
 *   Minecraft's world is NOT thread-safe for arbitrary reads.
 *   We call this from PhysicsWorld.step() which runs on the physics thread.
 *   To avoid crashes, we pass the ServerLevel reference and access it
 *   carefully — read-only block queries are generally safe in practice,
 *   but Phase 6 will add a proper block cache to fully solve this.
 */
public class TerrainCollider {

    /**
     * Small margin added to the body AABB during broad phase scan.
     * Makes sure we don't miss blocks right at the edge.
     */
    private static final double BROAD_PHASE_MARGIN = 0.1;

    /**
     * Half-extents used for the body's collision AABB.
     * Stored per-body in RigidBody in a later phase.
     * For now we read them from the body's bounding box.
     */
    private final SkyVec3 bodyHalfExtents;

    /** The Minecraft world — used to query block states */
    private final ServerLevel level;

    public TerrainCollider(SkyVec3 bodyHalfExtents, ServerLevel level) {
        this.bodyHalfExtents = bodyHalfExtents;
        this.level           = level;
    }

    // ─────────────────────────────────────────────────────────────────
    // MAIN DETECTION METHOD
    // ─────────────────────────────────────────────────────────────────

    /**
     * Detect all terrain collisions for a given rigid body.
     *
     * @param body  The physics body to test
     * @return      List of CollisionManifolds, one per penetrating block.
     *              Empty list means no collisions this step.
     */
    public List<CollisionManifold> detect(RigidBody body) {
        List<CollisionManifold> manifolds = new ArrayList<>();

        SkyVec3 position = body.getPosition();
        SkyQuat rotation = body.getRotation();

        // ── BROAD PHASE: Build world-space AABB of the rotated body ──
        AABB bodyAABB = AABB.fromRotatedBox(position, bodyHalfExtents, rotation)
                .expand(BROAD_PHASE_MARGIN);

        // Convert AABB extents to block coordinates for iteration
        int minBX = (int) Math.floor(bodyAABB.minX);
        int minBY = (int) Math.floor(bodyAABB.minY);
        int minBZ = (int) Math.floor(bodyAABB.minZ);
        int maxBX = (int) Math.ceil(bodyAABB.maxX);
        int maxBY = (int) Math.ceil(bodyAABB.maxY);
        int maxBZ = (int) Math.ceil(bodyAABB.maxZ);

        // ── NARROW PHASE: Test each nearby solid block ────────────────
        for (int bx = minBX; bx <= maxBX; bx++) {
            for (int by = minBY; by <= maxBY; by++) {
                for (int bz = minBZ; bz <= maxBZ; bz++) {

                    BlockPos pos   = new BlockPos(bx, by, bz);
                    BlockState state = level.getBlockState(pos);

                    // Skip non-solid blocks immediately (air, glass panes, water, etc.)
                    if (!isSolid(state, pos)) continue;

                    // Build the block's AABB (always unit cube for full blocks)
                    AABB blockAABB = new AABB(bx, by, bz, bx + 1, by + 1, bz + 1);

                    // Test body AABB vs block AABB (without the margin for accuracy)
                    AABB tightBodyAABB = AABB.fromRotatedBox(position, bodyHalfExtents, rotation);
                    SkyVec3 penetration = tightBodyAABB.getPenetration(blockAABB);

                    // No overlap on this block — skip
                    if (penetration == null) continue;

                    // The penetration vector points FROM body TOWARD block.
                    // We need the normal pointing FROM block TOWARD body (to push body out).
                    // So we NEGATE it.
                    SkyVec3 normal = penetration.copy().negate().normalize();
                    double  depth  = penetration.length();

                    // Contact point = center of the block's face that we hit.
                    // Approximate: center of the block + normal pointing at body × 0.5
                    SkyVec3 blockCenter = new SkyVec3(bx + 0.5, by + 0.5, bz + 0.5);
                    SkyVec3 contactPt   = blockCenter.copy().addScaled(normal.copy().negate(), 0.5);

                    manifolds.add(new CollisionManifold(body, normal, depth, contactPt));
                }
            }
        }

        return manifolds;
    }

    // ─────────────────────────────────────────────────────────────────
    // HELPERS
    // ─────────────────────────────────────────────────────────────────

    /**
     * Is this block solid enough for physics collision?
     *
     * We check the block's collision shape rather than its material.
     * A block with a non-empty VoxelShape is solid for our purposes.
     * This correctly excludes: air, grass, flowers, torches, etc.
     * And correctly includes: stone, dirt, wood, sand, gravel, etc.
     */
    private boolean isSolid(BlockState state, BlockPos pos) {
        if (state.isAir()) return false;

        VoxelShape shape = state.getCollisionShape(level, pos);
        return !shape.isEmpty();
    }
}