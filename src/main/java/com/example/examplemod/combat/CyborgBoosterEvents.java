package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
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
    private static final double HIT_RANGE = 1.0D;             // 몸 주변 이 거리 안에 들어온 적과 충돌
    // =================

    private static final Map<UUID, Integer> DASHING = new HashMap<>();   // 남은 틱
    private static final Map<UUID, Vec3> DIRECTION = new HashMap<>();    // 돌진 방향 (수평, 시작 때 고정)

    public static void start(ServerPlayer player, ServerLevel level) {
        Vec3 look = player.getLookAngle();
        Vec3 dir = new Vec3(look.x, 0, look.z);
        dir = dir.lengthSqr() < 1.0E-4 ? Vec3.directionFromRotation(0, player.getYRot()) : dir.normalize();
        DASHING.put(player.getUUID(), DASH_TICKS);
        DIRECTION.put(player.getUUID(), dir);
        player.setDeltaMovement(dir.scale(DASH_SPEED).add(0, 0.1, 0));
        player.hurtMarked = true;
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
        if (left <= 0 || dir == null || !player.isAlive() || StunManager.isStunned(player) || player.horizontalCollision) {
            stop(player, false);
            return;
        }
        // 등 뒤로 부스터 분사 (청록 전기 불꽃 + 연기)
        double bx = player.getX() - dir.x * 0.6, bz = player.getZ() - dir.z * 0.6;
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, bx, player.getY() + 1.1, bz, 6, 0.15, 0.25, 0.15, 0.05);
        level.sendParticles(ParticleTypes.SMOKE, bx, player.getY() + 0.9, bz, 3, 0.1, 0.15, 0.1, 0.01);

        // 앞쪽에서 가장 가까운 적 하나와 충돌
        LivingEntity hit = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity t : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(HIT_RANGE),
                e -> e != player && e.isAlive() && !e.isSpectator() && !(e instanceof ArmorStand) && !e.isAlliedTo(player))) {
            Vec3 to = t.position().subtract(player.position());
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
            stop(player, true);
            return;
        }
        player.setDeltaMovement(dir.x * DASH_SPEED, player.getDeltaMovement().y, dir.z * DASH_SPEED);
        player.hurtMarked = true;
        DASHING.put(id, left - 1);
    }

    private static void stop(ServerPlayer player, boolean collided) {
        DASHING.remove(player.getUUID());
        DIRECTION.remove(player.getUUID());
        if (collided) {
            player.setDeltaMovement(player.getDeltaMovement().scale(0.2));   // 박고 나면 그 자리에 멈춤
            player.hurtMarked = true;
        }
    }

    public static void clear(ServerPlayer player) {
        DASHING.remove(player.getUUID());
        DIRECTION.remove(player.getUUID());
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
