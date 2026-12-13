package com.example.examplemod.combat;

import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.entity.CloneEntity;
import com.example.examplemod.registry.ModEntities;
import com.example.examplemod.registry.ModItems;
import com.example.examplemod.registry.ModSounds;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class CyborgSkills implements CharacterSkills {

    @Override
    public void useSkill1(ServerPlayer player, int chargeTick) {
        // Z 스킬: 부스터 돌진 (앞으로 돌진 → 처음 부딪힌 적 박치기). 이전의 "맞은 투사체 스킬 복사" Z는 2026-10 교체로 삭제
        if (player.level() instanceof ServerLevel level) {
            CyborgBoosterEvents.start(player, level);
        }
    }

    // 분신 소환 가능 여부 (최대 2개) — SkillManager가 자원 소모 전에 확인
    public static boolean canSummonClone(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        return level.getEntitiesOfClass(CloneEntity.class,
                player.getBoundingBox().inflate(128.0D),
                c -> c.isAlive() && player.getUUID().equals(c.getOwnerUUID())).size() < 2;
    }

    // 이 플레이어가 소환한 분신을 전부 바로 없앰 (2026-11-28: 상태초기화·캐릭터 변경 때 — 소멸 연출·소리 없이)
    // 주인이 다른 차원으로 갔어도 찾도록 모든 차원을 봄. 목록을 먼저 모은 뒤 지움 (도는 중에 지우면 안 됨)
    public static void removeClones(ServerPlayer player) {
        if (player.getServer() == null) {
            return;
        }
        for (ServerLevel level : player.getServer().getAllLevels()) {
            for (CloneEntity clone : level.getEntities(
                    net.minecraft.world.level.entity.EntityTypeTest.forClass(CloneEntity.class),
                    c -> player.getUUID().equals(c.getOwnerUUID()))) {
                clone.discard();
            }
        }
    }

    @Override
    public void useSkill2(ServerPlayer player, int chargeTick) {
        // 분신 소환: 플레이어 스킨 분신이 10초간 주변 적을 근접 공격한다. (최대 2개)
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        CloneEntity clone = ModEntities.CLONE.get().create(level); // @Nullable
        if (clone == null) {
            return;
        }

        // 플레이어 위치/방향에 배치한다.
        Vec3 pos = player.position();
        clone.moveTo(pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
        clone.setYBodyRot(player.getYRot());

        // 클라이언트 렌더러가 스킨을 찾는 데 쓰는 소환자 UUID (서버에서 미리 set, sync됨).
        clone.setOwnerUUID(player.getUUID());

        // 양손에 파워 너클 장착 — 본체와 같은 무기 (죽어도 안 떨구게 드롭 확률 0)
        clone.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.POWER_KNUCKLE.get()));
        clone.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        clone.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(ModItems.POWER_KNUCKLE.get()));
        clone.setDropChance(EquipmentSlot.OFFHAND, 0.0F);

        // 본체와 같은 외골격 흉갑 착용 (외형용 — 죽어도 안 떨굼)
        clone.setItemSlot(EquipmentSlot.CHEST, new ItemStack(ModItems.CYBORG_CHESTPLATE.get()));
        clone.setDropChance(EquipmentSlot.CHEST, 0.0F);

        level.addFreshEntity(clone);

        // 소환 연출: 발끝→머리로 청록 스캔선이 훑으며 홀로그램이 실체가 됨 (클라 ClientImpactFx + CloneRenderer) + "삐빅-위잉"
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                com.example.examplemod.network.FxS2CPacket.onEntity(
                        com.example.examplemod.network.FxS2CPacket.CLONE_SPAWN, clone.getId(), 0, 0), player);
        level.playSound(null, pos.x, pos.y + 1.0, pos.z, ModSounds.CLONE_SPAWN.get(), SoundSource.PLAYERS, 1.0F, 1.0F);

        // player.sendSystemMessage(Component.literal("사이보그 스킬 2 - 분신 소환! 차징: " + chargeTick + "틱"));
    }

    @Override
    public void useUltimate(ServerPlayer player, int chargeTick) {
        // 궁극기: 효과음(모두에게) → 1초 충전 → 3초 레이저
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        // 충전음: 사이보그 위치에서 48칸까지 (예전엔 모두가 각자 자기 자리에서 들어서 어느 쪽인지 몰랐음)
        level.playSound(null, player.getX(), player.getY() + 1.2, player.getZ(),
                ModSounds.LASER_CHARGE.get(), SoundSource.PLAYERS, 3.0F, 1.0F);

        // 2초(40틱) 충전 후 3초(60틱) 레이저
        int chargeTicks = LaserGeometry.CHARGE_TICKS, fireTicks = LaserGeometry.FIRE_TICKS;
        player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            data.setLaserChargeTicks(chargeTicks);
            data.setLaserTicksLeft(fireTicks);
        });

        // 시전자 클라에 반동 연출 시작 알림 (충전 40틱 + 발사 60틱)
        com.example.examplemod.network.ModMessages.sendToPlayer(
                new com.example.examplemod.network.LaserStateS2CPacket(chargeTicks, fireTicks), player);

        // 머리 위 충전 배터리 (모두에게 — 2초 동안 칸이 하나씩 차고 가득 차면 발사)
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                com.example.examplemod.network.FxS2CPacket.onEntity(
                        com.example.examplemod.network.FxS2CPacket.CYBORG_BATTERY, player.getId(), chargeTicks, 0), player);
    }
}
