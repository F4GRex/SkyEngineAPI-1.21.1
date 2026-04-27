package com.jenrex.skyengine.math;

/**
 * SKY ENGINE — SkyQuat (Quaternion)
 *
 * A quaternion is a 4-number system for representing 3D rotation.
 * It sounds scary, but think of it like this:
 *
 *   Euler angles (yaw/pitch/roll) = A simple but BROKEN compass.
 *     If you point straight up or straight down, it gets confused
 *     and starts spinning randomly. This is called "Gimbal Lock."
 *     Vanilla Minecraft uses this. It's why planes go crazy at 90° pitch.
 *
 *   Quaternion = A perfect compass that NEVER gets confused.
 *     No matter what direction you face, it always works flawlessly.
 *
 * The four numbers: w, x, y, z
 *   w = "how much is this a pure rotation?" (cos of half the angle)
 *   x, y, z = "what axis are we rotating around?" (sin of half angle × axis)
 *
 * The identity quaternion (1, 0, 0, 0) means "no rotation at all" —
 * like a compass pointing North.
 */
public class SkyQuat {

    public double w, x, y, z;

    // ─────────────────────────────────────────
    // CONSTRUCTORS
    // ─────────────────────────────────────────

    /** Identity quaternion — no rotation. Like a compass pointing North. */
    public SkyQuat() {
        this.w = 1.0;
        this.x = 0.0;
        this.y = 0.0;
        this.z = 0.0;
    }

    /** Create a quaternion with specific values (advanced use) */
    public SkyQuat(double w, double x, double y, double z) {
        this.w = w;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Copy constructor */
    public SkyQuat(SkyQuat other) {
        this.w = other.w;
        this.x = other.x;
        this.y = other.y;
        this.z = other.z;
    }

    // ─────────────────────────────────────────
    // FACTORY METHODS — Easy ways to create rotations
    // ─────────────────────────────────────────

    /**
     * Create a rotation quaternion from an AXIS and ANGLE.
     *
     * This is the most intuitive way to create a rotation:
     *   "Rotate 45 degrees around the Y axis"
     *   → fromAxisAngle(new SkyVec3(0,1,0), Math.toRadians(45))
     *
     * @param axis   The axis to spin around (must be normalized/length=1)
     * @param angleRadians  How many radians to rotate (use Math.toRadians() to convert degrees)
     */
    public static SkyQuat fromAxisAngle(SkyVec3 axis, double angleRadians) {
        double halfAngle = angleRadians * 0.5;
        double sin = Math.sin(halfAngle);
        return new SkyQuat(
                Math.cos(halfAngle),
                axis.x * sin,
                axis.y * sin,
                axis.z * sin
        );
    }

    /**
     * Create a quaternion from Euler angles (yaw, pitch, roll).
     *
     * We accept Euler from the outside world (vanilla Minecraft uses them)
     * but internally convert to quaternion immediately.
     *
     * @param yaw   Left/right rotation in radians
     * @param pitch Up/down rotation in radians
     * @param roll  Tilt/barrel-roll in radians
     */
    public static SkyQuat fromEuler(double yaw, double pitch, double roll) {
        double cy = Math.cos(yaw   * 0.5);
        double sy = Math.sin(yaw   * 0.5);
        double cp = Math.cos(pitch * 0.5);
        double sp = Math.sin(pitch * 0.5);
        double cr = Math.cos(roll  * 0.5);
        double sr = Math.sin(roll  * 0.5);

        return new SkyQuat(
                cr * cp * cy + sr * sp * sy,
                sr * cp * cy - cr * sp * sy,
                cr * sp * cy + sr * cp * sy,
                cr * cp * sy - sr * sp * cy
        );
    }

    // ─────────────────────────────────────────
    // CORE OPERATIONS
    // ─────────────────────────────────────────

    /** Reset to identity — no rotation */
    public SkyQuat identity() {
        this.w = 1.0;
        this.x = 0.0;
        this.y = 0.0;
        this.z = 0.0;
        return this;
    }

    /** Copy another quaternion's values into this one */
    public SkyQuat set(SkyQuat other) {
        this.w = other.w;
        this.x = other.x;
        this.y = other.y;
        this.z = other.z;
        return this;
    }

    /**
     * MULTIPLY (Combine two rotations)
     *
     * This is how you "chain" rotations together.
     * Think of it like: "first rotate by A, then rotate the result by B"
     *
     * WARNING: Order matters! A × B ≠ B × A in quaternion math.
     * (Just like turning left then forward is different from forward then left)
     *
     * This modifies THIS quaternion in place.
     */
    public SkyQuat multiply(SkyQuat other) {
        double nw = this.w * other.w - this.x * other.x - this.y * other.y - this.z * other.z;
        double nx = this.w * other.x + this.x * other.w + this.y * other.z - this.z * other.y;
        double ny = this.w * other.y - this.x * other.z + this.y * other.w + this.z * other.x;
        double nz = this.w * other.z + this.x * other.y - this.y * other.x + this.z * other.w;
        this.w = nw;
        this.x = nx;
        this.y = ny;
        this.z = nz;
        return this;
    }

    /** Returns a NEW quaternion = this × other, without modifying this */
    public SkyQuat multiplied(SkyQuat other) {
        return new SkyQuat(this).multiply(other);
    }

    /**
     * NORMALIZE
     *
     * A quaternion must always have length = 1.0 to represent a pure rotation.
     * Floating-point errors build up over time and make it drift away from 1.0.
     * We call normalize() after every physics tick to correct this drift.
     * (This is like re-calibrating a compass regularly.)
     */
    public SkyQuat normalize() {
        double len = Math.sqrt(w * w + x * x + y * y + z * z);
        if (len > 1e-10) {
            this.w /= len;
            this.x /= len;
            this.y /= len;
            this.z /= len;
        }
        return this;
    }

    /**
     * CONJUGATE (Inverse rotation)
     *
     * Flips the rotation direction.
     * If this quaternion rotates something clockwise,
     * the conjugate rotates it counter-clockwise.
     *
     * Used in collision resolution to "undo" a rotation.
     */
    public SkyQuat conjugate() {
        return new SkyQuat(this.w, -this.x, -this.y, -this.z);
    }

    /**
     * ROTATE A VECTOR
     *
     * This is the main thing we do every physics tick:
     * "Where does this point end up after rotating it by our quaternion?"
     *
     * The formula is:  rotated = q × (0, v) × q*
     * (where q* is the conjugate of q)
     *
     * Example: A block at offset (1, 0, 0) from center, after a 90° Y rotation,
     * ends up at (0, 0, -1) — this method calculates that.
     */
    public SkyVec3 rotate(SkyVec3 v) {
        // Convert vector to a pure quaternion
        double qx = this.x, qy = this.y, qz = this.z, qw = this.w;
        double vx = v.x,    vy = v.y,    vz = v.z;

        // t = 2 * cross(q.xyz, v)
        double tx = 2.0 * (qy * vz - qz * vy);
        double ty = 2.0 * (qz * vx - qx * vz);
        double tz = 2.0 * (qx * vy - qy * vx);

        // rotated = v + qw * t + cross(q.xyz, t)
        return new SkyVec3(
                vx + qw * tx + (qy * tz - qz * ty),
                vy + qw * ty + (qz * tx - qx * tz),
                vz + qw * tz + (qx * ty - qy * tx)
        );
    }

    /**
     * INTEGRATE ANGULAR VELOCITY
     *
     * "Apply a spin to this rotation over a time step."
     *
     * This is called every physics tick to update how much an object has rotated.
     * angularVelocity is a vector where:
     *   - Its DIRECTION is the axis being spun around
     *   - Its LENGTH is how fast it's spinning (radians per second)
     *
     * @param angularVelocity  The spin vector (world space)
     * @param dt               Delta time — how long this tick is in seconds (usually 0.05 for 20 TPS)
     */
    public SkyQuat integrateAngularVelocity(SkyVec3 angularVelocity, double dt) {
        // Build a tiny rotation quaternion from the angular velocity
        double halfDt = dt * 0.5;
        SkyQuat spin = new SkyQuat(
                0.0,
                angularVelocity.x * halfDt,
                angularVelocity.y * halfDt,
                angularVelocity.z * halfDt
        );

        // Chain the spin onto our current rotation
        this.w += spin.w * this.w - spin.x * this.x - spin.y * this.y - spin.z * this.z;
        this.x += spin.w * this.x + spin.x * this.w + spin.y * this.z - spin.z * this.y;
        this.y += spin.w * this.y - spin.x * this.z + spin.y * this.w + spin.z * this.x;
        this.z += spin.w * this.z + spin.x * this.y - spin.y * this.x + spin.z * this.w;

        // Re-normalize to fix floating-point drift
        return this.normalize();
    }

    /**
     * SLERP (Spherical Linear Interpolation)
     *
     * Smooth blend between two rotations.
     * Used by the renderer to smoothly interpolate between physics ticks
     * so the ship looks smooth at 60fps even though physics only runs at 20 TPS.
     *
     * @param target  The rotation to blend toward
     * @param t       0.0 = fully THIS rotation, 1.0 = fully TARGET rotation
     */
    public SkyQuat slerp(SkyQuat target, double t) {
        double dot = this.w * target.w + this.x * target.x
                + this.y * target.y + this.z * target.z;

        // If dot is negative, flip target to take the shorter path
        double tw = target.w, tx = target.x, ty = target.y, tz = target.z;
        if (dot < 0.0) {
            tw = -tw; tx = -tx; ty = -ty; tz = -tz;
            dot = -dot;
        }

        // If very close, just linearly interpolate to avoid numerical issues
        if (dot > 0.9995) {
            return new SkyQuat(
                    this.w + t * (tw - this.w),
                    this.x + t * (tx - this.x),
                    this.y + t * (ty - this.y),
                    this.z + t * (tz - this.z)
            ).normalize();
        }

        double angle     = Math.acos(dot);
        double sinAngle  = Math.sin(angle);
        double scaleThis = Math.sin((1.0 - t) * angle) / sinAngle;
        double scaleOther= Math.sin(t * angle)          / sinAngle;

        return new SkyQuat(
                scaleThis * this.w + scaleOther * tw,
                scaleThis * this.x + scaleOther * tx,
                scaleThis * this.y + scaleOther * ty,
                scaleThis * this.z + scaleOther * tz
        );
    }

    /**
     * Convert this quaternion to Euler angles (yaw, pitch, roll) in radians.
     * Used ONLY for debug output — internally we always use quaternions.
     *
     * @return SkyVec3 where x=pitch, y=yaw, z=roll
     */
    public SkyVec3 toEuler() {
        // Pitch (x-axis rotation)
        double sinrCosp = 2.0 * (w * x + y * z);
        double cosrCosp = 1.0 - 2.0 * (x * x + y * y);
        double pitch    = Math.atan2(sinrCosp, cosrCosp);

        // Yaw (y-axis rotation)
        double sinp = 2.0 * (w * y - z * x);
        double yaw;
        if (Math.abs(sinp) >= 1.0)
            yaw = Math.copySign(Math.PI / 2, sinp); // Clamp at ±90°
        else
            yaw = Math.asin(sinp);

        // Roll (z-axis rotation)
        double sinyCosp = 2.0 * (w * z + x * y);
        double cosyCosp = 1.0 - 2.0 * (y * y + z * z);
        double roll     = Math.atan2(sinyCosp, cosyCosp);

        return new SkyVec3(pitch, yaw, roll);
    }

    @Override
    public String toString() {
        return String.format("SkyQuat(w=%.4f, x=%.4f, y=%.4f, z=%.4f)", w, x, y, z);
    }
}