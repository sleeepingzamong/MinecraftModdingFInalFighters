package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.GuardStateS2CPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

// 누가 가드 중인지 (서버가 GuardStateS2CPacket으로 알려 줌 — 본인 포함)
// 몸 앞 방패 문양(GuardEmblemRenderEvents)과 무기로 막는 자세(PlayerAnimations)가 이걸 봄
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientGuardStates {

    public static final int FLASH_TICKS = 8;                    // 막아냈을 때 문양이 번쩍이는 시간
    private static final Set<Integer> GUARDING = new HashSet<>();
    private static final Map<Integer, Integer> FLASH = new HashMap<>();   // 엔티티 id → 남은 번쩍임 틱
    private static ClientLevel lastLevel;

    public static void apply(int entityId, byte state) {
        if (state == GuardStateS2CPacket.ON) {
            GUARDING.add(entityId);
        } else if (state == GuardStateS2CPacket.OFF) {
            GUARDING.remove(entityId);
            FLASH.remove(entityId);
        } else if (state == GuardStateS2CPacket.BLOCKED) {
            FLASH.put(entityId, FLASH_TICKS);
        }
    }

    public static boolean isGuarding(Entity entity) {
        return GUARDING.contains(entity.getId());
    }

    // 지금 가드 중인 사람이 한 명이라도 있는지 (없으면 문양 렌더를 통째로 건너뜀)
    public static boolean any() {
        return !GUARDING.isEmpty();
    }

    // 번쩍임 세기 0~1 (막아낸 순간 1 → 서서히 0)
    public static float flash(int entityId, float partialTick) {
        Integer left = FLASH.get(entityId);
        if (left == null) {
            return 0F;
        }
        return Math.max(0F, (left - partialTick) / FLASH_TICKS);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 차원 이동 등으로 월드가 바뀌면 엔티티 id가 새로 매겨지므로 전부 초기화
        ClientLevel level = Minecraft.getInstance().level;
        if (level != lastLevel) {
            lastLevel = level;
            GUARDING.clear();
            FLASH.clear();
        }
        if (FLASH.isEmpty() || Minecraft.getInstance().isPaused()) {
            return;
        }
        Iterator<Map.Entry<Integer, Integer>> it = FLASH.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Integer> e = it.next();
            if (e.getValue() <= 1) {
                it.remove();
            } else {
                e.setValue(e.getValue() - 1);
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        GUARDING.clear();
        FLASH.clear();
        lastLevel = null;
    }
}
