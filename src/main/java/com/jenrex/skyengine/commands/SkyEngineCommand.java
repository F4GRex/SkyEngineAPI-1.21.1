package com.jenrex.skyengine.commands;

import com.jenrex.skyengine.SkyEngine;
import com.jenrex.skyengine.math.SkyVec3;
import com.jenrex.skyengine.physics.RigidBody;
import com.jenrex.skyengine.sublevel.Sublevel;
import com.jenrex.skyengine.sublevel.VoxelEntry;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * SKY ENGINE — SkyEngineCommand
 *
 * /skyengine spawn   → Spawns a 3×3×3 stone cube with full terrain collision
 * /skyengine clear   → Destroys all physics objects
 * /skyengine status  → Shows engine stats including collision count
 */
public class SkyEngineCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("skyengine")
                        .requires(source -> source.hasPermission(2))

                        .then(Commands.literal("spawn")
                                .executes(SkyEngineCommand::cmdSpawn))

                        .then(Commands.literal("clear")
                                .executes(SkyEngineCommand::cmdClear))

                        .then(Commands.literal("status")
                                .executes(SkyEngineCommand::cmdStatus))
        );

        SkyEngine.LOGGER.info("[Sky Engine] /skyengine command registered.");
    }

    // ─────────────────────────────────────────────────────────────────
    // /skyengine spawn
    // ─────────────────────────────────────────────────────────────────

    private static int cmdSpawn(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();

        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("[Sky Engine] Must be run by a player."));
            return 0;
        }

        ServerLevel level = source.getLevel();
        Vec3 pPos         = player.position();

        // Spawn 15 blocks above player — enough clearance to see the full cube falling
        double spawnX = pPos.x;
        double spawnY = pPos.y + 15.0;
        double spawnZ = pPos.z;

        // ── Build 3×3×3 voxel blueprint ─────────────────────────────
        List<VoxelEntry> voxels = new ArrayList<>();
        double comX = 1.5, comY = 1.5, comZ = 1.5;

        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    SkyVec3 localOffset = new SkyVec3(
                            (i + 0.5) - comX,
                            (j + 0.5) - comY,
                            (k + 0.5) - comZ
                    );
                    voxels.add(new VoxelEntry(localOffset, Blocks.STONE.defaultBlockState()));
                }
            }
        }

        // ── Create RigidBody ────────────────────────────────────────
        double  mass        = 27.0;
        SkyVec3 halfExtents = new SkyVec3(1.5, 1.5, 1.5);
        SkyVec3 startPos    = new SkyVec3(spawnX, spawnY, spawnZ);

        RigidBody body = new RigidBody(
                mass, halfExtents, startPos,
                "TestCube_" + System.currentTimeMillis()
        );

        // Gentle spin so the rotation is visible
        body.setAngularVelocity(new SkyVec3(0.5, 0.3, 0.2));

        // ── Create Sublevel ─────────────────────────────────────────
        Sublevel sublevel = new Sublevel(body, voxels);

        // !! KEY CHANGE: addBodyWithExtents so terrain collision works
        SkyEngine.PHYSICS_WORLD.addBodyWithExtents(body, halfExtents);

        // Spawn the display entities (without re-adding to physics world)
        sublevel.spawnDisplays(level);

        // Track in sublevel manager (skip addSublevel to avoid double-adding body)
        SkyEngine.SUBLEVEL_MANAGER.trackSublevel(sublevel, level);

        source.sendSuccess(() -> Component.literal(
                "§a[Sky Engine]§r Spawned §e3×3×3 stone cube§r with terrain collision!\n" +
                        "§7Step back and watch it fall and bounce.\n" +
                        "§7ID: §f" + sublevel.getId() + " §7| Use §f/skyengine clear§7 to remove."
        ), false);

        return 1;
    }

    // ─────────────────────────────────────────────────────────────────
    // /skyengine clear
    // ─────────────────────────────────────────────────────────────────

    private static int cmdClear(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        int count = SkyEngine.SUBLEVEL_MANAGER.getCount();

        if (count == 0) {
            source.sendSuccess(() -> Component.literal(
                    "§a[Sky Engine]§r No physics objects to clear."
            ), false);
            return 1;
        }

        SkyEngine.SUBLEVEL_MANAGER.clearAll(level);

        source.sendSuccess(() -> Component.literal(
                "§a[Sky Engine]§r Cleared §e" + count + "§r physics object(s)."
        ), false);
        return 1;
    }

    // ─────────────────────────────────────────────────────────────────
    // /skyengine status
    // ─────────────────────────────────────────────────────────────────

    private static int cmdStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();

        boolean threadRunning = SkyEngine.PHYSICS_THREAD.isRunning();
        int     bodyCount     = SkyEngine.PHYSICS_WORLD.getBodyCount();
        int     activeCount   = SkyEngine.PHYSICS_WORLD.getActiveBodyCount();
        int     sleepCount    = SkyEngine.PHYSICS_WORLD.getSleepingBodyCount();
        int     collisions    = SkyEngine.PHYSICS_WORLD.getLastCollisionCount();
        long    totalSteps    = SkyEngine.PHYSICS_WORLD.getTotalSteps();
        double  avgStepMs     = SkyEngine.PHYSICS_THREAD.getAvgStepMs();
        long    overruns      = SkyEngine.PHYSICS_THREAD.getOverrunCount();
        int     sublevels     = SkyEngine.SUBLEVEL_MANAGER.getCount();

        String threadStatus = threadRunning ? "§aRUNNING" : "§cSTOPPED";
        String overrunStr   = overruns == 0 ? "§a0" : "§e" + overruns;

        source.sendSuccess(() -> Component.literal(
                "§6§l╔══ Sky Engine Status ══╗§r\n" +
                        "§7Thread:     §r" + threadStatus + "§r @60Hz\n" +
                        "§7Bodies:     §f" + bodyCount + " §7(§a" + activeCount
                        + " active§7/§8" + sleepCount + " asleep§7)\n" +
                        "§7Sublevels:  §f" + sublevels + "\n" +
                        "§7Collisions: §f" + collisions + " §7(last step)\n" +
                        "§7Steps:      §f" + String.format("%,d", totalSteps) + "\n" +
                        "§7Avg step:   §f" + String.format("%.3f", avgStepMs) + "ms\n" +
                        "§7Overruns:   " + overrunStr + "§r\n" +
                        "§6§l╚════════════════════════╝"
        ), false);

        return 1;
    }
}