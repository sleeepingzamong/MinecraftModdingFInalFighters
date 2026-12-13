package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.registry.ModEffects;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.Random;

// 스턴에 걸린 본인 화면 연출 "찌리릿" (2026-12-13)
// 예전엔 스턴에 걸려도 본인 화면엔 오른쪽 위 아이콘과 느려짐뿐이라 "왜 안 움직이지?" 하기 쉬웠음.
//  - 걸리는 순간: 화면 전체가 푸른 흰빛으로 번쩍 (약 0.3초에 걸쳐 사라짐)
//  - 걸려 있는 동안: 화면 가장자리에서 안쪽으로 번개 줄기가 뻗고(0.1초마다 모양이 바뀜) 테두리가 푸르게 빛남,
//    0.5~0.9초마다 한 번씩 다시 약하게 번쩍
//  - 풀리면 0.25초에 걸쳐 사라짐. 화면 가운데는 비워 둬서 앞은 계속 보임
// 스턴 여부는 서버가 스턴과 함께 거는 STUNNED 효과로 판단 (ClientSkillKeyEvents.isStunnedNow와 같은 기준) → 패킷 추가 없음.
// 색·모양은 몸에 흐르는 스턴 전기(StatusFxRenderEvents)와 맞춤
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class StunScreenFx {

    private static int clock = 0;
    private static boolean wasStunned = false;
    private static int lastDuration = 0;
    private static int nextSurge = 0;
    private static float level = 0F, levelO = 0F;   // 전체 세기 0~1
    private static float flash = 0F, flashO = 0F;   // 번쩍임 0~1
    private static final Random SURGE_RNG = new Random();

    private StunScreenFx() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) {
            return;
        }
        clock++;
        levelO = level;
        flashO = flash;

        LocalPlayer player = mc.player;
        MobEffectInstance effect = player == null || !player.isAlive() || player.isSpectator()
                ? null : player.getEffect(ModEffects.STUNNED.get());
        boolean stunned = effect != null;
        int duration = stunned ? effect.getDuration() : 0;
        if (stunned && (!wasStunned || duration > lastDuration + 5)) {
            flash = 1F;   // 새로 걸림 (걸린 채로 또 걸려 시간이 늘어난 경우 포함)
            nextSurge = clock + 10 + SURGE_RNG.nextInt(8);
        } else if (stunned && clock >= nextSurge) {
            flash = Math.max(flash, 0.45F);   // 걸려 있는 동안 가끔 다시 찌릿
            nextSurge = clock + 10 + SURGE_RNG.nextInt(9);
        }
        wasStunned = stunned;
        lastDuration = duration;

        level = stunned ? Math.min(1F, level + 0.5F) : Math.max(0F, level - 0.2F);
        flash *= 0.72F;
        if (flash < 0.02F) {
            flash = 0F;
        }
    }

    // ClientModEvents의 "stun_shock" 오버레이가 매 프레임 부름 (HUD 아래)
    static void render(GuiGraphics g, float partialTick, int width, int height) {
        float lv = Mth.lerp(partialTick, levelO, level);
        float fl = Mth.lerp(partialTick, flashO, flash);
        if (lv <= 0.01F && fl <= 0.01F) {
            return;
        }
        VertexConsumer vc = g.bufferSource().getBuffer(ModRenderTypes.FX_GLOW);   // 더하기 혼합 = 빛나 보임
        Matrix4f m = g.pose().last().pose();
        float w = width, h = height, unit = Math.min(w, h);

        // 1) 번쩍: 화면 전체
        if (fl > 0.01F) {
            float a = fl * 0.30F;
            rect(vc, m, 0, 0, w, h, a, a, a, a);
        }

        // 2) 테두리 빛: 네 변에서 안쪽으로 옅어짐
        Random rng = new Random((clock / 2) * 104729L + 17L);   // 0.1초마다 새 모양
        float edge = unit * 0.24F;
        float ea = lv * (0.16F + 0.30F * fl) * (0.8F + 0.2F * rng.nextFloat());
        rect(vc, m, 0, 0, w, edge, ea, ea, 0F, 0F);            // 위
        rect(vc, m, 0, h - edge, w, h, 0F, 0F, ea, ea);        // 아래
        rect(vc, m, 0, 0, edge, h, ea, 0F, 0F, ea);            // 왼쪽
        rect(vc, m, w - edge, 0, w, h, 0F, ea, ea, 0F);        // 오른쪽

        // 3) 번개 줄기: 가장자리 한 점에서 가운데 쪽으로
        int bolts = 5 + (int) (fl * 7F);
        for (int i = 0; i < bolts; i++) {
            float x, y;
            switch (rng.nextInt(4)) {
                case 0 -> { x = rng.nextFloat() * w; y = 0; }
                case 1 -> { x = rng.nextFloat() * w; y = h; }
                case 2 -> { x = 0; y = rng.nextFloat() * h; }
                default -> { x = w; y = rng.nextFloat() * h; }
            }
            float angle = (float) Math.atan2(h / 2F - y, w / 2F - x) + (rng.nextFloat() - 0.5F) * 1.2F;
            float length = unit * (0.14F + 0.22F * rng.nextFloat() + 0.12F * fl);
            float strength = lv * (0.55F + 0.45F * rng.nextFloat());
            bolt(vc, m, rng, x, y, angle, length, strength, unit, true);
        }
        g.flush();
    }

    // 들쭉날쭉한 번개 한 줄기 (끝으로 갈수록 옅어짐) + 가끔 곁가지
    private static void bolt(VertexConsumer vc, Matrix4f m, Random rng, float x, float y, float angle, float length,
                             float strength, float unit, boolean mayBranch) {
        int segs = 7;
        float dx = Mth.cos(angle), dy = Mth.sin(angle);
        float px = x, py = y;
        for (int i = 1; i <= segs; i++) {
            float t = (float) i / segs;
            float jitter = i < segs ? (rng.nextFloat() - 0.5F) * length * 0.16F : 0F;
            float nx = x + dx * length * t - dy * jitter, ny = y + dy * length * t + dx * jitter;
            float fade = strength * (1F - 0.65F * (t - 1F / segs));
            seg(vc, m, px, py, nx, ny, unit * 0.011F, 0.30F, 0.70F, 1.0F, 0.34F * fade);    // 바깥 번짐
            seg(vc, m, px, py, nx, ny, unit * 0.0032F, 0.85F, 0.95F, 1.0F, 0.95F * fade);   // 하얀 심
            if (mayBranch && i == 3 && rng.nextFloat() < 0.6F) {
                float side = rng.nextBoolean() ? 0.55F : -0.55F;
                bolt(vc, m, rng, nx, ny, angle + side, length * 0.42F, strength * 0.7F, unit, false);
            }
            px = nx;
            py = ny;
        }
    }

    // 굵기가 있는 선분 (half = 굵기의 절반)
    private static void seg(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1, float half,
                            float r, float g, float b, float a) {
        float dx = x1 - x0, dy = y1 - y0;
        float len = Mth.sqrt(dx * dx + dy * dy);
        if (len < 1.0E-4F) {
            return;
        }
        float nx = -dy / len * half, ny = dx / len * half;
        vc.vertex(m, x0 + nx, y0 + ny, 0F).color(r, g, b, a).endVertex();
        vc.vertex(m, x0 - nx, y0 - ny, 0F).color(r, g, b, a).endVertex();
        vc.vertex(m, x1 - nx, y1 - ny, 0F).color(r, g, b, a).endVertex();
        vc.vertex(m, x1 + nx, y1 + ny, 0F).color(r, g, b, a).endVertex();
    }

    // 푸른 흰빛 사각형 — 꼭짓점마다 진하기를 따로 (왼위, 오른위, 오른아래, 왼아래)
    private static void rect(VertexConsumer vc, Matrix4f m, float x0, float y0, float x1, float y1,
                             float aTopLeft, float aTopRight, float aBottomRight, float aBottomLeft) {
        vc.vertex(m, x0, y0, 0F).color(0.45F, 0.75F, 1.0F, aTopLeft).endVertex();
        vc.vertex(m, x0, y1, 0F).color(0.45F, 0.75F, 1.0F, aBottomLeft).endVertex();
        vc.vertex(m, x1, y1, 0F).color(0.45F, 0.75F, 1.0F, aBottomRight).endVertex();
        vc.vertex(m, x1, y0, 0F).color(0.45F, 0.75F, 1.0F, aTopRight).endVertex();
    }
}
