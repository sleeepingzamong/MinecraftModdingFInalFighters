package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.capability.PlayerCombatDataProvider;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 플레이어 틱 허브: 매 틱 처리를 한 곳에 모아 capability 조회를 1번만 한다.
// (예전엔 스태미나재생/레이저/원숭이궁/도적/배고픔이 각자 핸들러 + 각자 조회였음)
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE
)
public class PlayerTickHub {

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        NoHungerEvents.tick(player);   // capability 필요 없음

        StunManager.tick(player, level);          // 범용 스턴 (해머 투척 등)
        SnowballStunEvents.tick(player);          // 눈덩이 빙결 화면을 스턴 시간에 맞춤
        BlessingEvents.tick(player, level);       // 신전 가호 보호막이 깨졌는지·끝났는지
        LowHealthEvents.tick(player, level);      // 빈사 상태 발밑 핏방울
        HealthRegenEvents.tick(player, level);    // 커스텀 재생 (초당 1, 피격 후 3.5초 정지)
        HammerUltimateEvents.tick(player, level); // 해머 궁 균열 (0.5초 지연 발동)
        SwordsmanEvents.tick(player, level);      // 검사 연격 추가타 + 궁 강화 만료
        HackerEvents.tick(player, level);         // 해커 위치 기록·글리치 잔상·해킹 만료
        BerserkerEvents.tick(player, level);      // 광전사 돌진·격노/광폭화 만료
        CyborgBoosterEvents.tick(player, level);  // 사이보그 Z 부스터 돌진
        MonkeyChargeSync.tick(player);            // 손오공 차징 중 스턴·사망이면 상대 화면 차징 표시 끄기
        PhoenixEvents.tick(player, level);        // 불사조 X 착지 감지·부활 대기 표시

        player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            StaminaRegenEvents.tick(player, data);
            LaserBeamEvents.tick(player, level, data);
            MonkeyUltimateEvents.tick(player, data);
            DojukMarkEvents.tick(player, level, data);
            GamblerEvents.tick(player, level, data);
            HammerSpinEvents.tick(player, level, data);
            com.example.examplemod.item.RevolverItem.ensureNextDamageRolled(player, data);
        });
    }
}
