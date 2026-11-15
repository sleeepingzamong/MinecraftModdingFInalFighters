package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.StatusSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

// 주변 엔티티의 상태 (서버 StatusSync가 EntityStatusS2CPacket으로 알려 줌 — 본인 포함)
// 머리 위 버프 아이콘(OverheadStatusRenderEvents), 스턴 전기·해킹 글리치(StatusFxRenderEvents)가 이걸 봄
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientEntityStatus {

    private record Status(int mask, byte[] amps, int rage) {
    }

    private static final Map<Integer, Status> STATUS = new HashMap<>();
    private static ClientLevel lastLevel;

    public static void apply(int entityId, int mask, byte[] amps, int rage) {
        if (mask == 0 && rage == 0) {
            STATUS.remove(entityId);
        } else {
            STATUS.put(entityId, new Status(mask, amps, rage));
        }
    }

    public static boolean has(Entity entity, int bit) {
        Status s = STATUS.get(entity.getId());
        return s != null && (s.mask & (1 << bit)) != 0;
    }

    // 그 효과의 단계 (0부터, 코인 7 두 번이면 1) — 없으면 -1
    public static int amplifier(Entity entity, int bit) {
        Status s = STATUS.get(entity.getId());
        if (s == null || (s.mask & (1 << bit)) == 0) {
            return -1;
        }
        int index = Integer.bitCount(s.mask & ((1 << bit) - 1));   // 앞에 켜진 비트 수 = 단계 배열 위치
        return index < s.amps.length ? s.amps[index] : 0;
    }

    public static int rage(Entity entity) {
        Status s = STATUS.get(entity.getId());
        return s == null ? 0 : s.rage;
    }

    // 상태 있는 엔티티 id 전부 (스턴·해킹 렌더가 순회)
    public static Iterable<Integer> ids() {
        return STATUS.keySet();
    }

    public static boolean anyWith(int bit) {
        for (Status s : STATUS.values()) {
            if ((s.mask & (1 << bit)) != 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean isStunned(Entity entity) {
        return has(entity, StatusSync.STUNNED);
    }

    public static boolean isHacked(Entity entity) {
        return has(entity, StatusSync.HACKED);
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
            STATUS.clear();
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        STATUS.clear();
        lastLevel = null;
    }
}
