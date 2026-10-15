package com.smartstreamlabs.buildedit.schematic;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SchematicScaler {
    private SchematicScaler() {
    }

    public static SchematicData scale(SchematicData source, int percent) throws BuildEditException {
        if (percent == 100) {
            return source;
        }
        double scale = percent / 100.0D;
        Dimensions original = source.size();
        Dimensions scaledSize = new Dimensions(
                Math.max(1, (int) Math.round(original.getX() * scale)),
                Math.max(1, (int) Math.round(original.getY() * scale)),
                Math.max(1, (int) Math.round(original.getZ() * scale))
        );
        if (scaledSize.volume() > BuildEditConfig.maxSchematicSize()) {
            throw new BuildEditException("Scaled preview volume " + scaledSize.volume()
                    + " exceeds maxSchematicSize " + BuildEditConfig.maxSchematicSize() + ".");
        }

        Map<Long, SchematicBlock> scaled = new LinkedHashMap<>();
        for (SchematicBlock block : source.blocks()) {
            int minX = scaledMin(block.getX(), scale);
            int minY = scaledMin(block.getY(), scale);
            int minZ = scaledMin(block.getZ(), scale);
            int maxX = scaledMax(block.getX(), scale, scaledSize.getX());
            int maxY = scaledMax(block.getY(), scale, scaledSize.getY());
            int maxZ = scaledMax(block.getZ(), scale, scaledSize.getZ());

            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        scaled.put(pack(x, y, z), new SchematicBlock(x, y, z, block.state(), null));
                    }
                }
            }
        }

        List<SchematicBlock> blocks = new ArrayList<>(scaled.values());
        if (blocks.isEmpty()) {
            throw new BuildEditException("Scaled preview contains no placeable blocks.");
        }
        return new SchematicData(source.name() + " scaled " + percent + "%",
                scaledSize, blocks, scaledSize.volume());
    }

    private static int scaledMin(int coordinate, double scale) {
        return Math.max(0, (int) Math.floor(coordinate * scale));
    }

    private static int scaledMax(int coordinate, double scale, int limit) {
        int max = (int) Math.ceil((coordinate + 1) * scale) - 1;
        return Math.max(0, Math.min(limit - 1, max));
    }

    private static long pack(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38
                | ((long) z & 0x3FFFFFFL) << 12
                | (long) (y & 0xFFFL);
    }
}

