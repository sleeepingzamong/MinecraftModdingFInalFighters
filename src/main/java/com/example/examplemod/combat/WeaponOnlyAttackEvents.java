package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.item.RevolverItem;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 무기를 들었을 때만 평타 가능 (2026-12-13)
// - 맨손이나 무기가 아닌 아이템(음식·블록·곡괭이 등)으로는 플레이어·몹을 때릴 수 없음
// - 황금 사과 먹기·눈덩이 던지기 같은 우클릭 사용은 그대로 됨
// - 활·쇠뇌는 아예 사용 불가 (당기기·장전·발사 전부)
// 스킬 데미지는 이 경로(AttackEntityEvent)를 타지 않으므로 영향 없음.
// 클라 쪽 팔 휘두르기 차단은 client/WeaponOnlyInputEvents (여기는 서버·클라 공통 판정)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class WeaponOnlyAttackEvents {

    // 평타가 허용되는 아이템: 모드 무기(전부 SwordItem 계열 + 리볼버), 마크 검·도끼·삼지창
    // 무기를 추가/제외하려면 여기만 고치면 됨
    public static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;   // 맨손
        }
        Item item = stack.getItem();
        return item instanceof SwordItem
                || item instanceof AxeItem
                || item instanceof TridentItem
                || item instanceof RevolverItem;
    }

    // 사용 자체를 막는 아이템: 활·쇠뇌
    public static boolean isBlockedRanged(ItemStack stack) {
        Item item = stack.getItem();
        return item instanceof BowItem || item instanceof CrossbowItem;
    }

    // 무기 없이 못 때리는 대상: 살아있는 것(플레이어·몹). 보트·액자·갑옷 거치대 같은 건 예전처럼 손으로 부숨
    public static boolean isProtectedTarget(Entity target) {
        return target instanceof LivingEntity && !(target instanceof ArmorStand);
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        Player player = event.getEntity();
        if (isProtectedTarget(event.getTarget()) && !isWeapon(player.getMainHandItem())) {
            event.setCanceled(true);
        }
    }

    // 활·쇠뇌 우클릭 차단 (당기기 시작·장전·발사 모두 이 경로)
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (isBlockedRanged(event.getItemStack())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    // 안전장치: 다른 경로로 활을 당기기 시작해도 끊음
    @SubscribeEvent
    public static void onUseItemStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player && isBlockedRanged(event.getItem())) {
            event.setCanceled(true);
        }
    }
}
