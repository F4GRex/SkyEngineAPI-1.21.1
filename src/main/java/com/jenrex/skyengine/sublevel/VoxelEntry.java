package com.jenrex.skyengine.sublevel;

import com.jenrex.skyengine.math.SkyVec3;
import net.minecraft.world.level.block.state.BlockState;

/**
 * SKY ENGINE — VoxelEntry
 *
 * One single block inside a Sublevel.
 *
 * Think of it like an entry on a ship's blueprint:
 *   "There is an OAK_PLANKS block at position (-1, 0, 2) from the center."
 *
 * localOffset = where this block lives relative to the ship's CENTER OF MASS.
 *               This is in LOCAL space — before any rotation is applied.
 *               Units: blocks (doubles, because COM might not be on a grid line)
 *
 * blockState  = what this block IS (stone, oak_planks, iron_block, etc.)
 *               BlockState also stores properties like facing direction.
 */
public class VoxelEntry {

    /**
     * This block's CENTER position relative to the body's Center of Mass.
     * In local (body) space — not world space.
     *
     * Example for a 3×3×3 cube:
     *   Block at grid (0,0,0): localOffset = (-1.0, -1.0, -1.0)
     *   Block at grid (1,1,1): localOffset = ( 0.0,  0.0,  0.0)  ← center block
     *   Block at grid (2,2,2): localOffset = ( 1.0,  1.0,  1.0)
     */
    public final SkyVec3 localOffset;

    /** What type of block this is */
    public final BlockState blockState;

    public VoxelEntry(SkyVec3 localOffset, BlockState blockState) {
        this.localOffset  = localOffset;
        this.blockState   = blockState;
    }

    @Override
    public String toString() {
        return "VoxelEntry[offset=" + localOffset + ", block=" + blockState + "]";
    }
}