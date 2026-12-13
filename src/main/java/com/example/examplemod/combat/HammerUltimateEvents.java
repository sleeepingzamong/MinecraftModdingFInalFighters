package com.example.examplemod.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 해머 궁 "대지 균열": 시전 0.5초 후(내려찍는 순간) 전방 부채꼴 바닥이 갈라지며
// 범위 안 적에게 데미지 + 스턴(3초, 공격당하면 깨어남)
public class HammerUltimateEvents {

    // ==================== 튜닝 상수 ====================
    private static final int IMPACT_DELAY_TICKS = 10;   // 시전 후 발동까지 (10틱 = 0.5초)
    private static final double RANGE = 14.0;           // 균열 길이 (블록)
    private static final double CONE_COS = 0.7071;      // 부채꼴 폭 (cos45° = 총 90도)
    private static final float DAMAGE = 8.0F;           // 균열 데미지
    private static final int STUN_TICKS = 60;           // 스턴 3초 (공격당하면 해제)
    // =================================================

    private static final int CAST_LOCK_TICKS = 30;      // 시전 경직 (시전 모션 1.5초와 동일)
    private static final int CAST_SLOW_AMP = 6;         // 경직 중 구속 세기 (VII — 이동 거의 불가)
    private static final int CAST_SLOW_TAIL = 4;        // 경직 마지막 틱에 걸리는 구속 길이 (경직이 풀린 뒤 0.15초쯤 더 느림)

    private static final Map<UUID, Long> PENDING = new HashMap<>();   // 시전자 → 균열 발동 예정 시각
    private static final Map<UUID, Long> CASTING = new HashMap<>();   // 시전자 → 시전 경직 종료 시각

    // HammerSkills.useUltimate가 호출
    public static void schedule(ServerPlayer player) {
        long now = player.level().getGameTime();
        PENDING.put(player.getUUID(), now + IMPACT_DELAY_TICKS);
        CASTING.put(player.getUUID(), now + CAST_LOCK_TICKS);
    }

    // 시전 경직 중인지 (SkillManager가 스킬·대쉬 차단에 사용)
    public static boolean isCasting(ServerPlayer player) {
        Long until = CASTING.get(player.getUUID());
        return until != null && player.level().getGameTime() < until;
    }

    public static void clear(ServerPlayer player) {
        PENDING.remove(player.getUUID());
        CASTING.remove(player.getUUID());
    }

    // PlayerTickHub가 매 틱 호출
    public static void tick(ServerPlayer player, ServerLevel level) {
        // 시전 경직: 이동 거의 불가 (모션이 끝나면 자동 해제)
        Long castUntil = CASTING.get(player.getUUID());
        if (castUntil != null) {
            if (level.getGameTime() >= castUntil || !player.isAlive()) {
                CASTING.remove(player.getUUID());
            } else {
                // 경직이 끝날 때까지의 구속을 한 번에 걸어 둠 (2026-12-13 최적화).
                // 예전엔 4틱짜리를 매 틱 다시 걸어서, 그때마다 효과·이동속도 패킷이 본인과 주변 사람 모두에게 나갔음.
                // 풀리는 시각은 예전과 같음: 예전엔 마지막 틱(castUntil - 1)에 건 4틱이 남았으니
                // 지금부터 필요한 길이 = (castUntil - 1 - 지금) + 4. 이미 그만큼 걸려 있으면 건너뜀.
                // 구속이 지워졌거나 세기·표시가 달라졌으면(공포가 섞여 아이콘이 켜짐 등) 예전처럼 다시 걺.
                // 주의: 경직을 도중에 끊는 길(clear)은 지금 전부 효과도 같이 지움(상태초기화·사망·부활).
                //       효과를 안 지우고 경직만 끊는 기능을 새로 만들면 이 구속도 같이 지워야 함
                int want = (int) (castUntil - 1 - level.getGameTime()) + CAST_SLOW_TAIL;
                MobEffectInstance cur = player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
                if (cur == null || cur.getAmplifier() != CAST_SLOW_AMP
                        || cur.isAmbient() || cur.isVisible() || cur.showIcon()
                        || cur.getDuration() < want) {
                    player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, want, CAST_SLOW_AMP, false, false));
                }
            }
        }

        Long impactAt = PENDING.get(player.getUUID());
        if (impactAt == null) {
            return;
        }
        if (!player.isAlive()) {
            PENDING.remove(player.getUUID());
            return;
        }
        if (level.getGameTime() < impactAt) {
            return;
        }
        PENDING.remove(player.getUUID());
        strike(player, level);
    }

    // 균열 발동: 발동 "순간"의 시선 방향 기준 부채꼴
    private static void strike(ServerPlayer player, ServerLevel level) {
        Vec3 look = new Vec3(player.getLookAngle().x, 0, player.getLookAngle().z);
        look = look.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : look.normalize();

        // 충격음: 낮은 폭발 + 모루
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.8F, 0.8F);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 1.0F, 0.6F);

        // 균열: 부챗살 9줄(정면 ±45°)로 바닥에 노란 빛 균열이 0.3초 만에 끝까지 갈라지고 2초에 걸쳐 식음.
        // 예전 블록 파편 파티클(마크 기본 효과)은 뺌 — 그림은 클라 ClientSkillFx가 지형 높이를 따라 그림 (허공은 끊김)
        double baseYaw = Math.atan2(look.z, look.x);
        com.example.examplemod.network.ModMessages.sendToTracking(
                new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.HAMMER_CRACK,
                        player.getId(), player.getX(), player.getY(), player.getZ(), baseYaw, RANGE, 0, 0,
                        level.getRandom().nextInt()), player);

        // 판정: 전방 부채꼴 안의 모든 생명체 — 데미지 먼저, 스턴은 그다음 (순서 중요:
        // 스턴을 먼저 걸면 균열 데미지 자체가 "공격당함"으로 집계돼 즉시 깨어남)
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(RANGE, 2.0, RANGE))) {
            if (target == player || !target.isAlive() || target.isAlliedTo(player)) {
                continue;
            }
            Vec3 to = target.position().subtract(player.position());
            Vec3 to2d = new Vec3(to.x, 0, to.z);
            if (to2d.length() > RANGE) {
                continue;
            }
            if (to2d.length() > 0.5D && to2d.normalize().dot(look) < CONE_COS) {
                continue;   // 부채꼴 밖
            }

            target.invulnerableTime = 0;
            target.hurt(level.damageSources().playerAttack(player), DAMAGE);
            StunManager.stun(target, STUN_TICKS, true);   // 공격당하면 깨어나는 스턴
        }
    }
}
