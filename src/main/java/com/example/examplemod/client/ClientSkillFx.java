package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.FxS2CPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

// 한 번 터지고 끝나는 스킬 연출 (서버의 FxS2CPacket 1개 → 클라가 직접 그림)
//  - 도적 Z 출발 자리 가로선, 도적 궁 기습 X자 그림자 베기, 화면 흔들림
//  - 손오공 Z/X 늘어나는 여의봉 (+ Z 끝 충격파 / X 빨려 드는 선), 차징 완료 고리
//  - 해머 궁 노란 균열, 사이보그 궁 충전 배터리, 손오공 궁 광배 + 큰 종
// 전부 엔티티·파티클을 다 그린 뒤(AFTER_PARTICLES)에 그림
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientSkillFx {

    private static final ResourceLocation BATTERY_TEX = new ResourceLocation(ExampleMod.MODID, "textures/misc/battery.png");
    private static final ResourceLocation HALO_TEX = new ResourceLocation(ExampleMod.MODID, "textures/misc/monkey_halo.png");
    private static final ResourceLocation BELL_TEX = new ResourceLocation(ExampleMod.MODID, "textures/misc/monkey_bell.png");
    private static final int BATTERY_FRAMES = 6;   // battery.png: 64x32 칸 6개를 세로로 (빈 칸 → 가득)

    private static int ticks = 0;                  // 연출 시계 (일시정지 중엔 멈춤)
    private static ClientLevel lastLevel;

    private record TpLines(Vec3 pos, Vec3 dir, int start, int seed) {
    }

    private record Slash(Vec3 pos, Vec3 dir, int start) {
    }

    private static final class Staff {
        final int entityId, skill, start;
        final Vec3 dir;
        final double length;
        boolean sparked;

        Staff(int entityId, Vec3 dirTimesLength, int skill, int start) {
            this.entityId = entityId;
            this.length = dirTimesLength.length();
            this.dir = length > 1.0E-4 ? dirTimesLength.scale(1.0 / length) : new Vec3(0, 0, 1);
            this.skill = skill;
            this.start = start;
        }
    }

    private record CrackSeg(Vec3 p0, Vec3 p1, double dist, boolean branch) {
    }

    private record Crack(Vec3 origin, List<CrackSeg> segs, double range, int start) {
    }

    private record Timed(int start, int duration) {
    }

    private record Ring(Vec3 center, Vec3 normal, float r, float g, float b, double r0, double r1, int start, int life) {
    }

    // ===== 사이보그 레이저 (빔 닻 엔티티마다 상태: 소리·마지막 빔 선) =====
    static final class Laser {
        final com.example.examplemod.entity.LaserBeamEntity entity;
        LaserSound loop, impact;
        Vec3 start = Vec3.ZERO, tip = Vec3.ZERO;
        boolean reached;

        Laser(com.example.examplemod.entity.LaserBeamEntity entity) {
            this.entity = entity;
        }
    }

    private static final Map<Integer, Laser> LASERS = new HashMap<>();        // 빔 엔티티 id → 상태
    private static final Map<Integer, Timed> LASER_FADES = new HashMap<>();   // 사이보그 id → 꺼지는 연출

    private static final List<TpLines> TP_LINES = new ArrayList<>();
    private static final List<Slash> SLASHES = new ArrayList<>();
    private static final List<Staff> STAFFS = new ArrayList<>();
    private static final List<Crack> CRACKS = new ArrayList<>();
    private static final List<Ring> RINGS = new ArrayList<>();
    private static final Map<Integer, Timed> BATTERIES = new HashMap<>();
    private static final Map<Integer, Timed> HALOS = new HashMap<>();

    private static float shakeStrength = 0F;
    private static int shakeTicks = 0, shakeMax = 1;
    private static final RandomSource SHAKE_RANDOM = RandomSource.create();

    private static final int TP_LIFE = 16, SLASH_LIFE = 11, STAFF_LIFE = 10, CRACK_LIFE = 46;
    private static final int TP_LINE_COUNT = 44;   // 도적 Z 가로선 개수 (사용자 "더 많았으면" → 18에서 늘림)

    public static int now() {
        return ticks;
    }

    // ===== 패킷 받기 =====
    public static void handle(FxS2CPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 pos = new Vec3(p.x, p.y, p.z);
        Vec3 vec = new Vec3(p.a, p.b, p.c);
        switch (p.type) {
            case FxS2CPacket.DOJUK_TP_LINES -> TP_LINES.add(new TpLines(pos, vec, ticks, p.seed));
            case FxS2CPacket.DOJUK_AMBUSH -> SLASHES.add(new Slash(pos, vec.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : vec.normalize(), ticks));
            case FxS2CPacket.SHAKE -> {
                shakeStrength = p.a;
                shakeTicks = Math.max(1, p.duration);
                shakeMax = shakeTicks;
            }
            case FxS2CPacket.STAFF_EXTEND -> STAFFS.add(new Staff(p.entityId, vec, p.seed, ticks));
            case FxS2CPacket.HAMMER_CRACK -> CRACKS.add(buildCrack(mc.level, pos, p.a, p.b, p.seed));
            case FxS2CPacket.CYBORG_BATTERY -> BATTERIES.put(p.entityId, new Timed(ticks, Math.max(1, p.duration)));
            case FxS2CPacket.MONKEY_HALO -> HALOS.put(p.entityId, new Timed(ticks, Math.max(1, p.duration)));
            case FxS2CPacket.CHARGE -> ClientChargeStates.applyRemote(p.entityId, p.seed);
            case FxS2CPacket.LASER_END -> LASER_FADES.put(p.entityId, new Timed(ticks, Math.max(1, p.duration)));
            // 연출 3차 (2026-11-15): 궤적은 ClientMotionTrails, 착탄·타격은 ClientImpactFx
            case FxS2CPacket.DOJUK_DASH, FxS2CPacket.BOOSTER -> ClientMotionTrails.handle(p);
            case FxS2CPacket.BULLET_HIT, FxS2CPacket.BUDDHA, FxS2CPacket.CLONE_SPAWN, FxS2CPacket.SWORD_ARC,
                 FxS2CPacket.HACKER_GRID, FxS2CPacket.HIT_FX -> ClientImpactFx.handle(p);
            case FxS2CPacket.ROLLBACK_GHOST -> ClientRollbackGhost.handle(p);
            case FxS2CPacket.BLESSING_TAKE, FxS2CPacket.BLESSING_BREAK -> ClientBlessingFx.handle(p);
            default -> {
            }
        }
    }

    // 차징 완료 등에서 쓰는 빛 고리 (ClientChargeStates)
    public static void addRing(Vec3 center, Vec3 normal, float r, float g, float b, double r0, double r1, int life) {
        RINGS.add(new Ring(center, normal, r, g, b, r0, r1, ticks, life));
    }

    // 금빛·흰빛 불티 (END_ROD를 색만 바꿔 씀 — 주어진 속도로 날아가며 서서히 느려짐)
    public static void spark(double x, double y, double z, double vx, double vy, double vz, float r, float g, float b, int life) {
        Particle particle = Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.END_ROD, x, y, z, vx, vy, vz);
        if (particle != null) {
            particle.setColor(r, g, b);
            particle.setLifetime(life);
        }
    }

    // ===== 시계·정리 =====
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
        ticks++;
        if (shakeTicks > 0) {
            shakeTicks--;
        }
        TP_LINES.removeIf(e -> ticks - e.start > TP_LIFE);
        SLASHES.removeIf(e -> ticks - e.start > SLASH_LIFE);
        STAFFS.removeIf(e -> ticks - e.start > STAFF_LIFE);
        CRACKS.removeIf(e -> ticks - e.start > CRACK_LIFE);
        RINGS.removeIf(e -> ticks - e.start > e.life);
        BATTERIES.values().removeIf(e -> ticks - e.start > e.duration + 8);
        HALOS.values().removeIf(e -> ticks - e.start > e.duration + 6);
        LASER_FADES.values().removeIf(e -> ticks - e.start > e.duration);
        tickLasers(mc);
    }

    // 레이저: 빔 엔티티를 찾아 상태 갱신 + 착탄·맞은 대상 불꽃 + 반복음 켜기
    private static void tickLasers(Minecraft mc) {
        java.util.Set<Integer> alive = new java.util.HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof com.example.examplemod.entity.LaserBeamEntity beamEntity)) {
                continue;
            }
            net.minecraft.world.entity.player.Player owner = beamEntity.getOwnerUUID()
                    .map(mc.level::getPlayerByUUID).orElse(null);
            if (owner == null) {
                continue;
            }
            alive.add(e.getId());
            Laser laser = LASERS.computeIfAbsent(e.getId(), id -> new Laser(beamEntity));
            com.example.examplemod.combat.LaserGeometry.Beam beam = com.example.examplemod.combat.LaserGeometry.compute(
                    mc.level, owner, owner.getEyePosition(), owner.getLookAngle());
            double len = beam.grownLength(beamEntity.tickCount);
            laser.start = beam.start();
            laser.tip = beam.start().add(beam.dir().scale(len));
            laser.reached = len >= beam.length() - 0.01;
            if (laser.loop == null) {
                laser.loop = new LaserSound(LaserSound.Kind.LOOP, e.getId(), laser.start);
                mc.getSoundManager().play(laser.loop);
            }
            if (laser.impact == null && laser.reached) {
                laser.impact = new LaserSound(LaserSound.Kind.IMPACT, e.getId(), laser.tip);
                mc.getSoundManager().play(laser.impact);
            }
            // 착탄 지점 불꽃 (벽이든 허공 끝이든) + 벽이면 가끔 연기
            if (laser.reached) {
                for (int i = 0; i < 2; i++) {
                    Vec3 v = beam.dir().scale(-0.12).add((SHAKE_RANDOM.nextDouble() - 0.5) * 0.3,
                            SHAKE_RANDOM.nextDouble() * 0.2, (SHAKE_RANDOM.nextDouble() - 0.5) * 0.3);
                    spark(laser.tip.x, laser.tip.y, laser.tip.z, v.x, v.y, v.z, 1.0F, 0.35F + SHAKE_RANDOM.nextFloat() * 0.3F, 0.12F, 8);
                }
                if (beam.hitBlock() && ticks % 3 == 0) {
                    mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE,
                            laser.tip.x, laser.tip.y, laser.tip.z, 0.0, 0.03, 0.0);
                }
            }
            // 빔에 닿은 대상 몸에 불꽃 (예전 하얀 발광 테두리는 벽 너머로도 보여서 뺌)
            net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(laser.start, laser.tip)
                    .inflate(com.example.examplemod.combat.LaserGeometry.RADIUS + 1.0);
            for (LivingEntity target : mc.level.getEntitiesOfClass(LivingEntity.class, area,
                    t -> t != owner && t.isAlive() && !t.isSpectator())) {
                Vec3 hit = com.example.examplemod.combat.LaserGeometry.touchPoint(beam, len, target.getBoundingBox());
                if (hit != null) {
                    for (int i = 0; i < 3; i++) {
                        spark(hit.x, hit.y, hit.z, (SHAKE_RANDOM.nextDouble() - 0.5) * 0.35, SHAKE_RANDOM.nextDouble() * 0.25,
                                (SHAKE_RANDOM.nextDouble() - 0.5) * 0.35, 1.0F, 0.45F + SHAKE_RANDOM.nextFloat() * 0.3F, 0.15F, 7);
                    }
                }
            }
        }
        LASERS.keySet().removeIf(id -> !alive.contains(id));   // 빔이 사라지면 소리는 LaserSound가 알아서 꺼짐
    }

    // LaserSound가 매 틱 물음: 그 빔의 소리 위치 (반복음 = 가슴 코어, 착탄음 = 빔 끝). 빔이 없으면 null
    static Vec3 laserSoundPos(int beamId, boolean impact) {
        Laser laser = LASERS.get(beamId);
        if (laser == null) {
            return null;
        }
        return impact ? (laser.reached ? laser.tip : null) : laser.start;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
        lastLevel = null;
    }

    private static void clearAll() {
        TP_LINES.clear();
        SLASHES.clear();
        STAFFS.clear();
        CRACKS.clear();
        RINGS.clear();
        BATTERIES.clear();
        HALOS.clear();
        LASERS.clear();
        LASER_FADES.clear();
        shakeTicks = 0;
    }

    // ===== 화면 흔들림 (도적 궁 기습에 맞은 사람) =====
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (shakeTicks <= 0) {
            return;
        }
        float s = shakeStrength * Math.max(0F, (shakeTicks - (float) event.getPartialTick()) / shakeMax);
        event.setYaw(event.getYaw() + (SHAKE_RANDOM.nextFloat() - 0.5F) * 2F * s);
        event.setPitch(event.getPitch() + (SHAKE_RANDOM.nextFloat() - 0.5F) * 2F * s);
        event.setRoll(event.getRoll() + (SHAKE_RANDOM.nextFloat() - 0.5F) * 1.5F * s);
    }

    // ===== 그리기 =====
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (TP_LINES.isEmpty() && SLASHES.isEmpty() && STAFFS.isEmpty() && CRACKS.isEmpty() && RINGS.isEmpty()
                && BATTERIES.isEmpty() && HALOS.isEmpty() && LASERS.isEmpty() && LASER_FADES.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        PoseStack ps = event.getPoseStack();
        FxDraw.begin(ps, event.getCamera().getPosition());
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        List<LaserDraw> lasers = collectLasers(mc, pt);

        // 1) 단단한 막대 (여의봉)
        if (!STAFFS.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_SOLID);
            for (Staff s : STAFFS) {
                drawStaffBody(vc, mc, s, pt);
            }
            buffer.endBatch(ModRenderTypes.FX_SOLID);
        }

        // 2) 어두운 반투명 (도적 가로선 중 어두운 것, 기습 베기 바깥 그림자, 균열의 갈라진 틈, 레이저 그을음)
        if (!TP_LINES.isEmpty() || !SLASHES.isEmpty() || !CRACKS.isEmpty() || !lasers.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_TINT);
            for (TpLines l : TP_LINES) {
                drawTpLines(vc, l, pt, false);
            }
            for (Slash s : SLASHES) {
                drawSlash(vc, s, pt, false);
            }
            for (Crack c : CRACKS) {
                drawCrackGap(vc, c, pt);
            }
            for (LaserDraw l : lasers) {
                drawLaserScorch(vc, l);
            }
            buffer.endBatch(ModRenderTypes.FX_TINT);
        }

        // 3) 빛 (밝은 가로선, 베기 심, 여의봉 끝 연출, 균열, 고리)
        {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_GLOW);
            for (TpLines l : TP_LINES) {
                drawTpLines(vc, l, pt, true);
            }
            for (Slash s : SLASHES) {
                drawSlash(vc, s, pt, true);
            }
            for (Staff s : STAFFS) {
                drawStaffTip(vc, mc, s, pt);
            }
            for (Crack c : CRACKS) {
                drawCrack(vc, c, pt);
            }
            for (LaserDraw l : lasers) {
                drawLaserBeam(vc, l);
            }
            for (Ring r : RINGS) {
                float age = ticks - r.start + pt;
                float t = Mth.clamp(age / r.life, 0F, 1F);
                double radius = r.r0 + (r.r1 - r.r0) * (1 - (1 - t) * (1 - t));
                FxDraw.ring(vc, r.center, r.normal, radius, 0.16 * (1 - t) + 0.04, 40, r.r, r.g, r.b, 0.9F * (1 - t));
            }
            buffer.endBatch(ModRenderTypes.FX_GLOW);
        }

        // 4) 그림 판 (배터리, 광배, 종)
        if (!BATTERIES.isEmpty()) {
            RenderType type = ModRenderTypes.decal(BATTERY_TEX);
            VertexConsumer vc = buffer.getBuffer(type);
            for (Map.Entry<Integer, Timed> e : BATTERIES.entrySet()) {
                drawBattery(vc, mc, e.getKey(), e.getValue(), pt);
            }
            buffer.endBatch(type);
        }
        if (!HALOS.isEmpty()) {
            RenderType ringType = ModRenderTypes.decal(HALO_TEX);
            VertexConsumer vc = buffer.getBuffer(ringType);
            for (Map.Entry<Integer, Timed> e : HALOS.entrySet()) {
                drawHalo(vc, mc, e.getKey(), e.getValue(), pt, false);
            }
            buffer.endBatch(ringType);
            RenderType bellType = ModRenderTypes.decal(BELL_TEX);
            vc = buffer.getBuffer(bellType);
            for (Map.Entry<Integer, Timed> e : HALOS.entrySet()) {
                drawHalo(vc, mc, e.getKey(), e.getValue(), pt, true);
            }
            buffer.endBatch(bellType);
        }
    }

    // ===== 도적 Z: 출발 자리 가로선 =====
    // 몸 높이 곳곳에서 도착 방향으로 쭉 뻗었다가, 꼬리부터 도착 쪽으로 빨려 들며 사라짐
    private static void drawTpLines(VertexConsumer vc, TpLines l, float pt, boolean bright) {
        float age = ticks - l.start + pt;
        Vec3 perp = new Vec3(-l.dir.z, 0, l.dir.x);
        for (int i = 0; i < TP_LINE_COUNT; i++) {
            Random rng = new Random(l.seed * 31L + i * 7919L);
            boolean isBright = rng.nextFloat() < 0.3F;
            if (isBright != bright) {
                continue;
            }
            double h = 0.06 + rng.nextDouble() * 1.85;
            double lat = (rng.nextDouble() - 0.5) * 1.2;
            double len = 0.7 + rng.nextDouble() * 2.6;
            double s0 = -0.8 + rng.nextDouble() * 0.9;
            double thick = 0.015 + rng.nextDouble() * 0.032;
            float delay = rng.nextFloat() * 3F;   // 여러 겹으로 나눠 나옴
            float local = age - delay;
            if (local <= 0) {
                continue;
            }
            double head = s0 + len * Math.min(1.0, local / 2.0);
            double tail = s0 + len * Math.pow(Mth.clamp((local - 2.0) / 9.0, 0.0, 1.0), 0.7);
            if (head - tail < 0.03) {
                continue;
            }
            float fade = 1F - Mth.clamp((local - 2F) / 10F, 0F, 1F);
            Vec3 base = l.pos.add(perp.scale(lat)).add(0, h, 0);
            Vec3 p0 = base.add(l.dir.scale(tail)), p1 = base.add(l.dir.scale(head));
            if (bright) {
                FxDraw.ribbon(vc, p0, p1, thick * 0.6, thick, 0.70F, 0.45F, 1.0F, 0F, 0.85F * fade);
            } else {
                FxDraw.ribbon(vc, p0, p1, thick * 0.7, thick, 0.10F, 0.05F, 0.16F, 0.1F * fade, 0.9F * fade);
            }
        }
    }

    // ===== 도적 궁 기습: X자 그림자 베기 =====
    private static void drawSlash(VertexConsumer vc, Slash s, float pt, boolean glow) {
        float age = ticks - s.start + pt;
        Vec3[] uv = FxDraw.basis(s.dir);   // 공격 방향에 수직인 면 (공격자가 보는 면)
        Vec3 u = uv[0], v = uv[1];
        float fade = 1F - Mth.clamp((age - 3F) / 8F, 0F, 1F);
        double grow = 1.0 + 0.12 * Mth.clamp(age / 10F, 0F, 1F);
        for (int k = 0; k < 2; k++) {
            float progress = Mth.clamp((age - k * 1.2F) / 2F, 0F, 1F);
            if (progress <= 0) {
                continue;
            }
            Vec3 from = s.pos.add((k == 0 ? u.scale(-1) : u).add(v).scale(0.6 * grow));
            Vec3 to = s.pos.add((k == 0 ? u : u.scale(-1)).subtract(v).scale(0.6 * grow));
            int segs = 10;
            for (int i = 0; i < segs; i++) {
                double a0 = (double) i / segs, a1 = (double) (i + 1) / segs;
                if (a0 > progress) {
                    break;
                }
                a1 = Math.min(a1, progress);
                Vec3 p0 = from.add(to.subtract(from).scale(a0)), p1 = from.add(to.subtract(from).scale(a1));
                double w0 = Math.pow(Math.sin(Math.PI * a0), 0.8), w1 = Math.pow(Math.sin(Math.PI * a1), 0.8);
                if (glow) {
                    FxDraw.ribbon(vc, p0, p1, 0.07 * w0, 0.07 * w1, 0.88F, 0.62F, 1.0F, fade, fade);
                } else {
                    FxDraw.ribbon(vc, p0, p1, 0.24 * w0, 0.24 * w1, 0.16F, 0.04F, 0.24F, 0.85F * fade, 0.85F * fade);
                }
            }
        }
    }

    // ===== 손오공 Z/X: 늘어나는 여의봉 =====
    private static float extension(float age) {
        if (age < 2F) {
            float t = age / 2F;
            return 1F - (1F - t) * (1F - t);
        }
        if (age < 3F) {
            return 1F;
        }
        if (age < 5F) {
            float t = (age - 3F) / 2F;
            return 1F - t * t;
        }
        return 0F;
    }

    // 손 위치 (가슴 높이에서 오른쪽 약간)
    private static Vec3 staffOrigin(Entity e, float pt) {
        double yawRad = Math.toRadians(e.getViewYRot(pt));
        Vec3 right = new Vec3(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        Vec3 pos = e.getPosition(pt);
        return pos.add(0, e.getEyeHeight() - 0.42, 0).add(right.scale(0.22));
    }

    private static void drawStaffBody(VertexConsumer vc, Minecraft mc, Staff s, float pt) {
        Entity e = mc.level.getEntity(s.entityId);
        if (e == null || e.isInvisible()) {
            return;
        }
        float age = ticks - s.start + pt;
        double len = s.length * extension(age);
        if (len < 0.05) {
            return;
        }
        Vec3 o = staffOrigin(e, pt);
        double cap = Math.min(0.38, len * 0.5);
        double body = len - cap;
        float rr = 0.70F, rg = 0.11F, rb = 0.08F;      // 붉은 봉
        float gr = 0.98F, gg = 0.78F, gb = 0.22F;      // 금 테
        if (body > 0.01) {
            FxDraw.box(vc, o, s.dir, body, 0.13, rr, rg, rb);
            if (body > 0.2) {
                FxDraw.box(vc, o.add(s.dir.scale(body - 0.16)), s.dir, 0.08, 0.17, gr, gg, gb);   // 끝 테 앞 금띠
            }
        }
        FxDraw.box(vc, o.add(s.dir.scale(body)), s.dir, cap, 0.2, gr, gg, gb);   // 금 끝마개
    }

    private static void drawStaffTip(VertexConsumer vc, Minecraft mc, Staff s, float pt) {
        Entity e = mc.level.getEntity(s.entityId);
        if (e == null || e.isInvisible()) {
            return;
        }
        float age = ticks - s.start + pt;
        Vec3 o = staffOrigin(e, pt);
        Vec3 tip = o.add(s.dir.scale(s.length));
        if (s.skill == 1) {
            // Z 밀치기: 다 뻗은 순간 끝에서 금빛 충격파 2겹 + 불티
            if (age >= 2F && !s.sparked) {
                s.sparked = true;
                Vec3[] uv = FxDraw.basis(s.dir);
                for (int i = 0; i < 14; i++) {
                    double t = Math.PI * 2 * i / 14;
                    Vec3 d = uv[0].scale(Math.cos(t)).add(uv[1].scale(Math.sin(t))).scale(0.28).add(s.dir.scale(0.08));
                    spark(tip.x, tip.y, tip.z, d.x, d.y, d.z, 1.0F, 0.80F, 0.28F, 9);
                }
            }
            for (int k = 0; k < 2; k++) {
                float r = age - 2F - k * 1.5F;
                if (r < 0 || r > 7) {
                    continue;
                }
                float t = r / 7F;
                double radius = 0.3 + 1.0 * Math.pow(t, 0.6);
                FxDraw.ring(vc, tip, s.dir, radius, 0.14 * (1 - t) + 0.04, 36, 1.0F, 0.8F, 0.3F, 0.9F * (1 - t) * (k == 0 ? 1F : 0.6F));
            }
        } else {
            // X 끌어오기: 봉 둘레의 흰 바람 줄기가 끝에서 손 쪽으로 빨려 듦
            if (age > 9F) {
                return;
            }
            Vec3[] uv = FxDraw.basis(s.dir);
            float fade = 1F - Mth.clamp(age / 9F, 0F, 1F);
            for (int i = 0; i < 12; i++) {
                Random rng = new Random(s.start * 977L + i * 131L);
                double radial = 0.35 + rng.nextDouble() * 0.8;
                double ang = rng.nextDouble() * Math.PI * 2;
                double phase = rng.nextDouble();
                Vec3 off = uv[0].scale(Math.cos(ang) * radial).add(uv[1].scale(Math.sin(ang) * radial));
                double head = s.length * (1.0 - ((age / 7.0 + phase) % 1.0));
                double tail = Math.min(s.length, head + 0.9);
                Vec3 p0 = o.add(off).add(s.dir.scale(head)), p1 = o.add(off).add(s.dir.scale(tail));
                FxDraw.ribbon(vc, p0, p1, 0.05, 0.015, 0.85F, 0.95F, 1.0F, 0.9F * fade, 0F);
            }
        }
    }

    // ===== 해머 궁: 노란 균열 =====
    // 서버와 같은 부챗살 9줄(정면 ±45°, 11.25° 간격) — 지그재그 + 잔가지, 바닥 높이를 따라감
    private static Crack buildCrack(ClientLevel level, Vec3 origin, double yaw, double range, int seed) {
        List<CrackSeg> segs = new ArrayList<>();
        Random rng = new Random(seed);
        for (int ray = 0; ray <= 8; ray++) {
            double angle = yaw + Math.toRadians(-45 + ray * 11.25);
            double dx = Math.cos(angle), dz = Math.sin(angle);
            double px = -dz, pz = dx;   // 옆 방향
            double lateral = 0;
            Vec3 prev = null;
            double prevDist = 0;
            for (double dist = 0.8; dist <= range + 1.0E-6; dist += 0.5) {
                lateral = Mth.clamp(lateral + (rng.nextDouble() - 0.5) * 0.32, -0.4, 0.4);
                double x = origin.x + dx * dist + px * lateral;
                double z = origin.z + dz * dist + pz * lateral;
                Double y = groundY(level, x, origin.y, z);
                Vec3 cur = y == null ? null : new Vec3(x, y, z);
                if (prev != null && cur != null && Math.abs(cur.y - prev.y) < 1.1) {
                    segs.add(new CrackSeg(prev, cur, prevDist, false));
                    // 잔가지: 가끔 비스듬히 갈라짐
                    if (rng.nextDouble() < 0.16 && dist < range - 1) {
                        double side = rng.nextBoolean() ? 1 : -1;
                        double bAng = angle + side * Math.toRadians(30 + rng.nextDouble() * 30);
                        Vec3 bp = cur;
                        int steps = 2 + rng.nextInt(4);
                        for (int k = 1; k <= steps; k++) {
                            double bx = cur.x + Math.cos(bAng) * 0.4 * k + (rng.nextDouble() - 0.5) * 0.15;
                            double bz = cur.z + Math.sin(bAng) * 0.4 * k + (rng.nextDouble() - 0.5) * 0.15;
                            Double by = groundY(level, bx, origin.y, bz);
                            if (by == null) {
                                break;
                            }
                            Vec3 bn = new Vec3(bx, by, bz);
                            segs.add(new CrackSeg(bp, bn, dist + 0.4 * k, true));
                            bp = bn;
                        }
                    }
                }
                prev = cur;
                prevDist = dist;
            }
        }
        return new Crack(origin, segs, range, ticks);
    }

    // (x, z) 지점의 바닥 윗면 높이 — 시전자 발 높이 위아래 몇 칸만 찾음 (허공이면 null = 균열 끊김)
    private static Double groundY(ClientLevel level, double x, double footY, double z) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        int top = Mth.floor(footY) + 1;
        for (int y = top; y >= top - 4; y--) {
            BlockPos pos = new BlockPos(bx, y, bz);
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty()) {
                continue;
            }
            return y + shape.max(net.minecraft.core.Direction.Axis.Y) + 0.03;
        }
        return null;
    }

    // 갈라진 틈 (어두운 선) — 빛 아래 깔려서 밝은 낮 바닥에서도 균열로 읽힘. 빛보다 조금 늦게 사라짐
    private static void drawCrackGap(VertexConsumer vc, Crack c, float pt) {
        float age = ticks - c.start + pt;
        double front = age * (c.range / 6.0);
        float fade = 1F - Mth.clamp((age - 30F) / (CRACK_LIFE - 30F), 0F, 1F);
        if (fade <= 0F) {
            return;
        }
        for (CrackSeg s : c.segs) {
            if (s.dist <= front) {
                FxDraw.flatRibbon(vc, s.p0, s.p1, s.branch ? 0.1 : 0.17, 0.10F, 0.06F, 0.02F, 0.8F * fade);
            }
        }
    }

    private static void drawCrack(VertexConsumer vc, Crack c, float pt) {
        float age = ticks - c.start + pt;
        double front = age * (c.range / 6.0);   // 0.3초 만에 끝까지 갈라짐
        float glow = age < 8F ? 1F : Math.max(0F, 1F - (age - 8F) / (CRACK_LIFE - 8F));
        if (glow <= 0F) {
            return;
        }
        for (CrackSeg s : c.segs) {
            if (s.dist > front) {
                continue;
            }
            float fresh = (float) Mth.clamp((front - s.dist) / 2.0, 0.0, 1.0);   // 막 갈라진 곳은 더 밝게 번쩍
            float w = s.branch ? 0.6F : 1F;
            FxDraw.flatRibbon(vc, s.p0, s.p1, 0.42 * w, 1.0F, 0.62F, 0.05F, 0.32F * glow * (0.6F + 0.4F * fresh));
            FxDraw.flatRibbon(vc, s.p0, s.p1, 0.12 * w, 1.0F, 0.93F, 0.40F, 0.95F * glow);
        }
        // 내려찍은 자리 번쩍임
        if (age < 7F) {
            float t = age / 7F;
            Vec3 center = c.origin.add(0, 0.06, 0);
            FxDraw.disk(vc, center, new Vec3(0, 1, 0), 0.6 + 2.2 * t, 28, 1.0F, 0.85F, 0.3F, 0.8F * (1 - t));
        }
    }

    // ===== 사이보그 궁 충전: 머리 위 배터리 (칸이 하나씩 차고, 가득 차면 깜빡) =====
    private static void drawBattery(VertexConsumer vc, Minecraft mc, int id, Timed t, float pt) {
        if (!(mc.level.getEntity(id) instanceof LivingEntity e) || e.isInvisible()) {
            return;
        }
        if (e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float age = ticks - t.start + pt;
        // 빈 칸(0) → 1~4칸 → 충전 끝나는 순간 가득(5)
        int frame = age >= t.duration ? BATTERY_FRAMES - 1
                : Math.min(BATTERY_FRAMES - 2, (int) (age / t.duration * (BATTERY_FRAMES - 1)));
        float alpha = 1F, bright = 1F;
        if (age >= t.duration) {
            float over = age - t.duration;
            bright = 0.85F + 0.15F * Mth.cos(over * 1.6F);
            alpha = Math.max(0F, 1F - over / 8F);
        } else if (age < 3F) {
            alpha = age / 3F;
        }
        Vec3 c = e.getPosition(pt).add(0, e.getBbHeight() + 1.25, 0);
        billboard(vc, mc, c, 0.72, 0.36, 0F, (float) frame / BATTERY_FRAMES, 1F, (float) (frame + 1) / BATTERY_FRAMES, bright, alpha);
    }

    // 카메라를 향한 그림 판
    private static void billboard(VertexConsumer vc, Minecraft mc, Vec3 c, double w, double h,
                                  float u0, float v0, float u1, float v1, float bright, float alpha) {
        Quaternionf q = mc.getEntityRenderDispatcher().cameraOrientation();
        Vector3f r = q.transform(new Vector3f(1, 0, 0));
        Vector3f up = q.transform(new Vector3f(0, 1, 0));
        Vec3 rv = new Vec3(r.x(), r.y(), r.z()).scale(w / 2);
        Vec3 uv = new Vec3(up.x(), up.y(), up.z()).scale(h / 2);
        // 이름표와 같은 방향 기준 (cameraOrientation의 +X가 화면 왼쪽이라 좌우를 뒤집어 맞춤)
        FxDraw.texQuad(vc, c.add(rv).subtract(uv), c.subtract(rv).subtract(uv), c.subtract(rv).add(uv), c.add(rv).add(uv),
                u0, v0, u1, v1, bright, alpha);
    }

    // ===== 손오공 궁 준비: 머리 뒤 광배(동그란 문양) + 그 안의 큰 종 =====
    private static void drawHalo(VertexConsumer vc, Minecraft mc, int id, Timed t, float pt, boolean bell) {
        if (!(mc.level.getEntity(id) instanceof LivingEntity e) || e.isInvisible()) {
            return;
        }
        if (e == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
            return;   // 본인 1인칭: 시야 가림 방지
        }
        float age = ticks - t.start + pt;
        float appear = Mth.clamp(age / 6F, 0F, 1F);
        float scale = easeOutBack(appear);
        float alpha = Mth.clamp(age / 3F, 0F, 1F);
        if (age > t.duration) {   // 발사 순간: 확 커지며 사라짐
            float o = Mth.clamp((age - t.duration) / 6F, 0F, 1F);
            scale *= 1F + 0.3F * o;
            alpha *= 1F - o;
        }
        if (alpha <= 0.01F) {
            return;
        }
        double yawRad = Math.toRadians(Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot));
        Vec3 forward = new Vec3(-Math.sin(yawRad), 0, Math.cos(yawRad));
        Vec3 right = new Vec3(-Math.cos(yawRad), 0, -Math.sin(yawRad));
        Vec3 up = new Vec3(0, 1, 0);
        Vec3 center = e.getPosition(pt).add(0, e.getEyeHeight() + 0.35, 0).subtract(forward.scale(0.5));
        float pulse = 0.9F + 0.1F * Mth.sin(age * 0.4F);
        if (!bell) {
            double size = 2.3 * scale;
            double rot = Math.toRadians(age * 1.6);   // 문양이 천천히 돎
            Vec3 a = right.scale(Math.cos(rot)).add(up.scale(Math.sin(rot))).scale(size / 2);
            Vec3 b = up.scale(Math.cos(rot)).subtract(right.scale(Math.sin(rot))).scale(size / 2);
            FxDraw.texQuad(vc, center.subtract(a).subtract(b), center.add(a).subtract(b), center.add(a).add(b), center.subtract(a).add(b),
                    0F, 0F, 1F, 1F, pulse, alpha * 0.95F);
        } else {
            double size = 1.2 * scale;
            Vec3 c = center.add(forward.scale(0.02));   // 문양보다 살짝 앞
            double swing = Math.toRadians(5.0 * Mth.sin(age * 0.33F));   // 종이 살짝 흔들림 (꼭대기 고리 기준)
            Vec3 pivot = c.add(up.scale(size / 2));
            Vec3 down = up.scale(-Math.cos(swing)).add(right.scale(Math.sin(swing)));
            Vec3 side = right.scale(Math.cos(swing)).add(up.scale(Math.sin(swing)));
            Vec3 bottom = pivot.add(down.scale(size));
            Vec3 hs = side.scale(size / 2);
            FxDraw.texQuad(vc, bottom.subtract(hs), bottom.add(hs), pivot.add(hs), pivot.subtract(hs),
                    0F, 0F, 1F, 1F, pulse, alpha);
        }
    }

    // ===== 사이보그 레이저: 빨간 에너지 빔 =====
    // 굵기 = 판정 굵기(0.75칸) — 바깥 빨간 빛이 판정과 정확히 같은 폭. 안쪽 주황빛 + 흰 심, 빛 줄무늬가 앞으로 흐름.
    // 가슴 코어 섬광, 끝에 닿으면 착탄 빛 + (벽이면) 그을음. 끝날 때 0.3초 동안 가늘어지며 꺼짐
    private record LaserDraw(com.example.examplemod.combat.LaserGeometry.Beam beam, double len, float age,
                             float widthMul, float alphaMul, boolean firstPerson) {
        boolean reached() {
            return len >= beam.length() - 0.01;
        }
    }

    private static List<LaserDraw> collectLasers(Minecraft mc, float pt) {
        List<LaserDraw> out = new ArrayList<>();
        java.util.Set<Integer> firingOwners = new java.util.HashSet<>();
        for (Laser laser : LASERS.values()) {
            net.minecraft.world.entity.player.Player owner = laser.entity.getOwnerUUID()
                    .map(mc.level::getPlayerByUUID).orElse(null);
            if (owner == null) {
                continue;
            }
            firingOwners.add(owner.getId());
            float age = laser.entity.tickCount + pt;
            var beam = com.example.examplemod.combat.LaserGeometry.compute(mc.level, owner,
                    owner.getEyePosition(pt), owner.getViewVector(pt));
            out.add(new LaserDraw(beam, beam.grownLength(age), age, 1F, 1F, isFirstPersonOwner(mc, owner)));
        }
        for (Map.Entry<Integer, Timed> e : LASER_FADES.entrySet()) {
            if (firingOwners.contains(e.getKey()) || !(mc.level.getEntity(e.getKey()) instanceof
                    net.minecraft.world.entity.player.Player owner)) {
                continue;
            }
            float t = Mth.clamp((ticks - e.getValue().start + pt) / e.getValue().duration, 0F, 1F);
            if (t >= 1F) {
                continue;
            }
            var beam = com.example.examplemod.combat.LaserGeometry.compute(mc.level, owner,
                    owner.getEyePosition(pt), owner.getViewVector(pt));
            out.add(new LaserDraw(beam, beam.length(), 100F + ticks + pt, (float) Math.pow(1F - t, 1.5), 1F - t,
                    isFirstPersonOwner(mc, owner)));
        }
        return out;
    }

    // 쏘는 사람 본인이 1인칭으로 보고 있는지 (가슴 앞 빔이 화면 아래를 크게 가리므로 그 부분을 흐리게)
    private static boolean isFirstPersonOwner(Minecraft mc, Entity owner) {
        return owner == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson();
    }

    private static void drawLaserBeam(VertexConsumer vc, LaserDraw l) {
        if (l.len < 0.05) {
            return;
        }
        var b = l.beam;
        float age = l.age;
        double width = com.example.examplemod.combat.LaserGeometry.WIDTH;
        double s = width / 0.75;   // 처음 디자인(굵기 0.75) 대비 배율 — 안쪽 빛·심·섬광도 같은 비율로
        float flick = (0.94F + 0.06F * Mth.sin(age * 2.3F)) * l.widthMul;
        float a = l.alphaMul;
        // 몸통: 2칸씩 끊어 그림 (가까운 곳도 카메라를 정확히 향하게)
        int segs = Math.max(1, (int) Math.ceil(l.len / 2.0));
        for (int i = 0; i < segs; i++) {
            double d0 = l.len * i / segs, d1 = l.len * (i + 1) / segs;
            Vec3 p0 = b.start().add(b.dir().scale(d0)), p1 = b.start().add(b.dir().scale(d1));
            float f0 = nearFade(l, d0) * a, f1 = nearFade(l, d1) * a;
            FxDraw.ribbon(vc, p0, p1, width * flick, width * flick, 0.95F, 0.07F, 0.04F, 0.5F * f0, 0.5F * f1);   // 바깥 빨간 빛 = 판정 굵기
            FxDraw.ribbon(vc, p0, p1, 0.42 * s * flick, 0.42 * s * flick, 1.0F, 0.28F, 0.12F, 0.75F * f0, 0.75F * f1);
            FxDraw.ribbon(vc, p0, p1, 0.13 * s * flick, 0.13 * s * flick, 1.0F, 0.9F, 0.85F, 0.95F * f0, 0.95F * f1);   // 흰 심
        }
        // 앞으로 흐르는 빛 줄무늬
        double spacing = 1.3 * s, flow = (age * 0.85 * s) % spacing;
        for (double d = flow; d < l.len; d += spacing) {
            Vec3 p0 = b.start().add(b.dir().scale(d));
            Vec3 p1 = b.start().add(b.dir().scale(Math.min(l.len, d + 0.55 * s)));
            FxDraw.ribbon(vc, p0, p1, 0.5 * s * flick, 1.0F, 0.62F, 0.48F, 0.35F * a * nearFade(l, d));
        }
        // 가슴 코어 섬광 (본인 1인칭에선 눈앞을 가리지 않게 작고 흐리게)
        float pulse = 0.85F + 0.15F * Mth.sin(age * 1.7F);
        double flare = l.firstPerson ? 0.35 : 1.0;
        Vec3 toCam = FxDraw.camera().subtract(b.start());
        FxDraw.disk(vc, b.start(), toCam, 0.45 * s * flare * pulse * l.widthMul, 20, 1.0F, 0.32F, 0.18F, 0.9F * a * (float) flare);
        FxDraw.disk(vc, b.start(), toCam, 0.18 * s * flare * l.widthMul, 16, 1.0F, 0.92F, 0.88F, 0.95F * a * (float) flare);
        // 끝에 닿았으면 착탄 빛
        if (l.reached()) {
            Vec3 tip = b.tip();
            Vec3 tc = FxDraw.camera().subtract(tip);
            FxDraw.disk(vc, tip, tc, 0.6 * s * pulse * l.widthMul, 22, 1.0F, 0.3F, 0.12F, 0.85F * a);
            FxDraw.disk(vc, tip, tc, 0.24 * s * l.widthMul, 16, 1.0F, 0.9F, 0.8F, 0.95F * a);
        }
    }

    // 본인 1인칭: 가슴에서 3칸까지는 투명 → 점점 진하게 (굵은 빔이 화면 아래를 통째로 덮지 않게). 남이 볼 땐 1
    private static float nearFade(LaserDraw l, double dist) {
        return l.firstPerson ? (float) Mth.clamp(dist / 3.0, 0.0, 1.0) : 1F;
    }

    // 벽에 닿은 자리 그을음 (벽면에 붙은 어두운 원)
    private static void drawLaserScorch(VertexConsumer vc, LaserDraw l) {
        if (!l.beam.hitBlock() || !l.reached() || l.beam.face() == null) {
            return;
        }
        Vec3 normal = Vec3.atLowerCornerOf(l.beam.face().getNormal());
        Vec3 c = l.beam.tip().add(normal.scale(0.02));
        double s = com.example.examplemod.combat.LaserGeometry.WIDTH / 0.75;
        FxDraw.disk(vc, c, normal, 0.45 * s, 20, 0.08F, 0.04F, 0.03F, 0.7F * l.alphaMul);
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158F, c3 = c1 + 1F;
        return 1F + c3 * (float) Math.pow(t - 1F, 3) + c1 * (float) Math.pow(t - 1F, 2);
    }
}
