package com.example.examplemod.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

// 화면 가운데(조준점 아래) 실패 알림 한 줄 — 서버 Notice → NoticeS2CPacket.
// 처음엔 살짝 크게 떴다가 제자리로, 1초 머문 뒤 0.4초에 걸쳐 사라짐. 같은 문구가 또 오면 좌우로 흔들림
public final class ClientNotice {

    private static final int STAY = 20, FADE = 8;
    private static String text = null;
    private static int start = -1000;
    private static int shakeStart = -1000;

    private ClientNotice() {
    }

    public static void show(String newText) {
        int now = ClientSkillFx.now();
        if (newText.equals(text) && now - start < STAY + FADE) {
            shakeStart = now;   // 같은 문구 반복 → 흔들어서 "또 안 됨"을 보여 줌
        }
        text = newText;
        start = now;
    }

    // CombatHudOverlay가 매 프레임 부름
    static void render(GuiGraphics g, int width, int height, float partialTick) {
        if (text == null) {
            return;
        }
        float age = ClientSkillFx.now() - start + partialTick;
        if (age > STAY + FADE) {
            text = null;
            return;
        }
        float alpha = age < STAY ? 1F : 1F - (age - STAY) / FADE;
        int a = (int) (alpha * 255);
        if (a < 8) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        float pop = age < 3F ? 1F + 0.2F * (1F - age / 3F) : 1F;
        float shakeAge = ClientSkillFx.now() - shakeStart + partialTick;
        float shake = shakeAge < 6F ? Mth.sin(shakeAge * 3.1F) * 2.5F * (1F - shakeAge / 6F) : 0F;
        int w = mc.font.width(text);
        int cx = width / 2, cy = height / 2 + 34;

        g.pose().pushPose();
        g.pose().translate(cx + shake, cy, 0);
        g.pose().scale(pop, pop, 1F);
        g.fill(-w / 2 - 5, -4, w - w / 2 + 5, 12, ((int) (alpha * 0x78)) << 24);   // 은은한 어두운 받침
        g.drawString(mc.font, text, -w / 2, 0, (a << 24) | 0xFF7A6A, true);
        g.pose().popPose();
    }
}
