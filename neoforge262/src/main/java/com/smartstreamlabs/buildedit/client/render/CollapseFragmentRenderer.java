package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.entity.BuildEditEntities;
import com.smartstreamlabs.buildedit.entity.CollapseFragmentEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

public final class CollapseFragmentRenderer extends EntityRenderer<CollapseFragmentEntity, CollapseFragmentRenderer.State> {
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final BlockDisplayContext DISPLAY_CONTEXT = BlockDisplayContext.create();
    private static final Matrix4f IDENTITY = new Matrix4f();
    private final BlockModelResolver modelResolver;

    public CollapseFragmentRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.modelResolver = context.getBlockModelResolver();
        this.shadowRadius = 2.5F;
    }

    @Override public State createRenderState() { return new State(); }

    @Override
    public void extractRenderState(CollapseFragmentEntity entity, State state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        state.yaw = entity.getYRot();
        state.pitch = entity.getXRot();
        state.roll = entity.roll();
        state.models.clear();
        for (CollapseFragmentEntity.FragmentBlock block : entity.fragmentBlocks()) {
            BlockModelRenderState model = new BlockModelRenderState();
            modelResolver.update(model, block.state(), DISPLAY_CONTEXT);
            model.setupModel(IDENTITY, true);
            state.models.add(new Model(block.offset().getX(), block.offset().getY(), block.offset().getZ(), model));
        }
    }

    @Override
    public void submit(State state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState cameraState) {
        super.submit(state, pose, collector, cameraState);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-state.yaw));
        pose.mulPose(Axis.XP.rotationDegrees(state.pitch));
        pose.mulPose(Axis.ZP.rotationDegrees(state.roll));
        for (Model model : state.models) {
            pose.pushPose();
            pose.translate(model.x, model.y, model.z);
            model.state.submit(pose, collector, Math.max(state.lightCoords, FULL_BRIGHT / 2),
                    OverlayTexture.NO_OVERLAY, state.outlineColor);
            pose.popPose();
        }
        pose.popPose();
    }

    public static final class State extends EntityRenderState {
        private final List<Model> models = new ArrayList<>();
        private float yaw, pitch, roll;
    }

    @EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent
        public static void register(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(BuildEditEntities.COLLAPSE_FRAGMENT.get(), CollapseFragmentRenderer::new);
        }
    }

    private record Model(double x, double y, double z, BlockModelRenderState state) {}
}
