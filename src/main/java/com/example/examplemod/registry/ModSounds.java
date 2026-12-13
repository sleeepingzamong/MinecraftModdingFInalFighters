package com.example.examplemod.registry;

import com.example.examplemod.ExampleMod;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUND_EVENTS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, ExampleMod.MODID);

    // 레지스트리 이름 "laser_charge" 는 sounds.json 의 키와 같아야 함.
    public static final RegistryObject<SoundEvent> LASER_CHARGE = SOUND_EVENTS.register("laser_charge",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "laser_charge")));

    public static final RegistryObject<SoundEvent> BUDDA = SOUND_EVENTS.register("budda",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "budda")));

    public static final RegistryObject<SoundEvent> REVOLVER_SHOT = SOUND_EVENTS.register("revolver_shot",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "revolver_shot")));

    public static final RegistryObject<SoundEvent> COIN_TOSS = SOUND_EVENTS.register("coin_toss",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "coin_toss")));

    public static final RegistryObject<SoundEvent> HACK_AMBIENCE = SOUND_EVENTS.register("hack_ambience",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "hack_ambience")));

    // 불사조 부채 휘두르기 — Better Combat이 매 휘두름마다 재생 (weapon_attributes/feather_fan.json의 swing_sound).
    // BC는 소리를 레지스트리에서 찾으므로 sounds.json만으론 안 되고 여기 등록이 필요함. (명중 시 소리는 phoenix_attack 슬롯)
    public static final RegistryObject<SoundEvent> PHOENIX_SWING = SOUND_EVENTS.register("phoenix_swing",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "phoenix_swing")));

    // 불사조 궁 장판 지속음 (모닥불 타닥타닥) — 클라 PhoenixZoneSound가 장판 동안 재생하고 장판이 사라지면 끔.
    // 시전 순간 한 번 나는 소리는 궁 슬롯 phoenix_ult.
    public static final RegistryObject<SoundEvent> PHOENIX_ZONE = SOUND_EVENTS.register("phoenix_zone",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "phoenix_zone")));

    // ===== 스킬 연출 추가음 (2026-11-14) =====
    // 손오공 Z/X 차징 "우웅~" 반복음 — 클라 ChargeHumSound가 차징 동안 높이·크기를 올리며 재생
    public static final RegistryObject<SoundEvent> MONKEY_CHARGE = SOUND_EVENTS.register("monkey_charge",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "monkey_charge")));
    // 손오공 풀차징(2초) "칭!"
    public static final RegistryObject<SoundEvent> MONKEY_CHARGE_FULL = SOUND_EVENTS.register("monkey_charge_full",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "monkey_charge_full")));
    // 늘어난 여의봉에 맞았을 때 "봉!"
    public static final RegistryObject<SoundEvent> MONKEY_STAFF_HIT = SOUND_EVENTS.register("monkey_staff_hit",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "monkey_staff_hit")));
    // 도적 궁 투명 중 기습 "스윽-샥"
    public static final RegistryObject<SoundEvent> DOJUK_AMBUSH = SOUND_EVENTS.register("dojuk_ambush",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "dojuk_ambush")));
    // 도적 궁 시간 끝나 모습 드러남 "휙"
    public static final RegistryObject<SoundEvent> DOJUK_REVEAL = SOUND_EVENTS.register("dojuk_reveal",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "dojuk_reveal")));
    // 해커 X 버그 무시로 공격을 막아냄 "치지직"
    public static final RegistryObject<SoundEvent> HACKER_BLOCK = SOUND_EVENTS.register("hacker_block",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "hacker_block")));

    // ===== 캐릭터별 평타/스킬 사운드 슬롯 (8캐릭터 × attack/z/x/ult = 32개) =====
    // 지금은 전부 무음 ogg가 깔려 있음 — 나중에 sounds/skill/<이름>.ogg 파일만 교체하면
    // 재시작 없이 F3+T로 새 소리가 적용된다. (키: "monkey_z", "hammer_attack" 등)
    public static final java.util.Map<String, RegistryObject<SoundEvent>> SKILL_SOUNDS = new java.util.HashMap<>();

    static {
        String[] chars = {"monkey", "cyborg", "dojuk", "gambler", "swordsman", "hacker", "hammer", "berserker", "phoenix"};
        String[] slots = {"attack", "z", "x", "ult"};
        for (String c : chars) {
            for (String s : slots) {
                String name = c + "_" + s;
                SKILL_SOUNDS.put(name, SOUND_EVENTS.register(name,
                        () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name))));
            }
        }
    }

    // ===== 사이보그 레이저 (2026-11-15) =====
    // 발사 순간 "쾅-지잉"(서버), 쏘는 동안 "위이잉" 반복·착탄점 "지직" 반복(클라 LaserSound), 꺼질 때 "치익"(서버)
    public static final RegistryObject<SoundEvent> LASER_FIRE = SOUND_EVENTS.register("laser_fire",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "laser_fire")));
    public static final RegistryObject<SoundEvent> LASER_LOOP = SOUND_EVENTS.register("laser_loop",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "laser_loop")));
    public static final RegistryObject<SoundEvent> LASER_IMPACT = SOUND_EVENTS.register("laser_impact",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "laser_impact")));
    public static final RegistryObject<SoundEvent> LASER_END = SOUND_EVENTS.register("laser_end",
            () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, "laser_end")));

    // ===== 연출 3차 (2026-11-15, FxSoundLab fx3) =====
    // 총알 몸통 명중 "틱", 사이보그 부스터 꺼짐 "피식"·벽 충돌 "쾅", 부처 착탄 "쿵+징"·사라짐 "땡~", 분신 소환 "삐빅-위잉"·소멸 "치지직-뚝"
    public static final RegistryObject<SoundEvent> BULLET_HIT = register("bullet_hit");
    public static final RegistryObject<SoundEvent> BOOSTER_FIZZLE = register("booster_fizzle");
    public static final RegistryObject<SoundEvent> BOOSTER_CRASH = register("booster_crash");
    public static final RegistryObject<SoundEvent> BUDDHA_IMPACT = register("buddha_impact");
    public static final RegistryObject<SoundEvent> BUDDHA_FADE = register("buddha_fade");
    public static final RegistryObject<SoundEvent> CLONE_SPAWN = register("clone_spawn");
    public static final RegistryObject<SoundEvent> CLONE_GLITCH = register("clone_glitch");

    // ===== 효과음 보강 (2026-11-22, FxSoundLab fx4) =====
    // 해머 X 회전 베기 한 바퀴 "후웅"(0.4초마다), 대쉬 "훅", 가드 올리기 "척 + 스링"
    // (도적 Z "쉭 + 휘날림"·해머 Z "후웅후웅"은 기존 슬롯 dojuk_z·hammer_z 파일 교체)
    public static final RegistryObject<SoundEvent> HAMMER_SPIN = register("hammer_spin");
    public static final RegistryObject<SoundEvent> DASH = register("dash");
    public static final RegistryObject<SoundEvent> GUARD_UP = register("guard_up");

    // ===== 사용자 지정 4곳 (2026-12-13, FxSoundLab fx5) =====
    // 블랙잭 폭발·도적 표식 = 살이 찢어지는 소리, 깃털 명중 = 몸에 불이 붙는 소리, 스킬 실패 "뚝뚝"(본인만).
    // (같은 날 시키지 않은 8곳까지 넣었다가 "말한 항목만" 지적을 받고 뺌 — 합성 코드는 FxSoundLab에 남아 있음)
    public static final RegistryObject<SoundEvent> BLACKJACK_BURST = register("blackjack_burst");
    public static final RegistryObject<SoundEvent> DOJUK_MARK = register("dojuk_mark");
    public static final RegistryObject<SoundEvent> PHOENIX_IGNITE = register("phoenix_ignite");
    public static final RegistryObject<SoundEvent> SKILL_FAIL = register("skill_fail");

    private static RegistryObject<SoundEvent> register(String name) {
        return SOUND_EVENTS.register(name,
                () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name)));
    }

    // ===== 궁극기 알림음 (캐릭터별 9개, 2026-11-14) =====
    // 궁을 쓰면 시전자 위치에서 크게(64칸까지) 울려, 어느 방향에서 누가 궁을 썼는지 소리로 알 수 있게.
    // 시전 순간 SkillManager가 재생. 파일: sounds/skill/ult_alert_<캐릭터>.ogg (키: "monkey" 등)
    public static final java.util.Map<String, RegistryObject<SoundEvent>> ULT_ALERTS = new java.util.HashMap<>();

    static {
        String[] chars = {"monkey", "cyborg", "dojuk", "gambler", "swordsman", "hacker", "hammer", "berserker", "phoenix"};
        for (String c : chars) {
            String name = "ult_alert_" + c;
            ULT_ALERTS.put(c, SOUND_EVENTS.register(name,
                    () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(ExampleMod.MODID, name))));
        }
    }

    public static void register(IEventBus eventBus) {
        SOUND_EVENTS.register(eventBus);
    }
}
