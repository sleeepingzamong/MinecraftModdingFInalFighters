package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.entity.CloneEntity;
import com.example.examplemod.network.FxS2CPacket;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

// 연출 3차 (2026-11-15) — 한 번 터지는 착탄·타격 연출 (서버 FxS2CPacket → 여기서 그림)
//  - 리볼버 총알: 몸 = 불꽃 + 금빛 칩 / 블록 = 돌가루 + 불꽃
//  - 손오공 궁 부처: 맞음 = 바닥 금빛 충격파 + 근처 화면 흔들림 / 벽 = 돌가루 + 벽면 고리 / 사라짐 = 금가루가 위로
//    (벽에 남는 자국 — 탄흔·손바닥 — 은 사용자 요청으로 뺌, 2026-11-15)
//  - 사이보그: 분신 소환 스캔선(몸 그리기는 CloneRenderer) + 소멸 때 청록 픽셀로 부서짐 / 부스터 끝 연기·벽 불꽃
//  - 검사 궁 푸른 초승달 검기, 해커 Z 초록 격자 잔상 + 초록 네모 픽셀
//  - 캐릭터별 평타 타격 이펙트 (HitFxEvents)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientImpactFx {

    private static final RandomSource RNG = RandomSource.create();
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static ClientLevel lastLevel;

    // ===== 네모 빛 조각 (픽셀·파편·칩) — 아주 작은 자체 파티클 =====
    private static final class Pixel {
        double x, y, z, px, py, pz, vx, vy, vz;
        final double gravity, drag;
        final float r, g, b, size;
        final int life;
        int age;

        Pixel(Vec3 p, Vec3 v, float r, float g, float b, float size, int life, double gravity, double drag) {
            this.x = this.px = p.x;
            this.y = this.py = p.y;
            this.z = this.pz = p.z;
            this.vx = v.x;
            this.vy = v.y;
            this.vz = v.z;
            this.r = r;
            this.g = g;
            this.b = b;
            this.size = size;
            this.life = life;
            this.gravity = gravity;
            this.drag = drag;
        }
    }

    private record Ring(Vec3 c, Vec3 n, float r, float g, float b, double r0, double r1, double thick, float alpha,
                        int start, int life) {
    }

    private record Flash(Vec3 c, double radius, float r, float g, float b, float alpha, int start, int life) {
    }

    // 휘두른 궤적 (평타 칼·낫·도끼 자국, 검사 궁 초승달) — pivot 중심, fwd(0°)·axis(+90°) 평면의 반지름 radius 호를
    // theta0 → theta1 쪽으로 그음. delay 뒤 시작, from(이미 그어진 비율)에서 sweep 틱 동안 끝까지, life 틱에 사라짐
    private record Arc(Vec3 pivot, Vec3 fwd, Vec3 axis, double radius, double theta0, double theta1,
                       int style, int start, int delay, float from, int sweep, int life) {
    }

    private static final int STYLE_ULT = 0, STYLE_SWORD = 1, STYLE_DOJUK = 2, STYLE_HACKER = 3, STYLE_AXE = 4;
    // 도적 단검 칼자국 반쪽 각도 (다른 무기는 ±60°) — 2026-11-22 사용자 "3분의 1 크기로" → 원래 120°의 1/3인 40°(±20°)
    private static final double DAGGER_HALF_DEG = 20;
    private static final double DAGGER_PULL = 0.3;   // 단검 칼자국을 맞은 몸 표면보다 이만큼 앞(공격자 쪽)에 그림 (몸에 안 가려지게)

    // 사이보그 주먹: 맞은 자리에서 사방으로 튀는 짧은 전기 줄기 (틱마다 모양이 바뀜)
    private record Bolt(Vec3 c, Vec3 dir, int seed, int start, int life) {
    }

    // 해커 낫: 맞은 자리 주변 깨진 화면 조각 (0.1초마다 위치·색이 바뀜)
    private record Glitch(Vec3 c, int seed, int start, int life) {
    }

    private record Grid(Vec3 pos, double yaw, int start) {
    }

    private static final List<Pixel> PIXELS = new ArrayList<>();
    private static final List<Ring> RINGS = new ArrayList<>();
    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final List<Arc> ARCS = new ArrayList<>();
    private static final List<Bolt> BOLTS = new ArrayList<>();
    private static final List<Glitch> GLITCHES = new ArrayList<>();
    private static final List<Grid> GRIDS = new ArrayList<>();
    private static final Map<Integer, Integer> CLONE_SPAWN = new HashMap<>();   // 분신 id → 소환 연출 시작 시각
    private static final Set<Integer> CLONE_SHATTERED = new HashSet<>();        // 이미 부서짐 연출을 낸 분신

    private static final int GRID_LIFE = 6;
    public static final float CLONE_SCAN_TICKS = 8F;   // 분신 스캔 0.4초

    private static int now() {
        return ClientSkillFx.now();
    }

    // ===== 패킷 =====
    public static void handle(FxS2CPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 pos = new Vec3(p.x, p.y, p.z), vec = new Vec3(p.a, p.b, p.c);
        switch (p.type) {
            case FxS2CPacket.BULLET_HIT -> bulletHit(mc, pos, vec, p.seed == 1);
            case FxS2CPacket.BUDDHA -> buddha(mc, pos, vec, p.seed, p.duration);
            case FxS2CPacket.CLONE_SPAWN -> CLONE_SPAWN.put(p.entityId, now());
            case FxS2CPacket.SWORD_ARC -> {
                Entity e = mc.level.getEntity(p.entityId);
                if (e != null) {
                    addSwordArc(e, p.seed, p.duration);
                }
            }
            case FxS2CPacket.HACKER_GRID -> hackerGrid(pos, p.a, p.seed == 1);
            case FxS2CPacket.HIT_FX -> hitFx(mc, pos, vec, p.seed, p.entityId, p.duration);
            default -> {
            }
        }
    }

    // ----- 리볼버 총알 -----
    private static void bulletHit(Minecraft mc, Vec3 pos, Vec3 vec, boolean block) {
        if (block) {
            // (벽에 남는 탄흔은 2026-11-15 사용자 요청으로 뺌 — 맞는 순간의 돌가루·불꽃·번쩍임만)
            Vec3 n = vec.lengthSqr() < 1.0E-6 ? UP : vec.normalize();
            BlockState state = mc.level.getBlockState(BlockPos.containing(pos.subtract(n.scale(0.05))));
            if (!state.isAir()) {
                for (int i = 0; i < 7; i++) {   // 돌가루 (맞은 블록 조각)
                    Vec3 v = n.scale(0.08 + RNG.nextDouble() * 0.1).add(rand(0.08));
                    mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state), pos.x, pos.y, pos.z, v.x, v.y + 0.05, v.z);
                }
            }
            for (int i = 0; i < 4; i++) {
                Vec3 v = n.scale(0.12).add(rand(0.12));
                ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 1.0F, 0.75F, 0.35F, 5);
            }
            FLASHES.add(new Flash(pos.add(n.scale(0.03)), 0.22, 1.0F, 0.8F, 0.45F, 0.8F, now(), 2));
            return;
        }
        // 몸: 맞은 자리 작은 불꽃 + 금빛 칩 (갬블러 타격 이펙트)
        Vec3 back = vec.lengthSqr() < 1.0E-6 ? Vec3.ZERO : vec.normalize().scale(-1);
        for (int i = 0; i < 6; i++) {
            Vec3 v = back.scale(0.1).add(rand(0.14));
            ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 1.0F, 0.6F + RNG.nextFloat() * 0.3F, 0.2F, 6);
        }
        goldChips(pos, back, 5);
        FLASHES.add(new Flash(pos, 0.3, 1.0F, 0.75F, 0.35F, 0.9F, now(), 2));
    }

    private static void goldChips(Vec3 pos, Vec3 back, int count) {
        for (int i = 0; i < count; i++) {
            Vec3 v = back.scale(0.06).add(rand(0.09)).add(0, 0.07 + RNG.nextDouble() * 0.06, 0);
            PIXELS.add(new Pixel(pos, v, 1.0F, 0.82F + RNG.nextFloat() * 0.1F, 0.25F, 0.045F + RNG.nextFloat() * 0.02F,
                    14 + RNG.nextInt(6), 0.018, 0.94));
        }
    }

    // ----- 손오공 궁 부처 -----
    private static void buddha(Minecraft mc, Vec3 pos, Vec3 vec, int kind, int duration) {
        int t = now();
        if (kind == 0) {
            // 맞음: 바닥으로 퍼지는 금빛 충격파 2겹 + 몸 높이 세로 고리 + 불티 + 근처 화면 흔들림
            Vec3 ground = pos.add(0, 0.06, 0);
            RINGS.add(new Ring(ground, UP, 1.0F, 0.82F, 0.3F, 0.5, 5.0, 0.45, 0.95F, t, 14));
            RINGS.add(new Ring(ground, UP, 1.0F, 0.92F, 0.55F, 0.3, 3.2, 0.25, 0.8F, t + 3, 12));
            Vec3 dir = vec.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : vec.normalize();
            RINGS.add(new Ring(pos.add(0, 1.1, 0), dir, 1.0F, 0.85F, 0.4F, 0.3, 2.2, 0.2, 0.85F, t, 10));
            FLASHES.add(new Flash(pos.add(0, 1.0, 0), 1.6, 1.0F, 0.85F, 0.4F, 0.85F, t, 5));
            for (int i = 0; i < 26; i++) {
                double a = Math.PI * 2 * i / 26;
                Vec3 v = new Vec3(Math.cos(a) * 0.35, 0.05 + RNG.nextDouble() * 0.2, Math.sin(a) * 0.35);
                ClientSkillFx.spark(ground.x, ground.y + 0.2, ground.z, v.x, v.y, v.z, 1.0F, 0.8F + RNG.nextFloat() * 0.15F, 0.3F, 12);
            }
            shakeNear(mc, pos, 10.0, 3.2F, 10);
        } else if (kind == 1) {
            // 벽: 돌가루 + 불티 + 벽면에서 퍼지는 고리 + 번쩍임
            // (벽에 3초 남던 금빛 손바닥 자국은 2026-11-15 사용자 요청으로 뺌)
            Vec3 n = vec.lengthSqr() < 1.0E-6 ? UP : vec.normalize();
            RINGS.add(new Ring(pos.add(n.scale(0.04)), n, 1.0F, 0.85F, 0.35F, 0.4, 2.6, 0.3, 0.9F, t, 10));
            FLASHES.add(new Flash(pos.add(n.scale(0.1)), 1.5, 1.0F, 0.85F, 0.4F, 0.9F, t, 4));
            BlockState state = mc.level.getBlockState(BlockPos.containing(pos.subtract(n.scale(0.05))));
            for (int i = 0; i < 22; i++) {
                Vec3 v = n.scale(0.1 + RNG.nextDouble() * 0.15).add(rand(0.15));
                Vec3 at = pos.add(rand(0.9));
                if (!state.isAir()) {
                    mc.level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x, at.y, at.z, v.x, v.y + 0.05, v.z);
                }
                if (i % 2 == 0) {
                    ClientSkillFx.spark(at.x, at.y, at.z, v.x, v.y, v.z, 1.0F, 0.82F, 0.3F, 10);
                }
            }
            shakeNear(mc, pos, 8.0, 2.4F, 8);
        } else {
            // 사라짐: 금가루가 흩어지며 위로 + 은은한 번짐
            FLASHES.add(new Flash(pos.add(0, 0.6, 0), 2.0, 1.0F, 0.85F, 0.45F, 0.6F, t, 7));
            for (int i = 0; i < 40; i++) {
                Vec3 at = pos.add(rand(1.4)).add(0, 0.6, 0);
                ClientSkillFx.spark(at.x, at.y, at.z, (RNG.nextDouble() - 0.5) * 0.06, 0.04 + RNG.nextDouble() * 0.1,
                        (RNG.nextDouble() - 0.5) * 0.06, 1.0F, 0.8F + RNG.nextFloat() * 0.15F, 0.35F, 18 + RNG.nextInt(10));
            }
            for (int i = 0; i < 14; i++) {
                PIXELS.add(new Pixel(pos.add(rand(1.2)).add(0, 0.6, 0), new Vec3(0, 0.03 + RNG.nextDouble() * 0.04, 0),
                        1.0F, 0.85F, 0.35F, 0.05F, 18 + RNG.nextInt(8), -0.002, 0.96));
            }
        }
    }

    // 가까운 사람 화면 흔들림 (부처 착탄) — 거리에 따라 약해짐
    private static void shakeNear(Minecraft mc, Vec3 pos, double range, float strength, int ticks) {
        if (mc.player == null) {
            return;
        }
        double d = mc.player.position().distanceTo(pos);
        if (d < range) {
            float s = strength * (float) (1.0 - d / range);
            ClientSkillFx.handle(new FxS2CPacket(FxS2CPacket.SHAKE, -1, 0, 0, 0, s, 0, 0, ticks, 0));
        }
    }

    // ----- 사이보그 부스터 끝 (ClientMotionTrails가 부름) -----
    static void boosterEnd(Minecraft mc, Vec3 pos, Vec3 dir, int kind) {
        if (kind == 2) {
            // 빗나감: 부스터 꺼지며 연기 피식
            Vec3 back = pos.add(0, 1.0, 0).subtract(dir.scale(0.35));
            for (int i = 0; i < 8; i++) {
                Vec3 v = dir.scale(-0.04).add(rand(0.03)).add(0, 0.03, 0);
                mc.level.addParticle(ParticleTypes.SMOKE, back.x, back.y, back.z, v.x, v.y, v.z);
            }
            mc.level.addParticle(ParticleTypes.LARGE_SMOKE, back.x, back.y, back.z, 0, 0.02, 0);
            for (int i = 0; i < 4; i++) {
                Vec3 v = dir.scale(-0.08).add(rand(0.06));
                ClientSkillFx.spark(back.x, back.y, back.z, v.x, v.y, v.z, 0.35F, 0.9F, 1.0F, 6);
            }
        } else if (kind == 3) {
            // 벽: 부딪힌 벽면에 불꽃이 튐 + 번쩍
            Vec3 n = dir.scale(-1);
            for (int i = 0; i < 18; i++) {
                Vec3 v = n.scale(0.15 + RNG.nextDouble() * 0.15).add(rand(0.2)).add(0, 0.08, 0);
                ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 1.0F, 0.6F + RNG.nextFloat() * 0.3F, 0.2F, 9);
            }
            for (int i = 0; i < 8; i++) {
                Vec3 v = n.scale(0.12).add(rand(0.15));
                ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 0.35F, 0.9F, 1.0F, 7);
            }
            FLASHES.add(new Flash(pos, 0.9, 1.0F, 0.8F, 0.5F, 0.9F, now(), 3));
            for (int i = 0; i < 4; i++) {
                mc.level.addParticle(ParticleTypes.SMOKE, pos.x, pos.y, pos.z, n.x * 0.05, 0.03, n.z * 0.05);
            }
        }
    }

    // ----- 검사 궁 푸른 초승달 검기 (본인은 SwordsmanUltFx가 바로, 남은 서버 중계로) -----
    // 2026-11-21: 무작위 기울기 → Better Combat이 재생 중인 모션(가로 오→왼, 왼쪽 위에서 내려 베기 등)에 맞춤.
    // delay = 칼이 실제로 휘둘러지는 순간까지 (휘두르기 준비 동작 = 공격 쿨의 절반)
    public static void addSwordArc(Entity e, int seed, int delay) {
        Vec3 look = e.getLookAngle();
        Vec3 fwd = new Vec3(look.x, look.y * 0.5, look.z);
        fwd = fwd.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : fwd.normalize();
        ClientSwingInfo.Swing swing = ClientSwingInfo.current(e);
        boolean spin = swing != null && swing.kind() == ClientSwingInfo.Kind.SPIN;
        double half = Math.toRadians(spin ? 180 : 75);
        Vec3 pivot = e.getEyePosition().add(0, -0.35, 0);
        ARCS.add(new Arc(pivot, fwd, swingAxis(fwd, swing, seed), 1.55, half, -half,
                STYLE_ULT, now(), Math.max(0, delay - 1), 0F, 3, 9));
    }

    // 휘두르기가 "시작되는 쪽" 방향 (호의 +90°) — 오른쪽에서 가로로 / 왼쪽 위에서 내려 등
    private static Vec3 swingAxis(Vec3 fwd, ClientSwingInfo.Swing swing, int seed) {
        Vec3 right = fwd.cross(UP);
        right = right.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(fwd).normalize();
        if (swing == null) {   // 모션을 못 읽으면 예전처럼 적당한 기울기
            Random rng = new Random(seed);
            double tilt = Math.toRadians(-25 + rng.nextDouble() * 50);
            Vec3 a = right.scale(Math.cos(tilt)).add(up.scale(Math.sin(tilt)));
            return rng.nextBoolean() ? a : a.scale(-1);
        }
        if (swing.kind() == ClientSwingInfo.Kind.VERTICAL) {
            double lean = Math.toRadians(30) * swing.side();   // 왼쪽 위(-1)·오른쪽 위(+1)·정면(0)에서 내려 벰
            return up.scale(Math.cos(lean)).add(right.scale(Math.sin(lean))).normalize();
        }
        double lift = Math.toRadians(10);   // 가로 베기는 살짝 위에서 시작해 내려오며 지나감
        int side = swing.side() == 0 ? 1 : swing.side();
        return right.scale(side * Math.cos(lift)).add(up.scale(Math.sin(lift))).normalize();
    }

    // 평타 칼자국: 공격자 어깨를 중심으로 "실제 칼이 휘둘러지는 범위"(바라보는 방향 ±60°)를 따라가는 호.
    // 반지름 = 맞은 자리까지 거리, 칼끝이 대상을 지나는 지점까지는 이미 그어진 채로 시작해 끝까지 그어짐
    // (2026-11-21: 예전엔 호 가운데를 맞은 대상에 맞춰서, 시야 가장자리 대상이면 칼이 안 간 곳까지 호가 뻗었음)
    private static void addHitArc(Entity attacker, Vec3 hit, Vec3 dir, int style) {
        Vec3 pivot = attacker != null ? attacker.getEyePosition().add(0, -0.35, 0) : hit.subtract(dir.scale(2.0));
        Vec3 to = hit.subtract(pivot);
        double dist = to.length();
        Vec3 fwd = attacker != null ? attacker.getLookAngle() : (dist < 1.0E-3 ? dir : to.scale(1.0 / dist));
        ClientSwingInfo.Swing swing = ClientSwingInfo.current(attacker);
        if (swing != null && swing.kind() == ClientSwingInfo.Kind.THRUST) {
            swing = new ClientSwingInfo.Swing(ClientSwingInfo.Kind.HORIZONTAL, 1);
        }
        boolean spin = swing != null && swing.kind() == ClientSwingInfo.Kind.SPIN;
        double half = Math.toRadians(spin ? 180 : 60);
        Vec3 axis = swingAxis(fwd, swing, RNG.nextInt());
        // 칼끝이 대상을 지나는 각도 (휘두르는 면 위로 내려 본 위치) → 거기까지는 이미 그어진 상태로 시작
        double hitAngle = Math.atan2(to.dot(axis), to.dot(fwd));
        if (style == STYLE_DOJUK && !spin) {
            // 단검 (2026-11-22 사용자 "궤적이 너무 길어, 단검답게 짧게"): ±60° 대신 맞은 자리를 가운데로 ±28°만 짧게 끊어 벰.
            // 가운데는 실제 휘두름 범위(±60°)를 넘지 않게, 반지름도 단검 거리(최대 3칸)로, 사라지는 것도 조금 빨리
            double h = Math.toRadians(DAGGER_HALF_DEG);
            double c = Mth.clamp(hitAngle, -half + h, half - h);
            float daggerFrom = (float) Mth.clamp((c + h - hitAngle) / (2 * h), 0.15, 0.95);
            // 짧은 칼자국은 거의 다 맞은 자리 근처라 몸속에 들어가 가려지기 쉬움 (2026-11-22 사용자 "적 안으로 들어가서 안 보여")
            // → 반지름 = 맞은 점을 휘두르는 면 위로 내린 거리(면 밖으로 벗어난 높이 성분 제외)에서 DAGGER_PULL만큼 공격자 쪽으로
            //   당겨, 칼자국이 적 몸 바로 앞에 그려지게 함 (퍼지는 것도 0 — drawArc의 STYLE_DOJUK growth)
            double inPlane = Math.sqrt(to.dot(fwd) * to.dot(fwd) + to.dot(axis) * to.dot(axis));
            double r = Mth.clamp(inPlane - DAGGER_PULL, 0.6, 3.0);
            ARCS.add(new Arc(pivot, fwd, axis, r, c + h, c - h, style, now(), 0, daggerFrom, 2, 6));
            return;
        }
        float from = spin ? 0.25F : (float) Mth.clamp((half - hitAngle) / (2 * half), 0.15, 0.95);
        ARCS.add(new Arc(pivot, fwd, axis, Mth.clamp(dist, 1.0, 4.0), half, -half, style, now(), 0, from, 2, 8));
    }

    // ----- 해커 Z 롤백: 떠난 자리 초록 격자 + 흩어지는 픽셀 / 도착한 자리 모여드는 픽셀 -----
    private static void hackerGrid(Vec3 pos, double yaw, boolean arrival) {
        Vec3 center = pos.add(0, 0.9, 0);
        if (!arrival) {
            GRIDS.add(new Grid(pos, yaw, now()));
            for (int i = 0; i < 28; i++) {
                Vec3 at = pos.add((RNG.nextDouble() - 0.5) * 0.7, RNG.nextDouble() * 1.8, (RNG.nextDouble() - 0.5) * 0.7);
                Vec3 out = at.subtract(center).multiply(1, 0.3, 1);
                Vec3 v = (out.lengthSqr() < 1.0E-6 ? rand(0.1) : out.normalize().scale(0.05 + RNG.nextDouble() * 0.1)).add(0, 0.01, 0);
                boolean bright = RNG.nextFloat() < 0.3F;
                PIXELS.add(new Pixel(at, v, bright ? 0.75F : 0.2F, 1.0F, bright ? 0.75F : 0.42F,
                        0.04F + RNG.nextFloat() * 0.04F, 10 + RNG.nextInt(8), 0.0, 0.88));
            }
        } else {
            for (int i = 0; i < 22; i++) {
                double a = RNG.nextDouble() * Math.PI * 2, rr = 0.9 + RNG.nextDouble() * 0.5;
                Vec3 at = pos.add(Math.cos(a) * rr, RNG.nextDouble() * 1.9, Math.sin(a) * rr);
                Vec3 v = center.subtract(at).scale(0.16);
                PIXELS.add(new Pixel(at, v, 0.25F, 1.0F, 0.45F, 0.04F + RNG.nextFloat() * 0.03F, 6, 0.0, 0.85));
            }
            FLASHES.add(new Flash(center, 0.8, 0.3F, 1.0F, 0.5F, 0.6F, now(), 3));
        }
    }

    // ----- 캐릭터별 평타 타격 이펙트 -----
    // 칼·낫·도끼는 실제 휘두른 궤적(Better Combat 모션)을 따라 호를 그림 (2026-11-21, 예전엔 맞은 자리 무작위 직선)
    private static void hitFx(Minecraft mc, Vec3 pos, Vec3 vec, int kind, int attackerId, int victimId) {
        Vec3 dir = vec.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : vec.normalize();
        Vec3 back = dir.scale(-1);
        int t = now();
        Entity attacker = mc.level.getEntity(attackerId);
        switch (kind) {
            case FxS2CPacket.HIT_MONKEY -> {   // 금빛 고리
                RINGS.add(new Ring(pos, dir, 1.0F, 0.82F, 0.3F, 0.12, 0.85, 0.12, 0.95F, t, 7));
                for (int i = 0; i < 6; i++) {
                    Vec3 v = back.scale(0.06).add(rand(0.12));
                    ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 1.0F, 0.82F, 0.3F, 7);
                }
            }
            case FxS2CPacket.HIT_HACKER -> {   // 끊긴 초록 디지털 낫 자국 + 깨진 화면 조각 + 초록 픽셀
                addHitArc(attacker, pos, dir, STYLE_HACKER);
                GLITCHES.add(new Glitch(pos, RNG.nextInt(), t, 7));
                for (int i = 0; i < 18; i++) {
                    Vec3 v = back.scale(0.05).add(rand(0.12));
                    boolean bright = RNG.nextFloat() < 0.35F;
                    PIXELS.add(new Pixel(pos.add(rand(0.2)), v, bright ? 0.8F : 0.2F, 1.0F, bright ? 0.8F : 0.42F,
                            0.04F + RNG.nextFloat() * 0.04F, 9 + RNG.nextInt(6), 0.0, 0.86));
                }
                FLASHES.add(new Flash(pos, 0.45, 0.3F, 1.0F, 0.5F, 0.75F, t, 2));
            }
            case FxS2CPacket.HIT_SWORDSMAN -> {   // 칼 궤적 따라 푸른 칼자국 + 흰 불티
                addHitArc(attacker, pos, dir, STYLE_SWORD);
                for (int i = 0; i < 4; i++) {
                    Vec3 v = back.scale(0.05).add(rand(0.1));
                    ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 0.75F, 0.9F, 1.0F, 6);
                }
            }
            case FxS2CPacket.HIT_DOJUK -> {   // 칼 궤적 따라 검보라 그림자 칼자국 + 보라 불티
                addHitArc(attacker, pos, dir, STYLE_DOJUK);
                for (int i = 0; i < 3; i++) {
                    Vec3 v = back.scale(0.05).add(rand(0.1));
                    ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 0.75F, 0.45F, 1.0F, 6);
                }
            }
            case FxS2CPacket.HIT_CYBORG -> {   // 청록 충격파 2겹 + 사방으로 튀는 전기 줄기 + 불티
                RINGS.add(new Ring(pos, dir, 0.3F, 0.9F, 1.0F, 0.1, 0.95, 0.14, 0.95F, t, 6));
                RINGS.add(new Ring(pos, dir, 0.85F, 1.0F, 1.0F, 0.05, 0.55, 0.08, 0.9F, t, 4));
                BOLTS.add(new Bolt(pos, dir, RNG.nextInt(), t, 5));
                FLASHES.add(new Flash(pos, 0.5, 0.35F, 0.9F, 1.0F, 0.85F, t, 2));
                for (int i = 0; i < 10; i++) {
                    Vec3 v = back.scale(0.08).add(rand(0.16));
                    boolean white = RNG.nextFloat() < 0.3F;
                    ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, white ? 0.9F : 0.35F, white ? 1F : 0.9F, 1.0F, 6 + RNG.nextInt(3));
                }
            }
            case FxS2CPacket.HIT_HAMMER -> {   // 발밑 노란 먼지 고리
                Vec3 ground = pos.add(0, 0.06, 0);
                RINGS.add(new Ring(ground, UP, 1.0F, 0.85F, 0.35F, 0.3, 1.7, 0.22, 0.85F, t, 10));
                for (int i = 0; i < 10; i++) {
                    double ang = Math.PI * 2 * i / 10;
                    Vec3 v = new Vec3(Math.cos(ang) * 0.09, 0.05 + RNG.nextDouble() * 0.05, Math.sin(ang) * 0.09);
                    PIXELS.add(new Pixel(ground.add(0, 0.1, 0), v, 0.85F, 0.7F, 0.35F, 0.06F, 10 + RNG.nextInt(5), 0.012, 0.9));
                }
            }
            case FxS2CPacket.HIT_BERSERKER -> {   // 굵고 붉은 도끼 자국 + 발밑 붉은 충격파 + 큰 붉은 조각 + 맞은 사람 화면 흔들림
                addHitArc(attacker, pos, dir, STYLE_AXE);
                Entity victim = mc.level.getEntity(victimId);
                Vec3 feet = victim != null ? victim.position().add(0, 0.06, 0) : pos.add(0, -1.0, 0);
                RINGS.add(new Ring(feet, UP, 1.0F, 0.2F, 0.1F, 0.3, 2.0, 0.3, 0.85F, t, 10));
                for (int i = 0; i < 16; i++) {
                    Vec3 v = dir.scale(0.12 + RNG.nextDouble() * 0.12).add(rand(0.18)).add(0, 0.07, 0);
                    PIXELS.add(new Pixel(pos, v, 1.0F, 0.12F + RNG.nextFloat() * 0.25F, 0.08F, 0.06F + RNG.nextFloat() * 0.05F,
                            10 + RNG.nextInt(6), 0.03, 0.9));
                }
                FLASHES.add(new Flash(pos, 0.6, 1.0F, 0.25F, 0.12F, 0.85F, t, 3));
                if (mc.player != null && mc.player.getId() == victimId) {
                    ClientSkillFx.handle(new FxS2CPacket(FxS2CPacket.SHAKE, -1, 0, 0, 0, 1.6, 0, 0, 5, 0));
                }
            }
            case FxS2CPacket.HIT_GAMBLER -> {   // 금빛 칩
                goldChips(pos, back, 6);
                FLASHES.add(new Flash(pos, 0.3, 1.0F, 0.85F, 0.4F, 0.8F, t, 2));
            }
            default -> {
            }
        }
    }

    private static Vec3 rand(double s) {
        return new Vec3((RNG.nextDouble() - 0.5) * 2 * s, (RNG.nextDouble() - 0.5) * 2 * s, (RNG.nextDouble() - 0.5) * 2 * s);
    }

    // ===== 분신: 소환 진행도 (CloneRenderer가 물음) — 0~1 스캔 중, 1~1.5 막 끝난 번쩍임, 그 외 -1 =====
    public static float cloneSpawnProgress(int cloneId, float pt) {
        Integer start = CLONE_SPAWN.get(cloneId);
        if (start == null) {
            return -1F;
        }
        float p = (now() - start + pt) / CLONE_SCAN_TICKS;
        return p < 1.5F ? Math.max(0F, p) : -1F;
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
        for (int i = PIXELS.size() - 1; i >= 0; i--) {
            Pixel p = PIXELS.get(i);
            if (++p.age >= p.life) {
                PIXELS.remove(i);
                continue;
            }
            p.px = p.x;
            p.py = p.y;
            p.pz = p.z;
            p.x += p.vx;
            p.y += p.vy;
            p.z += p.vz;
            p.vy -= p.gravity;
            p.vx *= p.drag;
            p.vy *= p.drag;
            p.vz *= p.drag;
        }
        if (PIXELS.size() > 1500) {
            PIXELS.subList(0, PIXELS.size() - 1500).clear();   // 안전장치
        }
        RINGS.removeIf(r -> t - r.start() > r.life());
        FLASHES.removeIf(f -> t - f.start() > f.life());
        ARCS.removeIf(a -> t - a.start() - a.delay() > a.life());
        BOLTS.removeIf(b -> t - b.start() > b.life());
        GLITCHES.removeIf(g -> t - g.start() > g.life());
        GRIDS.removeIf(g -> t - g.start() > GRID_LIFE);
        CLONE_SPAWN.values().removeIf(s -> t - s > 40);

        // 분신 스캔선 불티 + 소멸 직전 청록 픽셀로 부서짐
        Set<Integer> seen = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof CloneEntity clone)) {
                continue;
            }
            seen.add(clone.getId());
            float sp = cloneSpawnProgress(clone.getId(), 0F);
            if (sp >= 0F && sp < 1F) {
                double h = clone.getBbHeight() * sp;
                for (int i = 0; i < 3; i++) {
                    double a = RNG.nextDouble() * Math.PI * 2;
                    ClientSkillFx.spark(clone.getX() + Math.cos(a) * 0.5, clone.getY() + h, clone.getZ() + Math.sin(a) * 0.5,
                            Math.cos(a) * 0.03, 0.01, Math.sin(a) * 0.03, 0.35F, 0.95F, 1.0F, 6);
                }
            }
            if (clone.isDeadOrDying() && clone.getGlitchTicks() >= CloneEntity.GLITCH_TICKS - 2
                    && CLONE_SHATTERED.add(clone.getId())) {
                shatterClone(clone);
            }
        }
        if (t % 40 == 0) {
            CLONE_SHATTERED.retainAll(seen);
        }
    }

    private static void shatterClone(CloneEntity clone) {
        Vec3 base = clone.position();
        Vec3 center = base.add(0, 0.9, 0);
        for (int i = 0; i < 44; i++) {
            Vec3 at = base.add((RNG.nextDouble() - 0.5) * 0.7, RNG.nextDouble() * 1.85, (RNG.nextDouble() - 0.5) * 0.7);
            Vec3 out = at.subtract(center);
            Vec3 v = (out.lengthSqr() < 1.0E-6 ? rand(0.1) : out.normalize().scale(0.06 + RNG.nextDouble() * 0.1)).add(0, 0.04, 0);
            boolean white = RNG.nextFloat() < 0.3F;
            PIXELS.add(new Pixel(at, v, white ? 0.9F : 0.25F, white ? 1.0F : 0.92F, 1.0F,
                    0.045F + RNG.nextFloat() * 0.04F, 14 + RNG.nextInt(9), 0.012, 0.9));
        }
        FLASHES.add(new Flash(center, 1.1, 0.4F, 0.95F, 1.0F, 0.7F, now(), 3));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
        lastLevel = null;
    }

    private static void clearAll() {
        PIXELS.clear();
        RINGS.clear();
        FLASHES.clear();
        ARCS.clear();
        BOLTS.clear();
        GLITCHES.clear();
        GRIDS.clear();
        CLONE_SPAWN.clear();
        CLONE_SHATTERED.clear();
    }

    // ===== 그리기 (엔티티·파티클 다 그린 뒤) =====
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        if (PIXELS.isEmpty() && RINGS.isEmpty() && FLASHES.isEmpty()
                && ARCS.isEmpty() && BOLTS.isEmpty() && GLITCHES.isEmpty() && GRIDS.isEmpty() && CLONE_SPAWN.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        float pt = event.getPartialTick();
        Camera cam = event.getCamera();
        FxDraw.begin(event.getPoseStack(), cam.getPosition());
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        int t = now();

        Vector3f lv = cam.getLeftVector(), uv = cam.getUpVector();
        Vec3 left = new Vec3(lv.x(), lv.y(), lv.z()), up = new Vec3(uv.x(), uv.y(), uv.z());

        // 1) 어두운 것: 도적·광전사 칼자국 그림자, 해커 깨진 화면 조각
        if (!ARCS.isEmpty() || !GLITCHES.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_TINT);
            for (Arc a : ARCS) {
                drawArc(vc, a, t, pt, true);
            }
            for (Glitch g : GLITCHES) {
                drawGlitch(vc, g, t, left, up);
            }
            buffer.endBatch(ModRenderTypes.FX_TINT);
        }

        // 2) 빛: 픽셀, 고리, 번쩍임, 칼자국·검기, 전기 줄기, 해커 격자, 분신 스캔선
        {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_GLOW);
            for (Pixel p : PIXELS) {
                float k = (p.age + pt) / p.life;
                float a = k < 0.6F ? 1F : 1F - (k - 0.6F) / 0.4F;
                Vec3 c = new Vec3(Mth.lerp(pt, p.px, p.x), Mth.lerp(pt, p.py, p.y), Mth.lerp(pt, p.pz, p.z));
                Vec3 l = left.scale(p.size), u = up.scale(p.size);
                FxDraw.quad(vc, c.add(l).subtract(u), c.subtract(l).subtract(u), c.subtract(l).add(u), c.add(l).add(u),
                        p.r, p.g, p.b, 0.95F * a);
            }
            for (Ring r : RINGS) {
                float age = t - r.start() + pt;
                if (age < 0) {
                    continue;
                }
                float k = Mth.clamp(age / r.life(), 0F, 1F);
                double radius = r.r0() + (r.r1() - r.r0()) * (1 - (1 - k) * (1 - k));
                FxDraw.ring(vc, r.c(), r.n(), radius, r.thick() * (1 - k) + 0.04, 48, r.r(), r.g(), r.b(), r.alpha() * (1 - k));
            }
            for (Flash f : FLASHES) {
                float age = t - f.start() + pt;
                float k = Mth.clamp(age / f.life(), 0F, 1F);
                Vec3 toCam = cam.getPosition().subtract(f.c());
                FxDraw.disk(vc, f.c(), toCam, f.radius() * (0.7 + 0.3 * k), 18, f.r(), f.g(), f.b(), f.alpha() * (1 - k));
            }
            for (Arc a : ARCS) {
                drawArc(vc, a, t, pt, false);
            }
            for (Bolt b : BOLTS) {
                drawBolt(vc, b, t, pt);
            }
            for (Grid g : GRIDS) {
                drawGrid(vc, g, t, pt);
            }
            for (Map.Entry<Integer, Integer> e : CLONE_SPAWN.entrySet()) {
                float sp = cloneSpawnProgress(e.getKey(), pt);
                if (sp < 0F || sp >= 1F || !(mc.level.getEntity(e.getKey()) instanceof CloneEntity clone)) {
                    continue;
                }
                Vec3 base = clone.getPosition(pt);
                Vec3 c = base.add(0, clone.getBbHeight() * sp, 0);
                FxDraw.ring(vc, c, UP, 0.55, 0.07, 40, 0.35F, 0.95F, 1.0F, 0.95F);
                FxDraw.disk(vc, c, UP, 0.6, 24, 0.3F, 0.9F, 1.0F, 0.3F);
                FxDraw.ring(vc, base.add(0, 0.04, 0), UP, 0.7 + 0.15 * sp, 0.06, 40, 0.3F, 0.9F, 1.0F, 0.7F * (1 - sp));   // 바닥 원
            }
            buffer.endBatch(ModRenderTypes.FX_GLOW);
        }
    }

    // 휘두른 궤적: 호를 따라 가운데 두껍고 양끝 가는 띠. 칼끝이 지나간 데까지만 그려지고,
    // 막 지나간 쪽이 밝고 지나온 꼬리 쪽은 흐림. 다 그어지면 짧게 사라짐.
    // 띠는 항상 카메라를 향함 (2026-11-21: 예전엔 휘두르는 면에 납작하게 깔아서, 세로 베기는 휘두르는 사람 눈에
    //  옆면만 보여 안 보였고 왼→오 베기는 기울어 이상하게 보였음). 궤적(곡선·방향)은 그대로
    // tintPass = 어두운 그림자 층(도적·광전사), 아니면 빛 층. 스타일마다 굵기·색이 다름
    private static void drawArc(VertexConsumer vc, Arc a, int t, float pt, boolean tintPass) {
        boolean hasTint = a.style() == STYLE_DOJUK || a.style() == STYLE_AXE;
        if (tintPass && !hasTint) {
            return;
        }
        float age = t - a.start() - a.delay() + pt;
        if (age < 0F) {
            return;
        }
        float prog = a.from() + (1F - a.from()) * Mth.clamp(age / a.sweep(), 0F, 1F);
        float fade = 1F - Mth.clamp((age - a.sweep()) / Math.max(1F, a.life() - a.sweep()), 0F, 1F);
        if (fade <= 0F) {
            return;
        }
        double width, growth;   // 가장 굵은 가운데 두께 (2026-11-21 사용자 "두께는 얇게" → 절반쯤으로, 도끼만 조금 더 굵게)
        switch (a.style()) {
            case STYLE_ULT -> { width = 0.2; growth = 0.35; }
            case STYLE_AXE -> { width = 0.26; growth = 0.12; }
            case STYLE_HACKER -> { width = 0.15; growth = 0.15; }
            case STYLE_DOJUK -> { width = 0.18; growth = 0.0; }    // 2026-11-22 "두께 1.4배"(0.13 → 0.18), 퍼지며 몸속으로 들어가지 않게 0
            default -> { width = 0.12; growth = 0.15; }
        }
        double radius = a.radius() + growth * Mth.clamp(age / a.life(), 0F, 1F);
        double span = Math.abs(a.theta1() - a.theta0());
        int segs = Math.max(16, (int) (span / Math.toRadians(5)));
        for (int i = 0; i < segs; i++) {
            double k0 = (double) i / segs, k1 = (double) (i + 1) / segs;
            if (k0 > prog) {
                break;
            }
            k1 = Math.min(k1, prog);
            if (a.style() == STYLE_HACKER && (i + a.start()) % 5 == 4) {
                continue;   // 해커: 군데군데 끊긴 디지털 칼자국
            }
            float trail0 = (float) (0.35 + 0.65 * k0 / prog), trail1 = (float) (0.35 + 0.65 * k1 / prog);   // 막 지나간 쪽이 밝음
            double a0 = a.theta0() + (a.theta1() - a.theta0()) * k0, a1 = a.theta0() + (a.theta1() - a.theta0()) * k1;
            double w0 = width * Math.pow(Math.sin(Math.PI * k0), 0.8), w1 = width * Math.pow(Math.sin(Math.PI * k1), 0.8);
            Vec3 d0 = a.fwd().scale(Math.cos(a0)).add(a.axis().scale(Math.sin(a0)));
            Vec3 d1 = a.fwd().scale(Math.cos(a1)).add(a.axis().scale(Math.sin(a1)));
            double r = radius;
            if (a.style() == STYLE_HACKER) {   // 칸마다 살짝 어긋남 (화면 깨진 느낌)
                r += ((i * 7919 + a.start()) % 3 - 1) * 0.05;
            }
            Vec3 p0 = a.pivot().add(d0.scale(r)), p1 = a.pivot().add(d1.scale(r));   // 칼끝이 지나간 길
            float f0 = fade * trail0, f1 = fade * trail1;
            switch (a.style()) {
                case STYLE_DOJUK -> {
                    if (tintPass) {
                        FxDraw.ribbon(vc, p0, p1, w0, w1, 0.12F, 0.04F, 0.18F, 0.82F * f0, 0.82F * f1);           // 검보라 그림자
                    } else {
                        FxDraw.ribbon(vc, p0, p1, w0 * 0.22, w1 * 0.22, 0.8F, 0.55F, 1.0F, 0.9F * f0, 0.9F * f1);  // 보라 날 끝
                    }
                }
                case STYLE_AXE -> {
                    if (tintPass) {
                        FxDraw.ribbon(vc, p0, p1, w0, w1, 0.32F, 0.02F, 0.02F, 0.55F * f0, 0.55F * f1);           // 어두운 핏빛 바탕
                    } else {
                        FxDraw.ribbon(vc, p0, p1, w0 * 0.85, w1 * 0.85, 0.9F, 0.1F, 0.06F, 0.55F * f0, 0.55F * f1); // 붉은 빛
                        FxDraw.ribbon(vc, p0, p1, w0 * 0.25, w1 * 0.25, 1.0F, 0.45F, 0.2F, 0.95F * f0, 0.95F * f1); // 주황빛 날 끝
                    }
                }
                case STYLE_HACKER -> {
                    FxDraw.ribbon(vc, p0, p1, w0, w1, 0.2F, 1.0F, 0.45F, 0.5F * f0, 0.5F * f1);
                    FxDraw.ribbon(vc, p0, p1, w0 * 0.3, w1 * 0.3, 0.75F, 1.0F, 0.8F, 0.85F * f0, 0.85F * f1);
                }
                default -> {   // 검사 평타·검사 궁: 푸른 빛 + 하얀 날 끝
                    FxDraw.ribbon(vc, p0, p1, w0, w1, 0.25F, 0.55F, 1.0F, 0.55F * f0, 0.55F * f1);
                    FxDraw.ribbon(vc, p0, p1, w0 * 0.3, w1 * 0.3, 0.8F, 0.92F, 1.0F, 0.85F * f0, 0.85F * f1);
                }
            }
        }
    }

    // 사이보그 주먹 전기 줄기: 맞은 자리에서 주먹 방향에 수직으로 4갈래, 0.05초마다 모양이 바뀌며 짧아짐
    private static void drawBolt(VertexConsumer vc, Bolt b, int t, float pt) {
        float age = t - b.start() + pt;
        float fade = 1F - Mth.clamp(age / b.life(), 0F, 1F);
        if (fade <= 0F) {
            return;
        }
        Vec3[] uv = FxDraw.basis(b.dir());
        Random rng = new Random(b.seed() * 31L + (t - b.start()) * 977L);
        for (int k = 0; k < 4; k++) {
            double ang = Math.PI / 2 * k + rng.nextDouble() * 0.9;
            Vec3 out = uv[0].scale(Math.cos(ang)).add(uv[1].scale(Math.sin(ang)));
            double len = (0.45 + rng.nextDouble() * 0.4) * (0.6 + 0.4 * fade);
            Vec3 prev = b.c();
            int segs = 4;
            for (int s = 1; s <= segs; s++) {
                Vec3 p = b.c().add(out.scale(len * s / segs));
                if (s < segs) {
                    p = p.add(uv[0].scale((rng.nextDouble() - 0.5) * 0.14)).add(uv[1].scale((rng.nextDouble() - 0.5) * 0.14))
                            .add(b.dir().scale((rng.nextDouble() - 0.5) * 0.1));
                }
                FxDraw.ribbon(vc, prev, p, 0.08, 0.3F, 0.85F, 1.0F, 0.45F * fade);   // 청록 번짐
                FxDraw.ribbon(vc, prev, p, 0.025, 0.85F, 1.0F, 1.0F, 0.95F * fade);  // 하얀 심
                prev = p;
            }
        }
    }

    // 해커 낫 깨진 화면 조각: 맞은 자리 주변 초록·흰·검은 사각형이 0.1초마다 자리를 바꾸며 깜빡이다 사라짐
    private static void drawGlitch(VertexConsumer vc, Glitch g, int t, Vec3 left, Vec3 up) {
        float k = Mth.clamp((float) (t - g.start()) / g.life(), 0F, 1F);
        if (k >= 1F) {
            return;
        }
        Random rng = new Random(g.seed() * 131L + ((t - g.start()) / 2) * 7349L);
        float[][] colors = {{0.2F, 1F, 0.45F}, {0.85F, 1F, 0.9F}, {0.02F, 0.06F, 0.03F}, {0.2F, 1F, 0.45F}};
        int count = 6 + rng.nextInt(4);
        for (int i = 0; i < count; i++) {
            Vec3 c = g.c().add((rng.nextDouble() - 0.5) * 1.0, (rng.nextDouble() - 0.5) * 0.9, (rng.nextDouble() - 0.5) * 1.0);
            double bw = 0.05 + rng.nextDouble() * 0.22, bh = 0.025 + rng.nextDouble() * 0.07;
            float[] col = colors[rng.nextInt(colors.length)];
            Vec3 lw = left.scale(bw / 2), uh = up.scale(bh / 2);
            FxDraw.quad(vc, c.add(lw).subtract(uh), c.subtract(lw).subtract(uh), c.subtract(lw).add(uh), c.add(lw).add(uh),
                    col[0], col[1], col[2], 0.85F * (1F - k));
        }
        if (rng.nextFloat() < 0.5F) {   // 가끔 가로지르는 노이즈 띠
            Vec3 c = g.c().add(0, (rng.nextDouble() - 0.5) * 0.8, 0);
            Vec3 lw = left.scale(0.55), uh = up.scale(0.02 + rng.nextDouble() * 0.03);
            FxDraw.quad(vc, c.add(lw).subtract(uh), c.subtract(lw).subtract(uh), c.subtract(lw).add(uh), c.add(lw).add(uh),
                    0.2F, 1F, 0.45F, 0.6F * (1F - k));
        }
    }

    // 해커 격자 잔상: 사람 크기 상자 모양 초록 격자 — 0.3초 동안 깜빡이며 사라짐
    private static void drawGrid(VertexConsumer vc, Grid g, int t, float pt) {
        float age = t - g.start() + pt;
        float fade = 1F - Mth.clamp(age / GRID_LIFE, 0F, 1F);
        float flicker = ((t + g.start()) % 2 == 0) ? 1F : 0.65F;
        float a = 0.9F * fade * flicker;
        if (a <= 0.01F) {
            return;
        }
        double hw = 0.32, h = 1.85;
        Vec3 f = new Vec3(-Math.sin(g.yaw()), 0, Math.cos(g.yaw())), r = new Vec3(-Math.cos(g.yaw()), 0, -Math.sin(g.yaw()));
        Vec3 base = g.pos();
        Vec3[] corners = {
                base.add(f.scale(hw)).add(r.scale(hw)), base.add(f.scale(hw)).subtract(r.scale(hw)),
                base.subtract(f.scale(hw)).subtract(r.scale(hw)), base.subtract(f.scale(hw)).add(r.scale(hw))};
        double w = 0.025;
        // 가로 고리 5줄
        for (int k = 0; k <= 4; k++) {
            double y = h * k / 4;
            for (int i = 0; i < 4; i++) {
                FxDraw.ribbon(vc, corners[i].add(0, y, 0), corners[(i + 1) % 4].add(0, y, 0), w, 0.25F, 1.0F, 0.45F, a);
            }
        }
        // 세로 모서리 + 면 가운데 세로줄
        for (int i = 0; i < 4; i++) {
            FxDraw.ribbon(vc, corners[i], corners[i].add(0, h, 0), w, 0.25F, 1.0F, 0.45F, a);
            Vec3 mid = corners[i].add(corners[(i + 1) % 4]).scale(0.5);
            FxDraw.ribbon(vc, mid, mid.add(0, h, 0), w * 0.8, 0.25F, 1.0F, 0.45F, a * 0.7F);
        }
    }
}
