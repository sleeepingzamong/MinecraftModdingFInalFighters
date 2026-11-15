package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

// 도적 궁(투명화) 클라 연출
//  - 사라질 때: 0.5초 동안 몸이 검보라로 어두워지며 흐려짐 (모두)
//  - 숨어 있는 동안 3.5칸 안에 들어온 상대에겐 아지랑이 같은 희미한 윤곽이 일렁임 (근접 대응 단서)
//  - 본인 3인칭(F5)에선 내 몸이 반투명하게 보임 (예전엔 완전히 안 보여서 위치를 잃었음)
//  - 본인 화면: 보라·검정 비네트 + 남은 시간 바, 끝나기 3초 전부터 깜빡임
// 몸 그리기는 GhostRender, 렌더 취소는 PlayerInvisRenderEvents가 부름
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class DojukStealthFx {

    public static final int FADE_TICKS = 10;
    private static final double HAZE_RANGE = 3.5;
    private static final int WARN_TICKS = 60;          // 끝나기 3초 전부터 경고 깜빡임
    private static final int FULL_TICKS = 300;         // 궁 투명 15초 (서버 DojukMarkEvents.INVIS_TICKS와 같게)

    private static final Map<Integer, Boolean> LAST_INVIS = new HashMap<>();   // 지난 틱 투명 여부 (처음 본 사람은 기록만)
    private static final Map<Integer, Integer> FADE_START = new HashMap<>();   // 사라지기 시작한 시각
    private static ClientLevel lastLevel;
    private static int vignetteIn = 0;                 // 본인 비네트 서서히 켜기

    // PlayerInvisRenderEvents가 투명한 플레이어의 렌더를 취소한 직후 부름 → 필요하면 유령 몸을 그림
    public static void renderGhost(RenderPlayerEvent.Pre event) {
        AbstractClientPlayer player = (AbstractClientPlayer) event.getEntity();
        Minecraft mc = Minecraft.getInstance();
        float pt = event.getPartialTick();
        float now = ClientSkillFx.now() + pt;

        float alpha = 0F, r = 1F, g = 1F, b = 1F;
        // 사라지는 중 (0.5초)
        Integer start = FADE_START.get(player.getId());
        if (start != null) {
            float t = (now - start) / FADE_TICKS;
            if (t < 1F) {
                alpha = 1F - t * t;
                r = Mth.lerp(t, 1F, 0.30F);
                g = Mth.lerp(t, 1F, 0.18F);
                b = Mth.lerp(t, 1F, 0.45F);
            }
        }
        LocalPlayer me = mc.player;
        if (me != null && player == me) {
            // 본인 F5: 반투명
            if (!mc.options.getCameraType().isFirstPerson() && alpha < 0.35F) {
                alpha = 0.35F;
                r = 0.85F;
                g = 0.78F;
                b = 1F;
            }
        } else if (me != null && player.distanceToSqr(me) < HAZE_RANGE * HAZE_RANGE && !me.isSpectator()) {
            // 가까이 온 상대: 일렁이는 희미한 윤곽
            float flicker = 0.10F + 0.06F * Mth.sin(now * 0.55F + player.getId());
            if (flicker > alpha) {
                alpha = flicker;
                r = 0.45F;
                g = 0.35F;
                b = 0.62F;
            }
        }
        if (alpha > 0.004F) {
            GhostRender.render(player, event.getRenderer(), pt, event.getPoseStack(), event.getMultiBufferSource(),
                    event.getPackedLight(), r, g, b, alpha, 0, 0, 0);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            LAST_INVIS.clear();
            FADE_START.clear();
        }
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        int now = ClientSkillFx.now();
        for (AbstractClientPlayer p : mc.level.players()) {
            boolean inv = p.isInvisible();
            Boolean was = LAST_INVIS.put(p.getId(), inv);
            if (was != null && inv && !was) {
                FADE_START.put(p.getId(), now);   // 막 사라짐 → 페이드 시작
            }
        }
        FADE_START.values().removeIf(s -> now - s > FADE_TICKS + 2);
        if (LAST_INVIS.size() > 256) {
            LAST_INVIS.clear();
        }
        boolean stealth = stealthEffect() != null;
        vignetteIn = stealth ? Math.min(10, vignetteIn + 1) : 0;
    }

    private static MobEffectInstance stealthEffect() {
        LocalPlayer me = Minecraft.getInstance().player;
        return me == null ? null : me.getEffect(MobEffects.INVISIBILITY);
    }

    // 본인 화면 비네트 세기 (0이면 안 그림)
    public static float vignetteAlpha(float partialTick) {
        MobEffectInstance eff = stealthEffect();
        if (eff == null) {
            return 0F;
        }
        float base = 0.6F * Math.min(1F, (vignetteIn + partialTick) / 10F);
        int left = eff.getDuration();
        if (left < WARN_TICKS) {
            float t = ClientSkillFx.now() + partialTick;
            base *= 0.45F + 0.55F * (0.5F + 0.5F * Mth.cos(t * (float) Math.PI / 5F));   // 0.5초 주기 깜빡임
        }
        return base;
    }

    // 남은 시간 비율 0~1 (투명이 아니면 -1) — 차징 바 자리에 보라 막대로 표시
    public static float remainingRatio() {
        MobEffectInstance eff = stealthEffect();
        if (eff == null) {
            return -1F;
        }
        return Mth.clamp(eff.getDuration() / (float) FULL_TICKS, 0F, 1F);
    }

    public static boolean warning() {
        MobEffectInstance eff = stealthEffect();
        return eff != null && eff.getDuration() < WARN_TICKS;
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        LAST_INVIS.clear();
        FADE_START.clear();
        lastLevel = null;
    }
}
