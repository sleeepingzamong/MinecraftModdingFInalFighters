package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 사이보그 Z: 부스터 돌진 — 바라보는 방향으로 0.3초(약 6칸) 돌진.
// 처음 부딪힌 적 한 명에게 데미지 + 진행 방향으로 강한 넉백을 주고 그 자리에서 멈춤 (몸통 박치기).
// 돌진 중 받는 피해 감소. 벽에 막히거나 스턴에 걸리면 끊김. (광전사 Z는 지나가는 적 전부를 치는 돌진)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class CyborgBoosterEvents {

    // ===== 튜닝 =====
    private static final int DASH_TICKS = 6;                  // 돌진 시간 (0.3초)
    private static final double DASH_SPEED = 1.0D;            // 틱당 이동 (매 틱 다시 걸어서 거리 일정 → 약 6칸)
    private static final float HIT_DAMAGE = 4.0F;             // 박치기 데미지
    private static final float HIT_KNOCKBACK = 1.4F;          // 넉백 세기 (진행 방향)
    private static final double HIT_LIFT = 0.25D;             // 맞은 적을 살짝 띄움
    private static final float DAMAGE_TAKEN_MULT = 0.7F;      // 돌진 중 받는 피해 30% 감소
    // 몸끼리 닿는 거리 여유 (2026-11-21: 1.0 → 0.25 — 예전엔 1칸 떨어져 있어도 박힌 것처럼 날아갔음).
    // 대신 지난 틱 자리~지금 자리를 이은 상자로 검사해서 빠르게 지나치며 놓치는 일은 없음
    private static final double HIT_RANGE = 0.25D;
    private static final Map<UUID, Vec3> LAST_POS = new HashMap<>();   // 지난 틱 위치 (훑기 판정용)
    // =================

    private static final Map<UUID, Integer> DASHING = new HashMap<>();   // 남은 틱
    private static final Map<UUID, Vec3> DIRECTION = new HashMap<>();    // 돌진 방향 (수평, 시작 때 고정)

    public static void start(ServerPlayer player, ServerLevel level) {
        Vec3 look = player.getLookAngle();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        dir = dir.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, player.getYRot()) : dir.normalize();
        DASHING.put(player.getUUID(), DASH_TICKS);
        DIRECTION.put(player.getUUID(), dir);
        LAST_POS.put(player.getUUID(), player.position());
        player.setDeltaMovement(dir.scale(DASH_SPEED).add(0, 0.1, 0));
        player.hurtMarked = true;
        // 등 뒤 청록 불꽃 꼬리 켜기 (클라 ClientMotionTrails가 끊김 없는 띠로 그림 — 예전 서버 파티클 6번은 점선처럼 보였음)
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BOOSTER,
                        player.getId(), player.getX(), player.getY(), player.getZ(), dir.x, 0, dir.z, DASH_TICKS, 1), player);
        // 부스터 점화 (Z 사운드 슬롯이 무음이라 임시 바닐라 소리 — 슬롯에 소리를 넣으면 이 두 줄은 제거)
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.0F, 0.7F);
        level.playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.6F, 1.4F);
    }

    // PlayerTickHub가 매 틱 호출
    public static void tick(ServerPlayer player, ServerLevel level) {
        UUID id = player.getUUID();
        Integer left = DASHING.get(id);
        if (left == null) {
            return;
        }
        Vec3 dir = DIRECTION.get(id);
        if (dir != null && player.isAlive() && !StunManager.isStunned(player) && player.horizontalCollision) {
            stop(player, END_WALL);    // 벽에 박음 → 벽에 불꽃 + "쾅"
            return;
        }
        if (left <= 0 && dir != null && player.isAlive() && !StunManager.isStunned(player)) {
            stop(player, END_MISS);    // 아무도 못 맞히고 끝 → 부스터 꺼지며 연기 + "피식"
            return;
        }
        if (left <= 0 || dir == null || !player.isAlive() || StunManager.isStunned(player)) {
            stop(player, END_QUIET);   // 스턴·사망 → 꼬리만 사라짐
            return;
        }
        // (부스터 분사는 클라가 그림 — 서버 파티클 없음)

        // 앞쪽에서 가장 가까운 적 하나와 충돌 — 지난 틱 자리부터 지금 자리까지 몸이 쓸고 간 범위 + 여유 0.25칸
        Vec3 last = LAST_POS.getOrDefault(id, player.position());
        AABB now = player.getBoundingBox();
        AABB swept = now.minmax(now.move(last.subtract(player.position()))).inflate(HIT_RANGE);
        LAST_POS.put(id, player.position());
        LivingEntity hit = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, swept,
                e -> e != player && e.isAlive() && !e.isSpectator() && !(e instanceof ArmorStand) && !e.isAlliedTo(player))) {
            Vec3 to = t.position().subtract(last);   // 이번 틱 출발 자리 기준 (그 사이 지나친 적도 잡히게)
            if (to.x * dir.x + to.z * dir.z < -0.3) {
                continue;   // 등 뒤에 있는 적은 제외
            }
            double d = to.lengthSqr();
            if (d < best) {
                best = d;
                hit = t;
            }
        }
        if (hit != null) {
            hit.hurt(level.damageSources().playerAttack(player), HIT_DAMAGE);
            hit.knockback(HIT_KNOCKBACK, -dir.x, -dir.z);   // knockback은 (x,z)의 반대로 밀므로 -방향을 넣음 = 진행 방향으로
            hit.setDeltaMovement(hit.getDeltaMovement().add(0, HIT_LIFT, 0));
            hit.hurtMarked = true;
            level.sendParticles(ParticleTypes.EXPLOSION, hit.getX(), hit.getY() + 1.0, hit.getZ(), 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, hit.getX(), hit.getY() + 1.0, hit.getZ(), 20, 0.4, 0.5, 0.4, 0.2);
            level.playSound(null, hit.getX(), hit.getY(), hit.getZ(),
                    SoundEvents.IRON_GOLEM_ATTACK, SoundSource.PLAYERS, 1.0F, 0.9F);
            level.playSound(null, hit.getX(), hit.getY(), hit.getZ(),
                    SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.PLAYERS, 1.0F, 0.8F);
            stop(player, END_HIT);
            return;
        }
        player.setDeltaMovement(dir.x * DASH_SPEED, player.getDeltaMovement().y, dir.z * DASH_SPEED);
        player.hurtMarked = true;
        DASHING.put(id, left - 1);
    }

    // 끝난 이유 — FxS2CPacket.BOOSTER의 seed로 보낼 땐 명중(END_HIT)도 0(꼬리만 사라짐)으로 바꿔 보냄 (1은 "시작")
    private static final int END_QUIET = 0, END_HIT = 4, END_MISS = 2, END_WALL = 3;

    private static void stop(ServerPlayer player, int reason) {
        boolean wasDashing = DASHING.remove(player.getUUID()) != null;
        Vec3 dir = DIRECTION.remove(player.getUUID());
        LAST_POS.remove(player.getUUID());
        if (reason == END_HIT || reason == END_WALL) {
            player.setDeltaMovement(player.getDeltaMovement().scale(0.2));   // 박고 나면 그 자리에 멈춤
            player.hurtMarked = true;
        }
        if (wasDashing) {
            endFx(player, dir == null ? Vec3.ZERO : dir, reason);
        }
    }

    // 꼬리 끄기 + 끝 연출 (빗나감: 연기 피식 / 벽: 벽에 불꽃 쾅)
    private static void endFx(ServerPlayer player, Vec3 dir, int reason) {
        double x = player.getX(), y = player.getY(), z = player.getZ();
        if (reason == END_WALL) {
            x += dir.x * (player.getBbWidth() / 2 + 0.1);   // 몸 앞쪽 벽면 근처
            z += dir.z * (player.getBbWidth() / 2 + 0.1);
            y += 1.0;
        }
        com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.BOOSTER,
                        player.getId(), x, y, z, dir.x, 0, dir.z, 0, reason == END_HIT ? 0 : reason), player);
        if (reason == END_MISS) {
            player.level().playSound(null, player.getX(), player.getY() + 1.0, player.getZ(),
                    com.example.examplemod.registry.ModSounds.BOOSTER_FIZZLE.get(), SoundSource.PLAYERS, 1.0F, 1.0F);
        } else if (reason == END_WALL) {
            player.level().playSound(null, x, y, z,
                    com.example.examplemod.registry.ModSounds.BOOSTER_CRASH.get(), SoundSource.PLAYERS, 1.4F, 1.0F);
        }
    }

    public static void clear(ServerPlayer player) {
        stop(player, END_QUIET);
    }

    // 돌진 중 받는 피해 감소
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && DASHING.containsKey(player.getUUID())) {
            event.setAmount(event.getAmount() * DAMAGE_TAKEN_MULT);
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clear(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clear(player);
        }
    }
}
