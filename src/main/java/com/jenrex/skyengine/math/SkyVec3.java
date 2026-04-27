package com.jenrex.skyengine.math;

/**
 * SKY ENGINE — SkyVec3
 *
 * A 3D vector. Think of it like an arrow in space.
 * It has three numbers: x, y, z.
 *
 * Examples of what a vector can represent:
 *   - Position:  "I am at (10, 64, -5) in the world"
 *   - Velocity:  "I am moving (+3, 0, -1) blocks per tick"
 *   - Force:     "Wind is pushing me (+0.5, 0, 0)"
 *
 * We build this ourselves (instead of using Minecraft's Vec3) because:
 *   - We need it to be MUTABLE (changeable in place, no garbage created)
 *   - We need special physics operations Minecraft's Vec3 doesn't have
 */
public class SkyVec3 {

    // The three components of this vector
    public double x, y, z;

    // ─────────────────────────────────────────
    // CONSTRUCTORS — Different ways to create a vector
    // ─────────────────────────────────────────

    /** Create a vector at (0, 0, 0) — the origin */
    public SkyVec3() {
        this.x = 0;
        this.y = 0;
        this.z = 0;
    }

    /** Create a vector with specific values */
    public SkyVec3(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Create a copy of another vector */
    public SkyVec3(SkyVec3 other) {
        this.x = other.x;
        this.y = other.y;
        this.z = other.z;
    }

    // ─────────────────────────────────────────
    // BASIC OPERATIONS
    // ─────────────────────────────────────────

    /**
     * Set this vector's values directly.
     * Returns 'this' so we can chain calls like: vec.set(1,2,3).scale(2)
     */
    public SkyVec3 set(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    /** Copy another vector's values into this one */
    public SkyVec3 set(SkyVec3 other) {
        this.x = other.x;
        this.y = other.y;
        this.z = other.z;
        return this;
    }

    /** Add another vector to this one. Like combining two arrows together. */
    public SkyVec3 add(SkyVec3 other) {
        this.x += other.x;
        this.y += other.y;
        this.z += other.z;
        return this;
    }

    /** Add raw values to this vector */
    public SkyVec3 add(double x, double y, double z) {
        this.x += x;
        this.y += y;
        this.z += z;
        return this;
    }

    /** Subtract another vector from this one */
    public SkyVec3 sub(SkyVec3 other) {
        this.x -= other.x;
        this.y -= other.y;
        this.z -= other.z;
        return this;
    }

    /**
     * Scale (multiply) this vector by a number.
     * Example: velocity.scale(0.98) applies drag — slows it down by 2% each tick.
     */
    public SkyVec3 scale(double scalar) {
        this.x *= scalar;
        this.y *= scalar;
        this.z *= scalar;
        return this;
    }

    /** Make every component zero. Resets the vector. */
    public SkyVec3 zero() {
        this.x = 0;
        this.y = 0;
        this.z = 0;
        return this;
    }

    // ─────────────────────────────────────────
    // ADVANCED MATH — The physics engine needs these
    // ─────────────────────────────────────────

    /**
     * LENGTH (Magnitude)
     *
     * "How long is this arrow?"
     * Uses Pythagoras in 3D: length = sqrt(x² + y² + z²)
     *
     * Example: velocity (3, 0, 4) has length 5. That means speed = 5 blocks/tick.
     */
    public double length() {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Length squared — faster than length() because no square root. Use when you only need to COMPARE lengths. */
    public double lengthSq() {
        return x * x + y * y + z * z;
    }

    /**
     * NORMALIZE
     *
     * Shrinks (or grows) the vector so its length becomes exactly 1.
     * Now it's a "direction arrow" with no speed baked in.
     *
     * Example: (3, 0, 4) normalized → (0.6, 0, 0.8)
     * You can then scale it to any speed: normalized.scale(mySpeed)
     */
    public SkyVec3 normalize() {
        double len = length();
        if (len > 1e-10) { // Avoid dividing by zero
            this.x /= len;
            this.y /= len;
            this.z /= len;
        }
        return this;
    }

    /**
     * DOT PRODUCT
     *
     * "How much does this arrow point in the same direction as another?"
     *  1.0  = they point the SAME direction
     *  0.0  = they are perpendicular (90 degrees apart)
     * -1.0  = they point OPPOSITE directions
     *
     * Used in collision detection and lighting math.
     */
    public double dot(SkyVec3 other) {
        return this.x * other.x + this.y * other.y + this.z * other.z;
    }

    /**
     * CROSS PRODUCT
     *
     * "What direction is perpendicular to BOTH of these arrows?"
     *
     * This is the magic behind torque (spinning force)!
     * When you push a door handle, the force is perpendicular to the arm —
     * that's exactly what cross product calculates.
     *
     * Returns a NEW vector (doesn't modify this one) to avoid confusion.
     */
    public SkyVec3 cross(SkyVec3 other) {
        return new SkyVec3(
                this.y * other.z - this.z * other.y,
                this.z * other.x - this.x * other.z,
                this.x * other.y - this.y * other.x
        );
    }

    /**
     * ADD SCALED
     *
     * Adds another vector multiplied by a scalar in ONE step.
     * This is the most common operation in physics integration:
     *
     *   position.addScaled(velocity, deltaTime)
     *   → position = position + (velocity × deltaTime)
     *
     * Saves allocating temporary objects in the hot physics loop.
     */
    public SkyVec3 addScaled(SkyVec3 other, double scalar) {
        this.x += other.x * scalar;
        this.y += other.y * scalar;
        this.z += other.z * scalar;
        return this;
    }

    /**
     * DISTANCE TO another vector.
     * "How far away are these two points?"
     */
    public double distanceTo(SkyVec3 other) {
        double dx = this.x - other.x;
        double dy = this.y - other.y;
        double dz = this.z - other.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Return a fresh copy of this vector so the original stays safe */
    public SkyVec3 copy() {
        return new SkyVec3(this.x, this.y, this.z);
    }

    /** Negate this vector — flip it to point the opposite direction */
    public SkyVec3 negate() {
        this.x = -this.x;
        this.y = -this.y;
        this.z = -this.z;
        return this;
    }

    // ─────────────────────────────────────────
    // UTILITY
    // ─────────────────────────────────────────

    /** Clamp each component between min and max. Useful for speed limits. */
    public SkyVec3 clamp(double min, double max) {
        this.x = Math.max(min, Math.min(max, this.x));
        this.y = Math.max(min, Math.min(max, this.y));
        this.z = Math.max(min, Math.min(max, this.z));
        return this;
    }

    /** Is this vector approximately zero? (within a tiny threshold) */
    public boolean isZero(double epsilon) {
        return Math.abs(x) < epsilon && Math.abs(y) < epsilon && Math.abs(z) < epsilon;
    }

    /** Check if two vectors are approximately equal */
    public boolean epsilonEquals(SkyVec3 other, double epsilon) {
        return Math.abs(this.x - other.x) < epsilon
                && Math.abs(this.y - other.y) < epsilon
                && Math.abs(this.z - other.z) < epsilon;
    }

    @Override
    public String toString() {
        return String.format("SkyVec3(%.4f, %.4f, %.4f)", x, y, z);
    }
}