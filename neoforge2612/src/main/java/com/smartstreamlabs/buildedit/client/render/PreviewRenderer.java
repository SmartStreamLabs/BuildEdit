package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.preview.PreviewToolGate;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewBlock;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Optional;
import java.util.UUID;

/** Cached 26.1.2 renderer: moving a preview changes only its transform, never its mesh. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewRenderer {
    private static final int SECTION = 16;
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final float HOLOGRAM_RED = 36.0F / 255.0F;
    private static final float HOLOGRAM_GREEN = 232.0F / 255.0F;
    private static final float HOLOGRAM_BLUE = 1.0F;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final RenderPipeline.Snippet HOLOGRAM_BLOCK_SNIPPET = RenderPipeline.builder()
            .withUniform("Fog", UniformType.UNIFORM_BUFFER)
            .withSampler("Sampler0")
            .withSampler("Sampler2")
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withVertexShader("core/block")
            .withFragmentShader("core/block")
            .withVertexFormat(DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS)
            .buildSnippet();
    private static final RenderPipeline SOLID_DEPTH_PIPELINE = depthPipeline("preview_solid_depth", 0.0F);
    private static final RenderPipeline CUTOUT_DEPTH_PIPELINE = depthPipeline("preview_cutout_depth", 0.5F);
    private static final RenderPipeline TRANSLUCENT_DEPTH_PIPELINE = depthPipeline("preview_translucent_depth", 0.01F);
    private static final RenderPipeline SOLID_COLOR_PIPELINE = colorPipeline("preview_solid_color", 0.0F);
    private static final RenderPipeline CUTOUT_COLOR_PIPELINE = colorPipeline("preview_cutout_color", 0.5F);
    private static final RenderPipeline TRANSLUCENT_COLOR_PIPELINE = colorPipeline("preview_translucent_color", 0.01F);
    private static final Map<GeometryKey, PreviewCache> CACHES = new LinkedHashMap<>();
    private static UUID previewId;
    private static BlockStateModelSet blockModelSet;
    private static int rebuilds;
    private static DebugInfo debug = DebugInfo.EMPTY;

    private PreviewRenderer() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderLevel(RenderLevelStageEvent.AfterTranslucentParticles event) {
        render(event.getPoseStack());
    }

    public static void render(PoseStack poseStack) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            clearCache();
            debug = DebugInfo.EMPTY;
            return;
        }
        if (!PreviewToolGate.isHoldingSelectionAxe()) {
            debug = DebugInfo.EMPTY;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;
        try {
            Camera camera = minecraft.gameRenderer.getMainCamera();
            Vec3 cameraPos = camera.position();
            Frustum frustum = camera.getCullFrustum();
            AABB fullBounds = bounds(snapshot).inflate(2.0D);
            boolean cameraInside = fullBounds.contains(cameraPos);
            boolean fullVisible = frustum == null || frustum.isVisible(fullBounds) || cameraInside;
            PreviewCache cache = cacheFor(snapshot);
            Visibility visibility = Visibility.EMPTY;
            if (cache != null) {
                cache.build(minecraft, BuildEditConfig.previewBuildBudgetPerTick());
                visibility = cache.visible(snapshot, cameraPos, frustum);
                draw(snapshot, visibility.sections, cameraPos);
            }
            drawBounds(snapshot, poseStack, minecraft, cameraPos);
            debug = new DebugInfo(cameraInside, fullVisible, visibility.sections.size(),
                    cache == null ? 0 : cache.sections.size(), cache == null ? 0 : cache.cached,
                    visibility.culled, snapshot.blocks().size(), rebuilds,
                    cache == null ? 0 : cache.buildNanos / 1_000_000L, 0);
        } catch (RuntimeException | LinkageError error) {
            clearCache();
            ClientPreviewState.clear();
            debug = DebugInfo.EMPTY;
            BuildEdit.LOGGER.error("BuildEdit NeoForge 26.1.2 preview failed; preview disabled.", error);
        }
    }

    @Nullable
    private static PreviewCache cacheFor(ClientPreviewState.Snapshot snapshot) {
        if (previewId == null || !previewId.equals(snapshot.previewId())) {
            dispose();
            previewId = snapshot.previewId();
        }
        GeometryKey key = new GeometryKey(snapshot.previewId(), snapshot.contentVersion(), snapshot.rotation(),
                snapshot.mirrorX(), snapshot.mirrorZ());
        PreviewCache cache = CACHES.get(key);
        if (cache != null) return cache;
        if (!snapshot.complete() || snapshot.blocks().isEmpty()) return null;
        dispose();
        cache = new PreviewCache(snapshot.blocks(), snapshot);
        CACHES.put(key, cache);
        rebuilds++;
        return cache;
    }

    private static RenderPipeline depthPipeline(String name, float alphaCutout) {
        return RenderPipeline.builder(HOLOGRAM_BLOCK_SNIPPET)
                .withLocation("buildedit/pipeline/" + name)
                .withShaderDefine("ALPHA_CUTOUT", alphaCutout)
                .withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE))
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .build();
    }

    private static RenderPipeline colorPipeline(String name, float alphaCutout) {
        return RenderPipeline.builder(HOLOGRAM_BLOCK_SNIPPET)
                .withLocation("buildedit/pipeline/" + name)
                .withShaderDefine("ALPHA_CUTOUT", alphaCutout)
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .build();
    }

    private static void draw(ClientPreviewState.Snapshot snapshot, List<PreviewSection> sections, Vec3 cameraPos) {
        if (sections.isEmpty()) return;
        BlockPos anchor = snapshot.anchor();
        Vec3 localCamera = cameraPos.subtract(anchor.getX(), anchor.getY(), anchor.getZ());
        sections.sort(Comparator.comparingDouble(s -> -s.bounds.getCenter().distanceToSqr(localCamera)));
        Minecraft minecraft = Minecraft.getInstance();
        // The 1.21.1 preview renders after world translucency and therefore uses the
        // main target and its world depth. translucentMovingBlock() targets the deferred
        // item/entity buffer, which has already been composited at this render stage.
        RenderTarget target = minecraft.getMainRenderTarget();
        Matrix4f modelView = new Matrix4f(RenderSystem.getModelViewMatrix()).translate(
                (float) (anchor.getX() - cameraPos.x()),
                (float) (anchor.getY() - cameraPos.y()),
                (float) (anchor.getZ() - cameraPos.z()));
        GpuBufferSlice depthTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                modelView, new Vector4f(1, 1, 1, 1), new Vector3f(), new Matrix4f());
        GpuBufferSlice colorTransforms = RenderSystem.getDynamicUniforms().writeTransform(
                modelView, new Vector4f(HOLOGRAM_RED, HOLOGRAM_GREEN, HOLOGRAM_BLUE, ghostOpacity()),
                new Vector3f(), new Matrix4f());
        var atlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        RenderSystem.AutoStorageIndexBuffer sequential = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            drawPass("BuildEdit preview " + layer + " depth pre-pass", target, depthPipeline(layer),
                    depthTransforms, atlas, minecraft, sequential, sections, layer);
        }
        for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            drawPass("BuildEdit preview " + layer + " color pass", target, colorPipeline(layer),
                    colorTransforms, atlas, minecraft, sequential, sections, layer);
        }
    }

    private static RenderPipeline depthPipeline(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> SOLID_DEPTH_PIPELINE;
            case CUTOUT -> CUTOUT_DEPTH_PIPELINE;
            case TRANSLUCENT -> TRANSLUCENT_DEPTH_PIPELINE;
        };
    }

    private static RenderPipeline colorPipeline(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> SOLID_COLOR_PIPELINE;
            case CUTOUT -> CUTOUT_COLOR_PIPELINE;
            case TRANSLUCENT -> TRANSLUCENT_COLOR_PIPELINE;
        };
    }

    private static void drawPass(String label, RenderTarget target, RenderPipeline pipeline,
                                 GpuBufferSlice transforms, net.minecraft.client.renderer.texture.AbstractTexture atlas,
                                 Minecraft minecraft, RenderSystem.AutoStorageIndexBuffer sequential,
                                 List<PreviewSection> sections, ChunkSectionLayer layer) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> label, target.getColorTextureView(), OptionalInt.empty(),
                target.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(pipeline);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.bindTexture("Sampler0", atlas.getTextureView(), atlas.getSampler());
            pass.bindTexture("Sampler2", minecraft.gameRenderer.lightmap(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            for (PreviewSection section : sections) {
                CachedMesh mesh = section.meshes.get(layer);
                if (mesh == null || mesh.vertices.isClosed()) continue;
                pass.setVertexBuffer(0, mesh.vertices);
                pass.setIndexBuffer(sequential.getBuffer(mesh.indices), sequential.type());
                pass.drawIndexed(0, 0, mesh.indices, 1);
            }
        }
    }

    private static float ghostOpacity() {
        // Match the established 1.21.1 renderer. Glass keeps its texture translucency;
        // opaque/cutout geometry is not globally faded into the sky.
        return 1.0F;
    }

    private static void drawBounds(ClientPreviewState.Snapshot snapshot, PoseStack poseStack,
                                   Minecraft minecraft, Vec3 cameraPos) {
        MultiBufferSource.BufferSource source = minecraft.renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-cameraPos.x(), -cameraPos.y(), -cameraPos.z());
        VertexConsumer lines = source.getBuffer(RenderTypes.lines());
        box(poseStack.last(), lines, bounds(snapshot));
        source.endBatch(RenderTypes.lines());
        poseStack.popPose();
    }

    private static void box(PoseStack.Pose pose, VertexConsumer out, AABB b) {
        edge(out, pose, b.minX,b.minY,b.minZ, b.maxX,b.minY,b.minZ); edge(out, pose, b.maxX,b.minY,b.minZ, b.maxX,b.minY,b.maxZ);
        edge(out, pose, b.maxX,b.minY,b.maxZ, b.minX,b.minY,b.maxZ); edge(out, pose, b.minX,b.minY,b.maxZ, b.minX,b.minY,b.minZ);
        edge(out, pose, b.minX,b.maxY,b.minZ, b.maxX,b.maxY,b.minZ); edge(out, pose, b.maxX,b.maxY,b.minZ, b.maxX,b.maxY,b.maxZ);
        edge(out, pose, b.maxX,b.maxY,b.maxZ, b.minX,b.maxY,b.maxZ); edge(out, pose, b.minX,b.maxY,b.maxZ, b.minX,b.maxY,b.minZ);
        edge(out, pose, b.minX,b.minY,b.minZ, b.minX,b.maxY,b.minZ); edge(out, pose, b.maxX,b.minY,b.minZ, b.maxX,b.maxY,b.minZ);
        edge(out, pose, b.maxX,b.minY,b.maxZ, b.maxX,b.maxY,b.maxZ); edge(out, pose, b.minX,b.minY,b.maxZ, b.minX,b.maxY,b.maxZ);
    }

    private static void edge(VertexConsumer out, PoseStack.Pose pose,
                             double x1,double y1,double z1,double x2,double y2,double z2) {
        float nx=(float)(x2-x1), ny=(float)(y2-y1), nz=(float)(z2-z1);
        float length=Math.max(.001F,(float)Math.sqrt(nx*nx+ny*ny+nz*nz)); nx/=length; ny/=length; nz/=length;
        out.addVertex(pose,(float)x1,(float)y1,(float)z1).setColor(.1F,.85F,1F,1F)
                .setLineWidth(BuildEditConfig.previewLineWidth()).setNormal(pose,nx,ny,nz);
        out.addVertex(pose,(float)x2,(float)y2,(float)z2).setColor(.1F,.85F,1F,1F)
                .setLineWidth(BuildEditConfig.previewLineWidth()).setNormal(pose,nx,ny,nz);
    }

    private static AABB bounds(ClientPreviewState.Snapshot s) {
        BlockPos a=s.anchor();
        return new AABB(a.getX(),a.getY(),a.getZ(),a.getX()+Math.max(.01,s.size().x()),
                a.getY()+Math.max(.01,s.size().y()),a.getZ()+Math.max(.01,s.size().z()));
    }

    public static void clearCache() {
        dispose(); previewId=null; blockModelSet=null;
    }
    private static void dispose(){CACHES.values().forEach(PreviewCache::close); CACHES.clear();}
    public static DebugInfo debugInfo(){return debug;}

    @SubscribeEvent public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event){clearCache();debug=DebugInfo.EMPTY;}

    public record DebugInfo(boolean cameraInsideBounds,boolean fullAabbVisible,int visibleSections,int totalSections,
                            int cachedSections,int culledSections,int previewBlocks,int geometryRebuildCount,
                            long cacheBuildMillis,int renderedBlockEntities){
        private static final DebugInfo EMPTY=new DebugInfo(false,false,0,0,0,0,0,0,0,0);
    }
    private record GeometryKey(UUID id,long version,int rotation,boolean mirrorX,boolean mirrorZ){}
    private record Visibility(List<PreviewSection> sections,int culled){private static final Visibility EMPTY=new Visibility(List.of(),0);}

    private static final class PreviewCache implements AutoCloseable {
        final List<PreviewSection> sections;
        final Map<Long, BlockState> states;
        int cursor,cached; long buildNanos;
        PreviewCache(List<PreviewBlock> blocks,ClientPreviewState.Snapshot snapshot){
            Map<Long,PreviewSection> grouped=new LinkedHashMap<>();
            states=new HashMap<>(Math.max(16, (int)Math.min(Integer.MAX_VALUE - 8L, blocks.size() * 2L)));
            for(PreviewBlock original:blocks){
                PreviewBlock block=transform(original,snapshot); if(block.state().isAir())continue;
                states.put(BlockPos.asLong(block.x(), block.y(), block.z()), block.state());
                int sx=Math.floorDiv(block.x(),SECTION),sy=Math.floorDiv(block.y(),SECTION),sz=Math.floorDiv(block.z(),SECTION);
                grouped.computeIfAbsent(pack(sx,sy,sz),ignored->new PreviewSection(sx,sy,sz)).blocks.add(block);
            }
            sections=new ArrayList<>(grouped.values());
        }
        void build(Minecraft minecraft,int budget){
            int left=Math.max(1,budget); long started=System.nanoTime();
            if(blockModelSet==null)blockModelSet=minecraft.getModelManager().getBlockStateModelSet();
            while(cursor<sections.size()&&left>0){PreviewSection s=sections.get(cursor++);s.build(blockModelSet,states);if(!s.meshes.isEmpty())cached++;left-=s.blocks.size();}
            buildNanos+=System.nanoTime()-started;
        }
        Visibility visible(ClientPreviewState.Snapshot snapshot,Vec3 camera,@Nullable Frustum frustum){
            List<PreviewSection> result=new ArrayList<>();int culled=0;
            for(PreviewSection s:sections){if(s.meshes.isEmpty())continue;AABB world=s.bounds.move(snapshot.anchor());
                if(frustum==null||frustum.isVisible(world)||world.contains(camera))result.add(s);else culled++;}
            return new Visibility(result,culled);
        }
        @Override public void close(){sections.forEach(PreviewSection::close);}
    }

    private static final class PreviewSection implements AutoCloseable {
        final AABB bounds;
        final List<PreviewBlock> blocks=new ArrayList<>();
        final EnumMap<ChunkSectionLayer,CachedMesh> meshes=new EnumMap<>(ChunkSectionLayer.class);
        boolean built;
        PreviewSection(int sx,int sy,int sz){int x=sx*SECTION,y=sy*SECTION,z=sz*SECTION;bounds=new AABB(x,y,z,x+SECTION,y+SECTION,z+SECTION);}
        void build(BlockStateModelSet models, Map<Long, BlockState> states){
            if(built)return;built=true;
            EnumMap<ChunkSectionLayer,ByteBufferBuilder> storage=new EnumMap<>(ChunkSectionLayer.class);
            EnumMap<ChunkSectionLayer,BufferBuilder> builders=new EnumMap<>(ChunkSectionLayer.class);
            try {
                List<BlockStateModelPart> parts=new ArrayList<>();
                RandomSource random=RandomSource.create(42L);
                QuadInstance instance=new QuadInstance();
                instance.setLightCoords(FULL_BRIGHT);instance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
                // Match 1.21.1: cache the original block texture geometry, grouped by its
                // actual solid/cutout/translucent material layer. Cyan is applied at draw time.
                instance.setColor(0xFFFFFFFF);
                PoseStack blockPose=new PoseStack();
                for(PreviewBlock block:blocks){parts.clear();random.setSeed(42L);models.get(block.state()).collectParts(random,parts);
                    blockPose.pushPose();blockPose.translate(block.x(),block.y(),block.z());
                    for(BlockStateModelPart part:parts){
                        for(Direction d:DIRECTIONS){
                            BlockState neighbor=states.getOrDefault(BlockPos.asLong(
                                    block.x()+d.getStepX(),block.y()+d.getStepY(),block.z()+d.getStepZ()),
                                    Blocks.AIR.defaultBlockState());
                            if(Block.shouldRenderFace(block.state(),neighbor,d))
                                for(BakedQuad q:part.getQuads(d))putQuad(builders,storage,blockPose.last(),q,instance);
                        }
                        for(BakedQuad q:part.getQuads(null))putQuad(builders,storage,blockPose.last(),q,instance);
                    }blockPose.popPose();}
                for(Map.Entry<ChunkSectionLayer,BufferBuilder> entry:builders.entrySet()){
                    try(MeshData data=entry.getValue().build()){if(data!=null){ChunkSectionLayer layer=entry.getKey();
                        GpuBuffer vertices=RenderSystem.getDevice().createBuffer(
                                ()->"BuildEdit preview "+layer+" section",GpuBuffer.USAGE_VERTEX,data.vertexBuffer());
                        meshes.put(layer,new CachedMesh(vertices,data.drawState().indexCount()));}}
                }
            } finally {
                storage.values().forEach(ByteBufferBuilder::close);
            }
        }
        private static void putQuad(EnumMap<ChunkSectionLayer,BufferBuilder> builders,
                                    EnumMap<ChunkSectionLayer,ByteBufferBuilder> storage,
                                    PoseStack.Pose pose,BakedQuad quad,QuadInstance instance){
            ChunkSectionLayer layer=quad.materialInfo().layer();
            BufferBuilder builder=builders.computeIfAbsent(layer,ignored->{
                ByteBufferBuilder memory=new ByteBufferBuilder(256*1024);storage.put(layer,memory);
                return new BufferBuilder(memory,VertexFormat.Mode.QUADS,DefaultVertexFormat.BLOCK);
            });
            builder.putBakedQuad(pose,quad,instance);
        }
        @Override public void close(){meshes.values().forEach(CachedMesh::close);meshes.clear();}
    }
    private record CachedMesh(GpuBuffer vertices,int indices) implements AutoCloseable{@Override public void close(){vertices.close();}}

    private static PreviewBlock transform(PreviewBlock source,ClientPreviewState.Snapshot snapshot){
        int x=source.x(),z=source.z(),baseX=snapshot.baseSize().x(),baseZ=snapshot.baseSize().z();BlockState state=source.state();
        if(snapshot.mirrorX()){x=baseX-1-x;state=state.mirror(Mirror.FRONT_BACK);} if(snapshot.mirrorZ()){z=baseZ-1-z;state=state.mirror(Mirror.LEFT_RIGHT);}
        return switch(snapshot.rotation()){
            case 90->new PreviewBlock(baseZ-1-z,source.y(),x,state.rotate(Rotation.CLOCKWISE_90),source.blockEntityTag());
            case 180->new PreviewBlock(baseX-1-x,source.y(),baseZ-1-z,state.rotate(Rotation.CLOCKWISE_180),source.blockEntityTag());
            case 270->new PreviewBlock(z,source.y(),baseX-1-x,state.rotate(Rotation.COUNTERCLOCKWISE_90),source.blockEntityTag());
            default->new PreviewBlock(x,source.y(),z,state,source.blockEntityTag());};
    }
    private static long pack(int x,int y,int z){return(((long)x&0x1FFFFFL)<<42)|(((long)y&0x1FFFFFL)<<21)|((long)z&0x1FFFFFL);}
}
