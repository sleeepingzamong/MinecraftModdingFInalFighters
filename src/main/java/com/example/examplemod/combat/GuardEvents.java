package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.entity.living.LivingAttackEvent;

@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE
)
public class GuardEvents {

    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        if (!GuardManager.isGuarding(player)) {
            return;
        }

        event.setAmount(event.getAmount() * 0.5F);   // 가드: 받는 피해 50% 감소

        // 막아냄 피드백: 방패 "텅" 소리(주변에도 들림) + 본인 화면 파란 플래시·아이콘 펄스
        if (player.level() instanceof net.minecraft.server.level.ServerLevel level) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    net.minecraft.sounds.SoundEvents.SHIELD_BLOCK,
                    net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.1F);
        }
        com.example.examplemod.network.ModMessages.sendToPlayer(
                new com.example.examplemod.network.GuardBlockS2CPacket(), player);
        // 주변 사람들 화면에서도 그 플레이어 앞의 방패 문양이 번쩍
        GuardManager.broadcast(player, com.example.examplemod.network.GuardStateS2CPacket.BLOCKED);
    }

    // 가드 중인 플레이어가 새로 시야(추적 범위)에 들어오면 그 사람에게도 가드 상태를 알려 줌
    @SubscribeEvent
    public static void onStartTracking(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer target && GuardManager.isGuarding(target)
                && event.getEntity() instanceof ServerPlayer tracker) {
            com.example.examplemod.network.ModMessages.sendToPlayer(new com.example.examplemod.network.GuardStateS2CPacket(
                    target.getId(), com.example.examplemod.network.GuardStateS2CPacket.ON), tracker);
        }
    }

        // 가드 중에는 일반 공격(데미지)도 안 나가게
    @SubscribeEvent
    public static void onLivingAttack(LivingAttackEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer player
                && GuardManager.isGuarding(player)) {
            event.setCanceled(true);
        }
    }
}