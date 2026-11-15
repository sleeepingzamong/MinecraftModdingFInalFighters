package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 광전사 궁 공포 표식 카운트다운·정리 담당.
// 머리 위 귀신 아이콘(둥둥 떠다님) 그리기는 OverheadRowRenderEvents가 다른 표식과 한 줄로 함께 그림
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class FearRenderEvents {

    // 공포 남은 시간 카운트다운 (클라 틱)
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            ClientFearData.tickDown();
        }
    }

    // 월드에서 나가면 기억을 비움 (다음 월드에서 남의 엔티티 ID와 섞이지 않게)
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientFearData.clearAll();
        ClientRageData.clear();   // 광전사 분노 HUD도 초기화
    }
}
