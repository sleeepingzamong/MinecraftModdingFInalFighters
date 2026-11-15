package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.network.FxS2CPacket;
import com.example.examplemod.network.ModMessages;
import com.example.examplemod.registry.ModItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 손오공 Z/X 차징 상태를 주변 사람들에게 알림 (상대도 차징 자세·기 모으는 빛을 보고 피할 수 있게).
// 본인 화면은 클라가 직접 그리므로 본인에겐 안 보냄. 쿨타임·스턴·봉 미보유면 알리지 않음(발동 안 될 차징이라)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class MonkeyChargeSync {

    private static final Map<UUID, Integer> CHARGING = new HashMap<>();   // 차징 중인 사람 → 1(Z) / 2(X)

    public static void onClientCharge(ServerPlayer player, int skill) {
        if (skill <= 0) {
            stop(player);
            return;
        }
        if (PlayerCharacterManager.getCharacter(player) != CharacterType.MONKEY || !player.isAlive()
                || StunManager.isStunned(player) || !player.getMainHandItem().is(ModItems.RUYI_JINGU_BANG.get())) {
            return;
        }
        SkillType type = skill == 1 ? SkillType.SKILL_1 : SkillType.SKILL_2;
        long now = player.level().getGameTime();
        boolean onCooldown = player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA)
                .map(data -> now < data.getSkillReadyTick(type))
                .orElse(false);
        if (onCooldown) {
            return;
        }
        Integer prev = CHARGING.put(player.getUUID(), skill);
        if (prev == null || prev != skill) {
            broadcast(player, skill);
        }
    }

    public static void stop(ServerPlayer player) {
        if (CHARGING.remove(player.getUUID()) != null) {
            broadcast(player, 0);
        }
    }

    // PlayerTickHub가 매 틱 호출: 차징 중 스턴·사망이면 끊김
    public static void tick(ServerPlayer player) {
        if (CHARGING.containsKey(player.getUUID()) && (!player.isAlive() || StunManager.isStunned(player))) {
            stop(player);
        }
    }

    private static void broadcast(ServerPlayer player, int skill) {
        ModMessages.sendToTrackingOnly(FxS2CPacket.onEntity(FxS2CPacket.CHARGE, player.getId(), 0, skill), player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            stop(player);
        }
    }
}
