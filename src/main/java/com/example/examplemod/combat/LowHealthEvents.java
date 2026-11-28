package com.example.examplemod.combat;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3f;

// 빈사 상태 (최대 체력의 30% 이하): 발밑에 작은 핏방울 파티클 (모두에게 보임 — 빈사 어필)
// 심장박동 소리·붉은 비네트는 클라이언트가 자기 체력을 보고 직접 처리 (client.LowHealthEffects)
public class LowHealthEvents {

    // 빈사 기준 = 최대 체력의 30% (2026-11-21: 예전엔 체력 6 고정이라 불사조(16)는 37%, 사이보그(26)는 23%에서 켜졌음.
    // 기본 체력 20이면 6으로 예전과 같음)
    public static final float THRESHOLD_RATIO = 0.3F;
    public static final float FAST_BEAT_RATIO = 0.15F;   // 이 아래면 심장박동이 빨라짐 (20 기준 3)

    public static float threshold(net.minecraft.world.entity.LivingEntity entity) {
        return entity.getMaxHealth() * THRESHOLD_RATIO;
    }

    private static final DustParticleOptions BLOOD_DRIP =
            new DustParticleOptions(new Vector3f(0.55F, 0.04F, 0.04F), 0.7F);

    // PlayerTickHub가 매 틱 호출
    public static void tick(ServerPlayer player, ServerLevel level) {
        if (level.getGameTime() % 10 != 0) {
            return;   // 0.5초마다
        }
        if (player.isSpectator() || player.isCreative()
                || !player.isAlive() || player.getHealth() > threshold(player)) {
            return;
        }
        level.sendParticles(BLOOD_DRIP,
                player.getX(), player.getY() + 0.1D, player.getZ(),
                2, 0.2D, 0.02D, 0.2D, 0.0D);
    }
}
