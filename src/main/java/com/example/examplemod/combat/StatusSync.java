package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.EntityStatusS2CPacket;
import com.example.examplemod.network.ModMessages;
import com.example.examplemod.registry.ModEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Collections;

// 엔티티 상태(스턴·해킹·버프·광전사 분노)를 주변 사람 화면에도 알려 줌.
// 바닐라는 상태 효과를 본인에게만 보내서, 남의 버프·스턴을 그릴 수가 없었음 → 바뀔 때만 패킷 1개.
// 클라(ClientEntityStatus)는 이걸로 머리 위 버프 아이콘, 스턴 전기, 해킹 글리치를 그림.
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class StatusSync {

    // 비트 번호 = 아래 TRACKED 순서 (클라도 이 번호로 읽음)
    public static final int STUNNED = 0, HACKED = 1, FRENZY = 2, RAMPAGE = 3, DOUBLE_HIT = 4, ENHANCE = 5,
            BUG_IGNORE = 6, COIN_SEVEN = 7, COIN_SKULL = 8, JACKPOT = 9, CURSED = 10;
    // 효과가 아닌 상태 비트 (TRACKED 뒤 번호라 단계 배열과 안 섞임): 신전 가호 보호막 일반/God (BlessingEvents)
    public static final int BLESS = 16, BLESS_GOD = 17;

    public static final List<RegistryObject<MobEffect>> TRACKED = List.of(
            ModEffects.STUNNED, ModEffects.HACKED, ModEffects.FRENZY, ModEffects.RAMPAGE, ModEffects.DOUBLE_HIT,
            ModEffects.ENHANCE, ModEffects.BUG_IGNORE, ModEffects.COIN_SEVEN, ModEffects.COIN_SKULL,
            ModEffects.JACKPOT, ModEffects.CURSED);

    private record State(int mask, byte[] amps, int rage) {
        boolean same(State o) {
            return o != null && o.mask == mask && o.rage == rage && Arrays.equals(o.amps, amps);
        }

        boolean empty() {
            return mask == 0 && rage == 0;
        }
    }

    private static final Set<LivingEntity> DIRTY = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Integer, State> LAST = new HashMap<>();   // 엔티티 id → 마지막으로 보낸 상태

    // 상태가 바뀌었을 수 있음 → 이번 틱 끝에 다시 계산해서 달라졌으면 보냄 (광전사 분노도 여기로 알림)
    public static void markDirty(LivingEntity entity) {
        if (!entity.level().isClientSide()) {
            DIRTY.add(entity);
        }
    }

    private static boolean tracked(MobEffect effect) {
        if (effect == null) {
            return false;
        }
        for (RegistryObject<MobEffect> ro : TRACKED) {
            if (ro.get() == effect) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onEffectAdded(MobEffectEvent.Added event) {
        if (event.getEffectInstance() != null && tracked(event.getEffectInstance().getEffect())) {
            markDirty(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onEffectRemoved(MobEffectEvent.Remove event) {
        if (tracked(event.getEffect())) {
            markDirty(event.getEntity());
        }
    }

    @SubscribeEvent
    public static void onEffectExpired(MobEffectEvent.Expired event) {
        if (event.getEffectInstance() != null && tracked(event.getEffectInstance().getEffect())) {
            markDirty(event.getEntity());
        }
    }

    // 부활하면 새 몸엔 효과가 없음 → 남아 있던 아이콘 지우기
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            markDirty(player);
        }
    }

    // 틱 끝: 효과 추가·제거가 다 반영된 뒤 계산
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || DIRTY.isEmpty()) {
            return;
        }
        List<LivingEntity> list = new ArrayList<>(DIRTY);
        DIRTY.clear();
        for (LivingEntity entity : list) {
            if (entity.isRemoved()) {
                LAST.remove(entity.getId());
                continue;
            }
            State now = compute(entity);
            State before = LAST.get(entity.getId());
            if (now.same(before) || (before == null && now.empty())) {
                continue;
            }
            LAST.put(entity.getId(), now);
            ModMessages.sendToTracking(new EntityStatusS2CPacket(entity.getId(), now.mask, now.amps, now.rage), entity);
        }
    }

    private static State compute(LivingEntity entity) {
        int mask = 0;
        byte[] buf = new byte[TRACKED.size()];
        int n = 0;
        for (int i = 0; i < TRACKED.size(); i++) {
            MobEffectInstance inst = entity.getEffect(TRACKED.get(i).get());
            if (inst != null) {
                mask |= 1 << i;
                buf[n++] = (byte) Math.min(127, inst.getAmplifier());
            }
        }
        int bless = BlessingEvents.shieldState(entity);
        if (bless == 1) {
            mask |= 1 << BLESS;
        } else if (bless == 2) {
            mask |= 1 << BLESS_GOD;
        }
        int rage = entity instanceof ServerPlayer sp ? BerserkerEvents.getRage(sp) : 0;
        return new State(mask, Arrays.copyOf(buf, n), rage);
    }

    // 새로 보이기 시작한 사람에게 지금 상태 알려 주기 (멀리서 다가온 경우)
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher)) {
            return;
        }
        Entity target = event.getTarget();
        State state = LAST.get(target.getId());
        if (state != null && !state.empty()) {
            ModMessages.sendToPlayer(new EntityStatusS2CPacket(target.getId(), state.mask, state.amps, state.rage), watcher);
        }
    }

    // 차원 이동·접속 직후: 다시 계산해 두면 새로 보이기 시작한 사람(StartTracking)에게 보낼 수 있음
    @SubscribeEvent
    public static void onJoinLevel(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof ServerPlayer player) {
            markDirty(player);
        }
    }

    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            LAST.remove(event.getEntity().getId());
        }
    }
}
