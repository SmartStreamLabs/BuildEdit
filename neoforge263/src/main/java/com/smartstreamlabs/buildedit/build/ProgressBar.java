package com.smartstreamlabs.buildedit.build;

/** Small, fixed-width progress bar suitable for Minecraft action-bar feedback. */
public final class ProgressBar {
    private static final int WIDTH = 16;

    private ProgressBar() {
    }

    public static String render(double percent) {
        int filled = (int) Math.floor(Math.max(0.0D, Math.min(100.0D, percent)) * WIDTH / 100.0D);
        return "[" + "#".repeat(filled) + "-".repeat(WIDTH - filled) + "]";
    }
}
