package com.smartstreamlabs.buildedit.client.selection;

import com.smartstreamlabs.buildedit.network.SelectionMarkersPayload;
import net.minecraft.core.BlockPos;

/** Client-only selection endpoint state. It contains no world-editing authority. */
public final class ClientSelectionMarkers {
    private static volatile Snapshot snapshot = Snapshot.EMPTY;

    private ClientSelectionMarkers() {
    }

    public static void accept(SelectionMarkersPayload payload) {
        snapshot = new Snapshot(payload.pos1(), payload.pos2());
    }

    public static Snapshot snapshot() {
        return snapshot;
    }

    public record Snapshot(BlockPos pos1, BlockPos pos2) {
        private static final Snapshot EMPTY = new Snapshot(null, null);

        public boolean isEmpty() {
            return pos1 == null && pos2 == null;
        }
    }
}
