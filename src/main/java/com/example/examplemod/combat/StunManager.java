package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// 범용 스턴 시스템 (해머 Z 투척·궁 등에서 사용, 사무라이 그로기와는 별개)
// - 플레이어: 이동 거의 불가 + 스킬·대쉬 봉인 (SkillManager가 isStunned 확인) + 평타·가드 불가
//   (진행 중이던 해머 회전·도적 돌진도 끊김 — 각 tick에서 isStunned 확인. 클라는 STUNNED 효과로 입력 자체를 막음)
// - 몹: 강한 슬로우 효과
// - breakable 스턴은 "공격당하면 즉시 깨어남" (해머 궁 사양)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class StunManager {

    private static final Map<UUID, Long> STUNNED_UNTIL = new HashMap<>();   // 플레이어 스턴
    private static final Map<UUID, Long> MOB_STUNNED_UNTIL = new HashMap<>();   // 몹 스턴 (깨우기 판정용)
    private static final Set<UUID> BREAKABLE = new HashSet<>();             // 공격당하면 깨어나는 스턴

    public static void stun(LivingEntity target, int ticks) {
        stun(target, ticks, false);
    }

    public static void stun(LivingEntity target, int ticks, boolean breakable) {
        // 해커 X "버그 무시" 중엔 스턴이 아예 안 걸림
        if (target instanceof ServerPlayer sp && HackerEvents.isBugIgnoring(sp)) {
            return;
        }
        long until = target.level().getGameTime() + ticks;
        if (target instanceof ServerPlayer player) {
            STUNNED_UNTIL.merge(player.getUUID(), until, Math::max);
            // 스턴 중엔 가드 불가 — 들고 있던 가드도 풀림 (클라도 스턴 동안엔 가드 신호를 꺼서 보냄)
            if (GuardManager.isGuarding(player)) {
                GuardManager.setGuarding(player, false);
            }
        } else {
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 6, false, true));
            MOB_STUNNED_UNTIL.merge(target.getUUID(), until, Math::max);
        }
        // 오른쪽 위 상태 아이콘 (표시 전용)
        target.addEffect(new MobEffectInstance(
                com.example.examplemod.registry.ModEffects.STUNNED.get(), ticks, 0, false, false, true));
        if (breakable) {
            BREAKABLE.add(target.getUUID());
        } else {
            BREAKABLE.remove(target.getUUID());
        }
    }

    public static boolean isStunned(ServerPlayer player) {
        Long until = STUNNED_UNTIL.get(player.getUUID());
        return until != null && player.level().getGameTime() < until;
    }

    // 몹 스턴 여부 (훈련용 좀비 등)
    public static boolean isMobStunned(LivingEntity mob) {
        Long until = MOB_STUNNED_UNTIL.get(mob.getUUID());
        return until != null && mob.level().getGameTime() < until;
    }

    // 스턴 중엔 평타 불가 — 플레이어 근접 공격 (Better Combat 휘두르기 포함)
    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isStunned(player)) {
            event.setCanceled(true);
        }
    }

    // 스턴 걸린 몹도 못 때림 (플레이어와 같은 규칙). 스턴 전에 쏜 화살 같은 투사체는 그대로 맞음
    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        if (event.getSource().getDirectEntity() instanceof LivingEntity attacker
                && !(attacker instanceof Player) && isMobStunned(attacker)) {
            event.setCanceled(true);
        }
    }

    public static void clear(ServerPlayer player) {
        STUNNED_UNTIL.remove(player.getUUID());
        BREAKABLE.remove(player.getUUID());
        player.removeEffect(com.example.examplemod.registry.ModEffects.STUNNED.get());
        removeStunSlow(player);
    }

    // 스턴 동안 걸어 두는 구속 (VI, 0.6초짜리) — 남은 시간이 STUN_SLOW_REFRESH틱 이하로 줄면 다시 0.6초로 채움
    private static final int STUN_SLOW_AMP = 5, STUN_SLOW_TICKS = 12, STUN_SLOW_REFRESH = 3;

    // 스턴이 끝나는 순간 스턴용 구속만 바로 지움 (2026-11-21)
    // 예전엔 마지막에 건 0.6초가 남아서 스턴이 풀린 뒤에도 느리고 시야가 좁아져(화면 확대) 있었음 → 언 화면보다 늦게 풀렸음.
    // 더 세거나 긴 다른 구속(공포 등)이 덮고 있으면 안 건드리고, 밑에 숨어 있던 구속은 되살림
    private static void removeStunSlow(ServerPlayer player) {
        MobEffectInstance inst = player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        if (inst == null || inst.getAmplifier() != STUN_SLOW_AMP || inst.getDuration() > STUN_SLOW_TICKS) {
            return;
        }
        net.minecraft.nbt.CompoundTag tag = inst.save(new net.minecraft.nbt.CompoundTag());
        player.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        if (tag.contains("HiddenEffect", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            MobEffectInstance hidden = MobEffectInstance.load(tag.getCompound("HiddenEffect"));
            if (hidden != null) {
                player.addEffect(hidden);
            }
        }
    }

    // breakable 스턴: 공격당하면 즉시 깨어남
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        LivingEntity victim = event.getEntity();
        UUID id = victim.getUUID();
        if (!BREAKABLE.contains(id)) {
            return;
        }

        long now = victim.level().getGameTime();
        if (victim instanceof ServerPlayer player) {
            Long until = STUNNED_UNTIL.get(id);
            if (until != null && now < until) {
                STUNNED_UNTIL.remove(id);
                BREAKABLE.remove(id);
                victim.removeEffect(com.example.examplemod.registry.ModEffects.STUNNED.get());
                removeStunSlow(player);
            }
        } else {
            Long until = MOB_STUNNED_UNTIL.get(id);
            if (until != null && now < until) {
                victim.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
                MOB_STUNNED_UNTIL.remove(id);
                BREAKABLE.remove(id);
                victim.removeEffect(com.example.examplemod.registry.ModEffects.STUNNED.get());
            }
        }
    }

    // PlayerTickHub가 매 틱 호출: 지속 슬로우
    // (스턴 표시는 STUNNED 효과 → StatusSync → 클라 StatusFxRenderEvents가 온몸 전기로 그림. 예전 별 파티클은 치명타와 헷갈려서 뺌)
    public static void tick(ServerPlayer player, ServerLevel level) {
        Long until = STUNNED_UNTIL.get(player.getUUID());
        if (until == null) {
            return;
        }
        long now = level.getGameTime();
        if (now >= until) {
            STUNNED_UNTIL.remove(player.getUUID());
            BREAKABLE.remove(player.getUUID());
            removeStunSlow(player);   // 스턴 끝 = 느려짐·시야 좁아짐도 같이 끝
            return;
        }
        // 스턴용 구속이 이미 그대로 걸려 있고 시간이 넉넉히 남았으면 다시 걸지 않음 (2026-12-13 최적화).
        // 예전엔 매 틱 다시 걸었는데, 걸 때마다 "효과 갱신 + 이동속도 변경" 패킷이 본인과 주변 사람 모두에게 나갔음.
        // 세기와 표시 설정이 같은 구속은 다시 걸어도 남은 시간만 늘어나므로(바닐라 MobEffectInstance.update),
        // 남은 시간이 3틱 이하일 때만 채워도 스턴 내내 끊기지 않는 건 똑같고 패킷만 9분의 1로 줄어듦.
        // 구속이 없거나(해커 버그 무시가 막음) 세기·표시가 다르면(해머 궁 경직이 덮음, 공포가 섞여 아이콘이 켜짐)
        // 예전처럼 매 틱 다시 걸어서 결과가 예전과 같게 함
        MobEffectInstance cur = player.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        if (cur != null && cur.getAmplifier() == STUN_SLOW_AMP
                && !cur.isAmbient() && !cur.isVisible() && !cur.showIcon()
                && cur.getDuration() > STUN_SLOW_REFRESH) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, STUN_SLOW_TICKS, STUN_SLOW_AMP, false, false));
    }
}
