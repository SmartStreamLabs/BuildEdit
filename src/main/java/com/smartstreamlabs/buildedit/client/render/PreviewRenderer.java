package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.preview.PreviewToolGate;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewBlock;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Builds Minecraft-native GPU buffers once per preview, then draws only visible 16-block sections.
 * This deliberately keeps all model lookup and tessellation out of the normal frame render path.
 */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewRenderer {
    private static final int SECTION_SIZE = 16;
    private static final int INITIAL_BUILDER_SIZE = 32 * 1024;
    private static final int MAX_BLOCK_ENTITIES_PER_FRAME = 128;
    private static final double BLOCK_ENTITY_RENDER_DISTANCE_SQR = 96.0D * 96.0D;
    private static final int MAX_CACHED_VARIANTS = 1;
    private static final boolean SIMPLE_CLOUDS_LOADED = ModList.get().isLoaded("simpleclouds");
    private static final PoseStack SIMPLE_CLOUDS_WORLD_POSE_STACK = new PoseStack();
    private static final Matrix4f SIMPLE_CLOUDS_WORLD_POSE = new Matrix4f();
    private static final Matrix3f SIMPLE_CLOUDS_WORLD_NORMAL = new Matrix3f();
    private static int simpleCloudsWorldPoseRenderTick = Integer.MIN_VALUE;
    private static final Map<GeometryKey, PreviewRenderCache> CACHES = new LinkedHashMap<>(8, 0.75F, true);
    private static final SectionBufferSource BUILD_BUFFERS = new SectionBufferSource();
    private static UUID cachedPreviewId;
    private static int geometryRebuildCount;
    private static DebugInfo debugInfo = DebugInfo.EMPTY;

    private PreviewRenderer() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getPoseStack() == null) {
            return;
        }

        PoseStack previewPoseStack = event.getPoseStack();
        if (SIMPLE_CLOUDS_LOADED) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
                PoseStack.Pose worldPose = event.getPoseStack().last();
                SIMPLE_CLOUDS_WORLD_POSE.set(worldPose.pose());
                SIMPLE_CLOUDS_WORLD_NORMAL.set(worldPose.normal());
                simpleCloudsWorldPoseRenderTick = event.getRenderTick();
                return;
            }
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL
                    || simpleCloudsWorldPoseRenderTick != event.getRenderTick()) {
                return;
            }

            // Simple Clouds applies depth-based screen-space world fog at LevelRenderer's tail,
            // after AFTER_PARTICLES. Reuse that stage's world pose for the post-fog preview draw;
            // AFTER_LEVEL's own pose no longer contains the camera/world transformation.
            SIMPLE_CLOUDS_WORLD_POSE_STACK.last().pose().set(SIMPLE_CLOUDS_WORLD_POSE);
            SIMPLE_CLOUDS_WORLD_POSE_STACK.last().normal().set(SIMPLE_CLOUDS_WORLD_NORMAL);
            previewPoseStack = SIMPLE_CLOUDS_WORLD_POSE_STACK;
        } else if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }

        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            clearCache();
            debugInfo = DebugInfo.EMPTY;
            return;
        }
        if (!PreviewToolGate.isHoldingSelectionAxe()) {
            debugInfo = DebugInfo.EMPTY;
            return;
        }

        try {
            render(event, snapshot, previewPoseStack);
        } catch (RuntimeException | LinkageError exception) {
            clearCache();
            ClientPreviewState.clear();
            debugInfo = DebugInfo.EMPTY;
            BuildEdit.LOGGER.error("BuildEdit Forge 1.20.1 preview failed; preview disabled.", exception);
        }
    }

    private static void render(RenderLevelStageEvent event, ClientPreviewState.Snapshot snapshot,
                               PoseStack poseStack) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }

        Camera camera = event.getCamera();
        Vec3 cameraPosition = camera.getPosition();
        AABB previewBounds = bounds(snapshot).inflate(2.0D);
        boolean cameraInside = previewBounds.contains(cameraPosition);
        boolean fullBoundsVisible = event.getFrustum() == null || event.getFrustum().isVisible(previewBounds) || cameraInside;
        PreviewRenderCache cache = cacheFor(snapshot);

        MultiBufferSource.BufferSource immediateBuffers = minecraft.renderBuffers().bufferSource();
        poseStack.pushPose();
        Visibility visibility = Visibility.EMPTY;
        int renderedBlockEntities = 0;
        try {
            poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
            if (cache != null) {
                cache.buildNextSections(minecraft, BuildEditConfig.previewBuildBudgetPerTick());
                visibility = cache.visibleSections(snapshot, cameraPosition, event.getFrustum());
                renderedBlockEntities = renderCachedSections(snapshot, poseStack, immediateBuffers,
                        visibility.sections(), cameraPosition);
            }

            renderBounds(snapshot, poseStack, immediateBuffers);
            debugInfo = new DebugInfo(
                    cameraInside,
                    fullBoundsVisible,
                    visibility.sections().size(),
                    cache == null ? 0 : cache.totalSections(),
                    cache == null ? 0 : cache.cachedSections(),
                    visibility.culledSections(),
                    snapshot.blocks().size(),
                    geometryRebuildCount,
                    cache == null ? 0L : cache.buildTimeMillis(),
                    renderedBlockEntities
            );
        } finally {
            try {
                immediateBuffers.endBatch();
            } finally {
                poseStack.popPose();
                restoreVanillaRenderState();
            }
        }
    }

    @Nullable
    private static PreviewRenderCache cacheFor(ClientPreviewState.Snapshot snapshot) {
        if (cachedPreviewId == null || !cachedPreviewId.equals(snapshot.previewId())) {
            disposeCaches();
            cachedPreviewId = snapshot.previewId();
        }

        GeometryKey key = new GeometryKey(snapshot.previewId(), snapshot.contentVersion(), snapshot.rotation(),
                snapshot.mirrorX(), snapshot.mirrorZ());
        PreviewRenderCache cache = CACHES.get(key);
        if (cache != null) {
            return cache;
        }
        if (!snapshot.complete() || snapshot.blocks().isEmpty()) {
            return null;
        }

        cache = new PreviewRenderCache(key, snapshot.blocks(), snapshot);
        CACHES.put(key, cache);
        geometryRebuildCount++;
        trimVariants();
        return cache;
    }

    private static void trimVariants() {
        // A large full preview can occupy substantial GPU memory. Keep exactly one transformed
        // variant; rotation/mirroring rebuilds it incrementally instead of retaining stale VBOs.
        while (CACHES.size() > MAX_CACHED_VARIANTS) {
            Map.Entry<GeometryKey, PreviewRenderCache> oldest = CACHES.entrySet().iterator().next();
            oldest.getValue().close();
            CACHES.remove(oldest.getKey());
        }
    }

    private static int renderCachedSections(ClientPreviewState.Snapshot snapshot, PoseStack poseStack,
                                            MultiBufferSource.BufferSource immediateBuffers,
                                            List<PreviewSection> sections, Vec3 cameraPosition) {
        if (sections.isEmpty()) {
            return 0;
        }

        BlockPos anchor = snapshot.anchor();
        Vec3 localCamera = cameraPosition.subtract(anchor.getX(), anchor.getY(), anchor.getZ());
        sections.sort(Comparator.comparingDouble(
                section -> -section.localBounds().getCenter().distanceToSqr(localCamera)));
        Set<RenderType> renderTypes = new LinkedHashSet<>();
        for (PreviewSection section : sections) {
            renderTypes.addAll(section.renderTypes());
        }

        float worldFogStart = RenderSystem.getShaderFogStart();
        float worldFogEnd = RenderSystem.getShaderFogEnd();
        float[] worldFogColor = RenderSystem.getShaderFogColor().clone();
        FogShape worldFogShape = RenderSystem.getShaderFogShape();
        poseStack.pushPose();
        try {
            poseStack.translate(anchor.getX(), anchor.getY(), anchor.getZ());
            FogRenderer.setupNoFog();
            // In 1.21.1 the render-stage PoseStack no longer contains the complete active
            // model-view transform. Immediate buffers get that transform when endBatch() draws,
            // but cached VBOs do not; compose it explicitly so both paths use the same camera.
            Matrix4f previewModelView = new Matrix4f(RenderSystem.getModelViewMatrix())
                    .mul(poseStack.last().pose());

            // Port the proven 1.20.1 hologram pipeline: write only the nearest surfaces to
            // depth first, then tint those surfaces. This removes the transparent stack of
            // roofs, floors and interior walls without sacrificing the cached 1.21.1 renderer.
            renderDepthPrepass(previewModelView, sections, renderTypes);
            renderColorPass(previewModelView, sections, renderTypes);

            int rendered = renderBlockEntities(Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                    poseStack, immediateBuffers, sections, snapshot, cameraPosition);
            return rendered;
        } finally {
            VertexBuffer.unbind();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderFogStart(worldFogStart);
            RenderSystem.setShaderFogEnd(worldFogEnd);
            RenderSystem.setShaderFogColor(
                    worldFogColor[0], worldFogColor[1], worldFogColor[2], worldFogColor[3]);
            RenderSystem.setShaderFogShape(worldFogShape);
            RenderSystem.disableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            poseStack.popPose();
        }
    }

    private static void renderDepthPrepass(Matrix4f modelView, List<PreviewSection> sections,
                                           Set<RenderType> renderTypes) {
        for (RenderType renderType : renderTypes) {
            boolean renderStateSetup = false;
            try {
                renderType.setupRenderState();
                renderStateSetup = true;
                RenderSystem.colorMask(false, false, false, false);
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                drawBuffers(modelView, sections, renderType);
            } finally {
                VertexBuffer.unbind();
                RenderSystem.colorMask(true, true, true, true);
                if (renderStateSetup) {
                    renderType.clearRenderState();
                }
            }
        }
    }

    private static void renderColorPass(Matrix4f modelView, List<PreviewSection> sections,
                                        Set<RenderType> renderTypes) {
        for (RenderType renderType : renderTypes) {
            boolean renderStateSetup = false;
            try {
                renderType.setupRenderState();
                renderStateSetup = true;
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.enableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(36.0F / 255.0F, 232.0F / 255.0F, 1.0F, ghostOpacity());
                drawBuffers(modelView, sections, renderType);
            } finally {
                VertexBuffer.unbind();
                if (renderStateSetup) {
                    renderType.clearRenderState();
                }
            }
        }
    }

    private static void drawBuffers(Matrix4f modelView, List<PreviewSection> sections,
                                    RenderType renderType) {
        for (PreviewSection section : sections) {
            VertexBuffer buffer = section.buffer(renderType);
            if (buffer != null && !buffer.isInvalid()) {
                buffer.bind();
                buffer.drawWithShader(modelView, RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
            }
        }
    }

    private static float ghostOpacity() {
        // The established preview is a solid cyan hologram: dark source textures must remain
        // dark instead of being blended with the bright sky behind the schematic.
        return 1.0F;
    }

    /** Restores the standard state expected by the HUD and vanilla's item renderer. */
    private static void restoreVanillaRenderState() {
        VertexBuffer.unbind();
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.lineWidth(1.0F);
    }

    private static int renderBlockEntities(BlockEntityRenderDispatcher dispatcher, PoseStack poseStack,
                                           MultiBufferSource.BufferSource buffers, List<PreviewSection> sections,
                                           ClientPreviewState.Snapshot snapshot, Vec3 cameraPosition) {
        int rendered = 0;
        for (PreviewSection section : sections) {
            for (PreviewBlockEntity previewBlockEntity : section.blockEntities()) {
                if (rendered >= MAX_BLOCK_ENTITIES_PER_FRAME || previewBlockEntity.renderDisabled()) {
                    return rendered;
                }
                BlockPos localPos = previewBlockEntity.localPos();
                Vec3 worldPos = new Vec3(snapshot.anchor().getX() + localPos.getX(),
                        snapshot.anchor().getY() + localPos.getY(), snapshot.anchor().getZ() + localPos.getZ());
                if (worldPos.distanceToSqr(cameraPosition) > BLOCK_ENTITY_RENDER_DISTANCE_SQR) {
                    continue;
                }
                poseStack.pushPose();
                try {
                    poseStack.translate(localPos.getX(), localPos.getY(), localPos.getZ());
                    if (!dispatcher.renderItem(previewBlockEntity.blockEntity(), poseStack, buffers,
                            LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)) {
                        rendered++;
                    }
                } catch (RuntimeException | LinkageError exception) {
                    previewBlockEntity.disable();
                    BuildEdit.LOGGER.warn("BuildEdit skipped a preview block entity at {} after a render error.",
                            worldPos, exception);
                } finally {
                    poseStack.popPose();
                }
            }
        }
        return rendered;
    }

    private static void renderBounds(ClientPreviewState.Snapshot snapshot, PoseStack poseStack,
                                     MultiBufferSource.BufferSource buffer) {
        if (BuildEditConfig.previewOutlineThroughWalls()) {
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
        }
        try {
            RenderSystem.lineWidth(BuildEditConfig.previewLineWidth());
            VertexConsumer lines = buffer.getBuffer(RenderType.lines());
            LevelRenderer.renderLineBox(poseStack, lines, bounds(snapshot), 0.1F, 0.85F, 1.0F, 1.0F);
        } finally {
            RenderSystem.lineWidth(1.0F);
            if (BuildEditConfig.previewOutlineThroughWalls()) {
                RenderSystem.depthMask(true);
                RenderSystem.enableDepthTest();
            }
        }
    }

    private static AABB bounds(ClientPreviewState.Snapshot snapshot) {
        BlockPos anchor = snapshot.anchor();
        return new AABB(
                anchor.getX(), anchor.getY(), anchor.getZ(),
                anchor.getX() + Math.max(0.01D, snapshot.size().getX()),
                anchor.getY() + Math.max(0.01D, snapshot.size().getY()),
                anchor.getZ() + Math.max(0.01D, snapshot.size().getZ())
        );
    }

    public static void clearCache() {
        Runnable disposal = () -> {
            disposeCaches();
            cachedPreviewId = null;
        };
        if (RenderSystem.isOnRenderThread()) {
            disposal.run();
        } else {
            RenderSystem.recordRenderCall(disposal::run);
        }
    }

    private static void disposeCaches() {
        CACHES.values().forEach(PreviewRenderCache::close);
        CACHES.clear();
        BUILD_BUFFERS.clear();
    }

    public static DebugInfo debugInfo() {
        return debugInfo;
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearCache();
        debugInfo = DebugInfo.EMPTY;
    }

    @EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class ModelReloadCleanup {
        private ModelReloadCleanup() {
        }

        @SubscribeEvent
        public static void onModelBakeComplete(ModelEvent.BakingCompleted event) {
            clearCache();
        }
    }

    public record DebugInfo(boolean cameraInsideBounds, boolean fullAabbVisible,
                            int visibleSections, int totalSections, int cachedSections,
                            int culledSections, int previewBlocks, int geometryRebuildCount,
                            long cacheBuildMillis, int renderedBlockEntities) {
        private static final DebugInfo EMPTY = new DebugInfo(false, false, 0, 0, 0, 0, 0, 0, 0L, 0);
    }

    private record GeometryKey(UUID previewId, long contentVersion, int rotation,
                               boolean mirrorX, boolean mirrorZ) {
    }

    private record Visibility(List<PreviewSection> sections, int culledSections) {
        private static final Visibility EMPTY = new Visibility(List.of(), 0);
    }

    private static final class PreviewRenderCache implements AutoCloseable {
        private final List<PreviewSection> sections;
        private int buildCursor;
        private int cachedSections;
        private long buildNanos;

        private PreviewRenderCache(GeometryKey key, List<PreviewBlock> blocks,
                                   ClientPreviewState.Snapshot snapshot) {
            Map<Long, PreviewSection> sectionsByKey = new LinkedHashMap<>();
            for (PreviewBlock sourceBlock : blocks) {
                PreviewBlock block = transformPreviewBlock(sourceBlock, snapshot);
                if (block.state().isAir()) {
                    continue;
                }
                int sectionX = Math.floorDiv(block.x(), SECTION_SIZE);
                int sectionY = Math.floorDiv(block.y(), SECTION_SIZE);
                int sectionZ = Math.floorDiv(block.z(), SECTION_SIZE);
                long sectionKey = packSection(sectionX, sectionY, sectionZ);
                sectionsByKey.computeIfAbsent(sectionKey, ignored -> new PreviewSection(sectionX, sectionY, sectionZ))
                        .add(block);
            }
            this.sections = new ArrayList<>(sectionsByKey.values());
        }

        private void buildNextSections(Minecraft minecraft, int blockBudget) {
            if (blockBudget <= 0) {
                return;
            }
            long started = System.nanoTime();
            int remaining = blockBudget;
            ModelBlockRenderer.enableCaching();
            try {
                while (remaining > 0 && buildCursor < sections.size()) {
                    PreviewSection section = sections.get(buildCursor++);
                    section.build(minecraft.getBlockRenderer(), BUILD_BUFFERS);
                    if (section.hasBuffers()) {
                        cachedSections++;
                    }
                    remaining -= section.blockCount();
                }
            } finally {
                ModelBlockRenderer.clearCache();
                buildNanos += System.nanoTime() - started;
            }
        }

        private Visibility visibleSections(ClientPreviewState.Snapshot snapshot, Vec3 cameraPosition,
                                           @Nullable net.minecraft.client.renderer.culling.Frustum frustum) {
            List<PreviewSection> visible = new ArrayList<>();
            int culled = 0;
            for (PreviewSection section : sections) {
                if (!section.hasBuffers()) {
                    continue;
                }
                AABB worldBounds = section.localBounds()
                        .move(snapshot.anchor().getX(), snapshot.anchor().getY(), snapshot.anchor().getZ());
                boolean isVisible = frustum == null || frustum.isVisible(worldBounds) || worldBounds.contains(cameraPosition);
                if (isVisible) {
                    visible.add(section);
                } else {
                    culled++;
                }
            }
            return new Visibility(visible, culled);
        }

        private int totalSections() {
            return sections.size();
        }

        private int cachedSections() {
            return cachedSections;
        }

        private long buildTimeMillis() {
            return buildNanos / 1_000_000L;
        }

        @Override
        public void close() {
            sections.forEach(PreviewSection::close);
        }
    }

    /**
     * Mirrors {@code BuildTransform#transform} client-side before tessellation. This makes the
     * preview's cached vertex data, directional block models, section bounds, and placement all
     * use the exact same final coordinate system.
     */
    private static PreviewBlock transformPreviewBlock(PreviewBlock source,
                                                      ClientPreviewState.Snapshot snapshot) {
        int x = source.x();
        int z = source.z();
        int baseX = snapshot.baseSize().getX();
        int baseZ = snapshot.baseSize().getZ();
        BlockState state = source.state();

        if (snapshot.mirrorX()) {
            x = baseX - 1 - x;
            state = state.mirror(Mirror.FRONT_BACK);
        }
        if (snapshot.mirrorZ()) {
            z = baseZ - 1 - z;
            state = state.mirror(Mirror.LEFT_RIGHT);
        }

        return switch (snapshot.rotation()) {
            case 90 -> new PreviewBlock(baseZ - 1 - z, source.y(), x,
                    state.rotate(Rotation.CLOCKWISE_90), source.blockEntityTag());
            case 180 -> new PreviewBlock(baseX - 1 - x, source.y(), baseZ - 1 - z,
                    state.rotate(Rotation.CLOCKWISE_180), source.blockEntityTag());
            case 270 -> new PreviewBlock(z, source.y(), baseX - 1 - x,
                    state.rotate(Rotation.COUNTERCLOCKWISE_90), source.blockEntityTag());
            default -> new PreviewBlock(x, source.y(), z, state, source.blockEntityTag());
        };
    }

    private static final class PreviewSection implements AutoCloseable {
        private final AABB localBounds;
        private final List<PreviewBlock> blocks = new ArrayList<>();
        private final Map<RenderType, VertexBuffer> buffers = new LinkedHashMap<>();
        private final List<PreviewBlockEntity> blockEntities = new ArrayList<>();
        private boolean built;

        private PreviewSection(int sectionX, int sectionY, int sectionZ) {
            int minX = sectionX * SECTION_SIZE;
            int minY = sectionY * SECTION_SIZE;
            int minZ = sectionZ * SECTION_SIZE;
            this.localBounds = new AABB(minX, minY, minZ, minX + SECTION_SIZE, minY + SECTION_SIZE, minZ + SECTION_SIZE);
        }

        private void add(PreviewBlock block) {
            blocks.add(block);
        }

        private void build(BlockRenderDispatcher dispatcher, SectionBufferSource buildBuffers) {
            if (built) {
                return;
            }
            built = true;
            PoseStack poseStack = new PoseStack();
            buildBuffers.beginSection();
            try {
                for (PreviewBlock block : blocks) {
                    BlockState state = block.state();
                    if (state.isAir()) {
                        continue;
                    }
                    addBlockEntityPreview(block, state);
                    poseStack.pushPose();
                    try {
                        poseStack.translate(block.x(), block.y(), block.z());
                        dispatcher.renderSingleBlock(state, poseStack, buildBuffers,
                                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
                    } finally {
                        poseStack.popPose();
                    }
                }
                buildBuffers.uploadInto(buffers);
            } catch (RuntimeException | LinkageError exception) {
                buildBuffers.discard();
                throw exception;
            }
        }

        private AABB localBounds() {
            return localBounds;
        }

        private boolean hasBuffers() {
            return !buffers.isEmpty() || !blockEntities.isEmpty();
        }

        private int blockCount() {
            return blocks.size();
        }

        private Set<RenderType> renderTypes() {
            return buffers.keySet();
        }

        private List<PreviewBlockEntity> blockEntities() {
            return blockEntities;
        }

        @Nullable
        private VertexBuffer buffer(RenderType renderType) {
            return buffers.get(renderType);
        }

        @Override
        public void close() {
            buffers.values().forEach(VertexBuffer::close);
            buffers.clear();
            blockEntities.clear();
        }

        private void addBlockEntityPreview(PreviewBlock block, BlockState state) {
            if (!(state.getBlock() instanceof EntityBlock entityBlock)) {
                return;
            }
            try {
                BlockPos position = new BlockPos(block.x(), block.y(), block.z());
                BlockEntity blockEntity = entityBlock.newBlockEntity(position, state);
                if (blockEntity == null) {
                    return;
                }
                if (block.blockEntityTag() != null) {
                    Minecraft minecraft = Minecraft.getInstance();
                    if (minecraft.level != null) {
                        blockEntity.loadWithComponents(block.blockEntityTag().copy(), minecraft.level.registryAccess());
                    }
                }
                blockEntities.add(new PreviewBlockEntity(position, blockEntity));
            } catch (RuntimeException exception) {
                BuildEdit.LOGGER.warn("BuildEdit skipped a preview block entity at {} {} {} during cache build.",
                        block.x(), block.y(), block.z(), exception);
            }
        }
    }

    private static final class PreviewBlockEntity {
        private final BlockPos localPos;
        private final BlockEntity blockEntity;
        private boolean renderDisabled;

        private PreviewBlockEntity(BlockPos localPos, BlockEntity blockEntity) {
            this.localPos = localPos;
            this.blockEntity = blockEntity;
        }

        private BlockPos localPos() {
            return localPos;
        }

        private BlockEntity blockEntity() {
            return blockEntity;
        }

        private boolean renderDisabled() {
            return renderDisabled;
        }

        private void disable() {
            renderDisabled = true;
        }
    }

    private static final class SectionBufferSource implements MultiBufferSource {
        private final Map<RenderType, ByteBufferBuilder> backingBuffers = new HashMap<>();
        private final Map<RenderType, BufferBuilder> builders = new HashMap<>();
        private final Set<RenderType> started = new HashSet<>();

        private void beginSection() {
            if (!started.isEmpty()) {
                discard();
            }
        }

        @Override
        public VertexConsumer getBuffer(RenderType renderType) {
            started.add(renderType);
            return builders.computeIfAbsent(renderType, ignored -> new BufferBuilder(
                    backingBuffers.computeIfAbsent(renderType, key -> new ByteBufferBuilder(INITIAL_BUILDER_SIZE)),
                    renderType.mode(), renderType.format()));
        }

        private void uploadInto(Map<RenderType, VertexBuffer> target) {
            for (RenderType renderType : started) {
                MeshData rendered = builders.get(renderType).build();
                if (rendered == null) {
                    continue;
                }
                VertexBuffer vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                boolean uploaded = false;
                try {
                    vertexBuffer.bind();
                    vertexBuffer.upload(rendered);
                    target.put(renderType, vertexBuffer);
                    uploaded = true;
                } finally {
                    VertexBuffer.unbind();
                    if (!uploaded) {
                        vertexBuffer.close();
                    }
                }
            }
            started.clear();
            builders.clear();
        }

        private void discard() {
            for (RenderType renderType : started) {
                backingBuffers.get(renderType).clear();
            }
            started.clear();
            builders.clear();
        }

        private void clear() {
            discard();
            backingBuffers.values().forEach(ByteBufferBuilder::close);
            backingBuffers.clear();
        }
    }

    private static long packSection(int x, int y, int z) {
        long packedX = ((long) x & 0x1FFFFFL) << 42;
        long packedY = ((long) y & 0x1FFFFFL) << 21;
        long packedZ = (long) z & 0x1FFFFFL;
        return packedX | packedY | packedZ;
    }
}
