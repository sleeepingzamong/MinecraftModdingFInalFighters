package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 눈덩이에 맞은 플레이어는 스턴 (범용 StunManager 사용)
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class SnowballStunEvents {

    private static final int STUN_TICKS = 40;    // 스턴 2초 (해머 투척과 동일)
    private static final int FREEZE_TICKS = 139; // 빙결 게이지 (140이면 동상 데미지가 시작되므로 그 직전까지)
                                                 // 가루눈에 들어간 것처럼 화면에 얼음 결정이 가득 → 서서히 녹음

    @SubscribeEvent
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof Snowball snowball)) {
            return;
        }
        if (!(snowball.level() instanceof ServerLevel level)) {
            return;   // 서버에서만 판정
        }
        if (!(event.getRayTraceResult() instanceof EntityHitResult entityHit)) {
            return;   // 블록에 맞은 건 무시
        }
        if (!(entityHit.getEntity() instanceof ServerPlayer target)) {
            return;   // 플레이어만 스턴
        }
        if (snowball.getOwner() != null && target.isAlliedTo(snowball.getOwner())) {
            return;   // 같은 팀 눈덩이는 스턴 없음
        }

        StunManager.stun(target, STUN_TICKS);

        // 가루눈 빙결 연출: 맞은 플레이어 화면에 얼음 결정 오버레이 — 스턴 동안 꽉 차 있다가 풀리면 0.3초 만에 녹음 (아래 tick)
        if (target.getTicksFrozen() < FREEZE_TICKS) {
            target.setTicksFrozen(FREEZE_TICKS);
        }
        FROZEN.add(target.getUUID());

        // 명중 연출: 눈 부서지는 소리 + 눈송이 파티클
        level.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.SNOW_BREAK, SoundSource.PLAYERS, 1.0F, 1.3F);
        level.sendParticles(ParticleTypes.SNOWFLAKE,
                target.getX(), target.getY() + 1.2D, target.getZ(), 15, 0.3D, 0.4D, 0.3D, 0.05D);
    }

    // ===== 빙결 화면을 스턴 시간에 맞춤 (2026-11-21) =====
    // 예전: 빙결 게이지 139가 틱마다 2씩 녹아 3.5초 → 스턴(2초)이 풀린 뒤에도 1.5초 동안 화면이 얼어 있음
    // 지금: 스턴 동안은 게이지를 꽉 채워 두고, 스턴이 풀리는 순간부터 0.25초(5틱)에 걸쳐 서서히 녹음
    //       — 스턴 구속이 풀리며 좁아졌던 시야가 돌아오는 속도(StunManager)와 맞춤
    private static final java.util.Set<java.util.UUID> FROZEN = new java.util.HashSet<>();
    private static final java.util.Set<java.util.UUID> MELTING = new java.util.HashSet<>();
    private static final int MELT_STEP = 26;   // 바닐라가 틱마다 2씩 더 녹이므로 합쳐서 28 → 139가 5틱에 0

    // PlayerTickHub가 매 틱 호출 (StunManager.tick 다음 — 스턴이 끝난 그 틱에 바로 녹기 시작)
    public static void tick(ServerPlayer player) {
        java.util.UUID id = player.getUUID();
        if (FROZEN.contains(id)) {
            if (player.isAlive() && StunManager.isStunned(player)) {
                if (player.getTicksFrozen() < FREEZE_TICKS) {
                    player.setTicksFrozen(FREEZE_TICKS);
                }
            } else {
                FROZEN.remove(id);
                MELTING.add(id);
            }
        }
        if (MELTING.contains(id)) {
            int left = Math.max(0, player.getTicksFrozen() - MELT_STEP);
            player.setTicksFrozen(left);
            if (left == 0) {
                MELTING.remove(id);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        FROZEN.remove(event.getEntity().getUUID());
        MELTING.remove(event.getEntity().getUUID());
    }
}
