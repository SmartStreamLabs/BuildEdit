package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.LinkedHashMap;
import java.util.Map;

/** Small 26.2 compatibility buffer for BuildEdit's dynamic client-only geometry. */
final class ClientImmediateBuffer {
    private final StagedVertexBuffer buffer = new StagedVertexBuffer(() -> "BuildEdit immediate geometry", 64 * 1024);
    private final Map<RenderType, StagedVertexBuffer.Draw> draws = new LinkedHashMap<>();

    VertexConsumer getBuffer(RenderType renderType) {
        StagedVertexBuffer.Draw draw = draws.computeIfAbsent(renderType,
                type -> buffer.appendDraw(type.format(), type.primitiveTopology()));
        return buffer.getVertexBuilder(draw);
    }

    void endBatch() {
        buffer.upload();
        for (Map.Entry<RenderType, StagedVertexBuffer.Draw> entry : draws.entrySet()) {
            StagedVertexBuffer.ExecuteInfo info = buffer.getExecuteInfo(entry.getValue());
            if (info != null) entry.getKey().prepare().drawFromBuffer(info);
        }
        draws.clear();
        buffer.endFrame();
    }

    void endBatch(RenderType ignored) {
        endBatch();
    }
}
