package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.StatusSync;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

// 머리 위 표식 한 줄 (이름표 바로 위, 항상 카메라를 향함).
// 예전엔 패링·카드·공포 표식이 각자 거의 같은 높이에 따로 그려져 겹쳤음 → 전부 한 줄에 순서대로 놓고 가운데 정렬.
// 표식이 늘어나면 옆으로 붙음. 순서: 패링 칼(개수만큼) · 공포 귀신 · 블랙잭 카드 N/21 · 버프 아이콘들 · 분노
// 투명(도적 궁)이면 렌더 자체가 안 불려서 숨겨짐
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class OverheadRowRenderEvents {

    private static final float ICON = 10F, GAP = 2F, ITEM_GAP = 3F;   // 이름표 글자 기준 px (1px = 0.025칸)
    private static final float GHOST = 14F;
    private static final ResourceLocation PARRY_TEX = new ResourceLocation(ExampleMod.MODID, "textures/gui/samurai_x.png");
    private static final ResourceLocation GHOST_TEX = new ResourceLocation(ExampleMod.MODID, "textures/gui/ghost.png");
    private static final ResourceLocation CARD_TEX = new ResourceLocation(ExampleMod.MODID, "textures/item/blackjack.png");
    private static final ResourceLocation RAGE_TEX = new ResourceLocation(ExampleMod.MODID, "textures/particle/rage.png");

    // 머리 위에 보여 줄 버프 (상태 아이콘과 같은 그림)
    private static final int[] BUFFS = {
            StatusSync.DOUBLE_HIT, StatusSync.ENHANCE, StatusSync.FRENZY, StatusSync.RAMPAGE,
            StatusSync.COIN_SEVEN, StatusSync.COIN_SKULL, StatusSync.JACKPOT, StatusSync.CURSED, StatusSync.BUG_IGNORE};
    private static final ResourceLocation[] BUFF_TEX = new ResourceLocation[StatusSync.TRACKED.size()];

    // 한 칸: 그림(크기), 위아래 살랑임, 옆에 붙는 글자(카드 N/21) 또는 오른쪽 아래 작은 숫자(겹친 수)
    private record Item(ResourceLocation tex, float size, float bob, String sideText, String count) {
        float width(Font font) {
            return sideText == null ? size : size + 2F + font.width(sideText);
        }
    }

    private static ResourceLocation buffTex(int bit) {
        if (BUFF_TEX[bit] == null) {
            BUFF_TEX[bit] = new ResourceLocation(ExampleMod.MODID,
                    "textures/mob_effect/" + StatusSync.TRACKED.get(bit).getId().getPath() + ".png");
        }
        return BUFF_TEX[bit];
    }

    @SubscribeEvent
    public static void onRenderLiving(RenderLivingEvent.Post<?, ?> event) {
        if (GhostRender.isRendering()) {
            return;
        }
        LivingEntity entity = event.getEntity();
        int id = entity.getId();
        float t = entity.tickCount + event.getPartialTick();
        List<Item> items = new ArrayList<>();

        int parry = ClientParryMarks.get(id);
        for (int i = 0; i < parry; i++) {
            items.add(new Item(PARRY_TEX, ICON, 0F, null, null));
        }
        if (ClientFearData.get(id) > 0) {
            items.add(new Item(GHOST_TEX, GHOST, (float) Math.sin(t / 8.0F) * 1.5F, null, null));
        }
        if (ClientCardMark.isMarked(id)) {
            items.add(new Item(CARD_TEX, ICON, (float) Math.sin(t / 9.0F) * 1.2F, ClientCardMark.getSum() + " / 21", null));
        }
        for (int bit : BUFFS) {
            int amp = ClientEntityStatus.amplifier(entity, bit);
            if (amp >= 0) {
                items.add(new Item(buffTex(bit), ICON, 0F, null, amp > 0 ? String.valueOf(amp + 1) : null));
            }
        }
        int rage = ClientEntityStatus.rage(entity);
        if (rage > 0) {
            items.add(new Item(RAGE_TEX, ICON, 0F, null, String.valueOf(rage)));
        }
        if (items.isEmpty()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        pose.pushPose();
        pose.translate(0.0D, entity.getBbHeight() + 0.78D, 0.0D);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        pose.scale(-0.025F, -0.025F, 0.025F);
        Matrix4f m = pose.last().pose();
        Matrix3f n = pose.last().normal();

        // 칸 사이 간격: 같은 그림이 연달아 오면(패링 칼 여러 개) 좁게, 다른 표식 사이는 조금 넓게
        float[] gapBefore = new float[items.size()];
        float total = 0F;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (i > 0) {
                gapBefore[i] = it.tex.equals(items.get(i - 1).tex) && it.sideText == null ? GAP : ITEM_GAP;
            }
            total += gapBefore[i] + it.width(font);
        }
        float x = -total / 2F;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            x += gapBefore[i];
            float y = -it.size / 2F + it.bob;
            VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucent(it.tex));
            vertex(vc, m, n, x, y + it.size, 0F, 1F);
            vertex(vc, m, n, x + it.size, y + it.size, 1F, 1F);
            vertex(vc, m, n, x + it.size, y, 1F, 0F);
            vertex(vc, m, n, x, y, 0F, 0F);
            if (it.sideText != null) {
                // 카드 옆 "N / 21" (금색 굵게, 벽 너머로도 보임)
                Component text = Component.literal(it.sideText).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
                font.drawInBatch(text, x + it.size + 2F, -4F, 0xFFFFFF, false, m,
                        buffers, Font.DisplayMode.SEE_THROUGH, 0x40000000, LightTexture.FULL_BRIGHT);
            }
            if (it.count != null) {
                // 겹친 수 (코인 7 두 번 = 2, 분노 4 등): 아이콘 오른쪽 아래 작은 숫자
                pose.pushPose();
                pose.translate(x + it.size - 2F, 1F, -0.01F);
                pose.scale(0.6F, 0.6F, 0.6F);
                font.drawInBatch(it.count, 0F, 0F, 0xFFFFFFFF, true, pose.last().pose(),
                        buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
                pose.popPose();
            }
            x += it.width(font);
        }
        pose.popPose();
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v) {
        vc.vertex(m, x, y, 0F)
                .color(255, 255, 255, 255)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(n, 0F, 1F, 0F)
                .endVertex();
    }
}
