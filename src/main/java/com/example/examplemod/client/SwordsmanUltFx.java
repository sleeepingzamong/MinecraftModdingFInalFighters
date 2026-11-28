package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.StatusSync;
import com.example.examplemod.item.KatanaItem;
import com.example.examplemod.network.ModMessages;
import com.example.examplemod.network.SwingFxC2SPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 검사 궁(강화) 푸른 연출 (2026-11-15, 예전 주황 불꽃·빨간 포자 → 검사 파랑 테마)
//  - 칼날에 푸른 빛: 강화 중인 검사를 그린 직후 손에 든 칼만 발광 파랑으로 한 번 더 덧그림 (모두에게)
//  - 휘두를 때마다 푸른 초승달 검기: 본인 클라가 휘두름을 감지해 바로 그리고 서버에 알림 → 서버가 주변에 퍼뜨림
//    (Better Combat은 휘두르기 시작할 때 공격 쿨을 0으로 되돌림 — 그 순간을 휘두름으로 봄. 빗나가도 나옴)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class SwordsmanUltFx {

    private static final RandomSource RNG = RandomSource.create();
    private static float lastScale = 1F;
    private static Item lastItem = null;
    private static int lastSlot = -1;

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Post event) {
        if (GhostRender.isRendering()) {
            return;
        }
        AbstractClientPlayer player = (AbstractClientPlayer) event.getEntity();
        if (player.isInvisible() || !(player.getMainHandItem().getItem() instanceof KatanaItem) || !isEnhanced(player)) {
            return;
        }
        float pt = event.getPartialTick();
        float pulse = 0.8F + 0.2F * Mth.sin((ClientSkillFx.now() + pt) * 0.35F);
        GhostRender.renderWith(event.getRenderer(), player, pt, event.getPoseStack(),
                GhostRender.itemGlowOnly(event.getMultiBufferSource(), 0.3F, 0.6F, 1.0F, 0.85F * pulse),
                event.getPackedLight(), 0, 0, 0);
    }

    // 본인은 자기 물약 효과(서버가 바로 보내 줌)로, 남은 상태 동기화(StatusSync)로 판단
    private static boolean isEnhanced(AbstractClientPlayer player) {
        if (player == Minecraft.getInstance().player) {
            return player.hasEffect(com.example.examplemod.registry.ModEffects.ENHANCE.get());
        }
        return ClientEntityStatus.has(player, StatusSync.ENHANCE);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer me = mc.player;
        if (me == null || mc.isPaused()) {
            return;
        }
        float scale = me.getAttackStrengthScale(0F);
        Item held = me.getMainHandItem().getItem();
        int slot = me.getInventory().selected;
        boolean sameItem = slot == lastSlot && held == lastItem;   // 아이템을 바꿔 들어도 쿨이 0이 되므로 그건 제외
        // 공격 쿨은 가만두면 계속 오르기만 하므로 조금이라도 내려가면 "휘두름" (연속 콤보처럼 쿨이 덜 찬 채 휘둘러도 잡힘)
        if (sameItem && lastScale - scale > 0.1F && held instanceof KatanaItem && !me.isSpectator() && isEnhanced(me)) {
            int seed = RNG.nextInt();
            // 칼이 실제로 지나가는 순간(준비 동작 = 공격 쿨의 절반 뒤)에 맞춰, 지금 재생 중인 휘두르기 모션 모양대로
            ClientImpactFx.addSwordArc(me, seed, Math.round(me.getCurrentItemAttackStrengthDelay() * 0.5F));
            ModMessages.sendToServer(new SwingFxC2SPacket(seed));
        }
        lastScale = scale;
        lastItem = held;
        lastSlot = slot;
    }
}
