package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 검사 패링 표식 정리 담당. 머리 위 칼 아이콘 그리기는 OverheadRowRenderEvents가 다른 표식과 한 줄로 함께 그림
// (예전엔 여기서 따로 그려서 카드·공포 표식과 겹쳤음)
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class ParryMarkRenderEvents {

    // 월드에서 나가면 표식 기억을 비움 (다음 월드에서 남의 엔티티 ID와 섞이지 않게)
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientParryMarks.clearAll();
    }
}
