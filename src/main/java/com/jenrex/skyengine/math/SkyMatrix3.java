package com.jenrex.skyengine.math;

/**
 * SKY ENGINE — SkyMatrix3
 *
 * A 3×3 matrix. Nine numbers arranged in a grid:
 *
 *   [ m00  m01  m02 ]
 *   [ m10  m11  m12 ]
 *   [ m20  m21  m22 ]
 *
 * Main uses in Sky Engine:
 *   1. INERTIA TENSOR — "How hard is it to spin this object?"
 *      Each axis can have different resistance to rotation.
 *      A wide flat ship resists rolling but spins easily on Y.
 *
 *   2. ROTATION MATRIX — Convert a quaternion to a matrix for
 *      transforming multiple points efficiently.
 */
public class SkyMatrix3 {

    // The nine elements stored in row-major order
    public double m00, m01, m02;
    public double m10, m11, m12;
    public double m20, m21, m22;

    // ─────────────────────────────────────────
    // CONSTRUCTORS
    // ─────────────────────────────────────────

    /** Identity matrix — like the number "1" for matrices. Multiplying by this does nothing. */
    public SkyMatrix3() {
        setIdentity();
    }

    /** Create from explicit values */
    public SkyMatrix3(
            double m00, double m01, double m02,
            double m10, double m11, double m12,
            double m20, double m21, double m22
    ) {
        this.m00 = m00; this.m01 = m01; this.m02 = m02;
        this.m10 = m10; this.m11 = m11; this.m12 = m12;
        this.m20 = m20; this.m21 = m21; this.m22 = m22;
    }

    /** Copy constructor */
    public SkyMatrix3(SkyMatrix3 other) {
        set(other);
    }

    // ─────────────────────────────────────────
    // SETUP METHODS
    // ─────────────────────────────────────────

    /** Set to identity matrix (diagonal = 1, everything else = 0) */
    public SkyMatrix3 setIdentity() {
        m00 = 1; m01 = 0; m02 = 0;
        m10 = 0; m11 = 1; m12 = 0;
        m20 = 0; m21 = 0; m22 = 1;
        return this;
    }

    /** Set to a diagonal matrix — used for inertia tensors of simple box shapes */
    public SkyMatrix3 setDiagonal(double d0, double d1, double d2) {
        m00 = d0; m01 = 0;  m02 = 0;
        m10 = 0;  m11 = d1; m12 = 0;
        m20 = 0;  m21 = 0;  m22 = d2;
        return this;
    }

    /** Copy another matrix's values into this one */
    public SkyMatrix3 set(SkyMatrix3 other) {
        this.m00 = other.m00; this.m01 = other.m01; this.m02 = other.m02;
        this.m10 = other.m10; this.m11 = other.m11; this.m12 = other.m12;
        this.m20 = other.m20; this.m21 = other.m21; this.m22 = other.m22;
        return this;
    }

    // ─────────────────────────────────────────
    // CORE OPERATIONS
    // ─────────────────────────────────────────

    /**
     * TRANSFORM A VECTOR
     *
     * Multiply this matrix by a vector.
     * This is how we convert angular momentum to angular velocity:
     *   angularVelocity = inverseInertiaTensor × angularMomentum
     */
    public SkyVec3 transform(SkyVec3 v) {
        return new SkyVec3(
                m00 * v.x + m01 * v.y + m02 * v.z,
                m10 * v.x + m11 * v.y + m12 * v.z,
                m20 * v.x + m21 * v.y + m22 * v.z
        );
    }

    /**
     * MULTIPLY TWO MATRICES
     *
     * Chains two transformations together.
     * Used when rotating the inertia tensor into world space.
     */
    public SkyMatrix3 multiply(SkyMatrix3 o) {
        return new SkyMatrix3(
                m00*o.m00 + m01*o.m10 + m02*o.m20,
                m00*o.m01 + m01*o.m11 + m02*o.m21,
                m00*o.m02 + m01*o.m12 + m02*o.m22,

                m10*o.m00 + m11*o.m10 + m12*o.m20,
                m10*o.m01 + m11*o.m11 + m12*o.m21,
                m10*o.m02 + m11*o.m12 + m12*o.m22,

                m20*o.m00 + m21*o.m10 + m22*o.m20,
                m20*o.m01 + m21*o.m11 + m22*o.m21,
                m20*o.m02 + m21*o.m12 + m22*o.m22
        );
    }

    /**
     * TRANSPOSE
     *
     * Flips the matrix across its diagonal (swaps rows and columns).
     * For a rotation matrix, the transpose equals its inverse.
     * This lets us cheaply rotate the inertia tensor back and forth.
     */
    public SkyMatrix3 transpose() {
        return new SkyMatrix3(
                m00, m10, m20,
                m01, m11, m21,
                m02, m12, m22
        );
    }

    /**
     * INVERSE
     *
     * The matrix that "undoes" this matrix.
     * Used to go from world-space forces back to local-space accelerations.
     *
     * For a 3×3 matrix, we use the adjugate / determinant method.
     */
    public SkyMatrix3 inverse() {
        double det =
                m00 * (m11 * m22 - m12 * m21) -
                        m01 * (m10 * m22 - m12 * m20) +
                        m02 * (m10 * m21 - m11 * m20);

        if (Math.abs(det) < 1e-15) {
            // Matrix is singular (non-invertible). Return identity as fallback.
            return new SkyMatrix3();
        }

        double invDet = 1.0 / det;
        return new SkyMatrix3(
                (m11*m22 - m12*m21) * invDet,
                -(m01*m22 - m02*m21) * invDet,
                (m01*m12 - m02*m11) * invDet,

                -(m10*m22 - m12*m20) * invDet,
                (m00*m22 - m02*m20) * invDet,
                -(m00*m12 - m02*m10) * invDet,

                (m10*m21 - m11*m20) * invDet,
                -(m00*m21 - m01*m20) * invDet,
                (m00*m11 - m01*m10) * invDet
        );
    }

    /**
     * BUILD FROM QUATERNION
     *
     * Convert a rotation quaternion into a 3×3 rotation matrix.
     * Useful when transforming many points at once — matrix math is
     * faster than rotating each point individually with a quaternion.
     */
    public static SkyMatrix3 fromQuaternion(SkyQuat q) {
        double xx = q.x * q.x, yy = q.y * q.y, zz = q.z * q.z;
        double xy = q.x * q.y, xz = q.x * q.z, yz = q.y * q.z;
        double wx = q.w * q.x, wy = q.w * q.y, wz = q.w * q.z;

        return new SkyMatrix3(
                1 - 2*(yy + zz),  2*(xy - wz),      2*(xz + wy),
                2*(xy + wz),      1 - 2*(xx + zz),  2*(yz - wx),
                2*(xz - wy),      2*(yz + wx),       1 - 2*(xx + yy)
        );
    }

    /**
     * WORLD-SPACE INERTIA TENSOR
     *
     * Rotates the body's local inertia tensor into world space.
     * Formula: I_world = R × I_local × R^T
     *
     * We need this because the inertia tensor is calculated once
     * in local space, but the physics engine works in world space.
     */
    public static SkyMatrix3 rotateInertiaTensor(SkyMatrix3 localInertia, SkyQuat rotation) {
        SkyMatrix3 R  = SkyMatrix3.fromQuaternion(rotation);
        SkyMatrix3 Rt = R.transpose();
        return R.multiply(localInertia).multiply(Rt);
    }

    /**
     * COMPUTE INERTIA TENSOR FOR A BOX SHAPE
     *
     * Given total mass and box dimensions, calculate the inertia tensor.
     * This is the physics formula for a solid rectangular box:
     *
     *   Ixx = (1/12) × mass × (h² + d²)
     *   Iyy = (1/12) × mass × (w² + d²)
     *   Izz = (1/12) × mass × (w² + h²)
     *
     * @param mass  Total mass in kg
     * @param w     Width  (X extent)
     * @param h     Height (Y extent)
     * @param d     Depth  (Z extent)
     */
    public static SkyMatrix3 boxInertia(double mass, double w, double h, double d) {
        double factor = mass / 12.0;
        double ixx = factor * (h * h + d * d);
        double iyy = factor * (w * w + d * d);
        double izz = factor * (w * w + h * h);
        return new SkyMatrix3().setDiagonal(ixx, iyy, izz);
    }

    @Override
    public String toString() {
        return String.format(
                "SkyMatrix3[\n  [%.3f, %.3f, %.3f]\n  [%.3f, %.3f, %.3f]\n  [%.3f, %.3f, %.3f]\n]",
                m00, m01, m02, m10, m11, m12, m20, m21, m22
        );
    }
}