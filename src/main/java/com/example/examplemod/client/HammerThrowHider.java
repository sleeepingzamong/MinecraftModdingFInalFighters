package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.entity.SkillProjectileEntity;
import com.example.examplemod.item.HammerItem;
import com.example.examplemod.registry.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Set;

// 해머 Z: 던진 망치가 날아가는 동안 손에 든 망치를 안 보이게 (예전엔 던져도 손에 그대로라 두 자루처럼 보였음, 2026-11-15)
//  - 3인칭·남의 화면: 플레이어를 그리는 동안만 클라의 손 칸을 잠깐 비웠다가 바로 되돌림 (아이템·서버는 그대로)
//  - 본인 1인칭: 오른손 그리기를 건너뜀
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class HammerThrowHider {

    private static final Set<Integer> THROWN = new HashSet<>();   // 망치가 날아가는 중인 플레이어 id

    private static Player swappedPlayer;
    private static int swappedSlot = -1;
    private static ItemStack swappedStack = ItemStack.EMPTY;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        restore();   // 안전장치: 혹시 그리기 도중 끊겼어도 다음 틱엔 반드시 원래대로
        THROWN.clear();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof SkillProjectileEntity p && p.isAlive() && p.getItem().is(ModItems.HAMMER_THROWN.get())
                    && p.getOwner() != null) {
                THROWN.add(p.getOwner().getId());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (GhostRender.isRendering() || THROWN.isEmpty() || swappedPlayer != null) {
            return;
        }
        Player player = event.getEntity();
        if (!THROWN.contains(player.getId()) || !(player.getMainHandItem().getItem() instanceof HammerItem)) {
            return;
        }
        Inventory inv = player.getInventory();
        swappedPlayer = player;
        swappedSlot = inv.selected;
        swappedStack = inv.items.get(inv.selected);
        inv.items.set(inv.selected, ItemStack.EMPTY);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (!GhostRender.isRendering() && swappedPlayer == event.getEntity()) {
            restore();
        }
    }

    private static void restore() {
        if (swappedPlayer != null) {
            Inventory inv = swappedPlayer.getInventory();
            if (swappedSlot >= 0 && swappedSlot < inv.items.size() && inv.items.get(swappedSlot).isEmpty()) {
                inv.items.set(swappedSlot, swappedStack);
            }
            swappedPlayer = null;
            swappedSlot = -1;
            swappedStack = ItemStack.EMPTY;
        }
    }

    // 본인 1인칭: 망치가 날아가는 동안 오른손(망치) 그리기 생략
    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getHand() == InteractionHand.MAIN_HAND && mc.player != null && THROWN.contains(mc.player.getId())
                && event.getItemStack().getItem() instanceof HammerItem) {
            event.setCanceled(true);
        }
    }
}
