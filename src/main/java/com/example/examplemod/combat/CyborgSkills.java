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

        // player.sendSystemMessage(Component.literal("사이보그 스킬 2 - 분신 소환! 차징: " + chargeTick + "틱"));
    }

    @Override
    public void useUltimate(ServerPlayer player, int chargeTick) {
        // 궁극기: 효과음(모두에게) → 1초 충전 → 3초 레이저
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        // 접속한 모든 플레이어에게 각자 위치에서 재생 → 거리 무관하게 다 들림
        long seed = level.getRandom().nextLong();
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundSoundPacket(
                    Holder.direct(ModSounds.LASER_CHARGE.get()), SoundSource.PLAYERS,
                    p.getX(), p.getY(), p.getZ(), 1.0F, 1.0F, seed));
        }

        // 2초(40틱) 충전 후 3초(60틱) 레이저
        player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            data.setLaserChargeTicks(40);
            data.setLaserTicksLeft(60);
        });

        // 시전자 클라에 반동 연출 시작 알림 (충전 40틱 + 발사 60틱)
        com.example.examplemod.network.ModMessages.sendToPlayer(
                new com.example.examplemod.network.LaserStateS2CPacket(40, 60), player);

        // 머리 위 충전 배터리 (모두에게 — 2초 동안 칸이 하나씩 차고 가득 차면 발사)
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                com.example.examplemod.network.FxS2CPacket.onEntity(
                        com.example.examplemod.network.FxS2CPacket.CYBORG_BATTERY, player.getId(), 40, 0), player);
    }
}
