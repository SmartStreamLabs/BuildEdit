package com.smartstreamlabs.buildedit.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/** Compact WorldEdit performance progress data for BuildEdit's client HUD. */
public record WorldEditProgressPayload(UUID operationId, String command, int applied, int total,
                                       boolean paused, byte outcome) {
    private static final int MAX_COMMAND_LENGTH = 80;
    private static final UUID ALL_OPERATIONS = new UUID(0L, 0L);
    public static final byte ACTIVE = 0;
    public static final byte CLEAR = 1;
    public static final byte COMPLETED = 2;
    public static final byte FAILED = 3;

    /** Source-compatible constructor for active updates and the historical clear signal. */
    public WorldEditProgressPayload(UUID operationId, String command, int applied, int total,
                                    boolean paused, boolean clear) {
        this(operationId, command, applied, total, paused, clear ? CLEAR : ACTIVE);
    }

    public WorldEditProgressPayload {
        operationId = operationId == null ? ALL_OPERATIONS : operationId;
        command = command == null ? "" : command;
        if (command.length() > MAX_COMMAND_LENGTH || applied < 0 || total < 0 || applied > total
                || outcome < ACTIVE || outcome > FAILED) {
            throw new IllegalArgumentException("Invalid WorldEdit progress payload.");
        }
    }

    public static WorldEditProgressPayload hide() {
        return hide(ALL_OPERATIONS);
    }

    public static WorldEditProgressPayload hide(UUID operationId) {
        return new WorldEditProgressPayload(operationId, "", 0, 0, false, CLEAR);
    }

    public static WorldEditProgressPayload completed(UUID operationId) {
        return new WorldEditProgressPayload(operationId, "", 0, 0, false, COMPLETED);
    }

    public static WorldEditProgressPayload failed(UUID operationId) {
        return new WorldEditProgressPayload(operationId, "", 0, 0, false, FAILED);
    }

    public boolean clearsAll() {
        return outcome == CLEAR && ALL_OPERATIONS.equals(operationId);
    }

    public boolean clear() {
        return outcome == CLEAR;
    }

    public static WorldEditProgressPayload decode(FriendlyByteBuf buffer) {
        return new WorldEditProgressPayload(buffer.readUUID(), buffer.readUtf(MAX_COMMAND_LENGTH), buffer.readVarInt(),
                buffer.readVarInt(), buffer.readBoolean(), buffer.readByte());
    }

    public static void encode(WorldEditProgressPayload payload, FriendlyByteBuf buffer) {
        buffer.writeUUID(payload.operationId);
        buffer.writeUtf(payload.command, MAX_COMMAND_LENGTH);
        buffer.writeVarInt(payload.applied);
        buffer.writeVarInt(payload.total);
        buffer.writeBoolean(payload.paused);
        buffer.writeByte(payload.outcome);
    }
}
