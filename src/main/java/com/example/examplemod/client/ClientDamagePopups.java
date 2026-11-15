package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.config.FFConfig;
import com.example.examplemod.network.DamagePopupS2CPacket;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

// 데미지 숫자 팝업 (월드 공간 빌보드 렌더).
// 지형까지만 그려진 시점에 깊이 판정으로 그림 → 벽 뒤에서는 자연스럽게 가려지고,
// 월드에 박힌 텍스트라 원근·시차가 자연스럽다.
// (2026-11-14 개선) 큰 피해일수록 큰 글자, 처음엔 팡 커졌다 제자리, 어두운 테두리로 어디서나 또렷하게,
// 끝에는 서서히 흐려지며 사라짐. 내 몸에 뜨는 숫자(내가 맞은 피해)는 1인칭에서 안 그림 (화면 앞을 가려서)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientDamagePopups {

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final float FADE_PART = 0.35F;   // 수명의 마지막 35% 동안 흐려짐
    private static final float POP_TICKS = 3F;      // 처음 팡 커졌다 줄어드는 시간

    private static class Popup {
        final double x, y0, z;
        final String text;
        final int color, outline;
        final float size;
        final int entityId;
        int age = 0;

        Popup(double x, double y0, double z, String text, int color, int outline, float size, int entityId) {
            this.x = x;
            this.y0 = y0;
            this.z = z;
            this.text = text;
            this.color = color;
            this.outline = outline;
            this.size = size;
            this.entityId = entityId;
        }
    }

    private static final List<Popup> POPUPS = new ArrayList<>();

    // kind: DamagePopupS2CPacket.DAMAGE(금색) / HEADSHOT(빨강) / HEAL(초록, "+숫자")
    public static void add(double x, double y, double z, float amount, byte kind, int entityId) {
        String num = amount == Math.floor(amount)
                ? String.valueOf((int) amount)
                : String.format("%.1f", amount);
        int color, outline;
        float size = Mth.clamp(0.8F + amount * 0.05F, 0.85F, 1.5F);   // 1뎀 0.85배 · 4뎀 1배 · 8뎀 1.2배 · 14뎀 이상 1.5배
        if (kind == DamagePopupS2CPacket.HEAL) {
            num = "+" + num;
            color = ChatFormatting.GREEN.getColor();
            outline = 0x0B2A0B;
            size *= 0.9F;
        } else if (kind == DamagePopupS2CPacket.HEADSHOT) {
            color = ChatFormatting.RED.getColor();
            outline = 0x2A0505;
            size *= 1.1F;
        } else {
            color = ChatFormatting.GOLD.getColor();
            outline = 0x2A1A00;
        }
        POPUPS.add(new Popup(x, y, z, num, color, outline, size, entityId));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        int lifetime = FFConfig.POPUP_LIFETIME.get();
        Iterator<Popup> it = POPUPS.iterator();
        while (it.hasNext()) {
            if (++it.next().age >= lifetime) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        // 컷아웃 블록까지 그려진 직후 — 행렬이 유효하고, 깊이 버퍼에 지형이 있어 벽 가림이 자연스러움
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || POPUPS.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();

        float scale = (float) (double) FFConfig.POPUP_SCALE.get();
        double rise = FFConfig.POPUP_RISE.get();
        int lifetime = FFConfig.POPUP_LIFETIME.get();
        float partialTick = event.getPartialTick();
        boolean firstPersonSelf = mc.player != null && mc.getCameraEntity() == mc.player
                && mc.options.getCameraType().isFirstPerson();

        for (Popup p : POPUPS) {
            if (firstPersonSelf && p.entityId == mc.player.getId()) {
                continue;   // 내가 맞은 숫자: 1인칭에선 눈앞을 가리므로 안 그림 (하트·빨간 화면으로 충분)
            }
            float age = p.age + partialTick;
            float life = age / Math.max(1, lifetime);
            float alpha = life < 1F - FADE_PART ? 1F : Math.max(0F, (1F - life) / FADE_PART);
            if (alpha <= 0.03F) {
                continue;
            }
            float pop = age < POP_TICKS ? 1F + 0.45F * (1F - age / POP_TICKS) * (1F - age / POP_TICKS) : 1F;
            float s = 0.025F * scale * p.size * pop;
            double y = p.y0 + age * rise;

            pose.pushPose();
            pose.translate(p.x - cam.x, y - cam.y, p.z - cam.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(-s, -s, s);

            FormattedCharSequence text = Component.literal(p.text).withStyle(ChatFormatting.BOLD).getVisualOrderText();
            Matrix4f matrix = pose.last().pose();
            int a = Math.max(5, (int) (alpha * 255)) << 24;
            font.drawInBatch8xOutline(text, -font.width(text) / 2.0F, 0.0F,
                    a | p.color, a | p.outline, matrix, buffer, FULL_BRIGHT);
            pose.popPose();
        }
        buffer.endBatch();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        POPUPS.clear();
    }
}
