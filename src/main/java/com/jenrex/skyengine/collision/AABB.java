package com.jenrex.skyengine.collision;

import com.jenrex.skyengine.math.SkyVec3;

/**
 * SKY ENGINE — AABB (Axis-Aligned Bounding Box)
 *
 * The simplest possible 3D shape — a box that is ALWAYS aligned to the world axes.
 * It never rotates. It's defined by just two corners: min and max.
 *
 * Example:
 *   min = (3.0, 64.0, -2.0)
 *   max = (6.0, 67.0,  1.0)
 *   → A 3×3×3 box in world space
 *
 * WHY WE NEED THIS:
 *   Even though our rigid bodies can rotate freely (using quaternions),
 *   we wrap them in a big AABB for the BROAD PHASE check.
 *
 *   "Is this body even CLOSE to anything?"
 *   Checking AABB overlap = 6 comparisons. Super cheap.
 *   If AABBs don't overlap, we skip all the expensive narrow phase math.
 *
 *   The AABB is always big enough to contain the body at ANY rotation —
 *   so it's a worst-case envelope, not a tight fit.
 *
 * MINECRAFT TERRAIN:
 *   Every solid block in Minecraft is also an AABB:
 *   min = (blockX, blockY, blockZ)
 *   max = (blockX+1, blockY+1, blockZ+1)
 */
public class AABB {

    /** Minimum corner (smallest x, y, z values) */
    public double minX, minY, minZ;

    /** Maximum corner (largest x, y, z values) */
    public double maxX, maxY, maxZ;

    // ─────────────────────────────────────────
    // CONSTRUCTORS
    // ─────────────────────────────────────────

    public AABB(double minX, double minY, double minZ,
                double maxX, double maxY, double maxZ) {
        this.minX = minX; this.minY = minY; this.minZ = minZ;
        this.maxX = maxX; this.maxY = maxY; this.maxZ = maxZ;
    }

    /** Create an AABB centered at a point with given half-extents */
    public static AABB fromCenterAndHalfExtents(SkyVec3 center, SkyVec3 halfExtents) {
        return new AABB(
                center.x - halfExtents.x, center.y - halfExtents.y, center.z - halfExtents.z,
                center.x + halfExtents.x, center.y + halfExtents.y, center.z + halfExtents.z
        );
    }

    /**
     * Create a WORLD-SPACE AABB that contains a ROTATED box.
     *
     * When a box rotates, its axis-aligned envelope gets BIGGER.
     * Think of a long stick rotated 45° — its AABB is wider than the stick.
     *
     * Formula: for each axis, the worst-case extent is the sum of
     * |rotated half-extent components| across all axes.
     *
     * This gives us a conservative (always big enough) AABB.
     *
     * @param center       World-space center of mass
     * @param halfExtents  Local-space half-extents of the box (before rotation)
     * @param rotation     Current rotation quaternion
     */
    public static AABB fromRotatedBox(SkyVec3 center,
                                      SkyVec3 halfExtents,
                                      com.jenrex.skyengine.math.SkyQuat rotation) {
        // Rotate the three half-extent axes and find the worst-case projection
        // on each world axis. This is the standard "OBB to AABB" formula.

        // The three local axes after rotation
        SkyVec3 axisX = rotation.rotate(new SkyVec3(halfExtents.x, 0, 0));
        SkyVec3 axisY = rotation.rotate(new SkyVec3(0, halfExtents.y, 0));
        SkyVec3 axisZ = rotation.rotate(new SkyVec3(0, 0, halfExtents.z));

        // Worst-case extent on each world axis = sum of absolute rotated components
        double ex = Math.abs(axisX.x) + Math.abs(axisY.x) + Math.abs(axisZ.x);
        double ey = Math.abs(axisX.y) + Math.abs(axisY.y) + Math.abs(axisZ.y);
        double ez = Math.abs(axisX.z) + Math.abs(axisY.z) + Math.abs(axisZ.z);

        return new AABB(
                center.x - ex, center.y - ey, center.z - ez,
                center.x + ex, center.y + ey, center.z + ez
        );
    }

    // ─────────────────────────────────────────
    // OVERLAP TESTS
    // ─────────────────────────────────────────

    /**
     * OVERLAP CHECK — Are these two AABBs intersecting?
     *
     * Two boxes overlap if and only if they overlap on ALL THREE axes.
     * If they're separated on even one axis, they cannot be touching.
     *
     * This is the SAT (Separating Axis Theorem) in its simplest form —
     * for axis-aligned boxes, we only need to check the 3 world axes.
     */
    public boolean overlaps(AABB other) {
        return this.maxX > other.minX && this.minX < other.maxX   // X axis
                && this.maxY > other.minY && this.minY < other.maxY   // Y axis
                && this.maxZ > other.minZ && this.minZ < other.maxZ;  // Z axis
    }

    /**
     * PENETRATION DEPTH — How deeply is another AABB inside this one?
     *
     * For each axis, the penetration is how much the boxes overlap on that axis.
     * The shallowest overlap axis is the "minimum penetration axis" —
     * the shortest path to push the bodies apart.
     *
     * @return SkyVec3 where each component is the signed overlap on that axis.
     *         Returns null if the boxes are NOT overlapping.
     */
    public SkyVec3 getPenetration(AABB other) {
        if (!overlaps(other)) return null;

        // Overlap on each axis (always positive since we already checked overlaps())
        double overlapX = Math.min(this.maxX, other.maxX) - Math.max(this.minX, other.minX);
        double overlapY = Math.min(this.maxY, other.maxY) - Math.max(this.minY, other.minY);
        double overlapZ = Math.min(this.maxZ, other.maxZ) - Math.max(this.minZ, other.minZ);

        // Find the MINIMUM penetration axis — the cheapest escape route
        if (overlapX <= overlapY && overlapX <= overlapZ) {
            // Escape along X — figure out direction (sign)
            double sign = (this.centerX() < other.centerX()) ? -1.0 : 1.0;
            return new SkyVec3(sign * overlapX, 0, 0);
        } else if (overlapY <= overlapX && overlapY <= overlapZ) {
            // Escape along Y (most common for terrain — falling object hits flat floor)
            double sign = (this.centerY() < other.centerY()) ? -1.0 : 1.0;
            return new SkyVec3(0, sign * overlapY, 0);
        } else {
            // Escape along Z
            double sign = (this.centerZ() < other.centerZ()) ? -1.0 : 1.0;
            return new SkyVec3(0, 0, sign * overlapZ);
        }
    }

    // ─────────────────────────────────────────
    // UTILITY
    // ─────────────────────────────────────────

    public double centerX() { return (minX + maxX) * 0.5; }
    public double centerY() { return (minY + maxY) * 0.5; }
    public double centerZ() { return (minZ + maxZ) * 0.5; }

    public double sizeX() { return maxX - minX; }
    public double sizeY() { return maxY - minY; }
    public double sizeZ() { return maxZ - minZ; }

    /** Expand this AABB by a margin on all sides (useful for sweep tests) */
    public AABB expand(double margin) {
        return new AABB(
                minX - margin, minY - margin, minZ - margin,
                maxX + margin, maxY + margin, maxZ + margin
        );
    }

    /** Does this AABB contain a specific point? */
    public boolean containsPoint(SkyVec3 p) {
        return p.x >= minX && p.x <= maxX
                && p.y >= minY && p.y <= maxY
                && p.z >= minZ && p.z <= maxZ;
    }

    @Override
    public String toString() {
        return String.format("AABB[(%.2f,%.2f,%.2f)→(%.2f,%.2f,%.2f)]",
                minX, minY, minZ, maxX, maxY, maxZ);
    }
}