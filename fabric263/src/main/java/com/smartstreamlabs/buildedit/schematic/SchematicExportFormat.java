package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEditException;

import java.util.Locale;

/** Formats exposed by the existing BuildEdit private-library save pipeline. */
public enum SchematicExportFormat {
    BUILDEDIT("buildedit", ".schem", BuildEditFileType.SCHEMATIC, "BuildEdit / current (.schem)"),
    SCHEM("schem", ".schem", BuildEditFileType.SCHEMATIC, "WorldEdit Sponge (.schem)"),
    NBT("nbt", ".nbt", BuildEditFileType.NBT, "Vanilla structure (.nbt)"),
    LITEMATIC("litematic", ".litematic", BuildEditFileType.LITEMATIC, "Litematica (.litematic)");

    private final String commandName;
    private final String extension;
    private final BuildEditFileType fileType;
    private final String displayName;

    SchematicExportFormat(String commandName, String extension, BuildEditFileType fileType, String displayName) {
        this.commandName = commandName;
        this.extension = extension;
        this.fileType = fileType;
        this.displayName = displayName;
    }

    public String commandName() { return commandName; }
    public String extension() { return extension; }
    public BuildEditFileType fileType() { return fileType; }
    public String displayName() { return displayName; }

    public static SchematicExportFormat parse(String value) throws BuildEditException {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("sponge") || normalized.equals("worldedit") || normalized.equals("schematic")) {
            return SCHEM;
        }
        if (normalized.equals("structure") || normalized.equals("vanilla")) {
            return NBT;
        }
        // Resolve explicit command names before extension aliases. BUILDEDIT and
        // SCHEM deliberately share .schem, so extension-first matching would make
        // the documented "schem" command unreachable.
        for (SchematicExportFormat format : values()) {
            if (format.commandName.equals(normalized)) {
                return format;
            }
        }
        for (SchematicExportFormat format : values()) {
            if (format.extension.substring(1).equals(normalized)) return format;
        }
        throw new BuildEditException("Format must be buildedit, schem, nbt or litematic.");
    }
}
