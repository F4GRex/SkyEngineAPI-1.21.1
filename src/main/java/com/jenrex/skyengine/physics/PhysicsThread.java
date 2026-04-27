package com.jenrex.skyengine.physics;

import com.jenrex.skyengine.SkyEngine;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * SKY ENGINE — PhysicsThread
 *
 * This is a DEDICATED BACKGROUND THREAD that runs the physics simulation.
 *
 * Why a separate thread?
 *
 *   Minecraft's main server thread does a LOT of work:
 *   entity AI, chunk loading, redstone, player packets...
 *   If we ran physics on the main thread, a complex ship would
 *   slow down the entire server — lag for ALL players.
 *
 *   By running physics on a SEPARATE thread, the server stays smooth
 *   even if physics takes a bit longer one frame.
 *   This is the #1 performance advantage over Sable.
 *
 * How it works:
 *   - It runs a tight loop targeting PHYSICS_HZ steps per second (60Hz)
 *   - Uses System.nanoTime() for precise timing (not Thread.sleep alone)
 *   - If a step takes too long, it catches up by stepping multiple times
 *   - If it's ahead of schedule, it sleeps precisely until the next step
 *
 * Thread Safety:
 *   - PhysicsWorld uses ConcurrentHashMap → safe for concurrent access
 *   - RigidBody state fields are written by this thread, read by main thread
 *   - We mark key fields as 'volatile' in RigidBody for safe cross-thread reads
 */
public class PhysicsThread extends Thread {

    // ─────────────────────────────────────────
    // STATE
    // ─────────────────────────────────────────

    /** The world we're simulating */
    private final PhysicsWorld world;

    /**
     * AtomicBoolean = a boolean that is SAFE to read/write from multiple threads.
     * Regular boolean is NOT thread-safe — one thread might see a stale value.
     */
    private final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * How long one physics step SHOULD take in nanoseconds.
     * 1 second = 1,000,000,000 nanoseconds.
     * At 60Hz: 1,000,000,000 / 60 ≈ 16,666,667 nanoseconds per step.
     */
    private static final long STEP_BUDGET_NS =
            (long)(1_000_000_000.0 / PhysicsWorld.PHYSICS_HZ);

    /**
     * If a step takes longer than this, log a warning.
     * Set to 50% of the step budget.
     */
    private static final long WARN_THRESHOLD_NS = STEP_BUDGET_NS / 2;

    // ─────────────────────────────────────────
    // PERFORMANCE METRICS
    // ─────────────────────────────────────────

    private volatile double lastStepMs    = 0.0;
    private volatile double avgStepMs     = 0.0;
    private          long   totalSteps    = 0;
    private          long   overrunCount  = 0;

    // ─────────────────────────────────────────
    // CONSTRUCTOR
    // ─────────────────────────────────────────

    public PhysicsThread(PhysicsWorld world) {
        // Give this thread a recognizable name — you'll see it in profilers/debuggers
        super("SkyEngine-Physics");

        this.world = world;

        // Daemon thread = JVM can exit even if this thread is still running.
        // Without this, the game would hang on close waiting for physics to stop.
        setDaemon(true);

        // Slightly above normal priority so physics doesn't get starved
        // by less important background tasks.
        setPriority(Thread.NORM_PRIORITY + 1);
    }

    // ─────────────────────────────────────────
    // THE MAIN LOOP
    // ─────────────────────────────────────────

    @Override
    public void run() {
        SkyEngine.LOGGER.info(
                "╔═══════════════════════════════════════╗");
        SkyEngine.LOGGER.info(
                "║  SkyEngine Physics Thread STARTED     ║");
        SkyEngine.LOGGER.info(
                "║  Target: {}Hz | Budget: {}ms/step  ║",
                (int)PhysicsWorld.PHYSICS_HZ,
                String.format("%.2f", STEP_BUDGET_NS / 1_000_000.0));
        SkyEngine.LOGGER.info(
                "╚═══════════════════════════════════════╝");

        /*
         * THE FIXED-TIMESTEP GAME LOOP
         *
         * This is the industry-standard pattern for physics engines.
         *
         * We track "lag" — how far behind the real world our simulation is.
         * Each loop iteration, we:
         *   1. Add elapsed real time to lag
         *   2. While lag ≥ one step budget: simulate a step, subtract budget from lag
         *   3. Sleep for remaining time
         *
         * This ensures physics always advances at EXACTLY the right speed,
         * even if individual steps vary in duration.
         */
        long previousTimeNs = System.nanoTime();
        long lagNs          = 0L;

        while (running.get()) {

            // ── How much real time has passed? ──────────────────
            long currentTimeNs = System.nanoTime();
            long elapsedNs     = currentTimeNs - previousTimeNs;
            previousTimeNs     = currentTimeNs;

            // Cap elapsed to avoid a "spiral of death" after a freeze
            // (If we paused for 5 seconds, don't try to simulate 300 steps at once)
            if (elapsedNs > 250_000_000L) { // 250ms cap
                elapsedNs = 250_000_000L;
            }

            lagNs += elapsedNs;

            // ── Step the simulation ──────────────────────────────
            while (lagNs >= STEP_BUDGET_NS) {

                long stepStart = System.nanoTime();

                world.step();

                long stepEnd  = System.nanoTime();
                long stepTook = stepEnd - stepStart;

                // Update metrics
                lastStepMs = stepTook / 1_000_000.0;
                avgStepMs  = avgStepMs * 0.99 + lastStepMs * 0.01; // exponential moving avg
                totalSteps++;

                // Warn if we're taking too long
                if (stepTook > WARN_THRESHOLD_NS) {
                    overrunCount++;
                    SkyEngine.LOGGER.warn(
                            "[Sky Engine] Physics step overrun! Took {}ms (budget: {}ms) | bodies: {} | overruns: {}",
                            String.format("%.2f", lastStepMs),
                            String.format("%.2f", STEP_BUDGET_NS / 1_000_000.0),
                            world.getBodyCount(),
                            overrunCount
                    );
                }

                lagNs -= STEP_BUDGET_NS;
            }

            // ── Sleep precisely until next step is due ───────────
            // How much time is left in this frame?
            long sleepNs = STEP_BUDGET_NS - lagNs;

            if (sleepNs > 500_000L) { // Only sleep if >0.5ms remaining (worth it)
                try {
                    long sleepMs    = sleepNs / 1_000_000L;
                    int  sleepNanos = (int)(sleepNs % 1_000_000L);
                    Thread.sleep(sleepMs, sleepNanos);
                } catch (InterruptedException e) {
                    // Someone called interrupt() on us — time to stop
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        SkyEngine.LOGGER.info(
                "[Sky Engine] Physics Thread stopped. | steps={} | avgStep={}ms | overruns={}",
                totalSteps,
                String.format("%.3f", avgStepMs),
                overrunCount
        );
    }

    // ─────────────────────────────────────────
    // LIFECYCLE
    // ─────────────────────────────────────────

    /**
     * Start the physics simulation.
     * Safe to call from any thread.
     */
    public void startSimulation() {
        if (running.compareAndSet(false, true)) {
            // compareAndSet = "only set to true if it was false" — prevents double-start
            start();
        } else {
            SkyEngine.LOGGER.warn("PhysicsThread: startSimulation() called but already running!");
        }
    }

    /**
     * Stop the physics simulation gracefully.
     *
     * Sets running to false, then interrupts the thread (waking it from sleep),
     * then waits up to 2 seconds for it to actually finish.
     */
    public void stopSimulation() {
        SkyEngine.LOGGER.info("PhysicsThread: Stopping simulation...");
        running.set(false);
        interrupt(); // Wake from sleep immediately

        try {
            join(2000); // Wait up to 2 seconds
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ─────────────────────────────────────────
    // GETTERS
    // ─────────────────────────────────────────

    public boolean isRunning()          { return running.get(); }
    public double  getLastStepMs()      { return lastStepMs; }
    public double  getAvgStepMs()       { return avgStepMs; }
    public long    getTotalSteps()      { return totalSteps; }
    public long    getOverrunCount()    { return overrunCount; }
}