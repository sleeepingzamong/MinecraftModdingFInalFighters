package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.entity.SkillProjectileEntity;
import com.example.examplemod.network.FxS2CPacket;
import com.example.examplemod.registry.ModItems;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 연출 3차 (2026-11-15) — 움직임을 따라가는 궤적
//  - 도적 X 돌진: 지나간 자리에 검보라 그림자 잔상 4개 + 바닥에 낮게 깔리는 연기
//  - 사이보그 Z 부스터: 등 뒤 끊김 없는 청록 불꽃 꼬리 (예전 서버 파티클 6번은 점선처럼 보였음)
//  - 리볼버: 총구 섬광 + 금빛 탄 궤적 선
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientMotionTrails {

    private static final RandomSource RNG = RandomSource.create();
    private static ClientLevel lastLevel;

    private record Snap(Vec3 pos, int tick) {
    }

    // ----- 도적 돌진 잔상 -----
    private static final class DashTrail {
        final int start;
        int endedAt = -1, lastSample = -99;
        final ArrayDeque<Snap> snaps = new ArrayDeque<>();

        DashTrail(int start) {
            this.start = start;
        }
    }

    private static final Map<Integer, DashTrail> DASH = new HashMap<>();
    private static final int GHOST_LIFE = 8, GHOST_EVERY = 2;   // 잔상 0.4초 유지, 0.1초마다 하나 → 3~4개
    private static final DustParticleOptions SHADOW_DUST = new DustParticleOptions(new Vector3f(0.22F, 0.10F, 0.30F), 1.6F);

    // ----- 부스터 꼬리 -----
    private static final class Booster {
        final Vec3 dir;
        final int start;
        int endedAt = -1;
        final ArrayDeque<Snap> pts = new ArrayDeque<>();

        Booster(Vec3 dir, int start) {
            this.dir = dir;
            this.start = start;
        }
    }

    private static final Map<Integer, Booster> BOOSTERS = new HashMap<>();
    private static final int TAIL_FADE = 6, TAIL_POINTS = 6;

    // ----- 총알 궤적 -----
    private static final class Tracer {
        Vec3 origin, last, prev;
        int diedAt = -1;
    }

    private static final Map<Integer, Tracer> TRACERS = new HashMap<>();
    private static final int TRACER_FADE = 3;
    private static final double TRACER_MAX = 6.0;

    // ----- 총구 섬광 -----
    private record MuzzleFlash(int entityId, int start) {
    }

    private static final List<MuzzleFlash> MUZZLE = new ArrayList<>();

    private static int now() {
        return ClientSkillFx.now();
    }

    // ===== 패킷 =====
    public static void handle(FxS2CPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        if (p.type == FxS2CPacket.DOJUK_DASH) {
            if (p.seed == 1) {
                DASH.put(p.entityId, new DashTrail(now()));
            } else {
                DashTrail t = DASH.get(p.entityId);
                if (t != null && t.endedAt < 0) {
                    t.endedAt = now();
                }
            }
        } else if (p.type == FxS2CPacket.BOOSTER) {
            Vec3 dir = new Vec3(p.a, 0, p.c);
            dir = dir.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : dir.normalize();
            if (p.seed == 1) {
                BOOSTERS.put(p.entityId, new Booster(dir, now()));
            } else {
                Booster b = BOOSTERS.get(p.entityId);
                if (b != null && b.endedAt < 0) {
                    b.endedAt = now();
                }
                ClientImpactFx.boosterEnd(mc, new Vec3(p.x, p.y, p.z), dir, p.seed);
            }
        }
    }

    // 리볼버 발사 (PlayerAnimations가 gun_shot 모션 받을 때 부름) → 총구 섬광 + 앞으로 튀는 불티
    public static void onGunShot(AbstractClientPlayer shooter) {
        MUZZLE.add(new MuzzleFlash(shooter.getId(), now()));
        Vec3 m = muzzlePos(shooter, 1F);
        Vec3 fwd = bodyForward(shooter, 1F);
        for (int i = 0; i < 4; i++) {
            Vec3 v = fwd.scale(0.2 + RNG.nextDouble() * 0.15).add((RNG.nextDouble() - 0.5) * 0.08,
                    (RNG.nextDouble() - 0.5) * 0.08, (RNG.nextDouble() - 0.5) * 0.08);
            ClientSkillFx.spark(m.x, m.y, m.z, v.x, v.y, v.z, 1.0F, 0.75F, 0.3F, 4);
        }
    }

    // 총구 위치: 사격 자세(오른팔을 몸 앞으로 수평으로 뻗음) 기준 — 오른 어깨에서 몸 정면으로 0.95칸
    static Vec3 muzzlePos(Entity e, float pt) {
        double yawRad = Math.toRadians(e.getViewYRot(pt));
        Vec3 right = new Vec3(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        Vec3 base = e.getPosition(pt).add(0, e.getEyeHeight() - 0.33, 0);
        return base.add(right.scale(0.36)).add(bodyForward(e, pt).scale(0.95));
    }

    private static Vec3 bodyForward(Entity e, float pt) {
        double yawRad = Math.toRadians(e.getViewYRot(pt));
        return new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));
    }

    // ===== 시계 =====
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            clearAll();
        }
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        int t = now();

        // 도적: 돌진 중이면 0.1초마다 잔상 자리 기록 + 발밑 연기
        Iterator<Map.Entry<Integer, DashTrail>> di = DASH.entrySet().iterator();
        while (di.hasNext()) {
            Map.Entry<Integer, DashTrail> e = di.next();
            DashTrail trail = e.getValue();
            Entity ent = mc.level.getEntity(e.getKey());
            if (ent == null || t - trail.start > 220) {   // 안전장치 (돌진 최대 10초)
                di.remove();
                continue;
            }
            if (trail.endedAt < 0 && !ent.isInvisible()) {
                if (t - trail.lastSample >= GHOST_EVERY) {
                    Snap last = trail.snaps.peekLast();
                    if (last == null || last.pos().distanceToSqr(ent.position()) > 0.25) {
                        trail.snaps.addLast(new Snap(ent.position(), t));
                        trail.lastSample = t;
                    }
                }
                for (int i = 0; i < 2; i++) {
                    double ox = (RNG.nextDouble() - 0.5) * 0.5, oz = (RNG.nextDouble() - 0.5) * 0.5;
                    mc.level.addParticle(ParticleTypes.SMOKE, ent.getX() + ox, ent.getY() + 0.1, ent.getZ() + oz, 0, 0.005, 0);
                    mc.level.addParticle(SHADOW_DUST, ent.getX() - ox, ent.getY() + 0.15, ent.getZ() - oz, 0, 0, 0);
                }
            }
            while (!trail.snaps.isEmpty() && t - trail.snaps.peekFirst().tick() > GHOST_LIFE) {
                trail.snaps.pollFirst();
            }
            if (trail.endedAt >= 0 && trail.snaps.isEmpty()) {
                di.remove();
            }
        }

        // 부스터: 꼬리 점 기록 + 분사 불티, 끝나면 꼬리가 뒤에서부터 짧아짐
        Iterator<Map.Entry<Integer, Booster>> bi = BOOSTERS.entrySet().iterator();
        while (bi.hasNext()) {
            Map.Entry<Integer, Booster> e = bi.next();
            Booster b = e.getValue();
            Entity ent = mc.level.getEntity(e.getKey());
            if (ent == null || (b.endedAt < 0 && t - b.start > 20)) {
                b.endedAt = b.endedAt < 0 ? t : b.endedAt;   // 안전장치: 끝 신호를 놓쳐도 1초 뒤엔 끔
            }
            if (b.endedAt < 0 && ent != null) {
                Vec3 nozzle = nozzle(ent, b.dir, 1F);
                b.pts.addLast(new Snap(nozzle, t));
                while (b.pts.size() > TAIL_POINTS) {
                    b.pts.pollFirst();
                }
                for (int i = 0; i < 2; i++) {
                    Vec3 v = b.dir.scale(-0.18 - RNG.nextDouble() * 0.1).add((RNG.nextDouble() - 0.5) * 0.08,
                            (RNG.nextDouble() - 0.5) * 0.08, (RNG.nextDouble() - 0.5) * 0.08);
                    ClientSkillFx.spark(nozzle.x, nozzle.y, nozzle.z, v.x, v.y, v.z, 0.35F, 0.9F, 1.0F, 5);
                }
            } else if (!b.pts.isEmpty()) {
                b.pts.pollFirst();
            }
            if (b.endedAt >= 0 && (b.pts.isEmpty() || t - b.endedAt > TAIL_FADE)) {
                bi.remove();
            }
        }

        // 총알: 날아가는 총알마다 위치 기록, 사라지면 0.15초 동안 남았다 흐려짐
        Set<Integer> seen = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof SkillProjectileEntity bullet) || !bullet.getItem().is(ModItems.BULLET.get())) {
                continue;
            }
            seen.add(bullet.getId());
            Tracer tr = TRACERS.get(bullet.getId());
            if (tr == null) {
                tr = new Tracer();
                Entity owner = bullet.getOwner();
                tr.origin = owner != null && owner.distanceToSqr(bullet) < 16 ? muzzlePos(owner, 1F) : bullet.position();
                tr.last = tr.prev = bullet.position();
                TRACERS.put(bullet.getId(), tr);
            }
            tr.prev = tr.last;
            tr.last = bullet.position();
        }
        for (Map.Entry<Integer, Tracer> e : TRACERS.entrySet()) {
            if (e.getValue().diedAt < 0 && !seen.contains(e.getKey())) {
                e.getValue().diedAt = t;
            }
        }
        TRACERS.values().removeIf(tr -> tr.diedAt >= 0 && t - tr.diedAt > TRACER_FADE);
        MUZZLE.removeIf(m -> t - m.start() > 2);
    }

    // 부스터 분사구: 등 한가운데(가슴 높이)에서 돌진 반대쪽으로 조금
    private static Vec3 nozzle(Entity e, Vec3 dir, float pt) {
        return e.getPosition(pt).add(0, 1.05, 0).subtract(dir.scale(0.32));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
        lastLevel = null;
    }

    private static void clearAll() {
        DASH.clear();
        BOOSTERS.clear();
        TRACERS.clear();
        MUZZLE.clear();
    }

    // ===== 도적 잔상: 그 플레이어를 그린 직후 지난 자리마다 검보라 유령 몸을 덧그림 =====
    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        if (GhostRender.isRendering() || DASH.isEmpty()) {
            return;
        }
        AbstractClientPlayer player = (AbstractClientPlayer) event.getEntity();
        DashTrail trail = DASH.get(player.getId());
        if (trail == null || trail.snaps.isEmpty() || player.isInvisible()) {
            return;
        }
        float pt = event.getPartialTick();
        Vec3 here = player.getPosition(pt);
        int t = now();
        for (Snap s : trail.snaps) {
            float age = t - s.tick() + pt;
            float k = Mth.clamp(age / GHOST_LIFE, 0F, 1F);
            float alpha = 0.45F * (float) Math.pow(1F - k, 1.2);
            Vec3 off = s.pos().subtract(here);
            if (alpha < 0.02F || off.lengthSqr() < 0.36) {
                continue;   // 너무 흐리거나 몸과 겹치면 생략
            }
            GhostRender.render(player, event.getRenderer(), pt, event.getPoseStack(), event.getMultiBufferSource(),
                    event.getPackedLight(), 0.30F, 0.16F, 0.45F, alpha, off.x, off.y, off.z);
        }
    }

    // ===== 부스터 꼬리·총알 궤적·총구 섬광 =====
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
                || (BOOSTERS.isEmpty() && TRACERS.isEmpty() && MUZZLE.isEmpty())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        FxDraw.begin(event.getPoseStack(), event.getCamera().getPosition());
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_GLOW);
        int t = now();

        for (Map.Entry<Integer, Booster> e : BOOSTERS.entrySet()) {
            Booster b = e.getValue();
            Entity ent = mc.level.getEntity(e.getKey());
            if (ent != null && ent == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
                continue;   // 본인 1인칭: 등 뒤라 안 보임
            }
            List<Vec3> pts = new ArrayList<>();
            if (b.endedAt < 0 && ent != null) {
                pts.add(nozzle(ent, b.dir, pt));   // 머리 = 지금 분사구
            }
            Iterator<Snap> it = b.pts.descendingIterator();
            while (it.hasNext()) {
                pts.add(it.next().pos());
            }
            if (pts.size() < 2) {
                continue;
            }
            float fade = b.endedAt < 0 ? 1F : 1F - Mth.clamp((t - b.endedAt + pt) / TAIL_FADE, 0F, 1F);
            int n = pts.size() - 1;
            for (int i = 0; i < n; i++) {
                float k0 = (float) i / n, k1 = (float) (i + 1) / n;   // 0 = 분사구, 1 = 꼬리 끝
                Vec3 p0 = pts.get(i), p1 = pts.get(i + 1);
                FxDraw.ribbon(vc, p0, p1, 0.55 * (1 - k0) + 0.06, 0.55 * (1 - k1) + 0.06,
                        0.2F, 0.85F, 1.0F, 0.8F * (1 - k0) * fade, 0.8F * (1 - k1) * fade);          // 청록 불꽃
                FxDraw.ribbon(vc, p0, p1, 0.18 * (1 - k0) + 0.02, 0.18 * (1 - k1) + 0.02,
                        0.85F, 1.0F, 1.0F, 0.95F * (1 - k0) * fade, 0.95F * (1 - k1) * fade);        // 하얀 심
            }
            if (b.endedAt < 0 && ent != null) {   // 분사구 번쩍
                Vec3 c = pts.get(0);
                FxDraw.disk(vc, c, FxDraw.camera().subtract(c), 0.32, 16, 0.4F, 0.9F, 1.0F, 0.75F);
            }
        }

        for (Tracer tr : TRACERS.values()) {
            Vec3 head = tr.diedAt < 0 ? tr.prev.lerp(tr.last, pt) : tr.last;
            Vec3 back = head.subtract(tr.origin);
            double len = back.length();
            if (len < 0.05) {
                continue;
            }
            Vec3 tail = head.subtract(back.scale(Math.min(TRACER_MAX, len) / len));
            float fade = tr.diedAt < 0 ? 1F : 1F - Mth.clamp((t - tr.diedAt + pt) / TRACER_FADE, 0F, 1F);
            FxDraw.ribbon(vc, tail, head, 0.03, 0.14, 1.0F, 0.75F, 0.3F, 0F, 0.35F * fade);   // 번짐
            FxDraw.ribbon(vc, tail, head, 0.012, 0.045, 1.0F, 0.92F, 0.6F, 0F, 0.95F * fade); // 금빛 심
        }

        for (MuzzleFlash m : MUZZLE) {
            if (!(mc.level.getEntity(m.entityId()) instanceof AbstractClientPlayer p)) {
                continue;
            }
            float k = Mth.clamp((t - m.start() + pt) / 2F, 0F, 1F);
            Vec3 c = muzzlePos(p, pt);
            Vec3 toCam = FxDraw.camera().subtract(c);
            FxDraw.disk(vc, c, toCam, 0.34 * (1 - 0.4 * k), 16, 1.0F, 0.62F, 0.18F, 0.9F * (1 - k));
            FxDraw.disk(vc, c, toCam, 0.14, 12, 1.0F, 0.95F, 0.75F, 1F - k);
            Vec3 fwd = bodyForward(p, pt);
            Vec3[] uv = FxDraw.basis(fwd);
            for (int i = 0; i < 4; i++) {   // 총구 앞으로 갈라지는 불꽃 가시
                double a = Math.PI / 2 * i + Math.PI / 4;
                Vec3 spike = fwd.scale(0.35).add(uv[0].scale(Math.cos(a) * 0.12)).add(uv[1].scale(Math.sin(a) * 0.12));
                FxDraw.ribbon(vc, c, c.add(spike), 0.07, 0.0, 1.0F, 0.8F, 0.35F, 0.9F * (1 - k), 0F);
            }
        }
        buffer.endBatch(ModRenderTypes.FX_GLOW);
    }
}
