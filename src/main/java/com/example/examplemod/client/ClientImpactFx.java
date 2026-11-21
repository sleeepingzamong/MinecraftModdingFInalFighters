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

    private record SlashLine(Vec3 c, Vec3 u, double len, boolean dark, int start) {
    }

    private record Arc(Vec3 pivot, Vec3 fwd, Vec3 side, int start) {
    }

    private record Grid(Vec3 pos, double yaw, int start) {
    }

    private static final List<Pixel> PIXELS = new ArrayList<>();
    private static final List<Ring> RINGS = new ArrayList<>();
    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final List<SlashLine> SLASHES = new ArrayList<>();
    private static final List<Arc> ARCS = new ArrayList<>();
    private static final List<Grid> GRIDS = new ArrayList<>();
    private static final Map<Integer, Integer> CLONE_SPAWN = new HashMap<>();   // 분신 id → 소환 연출 시작 시각
    private static final Set<Integer> CLONE_SHATTERED = new HashSet<>();        // 이미 부서짐 연출을 낸 분신

    private static final int ARC_LIFE = 8, GRID_LIFE = 6, SLASH_LIFE = 8;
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
                    addSwordArc(e, p.seed);
                }
            }
            case FxS2CPacket.HACKER_GRID -> hackerGrid(pos, p.a, p.seed == 1);
            case FxS2CPacket.HIT_FX -> hitFx(pos, vec, p.seed);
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
    public static void addSwordArc(Entity e, int seed) {
        Random rng = new Random(seed);
        Vec3 look = e.getLookAngle();
        Vec3 fwd = new Vec3(look.x, look.y * 0.5, look.z);
        fwd = fwd.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : fwd.normalize();
        Vec3 right = fwd.cross(UP);
        right = right.lengthSqr() < 1.0E-6 ? new Vec3(1, 0, 0) : right.normalize();
        Vec3 up = right.cross(fwd).normalize();
        // 휘두를 때마다 기울기가 다름 (가로·사선 위·사선 아래)
        double[] tilts = {-32, 18, -12, 38, 0, -45};
        double tilt = Math.toRadians(tilts[rng.nextInt(tilts.length)] + (rng.nextDouble() - 0.5) * 10);
        Vec3 side = right.scale(Math.cos(tilt)).add(up.scale(Math.sin(tilt)));
        if (rng.nextBoolean()) {
            side = side.scale(-1);   // 왼→오 / 오→왼
        }
        Vec3 pivot = e.getEyePosition().add(0, -0.35, 0);
        ARCS.add(new Arc(pivot, fwd, side, now()));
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
    private static void hitFx(Vec3 pos, Vec3 vec, int kind) {
        Vec3 dir = vec.lengthSqr() < 1.0E-6 ? new Vec3(0, 0, 1) : vec.normalize();
        Vec3 back = dir.scale(-1);
        int t = now();
        switch (kind) {
            case FxS2CPacket.HIT_MONKEY -> {   // 금빛 고리
                RINGS.add(new Ring(pos, dir, 1.0F, 0.82F, 0.3F, 0.12, 0.85, 0.12, 0.95F, t, 7));
                for (int i = 0; i < 6; i++) {
                    Vec3 v = back.scale(0.06).add(rand(0.12));
                    ClientSkillFx.spark(pos.x, pos.y, pos.z, v.x, v.y, v.z, 1.0F, 0.82F, 0.3F, 7);
                }
            }
            case FxS2CPacket.HIT_HACKER -> {   // 초록 네모 픽셀
                for (int i = 0; i < 12; i++) {
                    Vec3 v = back.scale(0.05).add(rand(0.1));
                    boolean bright = RNG.nextFloat() < 0.35F;
                    PIXELS.add(new Pixel(pos.add(rand(0.15)), v, bright ? 0.8F : 0.2F, 1.0F, bright ? 0.8F : 0.42F,
                            0.035F + RNG.nextFloat() * 0.035F, 8 + RNG.nextInt(5), 0.0, 0.86));
                }
                FLASHES.add(new Flash(pos, 0.3, 0.3F, 1.0F, 0.5F, 0.7F, t, 2));
            }
            case FxS2CPacket.HIT_SWORDSMAN, FxS2CPacket.HIT_DOJUK -> {   // 베기 선 (검사 파랑 / 도적 검보라)
                Vec3[] uv = FxDraw.basis(dir);
                double a = RNG.nextDouble() * Math.PI;
                Vec3 u = uv[0].scale(Math.cos(a)).add(uv[1].scale(Math.sin(a)));
                SLASHES.add(new SlashLine(pos, u, 1.3, kind == FxS2CPacket.HIT_DOJUK, t));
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
            case FxS2CPacket.HIT_BERSERKER -> {   // 붉은 빛 조각
                for (int i = 0; i < 12; i++) {
                    Vec3 v = dir.scale(0.12 + RNG.nextDouble() * 0.1).add(rand(0.16)).add(0, 0.05, 0);
                    PIXELS.add(new Pixel(pos, v, 1.0F, 0.15F + RNG.nextFloat() * 0.15F, 0.1F, 0.05F + RNG.nextFloat() * 0.03F,
                            9 + RNG.nextInt(5), 0.025, 0.9));
                }
                FLASHES.add(new Flash(pos, 0.4, 1.0F, 0.25F, 0.15F, 0.8F, t, 2));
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
        SLASHES.removeIf(s -> t - s.start() > SLASH_LIFE);
        ARCS.removeIf(a -> t - a.start() > ARC_LIFE);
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
        SLASHES.clear();
        ARCS.clear();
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
                && SLASHES.isEmpty() && ARCS.isEmpty() && GRIDS.isEmpty() && CLONE_SPAWN.isEmpty()) {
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

        // 1) 어두운 것: 도적 베기 그림자
        if (!SLASHES.isEmpty()) {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_TINT);
            for (SlashLine s : SLASHES) {
                if (s.dark()) {
                    drawSlash(vc, s, t, pt, false);
                }
            }
            buffer.endBatch(ModRenderTypes.FX_TINT);
        }

        // 2) 빛: 픽셀, 고리, 번쩍임, 검기, 베기 심, 해커 격자, 분신 스캔선
        {
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.FX_GLOW);
            Vector3f lv = cam.getLeftVector(), uv = cam.getUpVector();
            Vec3 left = new Vec3(lv.x(), lv.y(), lv.z()), up = new Vec3(uv.x(), uv.y(), uv.z());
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
                drawArc(vc, a, t, pt);
            }
            for (SlashLine s : SLASHES) {
                drawSlash(vc, s, t, pt, true);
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

    // 초승달 검기: 몸 앞쪽 호를 따라 가운데 두껍고 양끝 가는 띠. 0.1초 만에 휘둘러지고 0.4초에 걸쳐 바깥으로 번지며 사라짐
    private static void drawArc(VertexConsumer vc, Arc a, int t, float pt) {
        float age = t - a.start() + pt;
        float sweep = Mth.clamp(age / 2F, 0F, 1F);
        float fade = 1F - Mth.clamp((age - 2F) / (ARC_LIFE - 2F), 0F, 1F);
        if (fade <= 0F) {
            return;
        }
        double radius = 1.55 + 0.35 * Mth.clamp(age / ARC_LIFE, 0F, 1F);
        double th0 = Math.toRadians(-75), th1 = Math.toRadians(75);
        int segs = 24;
        for (int i = 0; i < segs; i++) {
            double k0 = (double) i / segs, k1 = (double) (i + 1) / segs;
            if (k0 > sweep) {
                break;
            }
            k1 = Math.min(k1, sweep);
            double a0 = th0 + (th1 - th0) * k0, a1 = th0 + (th1 - th0) * k1;
            double w0 = 0.42 * Math.pow(Math.sin(Math.PI * k0), 0.8), w1 = 0.42 * Math.pow(Math.sin(Math.PI * k1), 0.8);
            Vec3 d0 = a.fwd().scale(Math.cos(a0)).add(a.side().scale(Math.sin(a0)));
            Vec3 d1 = a.fwd().scale(Math.cos(a1)).add(a.side().scale(Math.sin(a1)));
            Vec3 o0 = a.pivot().add(d0.scale(radius)), o1 = a.pivot().add(d1.scale(radius));
            Vec3 i0 = a.pivot().add(d0.scale(radius - w0)), i1 = a.pivot().add(d1.scale(radius - w1));
            FxDraw.quad(vc, i0, o0, o1, i1, 0.25F, 0.55F, 1.0F, 0.55F * fade);                     // 바깥 푸른 빛
            Vec3 c0 = a.pivot().add(d0.scale(radius - w0 * 0.3)), c1 = a.pivot().add(d1.scale(radius - w1 * 0.3));
            FxDraw.quad(vc, c0, o0, o1, c1, 0.8F, 0.92F, 1.0F, 0.85F * fade);                      // 날 끝 하얀 심
        }
    }

    // 베기 선 (평타 타격): 맞은 자리를 비스듬히 가로지르는 짧은 선 — 0.1초에 그어지고 사라짐
    private static void drawSlash(VertexConsumer vc, SlashLine s, int t, float pt, boolean glow) {
        float age = t - s.start() + pt;
        float draw = Mth.clamp(age / 1.5F, 0F, 1F);
        float fade = 1F - Mth.clamp((age - 2F) / (SLASH_LIFE - 2F), 0F, 1F);
        if (fade <= 0F) {
            return;
        }
        Vec3 from = s.c().subtract(s.u().scale(s.len() / 2));
        Vec3 to = from.add(s.u().scale(s.len() * draw));
        int segs = 8;
        for (int i = 0; i < segs; i++) {
            double k0 = (double) i / segs, k1 = (double) (i + 1) / segs;
            Vec3 p0 = from.add(to.subtract(from).scale(k0)), p1 = from.add(to.subtract(from).scale(k1));
            double w0 = Math.pow(Math.sin(Math.PI * k0), 0.7), w1 = Math.pow(Math.sin(Math.PI * k1), 0.7);
            if (!glow) {
                FxDraw.ribbon(vc, p0, p1, 0.2 * w0, 0.2 * w1, 0.12F, 0.04F, 0.18F, 0.85F * fade, 0.85F * fade);
            } else if (s.dark()) {
                FxDraw.ribbon(vc, p0, p1, 0.05 * w0, 0.05 * w1, 0.8F, 0.55F, 1.0F, fade, fade);        // 도적: 보라 심
            } else {
                FxDraw.ribbon(vc, p0, p1, 0.18 * w0, 0.18 * w1, 0.25F, 0.55F, 1.0F, 0.6F * fade, 0.6F * fade);   // 검사: 푸른 빛
                FxDraw.ribbon(vc, p0, p1, 0.05 * w0, 0.05 * w1, 0.85F, 0.95F, 1.0F, fade, fade);
            }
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
