package com.example.examplemod.combat;

import com.example.examplemod.entity.LaserBeamEntity;
import com.example.examplemod.network.FxS2CPacket;
import com.example.examplemod.network.ModMessages;
import com.example.examplemod.registry.ModEntities;
import com.example.examplemod.registry.ModSounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// 사이보그 궁극기 레이저: 충전(2초) → 발사(3초). (PlayerTickHub가 매 틱 호출)
// 빔 선은 LaserGeometry (가슴 코어 → 조준점, 벽에서 멈춤) — 클라 그림과 똑같은 선으로 판정.
// 판정 굵기 = 보이는 굵기 0.75칸, 빔이 뻗어 나가는 동안엔 닿은 곳까지만 데미지.
// 빔 그림·착탄 불꽃·맞은 대상 불꽃·반복음은 클라 ClientSkillFx가 (예전 빨간 상자 모델·빨간 가루·하얀 발광 테두리는 뺌)
public class LaserBeamEvents {

    private static final float  DAMAGE = 5.0F;   // 적중당 데미지
    private static final int    HIT_INTERVAL_TICKS = 10;   // 타격 주기 0.5초 → 초당 10 (무적틱에 의존하지 않는 자체 박자)
    private static final int    FADE_TICKS = 6;   // 끝날 때 빔이 가늘어지며 꺼지는 시간 (클라)

    // PlayerTickHub가 매 틱 호출 (이미 조회한 data를 받아 재조회 없음)
    public static void tick(ServerPlayer player, ServerLevel level, PlayerCombatData data) {
        int charge = data.getLaserChargeTicks();
        if (charge > 0) {
            // 충전 중: 발 묶기만, 레이저는 아직
            rootPlayer(player);
            data.setLaserChargeTicks(charge - 1);
            if (charge - 1 == 0) {
                // 충전 끝 → 빔 닻 엔티티 생성 (클라가 이걸 보고 빔을 그림) + 발사음 "쾅-지잉"
                LaserBeamEntity beam = new LaserBeamEntity(ModEntities.LASER_BEAM.get(), level);
                beam.setPos(player.getX(), player.getY(), player.getZ());
                beam.setOwnerUUID(player.getUUID());
                level.addFreshEntity(beam);
                data.setLaserBeamEntityId(beam.getId());
                level.playSound(null, player.getX(), player.getY() + 1.2, player.getZ(),
                        ModSounds.LASER_FIRE.get(), SoundSource.PLAYERS, 3.0F, 1.0F);
            }
            return;
        }

        int left = data.getLaserTicksLeft();
        if (left > 0) {
            fireLaserTick(player, LaserGeometry.FIRE_TICKS - left);
            data.setLaserTicksLeft(left - 1);
            if (left - 1 <= 0) {
                // 발사 종료 → 빔 엔티티 제거 + 클라에 "가늘어지며 꺼짐" 연출 + 꺼지는 소리 "치익"
                Entity beam = level.getEntity(data.getLaserBeamEntityId());
                if (beam != null) {
                    beam.discard();
                }
                data.setLaserBeamEntityId(-1);
                ModMessages.sendToTrackingAndSelf(
                        FxS2CPacket.onEntity(FxS2CPacket.LASER_END, player.getId(), FADE_TICKS, 0), player);
                level.playSound(null, player.getX(), player.getY() + 1.2, player.getZ(),
                        ModSounds.LASER_END.get(), SoundSource.PLAYERS, 2.0F, 1.0F);
            }
        }
    }

    // 제자리 고정 (회전은 그대로 허용)
    private static void rootPlayer(ServerPlayer player) {
        Vec3 v = player.getDeltaMovement();
        player.setDeltaMovement(0.0, v.y, 0.0);
        player.hurtMarked = true;
    }

    private static void fireLaserTick(ServerPlayer player, int ageTicks) {
        ServerLevel level = (ServerLevel) player.level();
        rootPlayer(player);

        LaserGeometry.Beam beam = LaserGeometry.compute(level, player, player.getEyePosition(), player.getLookAngle());
        double len = beam.grownLength(ageTicks + 1);   // 아직 다 안 뻗었으면 닿은 곳까지만
        if (len <= 0.05) {
            return;
        }
        Vec3 end = beam.start().add(beam.dir().scale(len));

        // 빔(굵기 0.75칸)에 몸이 닿은 적에게 데미지 — 0.5초마다
        if (level.getGameTime() % HIT_INTERVAL_TICKS != 0) {
            return;
        }
        AABB region = new AABB(beam.start(), end).inflate(LaserGeometry.RADIUS + 1.0);
        for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, region,
                e -> e.isAlive() && e != player && !e.isAlliedTo(player))) {   // 같은 팀 제외
            if (LaserGeometry.touches(beam, len, t.getBoundingBox())) {
                UltimateGaugeEvents.setUltimateDamage(true);   // 궁극기 데미지 → 시전자 게이지 충전 없음
                t.hurt(player.damageSources().playerAttack(player), DAMAGE);
                UltimateGaugeEvents.setUltimateDamage(false);
            }
        }
    }
}
