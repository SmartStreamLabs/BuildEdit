package com.smartstreamlabs.buildedit.schematic;

import java.nio.file.Path;

/** Validates the filename-only IDs exposed by BuildEdit's private library. */
final class LibraryFileName {
    private LibraryFileName() {
    }

    static boolean isSafeRequestedName(String requestedName) {
        if (requestedName.isEmpty()
                || requestedName.contains("..")
                || requestedName.contains("/")
                || requestedName.contains("\\")) {
            return false;
        }
        try {
            Path path = Path.of(requestedName);
            return !path.isAbsolute() && path.getNameCount() == 1;
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
