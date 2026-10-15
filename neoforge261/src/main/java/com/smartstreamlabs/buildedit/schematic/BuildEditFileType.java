package com.smartstreamlabs.buildedit.schematic;

import java.util.List;
import java.util.Locale;

/** The only supported BuildEdit file types and their canonical library directories. */
public enum BuildEditFileType {
    SCHEMATIC("schematics", List.of(".schem", ".schematic")),
    LITEMATIC("litematics", List.of(".litematic")),
    NBT("nbt", List.of(".nbt")),
    STRUCTURE("structures", List.of(".nbt"));

    private final String directoryName;
    private final List<String> extensions;

    BuildEditFileType(String directoryName, List<String> extensions) {
        this.directoryName = directoryName;
        this.extensions = extensions;
    }

    public String directoryName() {
        return directoryName;
    }

    public List<String> extensions() {
        return extensions;
    }

    public boolean acceptsFileName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        return extensions.stream().anyMatch(lower::endsWith);
    }

    public static List<BuildEditFileType> requestedTypes(String requestedName) {
        String lower = requestedName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".litematic")) {
            return List.of(LITEMATIC);
        }
        if (lower.endsWith(".schem") || lower.endsWith(".schematic")) {
            return List.of(SCHEMATIC);
        }
        if (lower.endsWith(".nbt")) {
            return List.of(NBT, STRUCTURE);
        }
        return List.of(values());
    }

    public static boolean isKnownBuildEditFile(String fileName) {
        for (BuildEditFileType type : values()) {
            if (type.acceptsFileName(fileName)) {
                return true;
            }
        }
        return false;
    }
}
