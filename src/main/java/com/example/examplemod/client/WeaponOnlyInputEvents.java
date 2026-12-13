package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.WeaponOnlyAttackEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 무기 없이 플레이어·몹을 조준하고 좌클릭하면 팔 휘두르기부터 시작되지 않게 함 (2026-12-13)
// 데미지 차단은 combat/WeaponOnlyAttackEvents가 서버에서 처리 — 이건 "때린 것처럼 보이는" 모션만 막는 용도.
// 블록을 보고 있거나 허공을 칠 때는 건드리지 않음 (블록 캐기·허공 휘두르기는 그대로)
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class WeaponOnlyInputEvents {

    @SubscribeEvent
    public static void onAttackKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !(mc.hitResult instanceof EntityHitResult hit)) {
            return;
        }
        if (!WeaponOnlyAttackEvents.isProtectedTarget(hit.getEntity())
                || WeaponOnlyAttackEvents.isWeapon(player.getMainHandItem())) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }
}
