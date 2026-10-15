package com.smartstreamlabs.buildedit.build;

import com.smartstreamlabs.buildedit.config.BuildEditConfig;

/**
 * Keeps one global, slowly changing budget for all PERFORMANCE operations.
 * The sampled duration is the time between server END ticks, which is a stable MSPT proxy.
 */
public final class PlacementBudgetController {
    private long lastTickNanos = -1L;
    private double smoothedMspt = 50.0D;
    // Forge config values are unavailable during mod static initialization. The first server tick
    // immediately replaces this neutral default with the configured value.
    private int budget = 10_000;

    public int updateAndGetBudget() {
        long now = System.nanoTime();
        if (lastTickNanos != -1L) {
            double elapsedMs = Math.min(1_000.0D, (now - lastTickNanos) / 1_000_000.0D);
            smoothedMspt = smoothedMspt * 0.88D + elapsedMs * 0.12D;
            int minimum = BuildEditConfig.performanceGlobalMinBlocksPerTick();
            int maximum = BuildEditConfig.performanceGlobalMaxBlocksPerTick();
            if (smoothedMspt > 60.0D) {
                budget = Math.max(minimum, (int) Math.floor(budget * 0.55D));
            } else if (smoothedMspt > 50.0D) {
                budget = Math.max(minimum, (int) Math.floor(budget * 0.78D));
            } else if (smoothedMspt < 43.0D) {
                budget = Math.min(maximum, budget + Math.max(8, budget / 20));
            }
        }
        lastTickNanos = now;
        budget = Math.max(BuildEditConfig.performanceGlobalMinBlocksPerTick(),
                Math.min(BuildEditConfig.performanceGlobalMaxBlocksPerTick(), budget));
        return budget;
    }

    public double smoothedMspt() {
        return smoothedMspt;
    }

    public double estimatedTps() {
        return Math.min(20.0D, 1_000.0D / Math.max(1.0D, smoothedMspt));
    }

    public int budget() {
        return budget;
    }
}
