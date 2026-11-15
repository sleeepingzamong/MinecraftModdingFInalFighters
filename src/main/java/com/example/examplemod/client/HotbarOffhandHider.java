package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 사이보그 왼손 너클 칸 숨기기: 핫바를 그리는 동안만 클라의 왼손 칸을 잠깐 비웠다가, 다 그리면 바로 되돌림.
// (서버·손에 든 모습·인벤토리엔 영향 없음 — 핫바 왼쪽 칸만 안 그려져서 궁 게이지 바와 겹치지 않음)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class HotbarOffhandHider {

    private static ItemStack hidden = null;

    // 숨기는 왼손 아이템인지 (CombatHudOverlay가 바 폭 계산할 때도 씀)
    public static boolean hides(ItemStack stack) {
        return stack.is(ModItems.POWER_KNUCKLE.get());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPre(RenderGuiOverlayEvent.Pre event) {
        if (!event.getOverlay().id().equals(VanillaGuiOverlay.HOTBAR.id())) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || hidden != null) {
            return;
        }
        ItemStack off = player.getOffhandItem();
        if (hides(off)) {
            hidden = off;
            player.getInventory().offhand.set(0, ItemStack.EMPTY);
        }
    }

    @SubscribeEvent
    public static void onPost(RenderGuiOverlayEvent.Post event) {
        if (event.getOverlay().id().equals(VanillaGuiOverlay.HOTBAR.id())) {
            restore();
        }
    }

    // 안전장치: 혹시 Post가 안 불려도 다음 틱에 되돌림
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            restore();
        }
    }

    private static void restore() {
        if (hidden == null) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.getInventory().offhand.get(0).isEmpty()) {
            player.getInventory().offhand.set(0, hidden);
        }
        hidden = null;
    }
}
