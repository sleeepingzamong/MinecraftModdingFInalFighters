package com.example.examplemod.entity;

import com.example.examplemod.combat.BlessingEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// 신전 맵 기믹 "가호" (2026-11-21) — 흰 대리석 제단 위에 떠서 도는 흰 결정 + 엇갈려 도는 금 고리 2개.
// 결정이 맺혀 있을 때 2칸 안으로 다가온 사람(가장 가까운 1명)에게 보호막(흡수)을 주고,
// 결정은 사라졌다가 30초 뒤 다시 맺힘 (금 고리는 그대로 남아 계속 돎).
//   God 태그 없음: 흡수 III 15초 = /effect give @s minecraft:absorption 15 2 false (보호막 12 = 하트 6칸)
//   God 태그 있음: 흡수 V 30초  = /effect give @s minecraft:absorption 30 4 false (보호막 20 = 하트 10칸)
// 맵에 놓기: 제단 윗면에 서서 /summon examplemod:blessing ~ ~ ~   (치우기: /kill @e[type=examplemod:blessing])
// 몸체·빛기둥·흡수·보호막 연출은 클라 ClientBlessingFx가 그림 (렌더러는 빈 껍데기), 보호막 상태 추적은 BlessingEvents
public class BlessingEntity extends Entity {

    public static final double CRYSTAL_Y = 1.1;       // 결정 중심 높이 (소환 위치 = 제단 윗면 기준)
    public static final double RANGE = 2.0;           // 받는 거리: 결정 중심 ~ 몸(히트박스)의 가장 가까운 점
    public static final int RESPAWN_TICKS = 30 * 20;  // 받은 뒤 결정이 다시 맺히기까지 (2026-11-22 사용자 요청 45초 → 30초)
    public static final int NORMAL_SECONDS = 15, NORMAL_AMP = 2;
    public static final int GOD_SECONDS = 30, GOD_AMP = 4;
    public static final String GOD_TAG = "God";       // /tag <이름> add God

    // 결정이 다시 맺히는 게임 시각 (이 시각 이후면 맺혀 있음, 0 = 처음부터 맺혀 있음)
    // 클라가 이걸로 결정 사라짐·3초 전 빛 모임·다시 맺힘을 그림
    private static final EntityDataAccessor<Integer> DATA_READY_AT =
            SynchedEntityData.defineId(BlessingEntity.class, EntityDataSerializers.INT);

    private boolean announced = true;   // 다시 맺힌 순간 소리를 냈는지 (서버만)

    public BlessingEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_READY_AT, 0);
    }

    public int readyAt() {
        return this.entityData.get(DATA_READY_AT);
    }

    public boolean isReady() {
        return this.level().getGameTime() >= readyAt();
    }

    public Vec3 crystalCenter() {
        return this.position().add(0, CRYSTAL_Y, 0);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(this.level() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        if (now < readyAt()) {
            return;
        }
        Vec3 c = crystalCenter();
        if (!announced) {
            announced = true;
            BlessingEvents.onReformed(level, c);
        }
        ServerPlayer best = null;
        double bestD = RANGE * RANGE;
        for (ServerPlayer p : level.players()) {
            // 크리에이티브는 못 받음 — 맵 꾸미다가·소환하자마자 소환한 사람이 먹어 버리지 않게 (테스트는 서바이벌·모험 모드)
            if (p.isSpectator() || p.isCreative() || !p.isAlive()) {
                continue;
            }
            double d = distSqr(c, p.getBoundingBox());
            if (d <= bestD) {
                bestD = d;
                best = p;
            }
        }
        if (best != null) {
            this.entityData.set(DATA_READY_AT, (int) (now + RESPAWN_TICKS));
            announced = false;
            BlessingEvents.grant(best, this, level, c);
        }
    }

    // 점 p에서 상자까지 가장 가까운 거리의 제곱 (상자 안이면 0)
    private static double distSqr(Vec3 p, AABB box) {
        double dx = Math.max(Math.max(box.minX - p.x, 0), p.x - box.maxX);
        double dy = Math.max(Math.max(box.minY - p.y, 0), p.y - box.maxY);
        double dz = Math.max(Math.max(box.minZ - p.z, 0), p.z - box.maxZ);
        return dx * dx + dy * dy + dz * dz;
    }

    // 맵 장치라 맞지도, 밀리지도, 불붙지도 않음
    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    // 저장은 "남은 재생성 틱"으로 (맵을 다른 월드로 옮겨도 시간이 꼬이지 않게)
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        int left = Math.max(0, Math.min(RESPAWN_TICKS, tag.getInt("Recharge")));
        this.entityData.set(DATA_READY_AT, left > 0 ? (int) (this.level().getGameTime() + left) : 0);
        this.announced = left <= 0;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Recharge", (int) Math.max(0, readyAt() - this.level().getGameTime()));
    }
}
