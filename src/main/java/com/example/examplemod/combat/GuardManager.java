package com.example.examplemod.combat;

import com.example.examplemod.network.GuardStateS2CPacket;
import com.example.examplemod.network.ModMessages;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class GuardManager {

    private static final Set<UUID> GUARDING_PLAYERS = new HashSet<>();

    private static final UUID GUARD_SPEED_MODIFIER_UUID =
            UUID.fromString("7c8f2d3a-5b6e-4b8d-9c1a-333333333333");

    public static void setGuarding(ServerPlayer player, boolean guarding) {
        boolean changed;
        if (guarding) {
            changed = GUARDING_PLAYERS.add(player.getUUID());
            applySlow(player);
        } else {
            changed = GUARDING_PLAYERS.remove(player.getUUID());
            removeSlow(player);
        }
        if (changed) {
            broadcast(player, guarding ? GuardStateS2CPacket.ON : GuardStateS2CPacket.OFF);
            if (guarding) {   // 가드 올리기 "척 + 스링" (2026-11-22) — 상대도 가드를 소리로 알아챔, 자주 켜므로 작게
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                        com.example.examplemod.registry.ModSounds.GUARD_UP.get(),
                        net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 1.0F);
            }
        }
    }

    public static boolean isGuarding(ServerPlayer player) {
        return GUARDING_PLAYERS.contains(player.getUUID());
    }

    public static void clear(ServerPlayer player) {
        removeSlow(player);   // 가드 감속도 같이 정리 (없으면 아무 일 없음)
        if (GUARDING_PLAYERS.remove(player.getUUID())) {
            broadcast(player, GuardStateS2CPacket.OFF);
        }
    }

    // 주변(그 플레이어를 보는 클라) + 본인에게 가드 상태 알림 — 몸 앞 방패 문양·막는 자세 표시용
    static void broadcast(ServerPlayer player, byte state) {
        ModMessages.sendToTrackingAndSelf(new GuardStateS2CPacket(player.getId(), state), player);
    }


    private static void applySlow(ServerPlayer player) {
        var movementSpeed = player.getAttribute(Attributes.MOVEMENT_SPEED);

        if (movementSpeed == null) {
            return;
        }

        movementSpeed.removeModifier(GUARD_SPEED_MODIFIER_UUID);

        AttributeModifier modifier = new AttributeModifier(
                GUARD_SPEED_MODIFIER_UUID,
                "Guard slow",
                -0.09D,
                AttributeModifier.Operation.ADDITION
        );

        movementSpeed.addTransientModifier(modifier);
    }

    private static void removeSlow(ServerPlayer player) {
        var movementSpeed = player.getAttribute(Attributes.MOVEMENT_SPEED);

        if (movementSpeed == null) {
            return;
        }

        movementSpeed.removeModifier(GUARD_SPEED_MODIFIER_UUID);
    }
}