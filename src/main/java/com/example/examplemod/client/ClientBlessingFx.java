package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.StatusSync;
import com.example.examplemod.entity.BlessingEntity;
import com.example.examplemod.network.FxS2CPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

// 신전 가호 연출 (2026-11-21, 사용자가 승인한 미리보기 그대로)
// ① 가호: 흰 결정(세로로 긴 팔면체, 천천히 돌며 둥실) + 기울어진 채 엇갈려 도는 금 고리 2개, 따뜻한 흰 빛무리,
//    위로 천장까지 빛기둥, 위에서 내려앉는 빛 가루. 받으면 결정이 사라지고 금 고리만 돎 →
//    다시 맺히기 3초 전부터 빛기둥이 다시 서고 빛 가루가 모여들다가 결정이 톡 커지며 맺힘
// ② 받는 순간: 결정 자리에서 번쩍 + 빛 줄기가 받은 사람 가슴으로 휘어 날아가 흡수 (God이면 금빛)
// ③ 보호막 중: 몸을 감싼 막 (일반 = 옅은 푸른 흰빛, God = 금빛). 깎일수록 옅어지고 막아낼 때마다 번쩍,
//    머리 위에서 빛 가루가 내려앉음. 투명(도적 궁)이면 안 그림, 본인 1인칭이면 안 그림(하트로 보임)
// ④ 다 깎이면: 막이 유리처럼 깨져 조각이 흩어짐 (서버 BLESSING_BREAK)
// 흰 대리석 앞에서도 보이게: 결정·금 고리는 단단한 색(FX_SOLID), 막·조각은 일반 반투명(FX_TINT)으로 테두리를 진하게,
// 빛은 더하기 혼합(FX_GLOW) — 어두운 곳에선 빛나고, 밝은 곳에선 금 고리와 테두리가 대비를 줌
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientBlessingFx {

    private record Col(float r, float g, float b) {
    }

    private static final Col LIGHT = new Col(1.00F, 0.97F, 0.88F);         // 결정 빛·빛기둥·일반 흡수 줄기 (따뜻한 흰빛)
    private static final Col METAL = new Col(0.93F, 0.74F, 0.27F);         // 금 고리
    private static final Col SHIELD = new Col(0.70F, 0.83F, 0.97F);        // 일반 막 (옅은 푸른 흰빛 — 흰 대리석 앞에서도 테두리가 보이게)
    private static final Col SHIELD_GLOW = new Col(0.85F, 0.93F, 1.00F);
    private static final Col GOD = new Col(0.95F, 0.68F, 0.20F);           // God 막 (금빛)
    private static final Col GOD_GLOW = new Col(1.00F, 0.82F, 0.38F);
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 LIGHT_DIR = new Vec3(-0.4, 0.8, -0.45).normalize();   // 결정 면 밝기용 고정 빛 방향

    private static final int FORM_TICKS = 60;      // 다시 맺히기 3초 전부터 빛이 모여듦
    private static final int GROW_TICKS = 8;       // 맺힌 뒤 결정이 커지는 시간
    private static final int STREAM_TRAVEL = 8;    // 빛 줄기가 가슴에 닿기까지
    private static final int STREAM_LIFE = 16;
    private static final double VIEW_DIST_SQR = 160 * 160;
    // 화면 밖 가호를 건너뛸 때 쓰는 상자 (가호 발밑 기준) — 가호 하나가 그리는 것 전부를 넉넉히 덮어야 함:
    //  가로 3칸: 다시 맺힐 때 모여드는 빛 가루가 결정에서 최대 2.1칸 / 아래 1칸: 맺히는 순간 번쩍(반지름 1.5칸)이
    //  발밑보다 0.5칸쯤 아래까지 / 위 27칸: 빛기둥 끝(결정 위 최대 24.5칸). 연출 크기를 키우면 이 값도 같이 키울 것
    private static final double CULL_SIDE = 3.0, CULL_DOWN = 1.0, CULL_UP = 27.0;

    private record Stream(Vec3 from, int playerId, boolean god, int start) {
    }

    private record Flash(Vec3 pos, Col col, int start, int life, double r0, double r1) {
    }

    private static final class Shard {
        Vec3 prev, pos, vel;
        float angle, spin, size;
        int start, life;
        boolean god;
    }

    private static final class Bubble {
        float alpha, alphaO;      // 나타남/사라짐
        boolean god;
        float lastAbsorb = -1F;
        int hitAt = -100;         // 막아낸 순간 (번쩍)
        int brokenAt = -100;      // 깨진 순간 (잠깐 다시 안 그림)
    }

    private static final List<Stream> STREAMS = new ArrayList<>();
    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final List<Shard> SHARDS = new ArrayList<>();
    private static final Map<Integer, Bubble> BUBBLES = new HashMap<>();    // 플레이어 id → 막 상태
    private static final Map<Integer, Double> BEAM_TOP = new HashMap<>();   // 가호 id → 빛기둥 끝 높이(천장)
    private static final RandomSource RANDOM = RandomSource.create();
    private static ClientLevel lastLevel;

    // ===== 패킷 =====
    public static void handle(FxS2CPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        int now = ClientSkillFx.now();
        boolean god = p.seed == 1;
        if (p.type == FxS2CPacket.BLESSING_TAKE) {
            Vec3 c = new Vec3(p.x, p.y, p.z);
            STREAMS.add(new Stream(c, p.duration, god, now));
            FLASHES.add(new Flash(c, god ? GOD_GLOW : LIGHT, now, 7, 0.45, 1.4));
        } else if (p.type == FxS2CPacket.BLESSING_BREAK) {
            Bubble b = BUBBLES.get(p.entityId);
            if (b != null) {
                b.alpha = 0F;
                b.alphaO = 0F;
                b.brokenAt = now;
            }
            Entity e = mc.level.getEntity(p.entityId);
            if (e != null && !e.isInvisible()) {
                spawnShards(e, god, now);
            }
        }
    }

    // ===== 틱 =====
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
        int now = ClientSkillFx.now();
        STREAMS.removeIf(s -> now - s.start() > STREAM_LIFE);
        FLASHES.removeIf(f -> now - f.start() > f.life());
        Iterator<Shard> it = SHARDS.iterator();
        while (it.hasNext()) {
            Shard s = it.next();
            if (now - s.start > s.life) {
                it.remove();
                continue;
            }
            s.prev = s.pos;
            s.pos = s.pos.add(s.vel);
            s.vel = new Vec3(s.vel.x * 0.9, s.vel.y * 0.9 - 0.02, s.vel.z * 0.9);
            s.angle += s.spin;
        }
        tickBubbles(mc, now);
        tickBlessings(mc, now);
    }

    // 보호막: 상태 비트(StatusSync.BLESS/BLESS_GOD)를 따라 나타남/사라짐, 흡수량이 줄면 번쩍
    private static void tickBubbles(Minecraft mc, int now) {
        for (AbstractClientPlayer pl : mc.level.players()) {
            boolean god = ClientEntityStatus.has(pl, StatusSync.BLESS_GOD);
            boolean has = god || ClientEntityStatus.has(pl, StatusSync.BLESS);
            Bubble b = BUBBLES.get(pl.getId());
            if (b == null) {
                if (!has) {
                    continue;
                }
                b = new Bubble();
                BUBBLES.put(pl.getId(), b);
            }
            if (has) {
                b.god = god;
            }
            float absorb = pl.getAbsorptionAmount();
            if (has && b.lastAbsorb >= 0F && absorb < b.lastAbsorb - 0.01F) {
                b.hitAt = now;
            }
            b.lastAbsorb = absorb;
            boolean show = has && now - b.brokenAt > 10;
            b.alphaO = b.alpha;
            b.alpha = Mth.clamp(b.alpha + (show ? 0.15F : -0.12F), 0F, 1F);
        }
        BUBBLES.entrySet().removeIf(e -> {
            Entity en = mc.level.getEntity(e.getKey());
            return en == null || (e.getValue().alpha <= 0F
                    && !ClientEntityStatus.has(en, StatusSync.BLESS) && !ClientEntityStatus.has(en, StatusSync.BLESS_GOD));
        });
    }

    // 가호: 천장 높이 갱신(1초마다), 맺혀 있으면 가끔 맑은 소리 (근처에서만 들림)
    private static void tickBlessings(Minecraft mc, int now) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof BlessingEntity bl)) {
                continue;
            }
            if (!BEAM_TOP.containsKey(bl.getId()) || (now + bl.getId()) % 20 == 0) {
                BEAM_TOP.put(bl.getId(), ceiling(mc.level, bl));
            }
            if (bl.isReady() && RANDOM.nextInt(70) == 0) {
                Vec3 c = bl.crystalCenter();
                mc.level.playLocalSound(c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL,
                        0.5F, 0.9F + RANDOM.nextFloat() * 0.5F, false);
            }
        }
        BEAM_TOP.keySet().removeIf(id -> !(mc.level.getEntity(id) instanceof BlessingEntity));
    }

    // 빛기둥 끝: 결정 위로 처음 막히는 블록(신전 지붕) — 없으면 24칸
    private static double ceiling(ClientLevel level, BlessingEntity e) {
        Vec3 from = e.crystalCenter().add(0, 0.5, 0);
        Vec3 to = from.add(0, 24, 0);
        HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
        return hit.getType() == HitResult.Type.MISS ? to.y : hit.getLocation().y;
    }

    private static void clearAll() {
        STREAMS.clear();
        FLASHES.clear();
        SHARDS.clear();
        BUBBLES.clear();
        BEAM_TOP.clear();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
        lastLevel = null;
    }

    // ===== 그리기 =====
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float pt = event.getPartialTick();
        // 화면 밖 가호는 그리지 않음 (2026-12-13 최적화) — 가호 하나에 금 고리·빛무리·빛기둥·빛 가루까지 정점 1,500여 개를
        // 매 프레임 계산하는데, 안 보일 땐 건너뜀 (어차피 화면 밖이라 결과는 같음).
        // 받는 순간의 빛 줄기·번쩍, 보호막, 깨진 조각은 아래에서 따로 그리므로 가호가 화면 밖이어도 그대로 나옴
        Frustum frustum = null;   // 가호가 있을 때만 만듦
        List<BlessingEntity> blessings = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof BlessingEntity bl && bl.position().distanceToSqr(cam) < VIEW_DIST_SQR) {
                if (frustum == null) {
                    frustum = FxDraw.viewFrustum(event);
                }
                if (frustum.isVisible(cullBox(bl, pt))) {
                    blessings.add(bl);
                }
            }
        }
        if (blessings.isEmpty() && STREAMS.isEmpty() && FLASHES.isEmpty() && SHARDS.isEmpty() && BUBBLES.isEmpty()) {
            return;
        }
        int now = ClientSkillFx.now();
        float t = now + pt;
        long gameTime = mc.level.getGameTime();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        FxDraw.begin(ps, cam);

        // 1) 단단한 것: 결정·금 고리 (깊이 기록 → 제 몸끼리, 빛과도 제대로 가려짐)
        if (!blessings.isEmpty()) {
            VertexConsumer vc = buffers.getBuffer(ModRenderTypes.FX_SOLID);
            for (BlessingEntity bl : blessings) {
                drawBody(vc, bl, pt, t, gameTime);
            }
            buffers.endBatch(ModRenderTypes.FX_SOLID);
        }
        // 2) 일반 반투명: 보호막 막·테두리, 깨진 조각 (밝은 대리석 앞에서도 보이는 색)
        VertexConsumer tint = buffers.getBuffer(ModRenderTypes.FX_TINT);
        drawBubbles(tint, mc, pt, t, now, false);
        drawShards(tint, pt, now, false);
        buffers.endBatch(ModRenderTypes.FX_TINT);
        // 3) 빛 (더하기): 빛무리·빛기둥·빛 가루·흡수 줄기·번쩍·막 테두리 빛·조각 반짝임
        VertexConsumer glow = buffers.getBuffer(ModRenderTypes.FX_GLOW);
        for (BlessingEntity bl : blessings) {
            drawLight(glow, bl, pt, t, gameTime);
        }
        drawStreams(glow, mc, pt, now);
        drawFlashes(glow, pt, now);
        drawBubbles(glow, mc, pt, t, now, true);
        drawShards(glow, pt, now, true);
        buffers.endBatch(ModRenderTypes.FX_GLOW);
    }

    // 가호 하나가 그리는 것 전부(결정·금 고리·빛무리·빛기둥·빛 가루)를 덮는 상자 — 이게 화면에 안 걸리면 안 그림
    private static AABB cullBox(BlessingEntity bl, float pt) {
        Vec3 p = bl.getPosition(pt);
        // 빛기둥 끝은 평소 위 27칸 안. 기억해 둔 천장 높이가 그보다 높으면(가호를 옮긴 직후 1초 등) 그 높이까지 덮음
        double top = Math.max(p.y + CULL_UP, BEAM_TOP.getOrDefault(bl.getId(), p.y) + 1.0);
        return new AABB(p.x - CULL_SIDE, p.y - CULL_DOWN, p.z - CULL_SIDE, p.x + CULL_SIDE, top, p.z + CULL_SIDE);
    }

    private static Vec3 crystalPos(BlessingEntity bl, float pt, float t) {
        return bl.getPosition(pt).add(0, BlessingEntity.CRYSTAL_Y + 0.07 * Mth.sin(t * 0.07F + bl.getId()), 0);
    }

    // 결정 크기 0~1: 다시 맺힌 뒤 GROW_TICKS 동안 살짝 넘쳤다가 자리 잡음 (맺히기 전 0)
    private static float grow(BlessingEntity bl, long gameTime, float pt) {
        float since = (float) (gameTime - bl.readyAt()) + pt;
        if (since < 0F) {
            return 0F;
        }
        if (since >= GROW_TICKS) {
            return 1F;
        }
        float k = since / GROW_TICKS - 1F;
        return 1F + 2.70158F * k * k * k + 1.70158F * k * k;
    }

    // 다시 맺히기까지 남은 시간 → 0(아직 멂) ~ 1(맺힘)
    private static float form(BlessingEntity bl, long gameTime, float pt) {
        float until = (float) (bl.readyAt() - gameTime) - pt;
        if (until <= 0F) {
            return 1F;
        }
        if (until >= FORM_TICKS) {
            return 0F;
        }
        return 1F - until / FORM_TICKS;
    }

    private static void drawBody(VertexConsumer vc, BlessingEntity bl, float pt, float t, long gameTime) {
        Vec3 c = crystalPos(bl, pt, t);
        // 금 고리 2개: 기울어진 채 축이 천천히 돌아(세차) 자이로처럼 엇갈림 — 결정이 빠져도 남음
        ring(vc, c, ringAxis(t, 0), 0.56, 0.045);
        ring(vc, c, ringAxis(t, 1), 0.47, 0.04);
        float s = grow(bl, gameTime, pt);
        if (s > 0.001F) {
            crystal(vc, c, s, t);
        }
    }

    private static Vec3 ringAxis(float t, int i) {
        double tilt = Math.toRadians(i == 0 ? 28 : 42);
        double phi = Math.toRadians(i == 0 ? t * 1.6 : 90 - t * 1.1);
        return new Vec3(Math.sin(tilt) * Math.cos(phi), Math.cos(tilt), Math.sin(tilt) * Math.sin(phi));
    }

    // 금 고리: 각진 막대 마디를 원으로 이어 붙임 (면마다 밝기가 달라 금속처럼 보임)
    private static void ring(VertexConsumer vc, Vec3 c, Vec3 axis, double radius, double w) {
        Vec3[] uv = FxDraw.basis(axis);
        int segs = 28;
        Vec3 prev = c.add(uv[0].scale(radius));
        for (int i = 1; i <= segs; i++) {
            double a = Math.PI * 2 * i / segs;
            Vec3 p = c.add(uv[0].scale(Math.cos(a) * radius)).add(uv[1].scale(Math.sin(a) * radius));
            Vec3 d = p.subtract(prev);
            double len = d.length();
            Vec3 dir = d.scale(1 / len);
            FxDraw.box(vc, prev.subtract(dir.scale(w * 0.3)), dir, len + w * 0.6, w, METAL.r(), METAL.g(), METAL.b());
            prev = p;
        }
    }

    // 흰 결정: 세로로 긴 팔면체, 천천히 돎
    private static void crystal(VertexConsumer vc, Vec3 c, float s, float t) {
        double hw = 0.26 * s, hh = 0.42 * s;
        double yaw = Math.toRadians(t * 2.2);
        Vec3 top = c.add(0, hh, 0), bottom = c.add(0, -hh, 0);
        Vec3[] mid = new Vec3[4];
        for (int i = 0; i < 4; i++) {
            double a = yaw + Math.PI / 2 * i;
            mid[i] = c.add(Math.cos(a) * hw, 0, Math.sin(a) * hw);
        }
        for (int i = 0; i < 4; i++) {
            Vec3 m0 = mid[i], m1 = mid[(i + 1) % 4];
            facet(vc, c, top, m0, m1, 1.0F);
            facet(vc, c, bottom, m1, m0, 0.9F);
        }
    }

    // 결정 한 면(삼각형) — 고정된 빛 방향과 면 방향으로 밝기를 정해서 돌 때마다 면이 반짝임
    private static void facet(VertexConsumer vc, Vec3 c, Vec3 apex, Vec3 m0, Vec3 m1, float shade) {
        Vec3 n = m0.subtract(apex).cross(m1.subtract(apex));
        Vec3 mid = apex.add(m0).add(m1).scale(1 / 3.0);
        if (n.dot(mid.subtract(c)) < 0) {
            n = n.scale(-1);
        }
        double len = n.length();
        float lit = len < 1.0E-9 ? 0.8F : (float) (0.68 + 0.32 * Math.max(0, n.scale(1 / len).dot(LIGHT_DIR)));
        lit *= shade;
        FxDraw.quad(vc, apex, m0, m1, m1, 0.93F * lit, 0.96F * lit, 1.0F * lit, 1F);
    }

    private static void drawLight(VertexConsumer vc, BlessingEntity bl, float pt, float t, long gameTime) {
        Vec3 c = crystalPos(bl, pt, t);
        float s = grow(bl, gameTime, pt);
        float vis = s > 0F ? 1F : form(bl, gameTime, pt);   // 맺혀 있으면 1, 다시 맺히는 중이면 서서히
        if (vis <= 0.001F) {
            return;
        }
        Vec3 toCam = FxDraw.camera().subtract(c);
        float pulse = 0.85F + 0.15F * Mth.sin(t * 0.12F + bl.getId());
        // 빛무리
        FxDraw.disk(vc, c, toCam, 0.85 * Math.max(s, 0.45F), 28, LIGHT.r(), LIGHT.g(), LIGHT.b(), 0.32F * vis * pulse);
        // 빛기둥: 결정 위 → 천장 (최대 24칸)
        double top = BEAM_TOP.getOrDefault(bl.getId(), c.y + 16);
        if (top > c.y + 0.8) {
            Vec3 p0 = c.add(0, 0.45, 0), p1 = new Vec3(c.x, top, c.z);
            FxDraw.ribbon(vc, p0, p1, 0.5, 0.75, LIGHT.r(), LIGHT.g(), LIGHT.b(), 0.16F * vis, 0F);
            FxDraw.ribbon(vc, p0, p1, 0.14, 0.22, LIGHT.r(), LIGHT.g(), LIGHT.b(), 0.4F * vis, 0F);
        }
        if (s > 0F) {
            fallingMotes(vc, c, t, bl.getId(), s);
            float since = (float) (gameTime - bl.readyAt()) + pt;
            if (since < GROW_TICKS + 4) {   // 맺히는 순간 번쩍
                float k = since / (GROW_TICKS + 4);
                FxDraw.disk(vc, c, toCam, 0.6 + 0.9 * k, 28, LIGHT.r(), LIGHT.g(), LIGHT.b(), 0.9F * (1F - k));
            }
        } else {
            convergingMotes(vc, c, vis, bl.getId());
        }
    }

    // 평소: 결정 위에서 빛 가루가 천천히 빙글 내려앉음
    private static void fallingMotes(VertexConsumer vc, Vec3 c, float t, int seed, float s) {
        for (int i = 0; i < 12; i++) {
            float h1 = hash(seed * 31 + i), h2 = hash(seed * 57 + i * 7 + 1), h3 = hash(seed * 13 + i * 3 + 2);
            float period = 70F + 40F * h1;
            float k = ((t + h2 * period) % period) / period;          // 0 = 위 → 1 = 아래
            double ang = h3 * Math.PI * 2 + k * 1.2;
            double rad = 0.25 + 0.5 * h1;
            Vec3 p = c.add(Math.cos(ang) * rad, 1.9 - 2.5 * k, Math.sin(ang) * rad);
            mote(vc, p, 0.035, LIGHT, Mth.sin(k * Mth.PI) * 0.85F * s);
        }
    }

    // 다시 맺히는 중: 사방에서 빛 가루가 결정 자리로 모여듦
    private static void convergingMotes(VertexConsumer vc, Vec3 c, float form, int seed) {
        for (int i = 0; i < 14; i++) {
            float h1 = hash(seed * 41 + i), h2 = hash(seed * 19 + i * 5 + 3), h3 = hash(seed * 7 + i * 11 + 4);
            float local = Mth.clamp((form - h1 * 0.5F) / 0.5F, 0F, 1F);   // 가루마다 조금씩 늦게 출발
            if (local <= 0F || local >= 1F) {
                continue;
            }
            double th = h2 * Math.PI * 2, z = h3 * 1.6 - 0.6;              // 아래보다 옆·위에서 많이 옴
            double q = Math.sqrt(Math.max(0, 1 - z * z));
            Vec3 dir = new Vec3(q * Math.cos(th), z, q * Math.sin(th));
            Vec3 p = c.add(dir.scale(1.8 * (1 - local)));
            float a = 4F * local * (1F - local) * 0.9F;
            mote(vc, p, 0.04, LIGHT, a);
            FxDraw.ribbon(vc, p, p.add(dir.scale(0.3)), 0.035, 0.0, LIGHT.r(), LIGHT.g(), LIGHT.b(), a * 0.6F, 0F);
        }
    }

    // 받는 순간: 결정 자리 → 받은 사람 가슴으로 휘어 날아가는 빛 줄기 + 흩날리는 가루, 닿으면 번쩍·고리
    private static void drawStreams(VertexConsumer vc, Minecraft mc, float pt, int now) {
        for (Stream s : STREAMS) {
            float age = now - s.start() + pt;
            Entity target = mc.level.getEntity(s.playerId());
            boolean self = target == mc.player && mc.options.getCameraType().isFirstPerson();
            Vec3 end = target != null ? target.getPosition(pt).add(0, target.getBbHeight() * 0.55, 0) : s.from().add(0, 2, 0);
            Vec3 ctrl = s.from().add(end).scale(0.5).add(0, 1.0 + s.from().distanceTo(end) * 0.15, 0);
            Col col = s.god() ? GOD_GLOW : LIGHT;
            float head = ease(Mth.clamp(age / STREAM_TRAVEL, 0F, 1F));
            float tail = ease(Mth.clamp((age - 3F) / STREAM_TRAVEL, 0F, 1F));
            float fade = age < STREAM_TRAVEL ? 1F
                    : Mth.clamp(1F - (age - STREAM_TRAVEL) / (STREAM_LIFE - STREAM_TRAVEL), 0F, 1F);
            if (head > tail + 0.001F) {
                int n = 14;
                Vec3 prev = bezier(s.from(), ctrl, end, tail);
                for (int i = 1; i <= n; i++) {
                    float k0 = (i - 1F) / n, k1 = (float) i / n;     // 0 = 꼬리 → 1 = 머리
                    Vec3 p = bezier(s.from(), ctrl, end, tail + (head - tail) * k1);
                    FxDraw.ribbon(vc, prev, p, 0.06 + 0.26 * k0, 0.06 + 0.26 * k1,
                            col.r(), col.g(), col.b(), 0.28F * k0 * fade, 0.28F * k1 * fade);
                    FxDraw.ribbon(vc, prev, p, 0.02 + 0.08 * k0, 0.02 + 0.08 * k1,
                            1F, 1F, 1F, 0.9F * k0 * fade, 0.9F * k1 * fade);
                    prev = p;
                }
            }
            for (int i = 0; i < 10; i++) {
                float u = head - hash(s.start() * 7 + i * 13 + s.playerId()) * 0.55F;
                if (u <= 0F) {
                    continue;
                }
                Vec3 p = bezier(s.from(), ctrl, end, u).add((hash(i * 3 + s.start()) - 0.5) * 0.3,
                        (hash(i * 5 + 1) - 0.5) * 0.3, (hash(i * 7 + 2) - 0.5) * 0.3);
                mote(vc, p, 0.04, col, 0.8F * fade);
            }
            if (age >= STREAM_TRAVEL && target != null) {
                float k = Mth.clamp((age - STREAM_TRAVEL) / (STREAM_LIFE - STREAM_TRAVEL), 0F, 1F);
                FxDraw.disk(vc, end, FxDraw.camera().subtract(end), 0.6 + 0.6 * k, 24,
                        col.r(), col.g(), col.b(), (1F - k) * (self ? 0.2F : 0.75F));
                Vec3 rc = target.getPosition(pt).add(0, target.getBbHeight() * 0.5, 0);
                FxDraw.ring(vc, rc, UP, 0.4 + 0.8 * k, 0.07, 32, col.r(), col.g(), col.b(), (1F - k) * 0.8F);
            }
        }
    }

    private static void drawFlashes(VertexConsumer vc, float pt, int now) {
        for (Flash f : FLASHES) {
            float k = (now - f.start() + pt) / f.life();
            if (k < 0F || k >= 1F) {
                continue;
            }
            double r = f.r0() + (f.r1() - f.r0()) * k;
            Vec3 toCam = FxDraw.camera().subtract(f.pos());
            FxDraw.disk(vc, f.pos(), toCam, r, 28, f.col().r(), f.col().g(), f.col().b(), 0.85F * (1F - k));
            FxDraw.ring(vc, f.pos(), toCam, r * 0.9, 0.06, 32, f.col().r(), f.col().g(), f.col().b(), 0.6F * (1F - k));
        }
    }

    // 보호막: 몸 앞에 카메라를 향한 타원 막 (light = false: 반투명 막·진한 테두리 / true: 테두리 빛·내려앉는 빛 가루)
    private static void drawBubbles(VertexConsumer vc, Minecraft mc, float pt, float t, int now, boolean light) {
        for (Map.Entry<Integer, Bubble> e : BUBBLES.entrySet()) {
            Bubble b = e.getValue();
            float alpha = Mth.lerp(pt, b.alphaO, b.alpha);
            if (alpha <= 0.01F || !(mc.level.getEntity(e.getKey()) instanceof Player pl)
                    || pl.isInvisible() || pl.isSpectator()) {
                continue;
            }
            if (pl == mc.player && mc.options.getCameraType().isFirstPerson()) {
                continue;
            }
            Vec3 body = pl.getPosition(pt).add(0, pl.getBbHeight() * 0.5, 0);
            Vec3 toCam = FxDraw.camera().subtract(body);
            if (toCam.lengthSqr() < 1.0E-4) {
                continue;
            }
            Vec3 c = body.add(toCam.normalize().scale(0.45));   // 몸보다 앞에 그려야 몸을 감싼 막처럼 보임
            float hit = Mth.clamp(1F - (now - b.hitAt + pt) / 5F, 0F, 1F);
            float strength = Mth.clamp(pl.getAbsorptionAmount() / (b.god ? 20F : 12F), 0.35F, 1F);   // 깎일수록 옅게
            float pulse = 0.85F + 0.15F * Mth.sin(t * 0.15F + e.getKey());
            double grow = 1 + 0.07 * hit;
            double rx = 0.62 * grow, ry = pl.getBbHeight() * 0.62 * grow;
            Vec3[] uv = FxDraw.basis(toCam);   // uv[0] 수평, uv[1] 거의 위
            Col col = light ? (b.god ? GOD_GLOW : SHIELD_GLOW) : (b.god ? GOD : SHIELD);
            float aLine;
            double lineW;
            float aEdge = 0F, aCenter = 0F;
            if (light) {
                aLine = (0.22F * strength * pulse + 0.45F * hit) * alpha;
                lineW = 0.14;
            } else {
                aEdge = ((b.god ? 0.26F : 0.2F) * strength * pulse + 0.2F * hit) * alpha;
                aCenter = 0.03F * alpha;
                aLine = ((b.god ? 0.75F : 0.6F) * strength + 0.3F * hit) * alpha;
                lineW = 0.035;
            }
            aLine = Math.min(1F, aLine);
            int segs = 36;
            Vec3 prev = ellipse(c, uv, rx, ry, 0);
            for (int i = 1; i <= segs; i++) {
                Vec3 p = ellipse(c, uv, rx, ry, Math.PI * 2 * i / segs);
                if (!light) {   // 막: 가운데 거의 투명 → 가장자리 진하게 (비눗방울처럼)
                    FxDraw.v(vc, c, col.r(), col.g(), col.b(), aCenter);
                    FxDraw.v(vc, c, col.r(), col.g(), col.b(), aCenter);
                    FxDraw.v(vc, prev, col.r(), col.g(), col.b(), aEdge);
                    FxDraw.v(vc, p, col.r(), col.g(), col.b(), aEdge);
                }
                FxDraw.ribbon(vc, prev, p, lineW, col.r(), col.g(), col.b(), aLine);
                prev = p;
            }
            if (light) {   // 머리 위에서 내려앉는 빛 가루
                for (int i = 0; i < 6; i++) {
                    float h = hash(e.getKey() * 17 + i), h2 = hash(e.getKey() * 29 + i * 3 + 1);
                    float period = 40F + 20F * h;
                    float k = ((t + h2 * period) % period) / period;
                    double ang = h * Math.PI * 2 + k * 1.5;
                    Vec3 p = body.add(Math.cos(ang) * rx * 0.8, ry * (1.05 - 1.3 * k), Math.sin(ang) * rx * 0.8);
                    mote(vc, p, 0.035, col, Mth.sin(k * Mth.PI) * 0.8F * alpha);
                }
            }
        }
    }

    private static Vec3 ellipse(Vec3 c, Vec3[] uv, double rx, double ry, double a) {
        return c.add(uv[0].scale(Math.cos(a) * rx)).add(uv[1].scale(Math.sin(a) * ry));
    }

    // 깨짐: 막 표면에서 조각이 사방으로 튀어 떨어짐 + 번쩍
    private static void spawnShards(Entity e, boolean god, int now) {
        Vec3 c = e.position().add(0, e.getBbHeight() * 0.5, 0);
        for (int i = 0; i < 18; i++) {
            double th = RANDOM.nextDouble() * Math.PI * 2, z = RANDOM.nextDouble() * 2 - 1, q = Math.sqrt(1 - z * z);
            Vec3 dir = new Vec3(q * Math.cos(th), z, q * Math.sin(th));
            Shard s = new Shard();
            s.pos = c.add(dir.x * 0.6, dir.y * e.getBbHeight() * 0.6, dir.z * 0.6);
            s.prev = s.pos;
            s.vel = dir.scale(0.12 + RANDOM.nextDouble() * 0.12).add(0, 0.06, 0);
            s.angle = RANDOM.nextFloat() * (float) (Math.PI * 2);
            s.spin = (RANDOM.nextFloat() - 0.5F) * 0.8F;
            s.size = 0.06F + RANDOM.nextFloat() * 0.07F;
            s.start = now;
            s.life = 12 + RANDOM.nextInt(8);
            s.god = god;
            SHARDS.add(s);
        }
        FLASHES.add(new Flash(c, god ? GOD_GLOW : SHIELD_GLOW, now, 6, 0.5, 1.3));
    }

    private static void drawShards(VertexConsumer vc, float pt, int now, boolean light) {
        for (Shard s : SHARDS) {
            float k = (now - s.start + pt) / s.life;
            if (k < 0F || k >= 1F) {
                continue;
            }
            Vec3 p = s.prev.lerp(s.pos, pt);
            float ang = s.angle + s.spin * pt;
            Vec3[] uv = FxDraw.basis(FxDraw.camera().subtract(p));
            double sz = s.size * (light ? 0.7 : 1.0);
            Vec3 a0 = p.add(spoke(uv, ang, sz));
            Vec3 a1 = p.add(spoke(uv, ang + 2.2F, sz * 0.8));
            Vec3 a2 = p.add(spoke(uv, ang + 4.1F, sz * 0.6));
            Col col = light ? (s.god ? GOD_GLOW : SHIELD_GLOW) : (s.god ? GOD : SHIELD);
            FxDraw.quad(vc, a0, a1, a2, a2, col.r(), col.g(), col.b(), (light ? 0.7F : 0.9F) * (1F - k));
        }
    }

    private static Vec3 spoke(Vec3[] uv, float ang, double len) {
        return uv[0].scale(Math.cos(ang) * len).add(uv[1].scale(Math.sin(ang) * len));
    }

    // 카메라를 향한 작은 마름모 (빛 가루)
    private static void mote(VertexConsumer vc, Vec3 p, double size, Col col, float a) {
        if (a <= 0.003F) {
            return;
        }
        Vec3[] uv = FxDraw.basis(FxDraw.camera().subtract(p));
        Vec3 u = uv[0].scale(size), w = uv[1].scale(size);
        FxDraw.quad(vc, p.add(w), p.add(u), p.subtract(w), p.subtract(u), col.r(), col.g(), col.b(), a);
    }

    private static float ease(float k) {
        return k * k * (3F - 2F * k);
    }

    private static Vec3 bezier(Vec3 a, Vec3 b, Vec3 c, float u) {
        double v = 1 - u;
        return a.scale(v * v).add(b.scale(2 * v * u)).add(c.scale(u * u));
    }

    private static float hash(int x) {
        x = (x ^ 61) ^ (x >>> 16);
        x *= 9;
        x ^= x >>> 4;
        x *= 0x27d4eb2d;
        x ^= x >>> 15;
        return (x & 0xFFFFFF) / (float) 0x1000000;
    }
}
