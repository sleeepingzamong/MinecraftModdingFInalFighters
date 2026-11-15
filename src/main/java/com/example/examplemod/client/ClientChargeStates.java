package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

// 손오공 Z/X 차징 중인 플레이어들 (본인 = ClientSkillKeyEvents가 직접, 남 = 서버 FxS2CPacket.CHARGE)
// 모두에게 같은 연출: 기 모으는 빛(Z 금빛이 몸으로 모임 / X 흰 바람이 소용돌이), 점점 높아지는 "우웅~",
// 2초(풀차징)에 "칭!" + 빛 고리. 남의 차징 자세는 PlayerAnimations가 isCharging을 보고 켬
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class ClientChargeStates {

    public static final int FULL_TICKS = 40;   // 서버 MonkeySkills 최대 차징과 같게

    static final class Charge {
        final int skill;      // 1 = Z(밀치기), 2 = X(끌어오기)
        final int start;      // ClientSkillFx 시계 기준
        boolean fullFired;
        ChargeHumSound sound;

        Charge(int skill, int start) {
            this.skill = skill;
            this.start = start;
        }
    }

    private static final Map<Integer, Charge> CHARGES = new HashMap<>();
    private static final RandomSource RANDOM = RandomSource.create();
    private static ClientLevel lastLevel;

    // 본인 차징 시작·끝 (skill 0 = 끝)
    public static void setLocal(int entityId, int skill) {
        apply(entityId, skill);
    }

    // 서버가 알려 준 남의 차징
    public static void applyRemote(int entityId, int skill) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.getId() == entityId) {
            return;   // 본인은 직접 관리
        }
        apply(entityId, skill);
    }

    private static void apply(int entityId, int skill) {
        Charge cur = CHARGES.get(entityId);
        if (skill <= 0) {
            if (cur != null) {
                CHARGES.remove(entityId);
            }
            return;
        }
        if (cur != null && cur.skill == skill) {
            return;
        }
        Charge next = new Charge(skill, ClientSkillFx.now());
        if (cur != null) {
            next.sound = cur.sound;   // Z↔X로 바뀌어도 소리는 하나만
        }
        CHARGES.put(entityId, next);
    }

    public static boolean isCharging(Entity entity) {
        return CHARGES.containsKey(entity.getId());
    }

    // 차징 정도 0~1 (사운드가 매 틱 읽음). 차징 중이 아니면 -1
    static float progress(int entityId) {
        Charge c = CHARGES.get(entityId);
        if (c == null) {
            return -1F;
        }
        return Mth.clamp((ClientSkillFx.now() - c.start) / (float) FULL_TICKS, 0F, 1F);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            CHARGES.clear();
        }
        if (mc.level == null || mc.isPaused() || CHARGES.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Integer, Charge>> it = CHARGES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Charge> entry = it.next();
            Entity e = mc.level.getEntity(entry.getKey());
            if (e == null || !e.isAlive()) {
                it.remove();
                continue;
            }
            Charge c = entry.getValue();
            if (c.sound == null) {
                c.sound = new ChargeHumSound(e, entry.getKey());
                mc.getSoundManager().play(c.sound);
            }
            if (e.isInvisible()) {
                continue;
            }
            float p = Mth.clamp((ClientSkillFx.now() - c.start) / (float) FULL_TICKS, 0F, 1F);
            spawnGather(e, c.skill, p);
            if (p >= 1F && !c.fullFired) {
                c.fullFired = true;
                fullChargeBurst(mc, e, c.skill);
            }
        }
    }

    // 기 모으기: Z = 금빛 알갱이가 사방에서 몸 쪽으로 모임 / X = 흰 바람이 소용돌이치며 감겨 듦 (+가끔 구름)
    private static void spawnGather(Entity e, int skill, float p) {
        Vec3 c = e.position().add(0, 1.05, 0);
        int count = 1 + Math.round(p * 3F);
        for (int i = 0; i < count; i++) {
            double theta = RANDOM.nextDouble() * Math.PI * 2;
            double radius = 1.25 + RANDOM.nextDouble() * 0.45;
            double y = (RANDOM.nextDouble() - 0.4) * 1.3;
            double sx = c.x + Math.cos(theta) * radius, sy = c.y + y, sz = c.z + Math.sin(theta) * radius;
            if (skill == 1) {
                // 마찰 0.91 기준: 처음 속도 × 약 11 = 이동 거리 → 몸 가운데쯤에서 멈춤
                double k = 1.0 / 11.0;
                ClientSkillFx.spark(sx, sy, sz, (c.x - sx) * k, (c.y - sy) * k, (c.z - sz) * k,
                        1.0F, 0.76F + RANDOM.nextFloat() * 0.12F, 0.18F, 12);
            } else {
                double in = 0.075, tan = 0.12;
                double vx = -Math.cos(theta) * in - Math.sin(theta) * tan;
                double vz = -Math.sin(theta) * in + Math.cos(theta) * tan;
                ClientSkillFx.spark(sx, sy, sz, vx, -y * 0.03, vz, 0.92F, 0.97F, 1.0F, 14);
            }
        }
        if (skill == 2 && e.tickCount % 5 == 0) {
            double theta = RANDOM.nextDouble() * Math.PI * 2;
            Minecraft.getInstance().level.addParticle(ParticleTypes.CLOUD,
                    c.x + Math.cos(theta) * 1.2, c.y - 0.6 + RANDOM.nextDouble() * 0.6, c.z + Math.sin(theta) * 1.2,
                    -Math.sin(theta) * 0.06, 0.0, Math.cos(theta) * 0.06);
        }
    }

    // 풀차징: "칭!" + 가슴 높이에서 빛 고리가 퍼짐 + 불티 고리
    private static void fullChargeBurst(Minecraft mc, Entity e, int skill) {
        Vec3 c = e.position().add(0, 1.05, 0);
        float r = skill == 1 ? 1.0F : 0.9F, g = skill == 1 ? 0.8F : 0.97F, b = skill == 1 ? 0.3F : 1.0F;
        mc.level.playLocalSound(c.x, c.y, c.z, ModSounds.MONKEY_CHARGE_FULL.get(), SoundSource.PLAYERS, 0.8F, 1.0F, false);
        ClientSkillFx.addRing(c, new Vec3(0, 1, 0), r, g, b, 0.4, 1.7, 7);
        for (int i = 0; i < 24; i++) {
            double t = Math.PI * 2 * i / 24;
            ClientSkillFx.spark(c.x + Math.cos(t) * 0.5, c.y, c.z + Math.sin(t) * 0.5,
                    Math.cos(t) * 0.2, 0.0, Math.sin(t) * 0.2, r, g, b, 10);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
        lastLevel = null;
    }
}
