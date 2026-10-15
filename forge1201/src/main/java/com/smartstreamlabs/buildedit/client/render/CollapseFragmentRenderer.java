package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.entity.BuildEditEntities;
import com.smartstreamlabs.buildedit.entity.CollapseFragmentEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

public final class CollapseFragmentRenderer extends EntityRenderer<CollapseFragmentEntity> {
    private static final ResourceLocation ATLAS = new ResourceLocation("minecraft", "textures/atlas/blocks.png");
    private final BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();

    public CollapseFragmentRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 2.5F; }

    @Override public void render(CollapseFragmentEntity entity, float yaw, float partialTick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.XP.rotationDegrees(entity.getXRot()));
        pose.mulPose(Axis.ZP.rotationDegrees(entity.roll()));
        for (CollapseFragmentEntity.FragmentBlock block : entity.fragmentBlocks()) {
            pose.pushPose(); pose.translate(block.offset().getX(), block.offset().getY(), block.offset().getZ());
            blocks.renderSingleBlock(block.state(), pose, buffers, Math.max(light, LightTexture.FULL_BRIGHT / 2),
                    OverlayTexture.NO_OVERLAY); pose.popPose();
        }
        pose.popPose();
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }

    @Override public ResourceLocation getTextureLocation(CollapseFragmentEntity entity) { return ATLAS; }

    @Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Registration {
        @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(BuildEditEntities.COLLAPSE_FRAGMENT.get(), CollapseFragmentRenderer::new);
        }
    }
}
