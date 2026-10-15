package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.CollapseEffectPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Layered visual-only collapse physics. World changes remain server authoritative. */
@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class ClientCollapseEffects {
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final BlockDisplayContext BLOCK_DISPLAY_CONTEXT = BlockDisplayContext.create();
    private static final Matrix4f IDENTITY = new Matrix4f();
    private static final Identifier CORE = BuildEdit.id("textures/effect/collapse_dust_core.png");
    private static final Identifier BILLOW = BuildEdit.id("textures/effect/collapse_dust_billow.png");
    private static final Identifier WAVE = BuildEdit.id("textures/effect/collapse_dust_wave.png");
    private static final Identifier COLUMN = BuildEdit.id("textures/effect/collapse_dust_column.png");
    private static final RandomSource RANDOM = RandomSource.create();
    private static final Deque<Debris> DEBRIS = new ArrayDeque<>();
    private static final Deque<Dust> DUST = new ArrayDeque<>();
    private static final List<Debris> PENDING = new ArrayList<>();
    private static final Map<UUID, JobState> JOBS = new HashMap<>();
    private static int ticks;
    private static float shake;
    private static BlockModelResolver modelResolver;

    private ClientCollapseEffects() {}

    public static void accept(CollapseEffectPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 anchor = Vec3.atCenterOf(payload.origin());
        double maxDistance = BuildEditConfig.collapseEffectDistance();
        double distance = mc.player.position().distanceTo(anchor);
        if (distance > maxDistance) return;

        JobState job = JOBS.computeIfAbsent(payload.jobId(), ignored -> new JobState());
        job.seen = ticks;
        // Solid fragments are rendered by their synchronized server entity. This payload now owns
        // only transient dust, preventing duplicate material on client and server.

        if (job.lastPlume == Integer.MIN_VALUE || ticks - job.lastPlume >= 2) {
            structuralPlume(anchor, payload.strength(), payload.dustColor(), payload.impulseX(), payload.impulseZ());
            job.lastPlume = ticks;
        } else {
            fractureWisps(anchor, payload.strength(), payload.dustColor(), payload.impulseX(), payload.impulseZ());
        }
        if (BuildEditConfig.collapseCameraShake())
            shake = Math.min(2.4F, shake + payload.strength() * (float) Math.max(0, 1D - distance / maxDistance) * .08F);
    }

    private static List<VisualBlock> decode(List<CollapseEffectPayload.VisualBlock> encoded) {
        List<VisualBlock> result = new ArrayList<>(encoded.size());
        for (CollapseEffectPayload.VisualBlock block : encoded) {
            BlockState state = Block.stateById(block.stateId());
            if (state != null && !state.isAir()) result.add(new VisualBlock(block.x(), block.y(), block.z(), state));
        }
        return result;
    }

    private static Composite center(Vec3 anchor, List<VisualBlock> source) {
        double x = 0, y = 0, z = 0;
        for (VisualBlock block : source) { x += block.x; y += block.y; z += block.z; }
        x /= source.size(); y /= source.size(); z /= source.size();
        List<VisualBlock> centered = new ArrayList<>(source.size());
        for (VisualBlock block : source) centered.add(new VisualBlock(block.x - x, block.y - y, block.z - z, block.state));
        return new Composite(anchor.add(x, y, z), List.copyOf(centered));
    }

    private static List<VisualBlock> nearest(List<VisualBlock> source, int count) {
        VisualBlock seed = source.get(RANDOM.nextInt(source.size()));
        List<VisualBlock> sorted = new ArrayList<>(source);
        sorted.sort(Comparator.comparingDouble(block -> block.distanceSquared(seed)));
        return new ArrayList<>(sorted.subList(0, count));
    }

    private static boolean addDebris(Debris piece) {
        int cap = debrisCap(piece.kind);
        if (cap <= 0) return false;
        int count = 0;
        Debris replace = null;
        for (Debris active : DEBRIS) if (active.kind == piece.kind) {
            count++;
            if (replace == null && (active.resting || active.age > active.maxAge() * .82F)) replace = active;
        }
        if (count >= cap) {
            if (replace == null) return false;
            DEBRIS.remove(replace);
        }
        DEBRIS.addLast(piece);
        return true;
    }

    private static int debrisCap(DebrisKind kind) {
        int total = BuildEditConfig.collapseMaxActiveDebris();
        if (total <= 0) return 0;
        int large = Math.max(1, total * 42 / 100), medium = Math.max(1, total * 33 / 100);
        return kind == DebrisKind.LARGE ? large : kind == DebrisKind.MEDIUM ? medium : Math.max(0, total - large - medium);
    }

    private static boolean addDust(Dust particle) {
        int cap = dustCap(particle.kind);
        if (cap <= 0) return false;
        int count = 0;
        Dust replace = null;
        for (Dust active : DUST) if (active.kind == particle.kind) {
            count++;
            if (replace == null && active.age > active.life * .72F) replace = active;
        }
        if (count >= cap) {
            if (replace == null) return false;
            DUST.remove(replace);
        }
        DUST.addLast(particle);
        return true;
    }

    private static int dustCap(DustKind kind) {
        int total = BuildEditConfig.collapseMaxDustParticles();
        if (total <= 0) return 0;
        int core = Math.max(1, total * 18 / 100), billow = Math.max(1, total * 25 / 100);
        int column = Math.max(1, total * 27 / 100), wave = Math.max(1, total * 18 / 100);
        return switch (kind) {
            case CORE -> core; case BILLOW -> billow; case COLUMN -> column; case WAVE -> wave;
            case WISP -> Math.max(0, total - core - billow - column - wave);
        };
    }

    private static void structuralPlume(Vec3 center, float strength, int color, float ix, float iz) {
        float force = Mth.clamp(strength, 2.5F, 12F);
        for (int i = 0; i < 7; i++) addDust(new Dust(center.add(randomHorizontal(force * .32D)).add(0, RANDOM.nextDouble() * 2.8D, 0),
                velocity(ix, iz, .025D, .065D, .045D + RANDOM.nextDouble() * .035D), color, DustKind.CORE,
                8F + force * 1.15F + RANDOM.nextFloat() * 4F, 135 + RANDOM.nextInt(55)));
        for (int i = 0; i < 10; i++) addDust(new Dust(center.add(randomHorizontal(force * .52D)).add(0, RANDOM.nextDouble() * force * .52D, 0),
                velocity(ix, iz, .035D, .095D, .11D + RANDOM.nextDouble() * .13D), color, DustKind.COLUMN,
                12F + force * 1.45F + RANDOM.nextFloat() * 7F, 190 + RANDOM.nextInt(75)));
        for (int i = 0; i < 14; i++) addDust(new Dust(center.add(randomHorizontal(force * .82D)).add(0, RANDOM.nextDouble() * force * .58D, 0),
                velocity(ix, iz, .045D, .14D, .05D + RANDOM.nextDouble() * .1D), color, DustKind.BILLOW,
                7F + force * .88F + RANDOM.nextFloat() * 6F, 165 + RANDOM.nextInt(75)));
    }

    private static void fractureWisps(Vec3 center, float strength, int color, float ix, float iz) {
        int count = strength > 7F ? 2 : 1;
        for (int i = 0; i < count; i++) addDust(new Dust(center.add(randomHorizontal(Math.max(1D, strength * .22D))),
                velocity(ix, iz, .04D, .11D, .025D + RANDOM.nextDouble() * .05D), color, DustKind.WISP,
                1.8F + RANDOM.nextFloat() * 2.8F, 70 + RANDOM.nextInt(45)));
    }

    private static void impact(Debris piece) {
        float strength = Mth.clamp(2F + piece.mass * .34F, 2F, 16F);
        int color = materialColor(piece.blocks.get(0).state);
        float ix = (float) piece.velocity.x, iz = (float) piece.velocity.z;
        if (piece.kind == DebrisKind.LARGE) {
            for (int i = 0; i < 8; i++) addDust(new Dust(piece.pos.add(randomHorizontal(strength * .34D)),
                    velocity(ix, iz, .1D, .28D, .09D + RANDOM.nextDouble() * .14D), color, DustKind.CORE,
                    10F + strength * 1.08F + RANDOM.nextFloat() * 6F, 155 + RANDOM.nextInt(60)));
            for (int i = 0; i < 10; i++) addDust(new Dust(piece.pos.add(randomHorizontal(strength * .5D)),
                    velocity(ix, iz, .1D, .28D, .15D + RANDOM.nextDouble() * .18D), color, DustKind.COLUMN,
                    14F + strength * 1.35F + RANDOM.nextFloat() * 8F, 210 + RANDOM.nextInt(80)));
            for (int i = 0; i < 16; i++) addDust(new Dust(piece.pos.add(randomHorizontal(strength * .78D)),
                    velocity(ix, iz, .12D, .38D, .055D + RANDOM.nextDouble() * .13D), color, DustKind.BILLOW,
                    8F + strength * .86F + RANDOM.nextFloat() * 7F, 175 + RANDOM.nextInt(80)));
            for (int i = 0; i < 6; i++) {
                double a = RANDOM.nextDouble() * Math.PI * 2D, speed = .11D + RANDOM.nextDouble() * .16D;
                addDust(new Dust(piece.pos.add(0, .08D, 0), new Vec3(Math.cos(a) * speed, .006D, Math.sin(a) * speed),
                        color, DustKind.WAVE, 10F + strength * 1.28F + i * 2.1F, 135 + i * 14));
            }
            int fragments = Math.min(6, 2 + piece.blocks.size() / 8);
            for (int i = 0; i < fragments; i++) {
                VisualBlock block = piece.blocks.get(RANDOM.nextInt(piece.blocks.size()));
                PENDING.add(new Debris(piece.pos.add(block.x * piece.scale, .35D, block.z * piece.scale),
                        List.of(new VisualBlock(0, 0, 0, block.state)), DebrisKind.SPLINTER,
                        ix * 1.8F + (RANDOM.nextFloat() - .5F) * 1.2F,
                        iz * 1.8F + (RANDOM.nextFloat() - .5F) * 1.2F, .28F + RANDOM.nextFloat() * .34F));
            }
        } else fractureWisps(piece.pos, Math.min(7F, strength), color, ix, iz);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            mc.level.playLocalSound(piece.pos.x, piece.pos.y, piece.pos.z, SoundEvents.GENERIC_EXPLODE.value(),
                    SoundSource.BLOCKS, Math.min(2F, .3F + strength * .1F), .42F + RANDOM.nextFloat() * .14F, false);
            mc.level.playLocalSound(piece.pos.x, piece.pos.y, piece.pos.z, SoundEvents.ANVIL_LAND,
                    SoundSource.BLOCKS, Math.min(1.35F, .18F + strength * .075F), .42F, false);
        }
        if (BuildEditConfig.collapseCameraShake()) shake = Math.min(3F, shake + strength * .085F);
    }

    private static Vec3 randomHorizontal(double radius) {
        double a = RANDOM.nextDouble() * Math.PI * 2D, d = Math.sqrt(RANDOM.nextDouble()) * radius;
        return new Vec3(Math.cos(a) * d, 0, Math.sin(a) * d);
    }

    private static Vec3 velocity(float ix, float iz, double min, double max, double y) {
        double speed = min + RANDOM.nextDouble() * (max - min);
        return new Vec3(ix * speed + (RANDOM.nextDouble() - .5D) * max * .65D, y,
                iz * speed + (RANDOM.nextDouble() - .5D) * max * .65D);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { clear(); return; }
        ticks++; shake *= .82F;
        DEBRIS.removeIf(piece -> !piece.tick());
        if (!PENDING.isEmpty()) { for (Debris piece : PENDING) addDebris(piece); PENDING.clear(); }
        DUST.removeIf(particle -> !particle.tick());
        JOBS.entrySet().removeIf(entry -> ticks - entry.getValue().seen > 240);
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent.AfterTranslucentParticles event) {
        if (event.getPoseStack() == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || DEBRIS.isEmpty() && DUST.isEmpty()) return;
        PoseStack pose = event.getPoseStack(); Camera camera = mc.gameRenderer.getMainCamera(); Vec3 cameraPos = camera.position();
        double distance = BuildEditConfig.collapseEffectDistance() + 24D, distanceSquared = distance * distance;
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        if (modelResolver == null) modelResolver = new BlockModelResolver(mc.getModelManager());
        try {
            for (Debris piece : DEBRIS) if (piece.pos.distanceToSqr(cameraPos) <= distanceSquared)
                renderDebris(piece, pose, buffers, modelResolver, cameraPos);
            for (Dust particle : DUST) if (particle.pos.distanceToSqr(cameraPos) <= distanceSquared)
                renderDust(particle, pose, buffers, camera, cameraPos);
        } finally { buffers.endBatch(); }
    }

    private static void renderDebris(Debris piece, PoseStack pose, MultiBufferSource buffers,
                                     BlockModelResolver resolver, Vec3 camera) {
        pose.pushPose();
        pose.translate(piece.pos.x - camera.x, piece.pos.y - camera.y, piece.pos.z - camera.z);
        pose.mulPose(Axis.XP.rotationDegrees(piece.rx)); pose.mulPose(Axis.YP.rotationDegrees(piece.ry));
        pose.mulPose(Axis.ZP.rotationDegrees(piece.rz)); pose.scale(piece.scale, piece.scale, piece.scale);
        for (VisualBlock block : piece.blocks) {
            pose.pushPose(); pose.translate(block.x, block.y, block.z);
            renderBlock(block.state, pose, buffers, resolver);
            pose.popPose();
        }
        pose.popPose();
    }

    private static void renderDust(Dust dust, PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 cameraPos) {
        float life = dust.age / (float) dust.life;
        float alpha = Math.min(1F, dust.age / 8F) * (float) Math.pow(Math.max(0F, 1F - life), .72D) * dust.kind.alpha;
        float expansion = switch (dust.kind) {
            case CORE -> .7F + life * 1.05F; case BILLOW, WISP -> .62F + life * 1.6F;
            case COLUMN -> .65F + life * 2.05F; case WAVE -> .68F + life * 3.1F;
        };
        float size = dust.size * expansion;
        VertexConsumer consumer = buffers.getBuffer(RenderTypes.entityTranslucent(dust.kind.texture));
        pose.pushPose(); pose.translate(dust.pos.x - cameraPos.x, dust.pos.y - cameraPos.y, dust.pos.z - cameraPos.z);
        if (dust.kind == DustKind.WAVE) {
            pose.mulPose(Axis.YP.rotationDegrees(dust.rotation)); pose.mulPose(Axis.XP.rotationDegrees(90F));
            pose.scale(size * 2.15F, size * .72F, size);
        } else {
            pose.mulPose(camera.rotation()); pose.mulPose(Axis.ZP.rotationDegrees(dust.rotation));
            pose.scale(size * (dust.kind == DustKind.COLUMN ? .82F : 1F),
                    size * (dust.kind == DustKind.COLUMN ? 1.42F : 1F), size);
        }
        int frame = Math.min(3, (int) (life * 4F)); float u0 = frame * .25F, u1 = u0 + .25F;
        int r = Mth.clamp((dust.color >> 16 & 255) + 28, 32, 255);
        int g = Mth.clamp((dust.color >> 8 & 255) + 23, 28, 248);
        int b = Mth.clamp((dust.color & 255) + 15, 24, 232);
        Matrix4f matrix = pose.last().pose(); Matrix3f normal = pose.last().normal();
        quad(consumer, matrix, normal, u0, u1, r, g, b, alpha, false);
        quad(consumer, matrix, normal, u0, u1, r, g, b, alpha, true);
        pose.popPose();
    }

    private static void quad(VertexConsumer out, Matrix4f matrix, Matrix3f normal, float u0, float u1,
                             int r, int g, int b, float alpha, boolean reverse) {
        if (!reverse) {
            vertex(out,matrix,normal,-.5F,-.5F,u0,1,r,g,b,alpha,1); vertex(out,matrix,normal,.5F,-.5F,u1,1,r,g,b,alpha,1);
            vertex(out,matrix,normal,.5F,.5F,u1,0,r,g,b,alpha,1); vertex(out,matrix,normal,-.5F,.5F,u0,0,r,g,b,alpha,1);
        } else {
            vertex(out,matrix,normal,-.5F,.5F,u0,0,r,g,b,alpha,-1); vertex(out,matrix,normal,.5F,.5F,u1,0,r,g,b,alpha,-1);
            vertex(out,matrix,normal,.5F,-.5F,u1,1,r,g,b,alpha,-1); vertex(out,matrix,normal,-.5F,-.5F,u0,1,r,g,b,alpha,-1);
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f matrix, Matrix3f normal, float x, float y, float u, float v,
                               int r, int g, int b, float alpha, int nz) {
        out.addVertex(matrix,x,y,0).setColor(r,g,b,(int)(alpha*255)).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT)
                .setNormal(0,0,nz);
    }

    private static void renderBlock(BlockState state, PoseStack pose, MultiBufferSource buffers,
                                    BlockModelResolver resolver) {
        BlockModelRenderState renderState = new BlockModelRenderState();
        resolver.update(renderState, state, BLOCK_DISPLAY_CONTEXT);
        QuadInstance quadInstance = new QuadInstance();
        quadInstance.setColor(0xFFFFFFFF);
        quadInstance.setLightCoords(FULL_BRIGHT);
        quadInstance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        VertexConsumer consumer = buffers.getBuffer(Sheets.translucentBlockSheet());
        for (BlockStateModelPart part : renderState.setupModel(IDENTITY, true)) {
            for (Direction direction : Direction.values()) {
                for (BakedQuad quad : part.getQuads(direction)) consumer.putBakedQuad(pose.last(), quad, quadInstance);
            }
            for (BakedQuad quad : part.getQuads(null)) consumer.putBakedQuad(pose.last(), quad, quadInstance);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!BuildEditConfig.collapseCameraShake() || shake < .01F) return;
        event.setYaw(event.getYaw() + (float)Math.sin(ticks * 2.47D) * shake * .55F);
        event.setPitch(event.getPitch() + (float)Math.cos(ticks * 2.13D) * shake * .32F);
    }

    @SubscribeEvent public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    private static void clear() { DEBRIS.clear(); DUST.clear(); PENDING.clear(); JOBS.clear(); shake = 0; }
    private static int materialColor(BlockState state) {
        Minecraft mc = Minecraft.getInstance();
        return neutralDustColor(mc.level == null ? 0x9C8B74 : state.getMapColor(mc.level, BlockPos.ZERO).col);
    }

    /** Dust keeps material brightness, but vegetation/water map colours must never dye a whole plume. */
    private static int neutralDustColor(int color) {
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        int brightest = Math.max(red, Math.max(green, blue));
        int darkest = Math.min(red, Math.min(green, blue));
        boolean unnaturalDustHue = green > red * 1.12F && green > blue * 1.12F
                || blue > red * 1.18F && blue > green * 1.08F;
        float saturation = brightest == 0 ? 0F : (brightest - darkest) / (float) brightest;
        int luminance = Mth.clamp((red * 30 + green * 59 + blue * 11) / 100, 68, 196);
        if (unnaturalDustHue || saturation > .52F) {
            return (Mth.clamp(luminance + 14, 0, 255) << 16)
                    | (Mth.clamp(luminance + 8, 0, 255) << 8)
                    | Mth.clamp(luminance, 0, 255);
        }
        // Retain a restrained hint of brick/sand colour while suppressing neon saturation.
        red = (red + luminance * 3) / 4;
        green = (green + luminance * 3) / 4;
        blue = (blue + luminance * 3) / 4;
        return red << 16 | green << 8 | blue;
    }

    private enum DebrisKind { LARGE, MEDIUM, SPLINTER }
    private enum DustKind {
        CORE(ClientCollapseEffects.CORE,.94F), BILLOW(ClientCollapseEffects.BILLOW,.82F),
        COLUMN(ClientCollapseEffects.COLUMN,.86F), WAVE(ClientCollapseEffects.WAVE,.74F),
        WISP(ClientCollapseEffects.BILLOW,.52F);
        final Identifier texture; final float alpha;
        DustKind(Identifier texture,float alpha){this.texture=texture;this.alpha=alpha;}
    }
    private record VisualBlock(double x,double y,double z,BlockState state) {
        double distanceSquared(VisualBlock other){double dx=x-other.x,dy=y-other.y,dz=z-other.z;return dx*dx+dy*dy+dz*dz;}
    }
    private record Composite(Vec3 pos,List<VisualBlock> blocks) {}
    private static final class JobState { int tick=Integer.MIN_VALUE,seen,lastPlume=Integer.MIN_VALUE,large,medium,small; }

    private static final class Debris {
        Vec3 pos,velocity; final List<VisualBlock> blocks; final DebrisKind kind; final float mass,scale;
        final double lowest; float rx,ry,rz,sx,sy,sz; int age,delay,bounces,restTicks; boolean resting,impacted;
        Debris(Vec3 pos,List<VisualBlock> blocks,DebrisKind kind,float ix,float iz,float scale){
            this.pos=pos;this.blocks=List.copyOf(blocks);this.kind=kind;this.scale=scale;mass=Math.max(1,blocks.size())*scale*scale;
            lowest=blocks.stream().mapToDouble(block->block.y).min().orElse(0D)*scale;
            double lateral=kind==DebrisKind.LARGE?.24D+RANDOM.nextDouble()*.22D:kind==DebrisKind.MEDIUM?.38D+RANDOM.nextDouble()*.34D:.58D+RANDOM.nextDouble()*.72D;
            double spread=kind==DebrisKind.LARGE?.12D:kind==DebrisKind.MEDIUM?.28D:.62D;
            double up=kind==DebrisKind.LARGE?.1D+RANDOM.nextDouble()*.13D:kind==DebrisKind.MEDIUM?.18D+RANDOM.nextDouble()*.24D:.28D+RANDOM.nextDouble()*.42D;
            velocity=new Vec3(ix*lateral+(RANDOM.nextDouble()-.5D)*spread,up,iz*lateral+(RANDOM.nextDouble()-.5D)*spread);
            float spin=kind==DebrisKind.LARGE?1.3F:kind==DebrisKind.MEDIUM?3.8F:9.5F;
            sx=(RANDOM.nextFloat()-.5F)*spin;sy=(RANDOM.nextFloat()-.5F)*spin;sz=(RANDOM.nextFloat()-.5F)*spin;
            delay=kind==DebrisKind.LARGE?6+RANDOM.nextInt(10):kind==DebrisKind.MEDIUM?3+RANDOM.nextInt(7):1+RANDOM.nextInt(4);
        }
        boolean tick(){
            age++; if(age<delay){rx+=sx*.16F;rz+=sz*.16F;return true;}
            if(!resting){
                double gravity=kind==DebrisKind.LARGE?.04D:kind==DebrisKind.MEDIUM?.047D:.055D;
                double drag=kind==DebrisKind.LARGE?.994D:kind==DebrisKind.MEDIUM?.987D:.976D;
                velocity=velocity.add(0,-gravity,0).scale(drag);pos=pos.add(velocity);rx+=sx;ry+=sy;rz+=sz;
                Minecraft mc=Minecraft.getInstance(); double bottom=pos.y+lowest-.16D; BlockPos below=BlockPos.containing(pos.x,bottom,pos.z);
                if(mc.level!=null&&velocity.y<0&&!mc.level.getBlockState(below).getCollisionShape(mc.level,below).isEmpty()){
                    pos=new Vec3(pos.x,below.getY()+1.02D-lowest,pos.z);if(!impacted){impacted=true;impact(this);}
                    int maxBounce=kind==DebrisKind.LARGE?2:kind==DebrisKind.MEDIUM?3:1;
                    if(bounces++<maxBounce&&Math.abs(velocity.y)>.1D){double bounce=kind==DebrisKind.LARGE?.24D:kind==DebrisKind.MEDIUM?.32D:.2D;
                        velocity=new Vec3(velocity.x*.62D,-velocity.y*bounce,velocity.z*.62D);sx*=.65F;sy*=.65F;sz*=.65F;
                    }else{velocity=Vec3.ZERO;resting=true;}
                }
                if(mc.level!=null&&pos.y<mc.level.getMinY()-32)return false;
            }else restTicks++;
            return age<maxAge()&&restTicks<(kind==DebrisKind.LARGE?150:90);
        }
        int maxAge(){return kind==DebrisKind.LARGE?520:kind==DebrisKind.MEDIUM?360:190;}
    }

    private static final class Dust {
        Vec3 pos,velocity; final int color,life; final DustKind kind; final float size,roll; float rotation; int age;
        Dust(Vec3 pos,Vec3 velocity,int color,DustKind kind,float size,int life){this.pos=pos;this.velocity=velocity;this.color=neutralDustColor(color);
            this.kind=kind;this.size=size;this.life=life;rotation=RANDOM.nextFloat()*360F;roll=(RANDOM.nextFloat()-.5F)*(kind==DustKind.WAVE?.7F:1.5F);}
        boolean tick(){age++;rotation+=roll;pos=pos.add(velocity);double drag=kind==DustKind.WAVE?.982D:.991D;
            double lift=switch(kind){case CORE->.0015D;case BILLOW,WISP->.0035D;case COLUMN->.0055D;case WAVE->.0004D;};
            velocity=new Vec3(velocity.x*drag,velocity.y*.982D+lift,velocity.z*drag);return age<life;}
    }
}
