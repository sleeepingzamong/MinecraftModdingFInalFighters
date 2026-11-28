package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 빈사 상태 (최대 체력의 30% 이하) 클라이언트 연출: 심장박동 소리 + 화면 비네트 펄스
// 자기 체력은 클라이언트가 이미 알고 있어서 패킷 없이 동작한다. 회복하면 즉시 멈춤.
// 기준은 서버 LowHealthEvents.threshold와 같음 (2026-11-21: 체력 6 고정 → 최대 체력 비율)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class LowHealthEffects {

    private static final int BEAT_SLOW = 20;         // 빈사: 1초 간격
    private static final int BEAT_FAST = 14;         // 최대 체력의 15% 이하: 0.7초 간격

    private static int beatTimer = 0;
    private static float pulse = 0f;                 // 박동 순간 1 → 서서히 0 (비네트 펄스)
    private static float pulseO = 0f;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        pulseO = pulse;
        pulse = Math.max(0f, pulse - 0.10f);

        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.isPaused() || !player.isAlive()
                || player.isSpectator() || player.isCreative()
                || player.getHealth() > com.example.examplemod.combat.LowHealthEvents.threshold(player)) {
            beatTimer = 0;
            return;
        }

        if (--beatTimer <= 0) {
            beatTimer = player.getHealth() <= player.getMaxHealth() * com.example.examplemod.combat.LowHealthEvents.FAST_BEAT_RATIO
                    ? BEAT_FAST : BEAT_SLOW;
            pulse = 1.0f;
            player.playSound(SoundEvents.WARDEN_HEARTBEAT, 0.9F, 1.0F);   // 본인에게만 들림
        }
    }

    // 비네트 오버레이 알파 (0 = 표시 안 함). 기본 진하기는 체력 비례 + 박동 펄스
    public static float vignetteAlpha(float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        float threshold = player == null ? 0f : com.example.examplemod.combat.LowHealthEvents.threshold(player);
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.isCreative() || player.getHealth() > threshold || threshold <= 0f) {
            return 0f;
        }
        float base = 0.18f + (threshold - player.getHealth()) / threshold * 0.30f;
        float p = pulseO + (pulse - pulseO) * partialTick;
        return Math.min(0.75f, base + p * 0.22f);
    }
}
