package com.example.examplemod.combat;

import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.registry.ModItems;
import com.example.examplemod.registry.ModSounds;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public class MonkeySkills implements CharacterSkills {

    @Override
    public void useSkill1(ServerPlayer player, int chargeTick) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        Vec3 direction = lookDirection(player);
        if (direction.lengthSqr() == 0) {
            return;
        }

        // 연출: 여의봉이 판정 길이만큼 쭉 늘어났다 줄어듦 + 끝에서 금빛 충격파 (클라 ClientSkillFx).
        // 예전의 날아가는 여의봉(0.15초)·치명타 파티클은 이걸로 대체. 실제 타격은 아래 sweepAttack 하나
        MonkeyChargeSync.stop(player);
        staffFx(player, direction, 4, 1);

        double chargeRate = getChargeRate(chargeTick);
        double damage = 4.0D + chargeRate * 2.0D;
        double knockbackPower = 1.2D + chargeRate * 1.2D;

        sweepAttack(player, level, direction, 4, 1.0D, 2.5D, 2.5D,
                center -> {
                },
                target -> {
                    target.hurt(player.damageSources().playerAttack(player), (float) damage);
                    Vec3 knockback = target.position().subtract(player.position()).normalize();
                    target.push(knockback.x * knockbackPower, 0.25 + chargeRate * 0.2, knockback.z * knockbackPower);
                    staffHit(level, target);
                });

        // player.sendSystemMessage(Component.literal("원숭이 스킬 1 - 밀치기! 차징: " + chargeTick + "틱"));
    }

    @Override
    public void useSkill2(ServerPlayer player, int chargeTick) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        Vec3 direction = lookDirection(player);
        if (direction.lengthSqr() == 0) {
            return;
        }

        // 연출: 여의봉이 쭉 늘어났다 줄어들며 둘레의 흰 바람이 손 쪽으로 빨려 듦 (클라 ClientSkillFx)
        MonkeyChargeSync.stop(player);
        staffFx(player, direction, 8, 2);

        double chargeRate = getChargeRate(chargeTick);
        double pullPower = 2.0D + chargeRate * 1.3D;
        double damage = 2.0D + chargeRate * 3.0D;

        sweepAttack(player, level, direction, 8, 1.0D, 2.5D, 2.5D,
                center -> {
                },
                target -> {
                    Vec3 pullDirection = player.position().subtract(target.position()).normalize();
                    target.push(pullDirection.x * pullPower, 0.2, pullDirection.z * pullPower);
                    target.hurt(player.damageSources().playerAttack(player), (float) damage);
                    staffHit(level, target);
                });

        // player.sendSystemMessage(Component.literal("원숭이 스킬 2 - 끌어오기! 차징: " + chargeTick + "틱"));
    }

    @Override
    public void useUltimate(ServerPlayer player, int chargeTick) {
        // 여래신장: 효과음(모두에게) → 2초 충전(제자리 고정) → budda 발사 (발사는 MonkeyUltimateEvents가)
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        // 접속한 모든 플레이어에게 각자 위치에서 재생 → 거리 무관하게 다 들림
        long seed = level.getRandom().nextLong();
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSoundPacket(
                    Holder.direct(ModSounds.BUDDA.get()), SoundSource.PLAYERS,
                    p.getX(), p.getY(), p.getZ(), 1.0F, 1.0F, seed));
        }

        float damage = 18.0F;   // 고정 (차징 제거)

        // 준비 2초 동안 머리 뒤에 광배(동그란 문양) + 큰 종 (모두에게 — 클라 ClientSkillFx)
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                com.example.examplemod.network.FxS2CPacket.onEntity(
                        com.example.examplemod.network.FxS2CPacket.MONKEY_HALO, player.getId(), 40, 0), player);

        // 2초(40틱) 뒤 발사 예약
        player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            data.setBuddaWindupTicks(40);
            data.setBuddaDamage(damage);
        });
    }

    // ===== 공통 헬퍼 =====

    // 늘어나는 여의봉 연출 (skill 1 = Z, 2 = X) — 판정(1칸마다 2.5칸 상자, range칸)의 끝까지 닿게 길이를 조금 더 줌
    private static void staffFx(ServerPlayer player, Vec3 direction, int range, int skill) {
        double length = range + 0.6;
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.STAFF_EXTEND,
                        player.getId(), 0, 0, 0, direction.x * length, direction.y * length, direction.z * length, 0, skill),
                player);
    }

    // 맞은 자리 "봉!" + 금빛 불티 몇 개
    private static void staffHit(ServerLevel level, LivingEntity target) {
        level.playSound(null, target.getX(), target.getY() + 1.0, target.getZ(), ModSounds.MONKEY_STAFF_HIT.get(),
                SoundSource.PLAYERS, 1.0F, 0.95F + level.getRandom().nextFloat() * 0.1F);
        level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + target.getBbHeight() * 0.6, target.getZ(),
                6, 0.2, 0.2, 0.2, 0.15);
    }

    // 바라보는 방향 (위아래 포함한 3D 방향 그대로)
    private Vec3 lookDirection(ServerPlayer player) {
        return player.getLookAngle();
    }

    // 앞으로 range만큼 훑으며 적을 찾아 처리하는 공통 루프
    private void sweepAttack(
            ServerPlayer player,
            ServerLevel level,
            Vec3 direction,
            int range,
            double verticalOffset,
            double horizontalSize,
            double verticalSize,
            Consumer<Vec3> onCenter,
            Consumer<LivingEntity> onHit
    ) {
        Set<LivingEntity> hitEntities = new HashSet<>();

        for (int i = 1; i <= range; i++) {
            Vec3 center = player.position()
                    .add(0, verticalOffset, 0)
                    .add(direction.scale(i));

            AABB attackBox = AABB.ofSize(center, horizontalSize, verticalSize, horizontalSize);

            List<LivingEntity> targets = level.getEntitiesOfClass(
                    LivingEntity.class,
                    attackBox,
                    entity -> entity.isAlive() && entity != player && !entity.isAlliedTo(player)
            );

            onCenter.accept(center);

            for (LivingEntity target : targets) {
                if (hitEntities.contains(target)) {
                    continue;
                }
                onHit.accept(target);
                hitEntities.add(target);
            }
        }
    }

    private double getChargeRate(int chargeTick) {
        int maxChargeTick = 40;
        int clampedChargeTick = Math.min(chargeTick, maxChargeTick);
        return clampedChargeTick / (double) maxChargeTick;
    }
}
