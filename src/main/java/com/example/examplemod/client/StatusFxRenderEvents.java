package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

// 남에게도 보이는 상태 연출 (서버 StatusSync → ClientEntityStatus)
//  - 스턴: 온몸을 기어다니는 전기 줄기 (0.1초마다 모양이 바뀜) + 가끔 전기 불꽃
//  - 해킹(해커 궁에 당함): 몸이 청록·자홍으로 갈라진 잔상(RGB 어긋남) + 몸 주변에 깨진 픽셀 조각·가로 노이즈 띠
//    — 당한 사람 화면에 나오는 글리치와 같은 색
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class StatusFxRenderEvents {

    // ===== 스턴 전기 + 해킹 픽셀 조각 (엔티티·파티클 다 그린 뒤) =====
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        List<LivingEntity> stunned = new ArrayList<>(), hacked = new ArrayList<>();
        for (int id : ClientEntityStatus.ids()) {
            if (!(mc.level.getEntity(id) instanceof LivingEntity e) || !e.isAlive() || e.isInvisible()) {
                continue;
            }
            if (e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
                continue;   // 본인 1인칭에선 안 그림 (시야 가림)
            }
            if (ClientEntityStatus.isStunned(e)) {
                stunned.add(e);
            }
            if (ClientEntityStatus.isHacked(e)) {
                hacked.add(e);
            }
        }
        if (stunned.isEmpty() && hacked.isEmpty()) {
            return;
        }
        float pt = event.getPartialTick();
        FxDraw.begin(event.getPoseStack(), event.getCamera().getPosition());
        var buffer = mc.renderBuffers().bufferSource();
        int clock = ClientSkillFx.now();

        if (!stunned.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_GLOW);
            for (LivingEntity e : stunned) {
                drawArcs(vc, e, pt, clock);
            }
            buffer.endBatch(ModRenderTypes.FX_GLOW);
        }
        if (!hacked.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_TINT);
            for (LivingEntity e : hacked) {
                drawGlitchBlocks(vc, e, pt, clock, event.getCamera());
            }
            buffer.endBatch(ModRenderTypes.FX_TINT);
        }
    }

    // 몸 표면의 점 (상자 겉면 중 무작위)
    private static Vec3 surfacePoint(Random rng, Vec3 base, double w, double h) {
        double hw = w / 2 + 0.04;
        double x = (rng.nextDouble() - 0.5) * 2 * hw, y = rng.nextDouble() * h, z = (rng.nextDouble() - 0.5) * 2 * hw;
        switch (rng.nextInt(4)) {
            case 0 -> x = hw;
            case 1 -> x = -hw;
            case 2 -> z = hw;
            default -> z = -hw;
        }
        return base.add(x, y, z);
    }

    private static void drawArcs(VertexConsumer vc, LivingEntity e, float pt, int clock) {
        Vec3 base = e.getPosition(pt);
        double w = e.getBbWidth(), h = e.getBbHeight();
        Random rng = new Random(e.getId() * 7919L + (clock / 2) * 104729L);   // 0.1초마다 새 모양
        int arcs = 4;
        for (int a = 0; a < arcs; a++) {
            Vec3 from = surfacePoint(rng, base, w, h);
            Vec3 to = surfacePoint(rng, base, w, h);
            if (from.distanceTo(to) > 1.1) {
                to = from.add(to.subtract(from).normalize().scale(0.6 + rng.nextDouble() * 0.5));
            }
            int segs = 6;
            Vec3 prev = from;
            for (int i = 1; i <= segs; i++) {
                Vec3 p = from.add(to.subtract(from).scale((double) i / segs));
                if (i < segs) {
                    p = p.add((rng.nextDouble() - 0.5) * 0.16, (rng.nextDouble() - 0.5) * 0.16, (rng.nextDouble() - 0.5) * 0.16);
                }
                FxDraw.ribbon(vc, prev, p, 0.09, 0.30F, 0.70F, 1.0F, 0.38F);   // 바깥 번짐
                FxDraw.ribbon(vc, prev, p, 0.028, 0.85F, 0.95F, 1.0F, 0.95F);  // 하얀 심
                prev = p;
            }
        }
    }

    // 깨진 픽셀 조각: 0.1초마다 위치·색이 바뀌는 작은 사각형 + 가끔 몸을 가로지르는 노이즈 띠
    private static void drawGlitchBlocks(VertexConsumer vc, LivingEntity e, float pt, int clock, Camera camera) {
        Vec3 base = e.getPosition(pt);
        double w = e.getBbWidth(), h = e.getBbHeight();
        Random rng = new Random(e.getId() * 31L + (clock / 2) * 7349L);
        Vector3f l = camera.getLeftVector(), u = camera.getUpVector();
        Vec3 left = new Vec3(l.x(), l.y(), l.z()), up = new Vec3(u.x(), u.y(), u.z());
        float[][] colors = {{0F, 1F, 1F}, {1F, 0F, 1F}, {0.25F, 1F, 0.45F}, {1F, 1F, 1F}};
        int count = 5 + rng.nextInt(4);
        for (int i = 0; i < count; i++) {
            Vec3 c = base.add((rng.nextDouble() - 0.5) * (w + 0.5), rng.nextDouble() * (h + 0.1), (rng.nextDouble() - 0.5) * (w + 0.5));
            double bw = 0.04 + rng.nextDouble() * 0.2, bh = 0.02 + rng.nextDouble() * 0.06;
            float[] col = colors[rng.nextInt(colors.length)];
            Vec3 lw = left.scale(bw / 2), uh = up.scale(bh / 2);
            FxDraw.quad(vc, c.add(lw).subtract(uh), c.subtract(lw).subtract(uh), c.subtract(lw).add(uh), c.add(lw).add(uh),
                    col[0], col[1], col[2], 0.85F);
        }
        if (rng.nextFloat() < 0.35F) {   // 가로 노이즈 띠
            double y = rng.nextDouble() * h;
            Vec3 c = base.add(0, y, 0);
            double bw = w + 0.6, bh = 0.03 + rng.nextDouble() * 0.05;
            Vec3 lw = left.scale(bw / 2), uh = up.scale(bh / 2);
            float[] col = colors[rng.nextInt(2)];
            FxDraw.quad(vc, c.add(lw).subtract(uh), c.subtract(lw).subtract(uh), c.subtract(lw).add(uh), c.add(lw).add(uh),
                    col[0], col[1], col[2], 0.55F);
        }
    }

    // ===== 해킹: 청록·자홍으로 갈라진 몸 잔상 =====
    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        if (GhostRender.isRendering()) {
            return;
        }
        AbstractClientPlayer player = (AbstractClientPlayer) event.getEntity();
        if (!ClientEntityStatus.isHacked(player) || player.isInvisible()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        int clock = ClientSkillFx.now();
        Random rng = new Random(player.getId() * 131L + (clock / 2) * 524287L);
        double shift = 0.035 + rng.nextDouble() * 0.06;
        if (rng.nextFloat() < 0.25F) {
            shift += 0.12;   // 가끔 크게 튐
        }
        double jitterY = rng.nextFloat() < 0.2F ? (rng.nextDouble() - 0.5) * 0.12 : 0;
        Vector3f l = mc.gameRenderer.getMainCamera().getLeftVector();
        Vec3 left = new Vec3(l.x(), l.y(), l.z());
        float pt = event.getPartialTick();
        var renderer = event.getRenderer();
        GhostRender.render(player, renderer, pt, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(),
                0.1F, 1F, 1F, 0.42F, left.x * shift, jitterY, left.z * shift);          // 청록 (왼쪽)
        GhostRender.render(player, renderer, pt, event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(),
                1F, 0.1F, 1F, 0.42F, -left.x * shift, -jitterY, -left.z * shift);       // 자홍 (오른쪽)
    }

    // ===== 스턴 전기 불꽃 (가끔) =====
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused() || !ClientEntityStatus.anyWith(com.example.examplemod.combat.StatusSync.STUNNED)) {
            return;
        }
        if (ClientSkillFx.now() % 3 != 0) {
            return;
        }
        for (int id : ClientEntityStatus.ids()) {
            Entity entity = mc.level.getEntity(id);
            if (!(entity instanceof LivingEntity e) || !ClientEntityStatus.isStunned(e) || e.isInvisible()) {
                continue;
            }
            double hw = e.getBbWidth() / 2;
            mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    e.getX() + (mc.level.random.nextDouble() - 0.5) * 2 * hw,
                    e.getY() + mc.level.random.nextDouble() * e.getBbHeight(),
                    e.getZ() + (mc.level.random.nextDouble() - 0.5) * 2 * hw,
                    (mc.level.random.nextDouble() - 0.5) * 0.3, 0.05, (mc.level.random.nextDouble() - 0.5) * 0.3);
        }
    }
}
