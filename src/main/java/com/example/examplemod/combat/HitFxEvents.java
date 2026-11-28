package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.FxS2CPacket;
import com.example.examplemod.network.ModMessages;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 캐릭터별 평타 타격 이펙트 (2026-11-15, 11-21 보강) — 평타가 실제로 데미지를 넣으면 맞은 자리에 캐릭터 색 연출 (클라 ClientImpactFx)
//  손오공 금빛 고리 / 해커 초록 디지털 낫 자국+깨진 화면 조각 / 검사 푸른 칼자국 / 도적 검보라 칼자국 /
//  해머 노란 먼지 고리 / 광전사 굵은 붉은 도끼 자국+발밑 충격파+화면 흔들림 / 갬블러 금빛 칩 / 사이보그 청록 충격파+전기 줄기
//  칼·낫·도끼 자국은 실제 휘두른 궤적(Better Combat 모션 — 가로 오→왼, 왼쪽 위에서 내려 베기 등)을 따라감. 불사조(불꽃)는 원래 연출
// "평타"만 골라내는 법: Better Combat 평타는 서버에서 바닐라 Player.attack을 거치고 그때 AttackEntityEvent가 먼저 불림
// → 그 틱에 그 대상에게 들어간 직접 피해만 평타로 봄 (스킬의 playerAttack 피해·투사체는 제외)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class HitFxEvents {

    private record Pending(int targetId, long tick) {}

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PENDING.put(player.getUUID(), new Pending(event.getTarget().getId(), player.level().getGameTime()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)
                || event.getSource().getDirectEntity() != attacker || event.getAmount() <= 0) {
            return;
        }
        Pending p = PENDING.get(attacker.getUUID());
        LivingEntity victim = event.getEntity();
        if (p == null || p.targetId() != victim.getId() || p.tick() != attacker.level().getGameTime()) {
            return;
        }
        PENDING.remove(attacker.getUUID());
        int kind = switch (PlayerCharacterManager.getCharacter(attacker)) {
            case MONKEY -> FxS2CPacket.HIT_MONKEY;
            case HACKER -> FxS2CPacket.HIT_HACKER;
            case SWORDSMAN -> FxS2CPacket.HIT_SWORDSMAN;
            case DOJUK -> FxS2CPacket.HIT_DOJUK;
            case HAMMER -> FxS2CPacket.HIT_HAMMER;
            case BERSERKER -> FxS2CPacket.HIT_BERSERKER;
            case GAMBLER -> FxS2CPacket.HIT_GAMBLER;
            case CYBORG -> FxS2CPacket.HIT_CYBORG;   // 2026-11-21: 너클 서버 파티클 대신 청록 충격파·전기 줄기
            default -> 0;   // 불사조·없음: 원래 연출
        };
        if (kind == 0) {
            return;
        }
        Vec3 chest = victim.position().add(0, victim.getBbHeight() * 0.6, 0);
        Vec3 dir = chest.subtract(attacker.getEyePosition());
        dir = dir.lengthSqr() < 1.0E-6 ? attacker.getLookAngle() : dir.normalize();
        Vec3 hit = chest.subtract(dir.scale(victim.getBbWidth() * 0.5));   // 공격자 쪽 몸 표면
        if (kind == FxS2CPacket.HIT_HAMMER) {
            hit = new Vec3(victim.getX(), victim.getY(), victim.getZ());   // 해머는 맞은 사람 발밑에서 먼지 고리
        }
        // entityId = 공격자 (받는 클라가 휘두르는 모션을 읽음), duration = 맞은 대상 (광전사: 맞은 사람만 화면 흔들림)
        ModMessages.sendToTracking(new FxS2CPacket(FxS2CPacket.HIT_FX, attacker.getId(), hit.x, hit.y, hit.z,
                dir.x, dir.y, dir.z, victim.getId(), kind), victim);
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }
}
