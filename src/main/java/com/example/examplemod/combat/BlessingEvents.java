package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.entity.BlessingEntity;
import com.example.examplemod.network.FxS2CPacket;
import com.example.examplemod.network.ModMessages;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 신전 가호 보호막 (2026-11-21) — BlessingEntity가 준 보호막(흡수)을 추적해서
// 모두에게 "누가 가호 보호막 중인지(일반/God)"를 알림 (StatusSync 비트 → 클라 ClientBlessingFx가 막을 그림),
// 보호막이 다 깎이면 깨짐 연출 + 소리, 시간이 다 되면 조용히 사라짐
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BlessingEvents {

    private static final Map<UUID, Boolean> SHIELDED = new HashMap<>();   // 가호 보호막 중인 사람 → God 여부

    private BlessingEvents() {
    }

    // 0 = 없음, 1 = 일반, 2 = God (StatusSync가 비트로 보냄)
    public static int shieldState(LivingEntity entity) {
        Boolean god = SHIELDED.get(entity.getUUID());
        return god == null ? 0 : (god ? 2 : 1);
    }

    // 가호를 받음: 명령어 /effect give 와 같은 효과 (입자 보임) + 흡수 연출·소리
    public static void grant(ServerPlayer player, BlessingEntity blessing, ServerLevel level, Vec3 c) {
        boolean god = player.getTags().contains(BlessingEntity.GOD_TAG);
        int seconds = god ? BlessingEntity.GOD_SECONDS : BlessingEntity.NORMAL_SECONDS;
        int amp = god ? BlessingEntity.GOD_AMP : BlessingEntity.NORMAL_AMP;
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, seconds * 20, amp, false, true));
        SHIELDED.put(player.getUUID(), god);
        StatusSync.markDirty(player);

        ModMessages.sendToNear(new FxS2CPacket(FxS2CPacket.BLESSING_TAKE, blessing.getId(), c.x, c.y, c.z,
                0, 0, 0, player.getId(), god ? 1 : 0), level, c.x, c.y, c.z, 96);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.NEUTRAL, 1.2F, god ? 1.15F : 1.5F);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 1.5F, 1.4F);
        if (god) {
            level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_ACTIVATE, SoundSource.NEUTRAL, 1.0F, 1.4F);
        }
    }

    // 결정이 다시 맺힘 (30초 뒤) — 멀리서도 들리게 크게
    public static void onReformed(ServerLevel level, Vec3 c) {
        level.playSound(null, c.x, c.y, c.z, SoundEvents.BEACON_ACTIVATE, SoundSource.NEUTRAL, 2.0F, 1.7F);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 2.0F, 0.9F);
    }

    // PlayerTickHub에서 매 틱: 보호막이 깨졌는지·끝났는지
    public static void tick(ServerPlayer player, ServerLevel level) {
        Boolean god = SHIELDED.get(player.getUUID());
        if (god == null) {
            return;
        }
        if (!player.isAlive() || !player.hasEffect(MobEffects.ABSORPTION)) {
            end(player);   // 시간이 다 됨·효과 지워짐(캐릭터 변경 등)·사망 → 조용히 사라짐
            return;
        }
        if (player.getAbsorptionAmount() <= 0.0F) {
            end(player);   // 다 깎임 → 유리처럼 깨짐
            Vec3 c = player.position().add(0, player.getBbHeight() * 0.5, 0);
            ModMessages.sendToTracking(FxS2CPacket.onEntity(FxS2CPacket.BLESSING_BREAK, player.getId(), 0, god ? 1 : 0), player);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1.3F, 1.3F);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 0.5F, 1.8F);
        }
    }

    private static void end(ServerPlayer player) {
        SHIELDED.remove(player.getUUID());
        StatusSync.markDirty(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SHIELDED.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SHIELDED.clear();
    }
}
