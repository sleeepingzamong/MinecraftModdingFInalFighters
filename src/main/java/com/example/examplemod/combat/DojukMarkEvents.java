package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.capability.PlayerCombatDataProvider;
import com.example.examplemod.registry.ModItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.effect.MobEffects;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 도적 X 스킬: 표창 명중 → 표식(3초, 대상 머리 위 단검 표시) → X 재입력 시 추적 돌진 + 타격
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE
)
public class DojukMarkEvents {

    public static final int MARK_TICKS = 60;        // 표식 유지 3초
    public static final int DASH_TICKS = 200;       // 돌진 최대 10초 (안전장치 — 보통은 도달하면 끝)
    private static final double DASH_SPEED = 1.5;   // 틱당 이동량(칸)
    private static final double HIT_RANGE = 2.0;    // 이 거리 안이면 도달로 판정
    private static final float DASH_DAMAGE = 6.0F;  // 도달 시 데미지 (체력 3칸)

    public static final int INVIS_TICKS = 300;            // 궁극기 투명화 15초
    private static final int AFTERIMAGE_PERIOD = 60;      // 잔상 주기 3초
    private static final float INVIS_BONUS_DAMAGE = 5.0F; // 투명 중 공격 추가데미지 (하트 2.5개)

    // 도적 연출 색: 그림자(검보라) 가루, 보라 불티, 복면 붉은 불티
    private static final net.minecraft.core.particles.DustParticleOptions SHADOW_DUST =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.22F, 0.10F, 0.30F), 2.0F);
    private static final net.minecraft.core.particles.DustParticleOptions VIOLET_DUST =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.62F, 0.32F, 0.95F), 0.9F);
    private static final net.minecraft.core.particles.DustParticleOptions RED_DUST =
            new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(0.85F, 0.10F, 0.10F), 0.8F);

    // 연막: 검은 연기 + 그림자 가루 + 보라 불티 (size 1 = 궁 시전 연막탄, 0.5 = 모습 드러낼 때 작은 연기)
    public static void smokeBurst(ServerLevel level, double x, double y, double z, double size) {
        int s = (int) Math.round(10 * size);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,
                x, y + 0.9, z, 3 * s, 0.45 * size, 0.6 * size, 0.45 * size, 0.04);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SQUID_INK,
                x, y + 0.6, z, s + 2, 0.35 * size, 0.4 * size, 0.35 * size, 0.06);
        level.sendParticles(SHADOW_DUST, x, y + 0.9, z, 3 * s, 0.5 * size, 0.7 * size, 0.5 * size, 0.0);
        level.sendParticles(VIOLET_DUST, x, y + 0.9, z, 2 * s, 0.7 * size, 0.8 * size, 0.7 * size, 0.0);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.REVERSE_PORTAL,
                x, y + 0.9, z, 2 * s, 0.3 * size, 0.5 * size, 0.3 * size, 0.08);
    }

    // 표창 명중 시 호출: 표식 기록 + 대상 머리 위에 단검 모델 띄우기
    public static void applyMark(ServerPlayer shooter, LivingEntity target) {
        if (!(shooter.level() instanceof ServerLevel level)) {
            return;
        }
        // 표창이 박히며 살이 찢어지는 소리 (2026-12-13)
        level.playSound(null, target.getX(), target.getY() + target.getBbHeight() * 0.6, target.getZ(),
                com.example.examplemod.registry.ModSounds.DOJUK_MARK.get(), net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.0F);

        // 이전 표식 표시가 남아 있으면 제거
        shooter.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            Entity old = level.getEntity(data.getDojukMarkDisplayId());
            if (old != null) {
                old.discard();
            }
        });

        // 머리 위 단검(아이템 디스플레이) 생성 — setItemStack이 외부에서 못 부르는 메서드라 /summon처럼 NBT로 만든다
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "minecraft:item_display");
        tag.put("item", new ItemStack(ModItems.KNIFE.get()).save(new CompoundTag()));
        tag.putString("billboard", "center");   // 항상 카메라를 향함
        Entity display = EntityType.loadEntityRecursive(tag, level, e -> {
            e.setPos(target.getX(), target.getY() + target.getBbHeight() + 0.7, target.getZ());
            return e;
        });
        int displayId = -1;
        if (display != null) {
            // 안전망: 제거를 놓친 고아 단검도 표식 수명 + 여유 뒤엔 청소부가 소멸시킴
            TempDisplaySweeper.mark(display, level.getGameTime() + MARK_TICKS + 60);
            level.addFreshEntity(display);
            displayId = display.getId();
        }

        final int finalDisplayId = displayId;
        shooter.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            data.setDojukMarkTargetId(target.getId());
            data.setDojukMarkTicks(MARK_TICKS);
            data.setDojukMarkDisplayId(finalDisplayId);
        });

        // 시전자에게만 보이는 발광 외곽선 (본인 클라이언트에서만 로컬 적용)
        com.example.examplemod.network.ModMessages.sendToPlayer(
                new com.example.examplemod.network.MarkGlowS2CPacket(target.getId(), MARK_TICKS), shooter);
    }

    // 돌진 궤적 연출을 켜 둔 도적 (돌진이 끝나는 경로가 도달·취소·스턴·시간 끝·사망 등 여러 군데라 상태 변화로 한 번에 감지)
    private static final java.util.Set<java.util.UUID> DASH_FX = new java.util.HashSet<>();

    // PlayerTickHub가 매 틱 호출 (이미 조회한 data를 받아 재조회 없음)
    public static void tick(ServerPlayer player, ServerLevel level, PlayerCombatData data) {
        // 0) 돌진 시작·끝 → 주변에 그림자 잔상 켜기/끄기 (클라 ClientMotionTrails)
        boolean dashingNow = data.getDojukDashTicks() > 0;
        if (dashingNow != DASH_FX.contains(player.getUUID())) {
            if (dashingNow) {
                DASH_FX.add(player.getUUID());
            } else {
                DASH_FX.remove(player.getUUID());
            }
            com.example.examplemod.network.ModMessages.sendToTrackingAndSelf(
                    com.example.examplemod.network.FxS2CPacket.onEntity(
                            com.example.examplemod.network.FxS2CPacket.DOJUK_DASH, player.getId(), 0, dashingNow ? 1 : 0), player);
        }
        {
            // 1) 표식 카운트다운 + 머리 위 단검 위치 갱신
            int mark = data.getDojukMarkTicks();
            if (mark > 0) {
                Entity target = level.getEntity(data.getDojukMarkTargetId());
                Entity display = level.getEntity(data.getDojukMarkDisplayId());

                if (target == null || !target.isAlive()) {
                    // 대상이 죽거나 사라짐 → 표식 정리
                    if (display != null) {
                        display.discard();
                    }
                    sendGlowOff(player, data.getDojukMarkTargetId());
                    data.setDojukMarkTicks(0);
                    data.setDojukMarkTargetId(-1);
                    data.setDojukMarkDisplayId(-1);
                } else {
                    if (display != null) {
                        display.setPos(target.getX(), target.getY() + target.getBbHeight() + 0.7, target.getZ());
                    }
                    data.setDojukMarkTicks(mark - 1);
                    if (mark - 1 <= 0) {
                        // 시간 만료 → 표식 소멸
                        if (display != null) {
                            display.discard();
                        }
                        sendGlowOff(player, data.getDojukMarkTargetId());
                        data.setDojukMarkTargetId(-1);
                        data.setDojukMarkDisplayId(-1);
                    }
                }
            }

            // 2) 궁극기 투명화: 카운트다운 + 3초마다 잔상 + 시간 끝나면 모습 드러냄
            int invis = data.getDojukInvisTicks();
            if (invis > 0) {
                int left = invis - 1;
                data.setDojukInvisTicks(left);
                if (left > 0 && left % AFTERIMAGE_PERIOD == 0) {
                    // 잔상: 지금 자리에 사람 크기 검보라 연기 실루엣 (모두에게 보임 — 위치 단서)
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE,
                            player.getX(), player.getY() + 1.0, player.getZ(), 10, 0.2, 0.6, 0.2, 0.004);
                    level.sendParticles(SHADOW_DUST,
                            player.getX(), player.getY() + 1.0, player.getZ(), 26, 0.22, 0.65, 0.22, 0.0);
                }
                if (left == 0) {
                    // 시간 끝 → 작은 연기와 "휙" 소리와 함께 나타남
                    smokeBurst(level, player.getX(), player.getY(), player.getZ(), 0.5);
                    level.playSound(null, player.getX(), player.getY(), player.getZ(),
                            com.example.examplemod.registry.ModSounds.DOJUK_REVEAL.get(),
                            net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.0F);
                }
            }

            // 3) 돌진: 매 틱 대상 쪽으로 가속(추적), 닿으면 타격
            int dash = data.getDojukDashTicks();
            if (dash > 0) {
                Entity target = level.getEntity(data.getDojukMarkTargetId());
                if (target == null || !target.isAlive()) {
                    data.setDojukDashTicks(0);
                    data.setDojukMarkTargetId(-1);
                    return;
                }
                // 스턴에 걸리면 돌진이 끊김 (날아가던 속도도 죽임, 도달 데미지 없음)
                if (StunManager.isStunned(player)) {
                    data.setDojukDashTicks(0);
                    data.setDojukMarkTargetId(-1);
                    player.setDeltaMovement(player.getDeltaMovement().scale(0.2));
                    player.hurtMarked = true;
                    return;
                }

                Vec3 myCenter = player.position().add(0, player.getBbHeight() / 2.0, 0);
                Vec3 to = target.getBoundingBox().getCenter().subtract(myCenter);
                double dist = to.length();

                if (dist <= HIT_RANGE) {
                    // 도달 → 체력 3칸 타격, 돌진 종료
                    if (target instanceof LivingEntity living) {
                        living.hurt(player.damageSources().playerAttack(player), DASH_DAMAGE);
                    }
                    player.setDeltaMovement(player.getDeltaMovement().scale(0.2));
                    player.hurtMarked = true;
                    data.setDojukDashTicks(0);
                    data.setDojukMarkTargetId(-1);
                } else {
                    player.setDeltaMovement(to.normalize().scale(DASH_SPEED));
                    player.hurtMarked = true;
                    data.setDojukDashTicks(dash - 1);
                    if (dash % 2 == 0) {
                        dashStep(level, player);   // "타다다닥" — 0.1초마다 발소리
                    }
                    if (dash - 1 <= 0) {
                        data.setDojukMarkTargetId(-1);   // 시간 내 못 닿음 → 종료
                    }
                }
            }
        }
    }

    // 시전자가 죽거나 나가면 표식 표시·돌진 상태 정리 (머리 위 단검이 영영 남지 않게)
    public static void clearMark(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        player.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            Entity display = level.getEntity(data.getDojukMarkDisplayId());
            if (display != null) {
                display.discard();
            }
            sendGlowOff(player, data.getDojukMarkTargetId());
            data.setDojukMarkDisplayId(-1);
            data.setDojukMarkTicks(0);
            data.setDojukMarkTargetId(-1);
            data.setDojukDashTicks(0);
            // 투명 카운트다운도 끔 (투명 효과는 clearAll이 지움 — 숫자만 남아 있으면 나중에 엉뚱하게 "모습 드러냄" 연기가 터짐)
            data.setDojukInvisTicks(0);
        });
    }

    // 시전자 클라이언트의 표식 발광 끄기
    private static void sendGlowOff(ServerPlayer shooter, int targetId) {
        if (targetId != -1) {
            com.example.examplemod.network.ModMessages.sendToPlayer(
                    new com.example.examplemod.network.MarkGlowS2CPacket(targetId, 0), shooter);
        }
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearMark(player);
        }
    }

    // 로그아웃 시에도 즉시 정리 (단검 표시가 월드에 남지 않게)
    @SubscribeEvent
    public static void onPlayerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clearMark(player);
        }
    }

    // 돌진 발소리: 발밑(없으면 돌) 블록의 발걸음 소리를 크고 빠르게 — 0.1초마다 울려 "타다다닥"
    private static void dashStep(ServerLevel level, ServerPlayer player) {
        net.minecraft.core.BlockPos below = player.blockPosition().below();
        net.minecraft.world.level.block.state.BlockState state = level.getBlockState(below);
        if (state.isAir()) {
            below = below.below();
            state = level.getBlockState(below);
        }
        net.minecraft.world.level.block.SoundType sound = state.isAir()
                ? net.minecraft.world.level.block.SoundType.STONE
                : state.getSoundType(level, below, player);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), sound.getStepSound(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.25F + level.getRandom().nextFloat() * 0.3F);
    }

    // 투명 상태에서 공격하면: +5 데미지를 얹고 투명화 해제 — 그림자 일격 연출
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)) {
            return;
        }
        attacker.getCapability(PlayerCombatDataProvider.PLAYER_COMBAT_DATA).ifPresent(data -> {
            if (data.getDojukInvisTicks() > 0) {
                event.setAmount(event.getAmount() + INVIS_BONUS_DAMAGE);
                data.setDojukInvisTicks(0);
                attacker.removeEffect(MobEffects.INVISIBILITY);   // 공격 → 투명 풀림
                ambushFx(attacker, event.getEntity());
            }
        });
    }

    // 기습 연출: 맞은 자리 X자 그림자 베기(클라) + 붉은 불티 + 도적 쪽 연기 + "스윽-샥" + 맞은 사람 화면 흔들림
    private static void ambushFx(ServerPlayer attacker, LivingEntity victim) {
        if (!(attacker.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 chest = victim.position().add(0, victim.getBbHeight() * 0.6, 0);
        Vec3 dir = chest.subtract(attacker.getEyePosition());
        com.example.examplemod.network.ModMessages.sendToTracking(
                new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.DOJUK_AMBUSH,
                        victim.getId(), chest.x, chest.y, chest.z, dir.x, dir.y, dir.z, 0, 0), victim);
        level.sendParticles(RED_DUST, chest.x, chest.y, chest.z, 22, 0.3, 0.3, 0.3, 0.0);
        level.sendParticles(VIOLET_DUST, chest.x, chest.y, chest.z, 12, 0.35, 0.35, 0.35, 0.0);
        smokeBurst(level, attacker.getX(), attacker.getY(), attacker.getZ(), 0.5);
        level.playSound(null, chest.x, chest.y, chest.z, com.example.examplemod.registry.ModSounds.DOJUK_AMBUSH.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 1.0F);
        if (victim instanceof ServerPlayer hit) {
            com.example.examplemod.network.ModMessages.sendToPlayer(
                    new com.example.examplemod.network.FxS2CPacket(com.example.examplemod.network.FxS2CPacket.SHAKE,
                            -1, 0, 0, 0, 2.2, 0, 0, 9, 0), hit);
        }
    }
}
