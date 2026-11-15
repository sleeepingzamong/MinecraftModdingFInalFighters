package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 투명 상태 플레이어는 렌더링 자체를 취소 → 몸·손 아이템·갑옷·이름표까지 완전 투명.
// 단 도적 궁 연출용 유령 몸(사라지는 페이드·근접 아지랑이·본인 F5 반투명)은 DojukStealthFx가 따로 그림
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class PlayerInvisRenderEvents {

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (GhostRender.isRendering()) {
            return;   // 유령 몸 그리는 중 (일부러 잠깐 보이게 한 상태) — 취소하면 안 됨
        }
        if (event.getEntity().isInvisible()) {
            event.setCanceled(true);
            DojukStealthFx.renderGhost(event);
        }
    }
}
