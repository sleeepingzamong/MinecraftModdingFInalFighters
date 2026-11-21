package com.example.examplemod.combat;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

// 사이보그 레이저 빔 선 계산 — 서버 판정(LaserBeamEvents)과 클라 그림(ClientSkillFx)이 똑같이 씀
// (예전엔 판정은 눈높이 직선, 그림은 가슴 높이 평행선이라 0.45칸 어긋났음)
//  - 빔은 가슴 코어에서 나가서 조준점(눈에서 바라본 곳)으로 향함 → 십자선에 맞춘 곳에 정확히 닿음
//  - 벽에 닿으면 멈춤, 판정 굵기 = 보이는 빔 굵기 (지름 0.75칸)
public final class LaserGeometry {

    public static final double RANGE = 30.0;        // 최대 사거리(칸)
    public static final double CHEST_DROP = 0.45;   // 눈보다 이만큼 아래(가슴 코어)에서 발사
    public static final double WIDTH = 1.5;         // 보이는 빔 굵기 = 판정 굵기 (0.75 → 사용자 요청으로 두 배)
    public static final double RADIUS = WIDTH / 2;
    public static final double GROW_SPEED = 3.7;    // 발사 순간 빔이 뻗어 나가는 속도 (칸/틱)
    public static final int CHARGE_TICKS = 40;      // 충전 2초
    public static final int FIRE_TICKS = 60;        // 발사 3초

    public record Beam(Vec3 start, Vec3 dir, double length, boolean hitBlock, Direction face) {
        public Vec3 tip() {
            return start.add(dir.scale(length));
        }

        // 빔이 아직 다 안 뻗었을 때 끝 (발사 후 ageTicks 지남)
        public double grownLength(float ageTicks) {
            return Math.min(length, Math.max(0, ageTicks) * GROW_SPEED);
        }
    }

    private LaserGeometry() {
    }

    public static Beam compute(Level level, Entity owner, Vec3 eye, Vec3 look) {
        Vec3 aimEnd = eye.add(look.scale(RANGE));
        BlockHitResult aim = level.clip(new ClipContext(eye, aimEnd, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        boolean aimHit = aim.getType() != HitResult.Type.MISS;
        Vec3 aimPoint = aimHit ? aim.getLocation() : aimEnd;

        Vec3 start = eye.subtract(0, CHEST_DROP, 0);
        Vec3 dir = aimPoint.subtract(start);
        if (dir.lengthSqr() < 1.0E-6) {
            dir = look;
        }
        dir = dir.normalize();
        // 조준한 벽면까지 확실히 닿도록 살짝 더 길게 찔러 봄
        Vec3 probe = aimHit ? aimPoint.add(dir.scale(0.3)) : aimPoint;
        BlockHitResult hit = level.clip(new ClipContext(start, probe, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        boolean blocked = hit.getType() != HitResult.Type.MISS;
        Vec3 tip = blocked ? hit.getLocation() : aimPoint;
        return new Beam(start, dir, start.distanceTo(tip), blocked, blocked ? hit.getDirection() : null);
    }

    // 엔티티가 빔(길이 len까지)에 닿는지 — 몸 상자를 빔 반지름만큼 부풀려서 선과 만나는지 봄
    public static boolean touches(Beam beam, double len, AABB box) {
        AABB fat = box.inflate(RADIUS);
        Vec3 end = beam.start().add(beam.dir().scale(len));
        return fat.contains(beam.start()) || fat.clip(beam.start(), end).isPresent();
    }

    // 닿는 지점 (불꽃 위치) — 없으면 null
    public static Vec3 touchPoint(Beam beam, double len, AABB box) {
        AABB fat = box.inflate(RADIUS);
        Vec3 end = beam.start().add(beam.dir().scale(len));
        if (fat.contains(beam.start())) {
            return beam.start();
        }
        return fat.clip(beam.start(), end).orElse(null);
    }
}
