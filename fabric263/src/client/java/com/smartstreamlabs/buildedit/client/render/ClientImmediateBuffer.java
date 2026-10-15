package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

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
        RenderTarget target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "BuildEdit immediate geometry", target.getColorTextureView(), Optional.empty(),
                target.getDepthTextureView(), OptionalDouble.empty())) {
            for (Map.Entry<RenderType, StagedVertexBuffer.Draw> entry : draws.entrySet()) {
                StagedVertexBuffer.ExecuteInfo info = buffer.getExecuteInfo(entry.getValue());
                if (info != null) entry.getKey().prepare().drawFromBuffer(info, pass);
            }
        }
        draws.clear();
        buffer.endFrame();
    }

    void endBatch(RenderType ignored) {
        endBatch();
    }
}
