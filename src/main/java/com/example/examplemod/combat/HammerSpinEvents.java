package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.item.HammerItem;
import com.example.examplemod.network.HammerSpinS2CPacket;
import com.example.examplemod.network.ModMessages;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 해머 X — 회전 베기: 매초 주변 원 범위 데미지 + 스태미나 1 소모 (회복 정지)
// 실제 방향(yaw)은 안 건드림 — 회전은 클라이언트가 모델 렌더링만 돌려서 표현 (HammerSpinRenderEvents)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class HammerSpinEvents {

    private static final float KNOCKBACK_MULTIPLIER = 0.1F;   // 회전 베기 넉백 배율 (최소한만)

    // 회전 베기 데미지 적용 중 표시 — 넉백 이벤트에서 이 타격만 골라내기 위한 스위치
    private static boolean spinDamageInProgress = false;

    @SubscribeEvent
    public static void onKnockback(LivingKnockBackEvent event) {
        if (spinDamageInProgress) {
            event.setStrength(event.getOriginalStrength() * KNOCKBACK_MULTIPLIER);
        }
    }

    // 회전 베기 중에는 평타 불가 (회전 자체 타격만 유효)
    @SubscribeEvent
    public static void onAttackEntity(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isSpinning(player)) {
            event.setCanceled(true);
        }
    }

    private static final double RADIUS = 3.5;               // 데미지 반경 (블록)
    private static final float DAMAGE_PER_HIT = 4.0F;       // 타격당 데미지 (0.4초마다 → 초당 10 유지)
    private static final int DAMAGE_INTERVAL_TICKS = 8;     // 타격 주기 (8틱 = 0.4초, 회전 2.5바퀴에 비례)
    private static final int STAMINA_PER_SECOND = 1;        // 초당 스태미나 소모 (타격 주기와 무관)
    private static final int STOP_COOLDOWN_TICKS = 20;      // 종료 후 재사용 쿨타임 (연타 토글 방지)

    // 회전 시작 (HammerSkills.useSkill2에서 호출 — 스태미나 1은 SkillManager가 이미 소모함)
    public static void startSpin(ServerPlayer player, PlayerCombatData data) {
        data.setHammerSpinning(true);
        data.setHammerSpinTimer(0);
        ModMessages.sendToTrackingAndSelf(new HammerSpinS2CPacket(player.getId(), true), player);
        if (player.level() instanceof ServerLevel level) {
            doSpinDamage(player, level);   // 시작 즉시 1회 타격
        }
    }

    public static void stopSpin(ServerPlayer player, PlayerCombatData data) {
        data.setHammerSpinning(false);
        data.setHammerSpinTimer(0);
        ModMessages.sendToTrackingAndSelf(new HammerSpinS2CPacket(player.getId(), false), player);
        // 종료 시점부터 1초 쿨타임 (HUD 스킬 칸에도 카운트다운이 보이게 클라에 알림)
        SkillManager.applyCooldown(player, SkillType.SKILL_2, STOP_COOLDOWN_TICKS);
    }

    // X 재입력 토글: 회전 중이었으면 종료하고 true (SkillManager가 자원 소모 전에 호출)
    public static boolean toggleOff(ServerPlayer player) {
        return player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).map(data -> {
            if (!data.isHammerSpinning()) {
                return false;
            }
            stopSpin(player, data);
            return true;
        }).orElse(false);
    }

    public static boolean isSpinning(ServerPlayer player) {
        return player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA)
                .map(PlayerCombatData::isHammerSpinning)
                .orElse(false);
    }

    // 회전 중 죽으면 즉시 종료 — "꺼짐" 패킷을 못 받은 클라이언트에서 시체가 계속 도는 버그 방지
    @SubscribeEvent
    public static void onDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            toggleOff(player);
        }
    }

    // PlayerTickHub가 매 틱 호출
    public static void tick(ServerPlayer player, ServerLevel level, PlayerCombatData data) {
        if (!data.isHammerSpinning()) {
            return;
        }

        // 망치를 놓거나 스턴에 걸리면 즉시 종료 (스턴 중엔 공격 불가)
        if (!(player.getMainHandItem().getItem() instanceof HammerItem) || StunManager.isStunned(player)) {
            stopSpin(player, data);
            return;
        }

        // 회전 중 이동속도 +20% (신속 I — 매 틱 갱신, 회전이 끝나면 곧 사라짐. 아이콘 표시)
        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 12, 0, false, false, true));

        // 타격: 게임시간 기준 일정 주기 (스태미나 주기와 완전 분리 — 박자 균일)
        if (level.getGameTime() % DAMAGE_INTERVAL_TICKS == 0) {
            doSpinDamage(player, level);
        }

        int timer = data.getHammerSpinTimer() + 1;
        if (timer >= 20) {   // 1초 경계: 스태미나 정산
            timer = 0;

            // 스태미나 1 소모 — 부족하면 종료
            if (data.getStamina() < STAMINA_PER_SECOND) {
                stopSpin(player, data);
                return;
            }
            data.setStamina(data.getStamina() - STAMINA_PER_SECOND);
            CombatSync.syncStats(player);

            // 방금 소모로 0이 됐으면 종료
            if (data.getStamina() <= 0) {
                stopSpin(player, data);
                return;
            }
        }
        data.setHammerSpinTimer(timer);
    }

    private static void doSpinDamage(ServerPlayer player, ServerLevel level) {
        AABB box = player.getBoundingBox().inflate(RADIUS, 1.5, RADIUS);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e != player && e.isAlive() && !e.isAlliedTo(player))) {   // 같은 팀 제외
            double dx = target.getX() - player.getX();
            double dz = target.getZ() - player.getZ();
            if (dx * dx + dz * dz <= RADIUS * RADIUS) {
                // 바닐라 피격 무적(약 1초)이 짧은 간격 타격을 씹는 것 방지
                target.invulnerableTime = 0;
                spinDamageInProgress = true;   // 넉백 이벤트가 이 타격을 알아보게
                target.hurt(level.damageSources().playerAttack(player), DAMAGE_PER_HIT);
                spinDamageInProgress = false;
            }
        }

        // 한 바퀴마다 묵직한 "후웅" (2026-11-22, 바닐라 휘두르기 소리 대신 — 높이를 살짝씩 달리해 기계적으로 안 들리게)
        // + 데미지 반경 가장자리에 칼바람 파티클 링 (보이는 링 = 실제 판정 범위)
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                com.example.examplemod.registry.ModSounds.HAMMER_SPIN.get(), SoundSource.PLAYERS, 1.0F,
                0.94F + player.getRandom().nextFloat() * 0.12F);
        for (int i = 0; i < 12; i++) {
            double angle = Math.PI * 2.0 * i / 12.0;
            level.sendParticles(ParticleTypes.SWEEP_ATTACK,
                    player.getX() + Math.cos(angle) * RADIUS,
                    player.getY() + 1.0,
                    player.getZ() + Math.sin(angle) * RADIUS,
                    1, 0, 0, 0, 0);
        }
    }
}
