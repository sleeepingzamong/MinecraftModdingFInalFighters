package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 클라이언트가 기억하는 "지금 맵 번호" (MapS2CPacket이 갱신, 맵 도움말용). 0 = 안 정해짐
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientMapData {

    private static int map = 0;

    public static void set(int value) {
        map = value;
    }

    public static int get() {
        return map;
    }

    // 서버에서 나가면 초기화 (다른 서버·월드에 예전 맵 안내가 남지 않게)
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        map = 0;
    }
}
