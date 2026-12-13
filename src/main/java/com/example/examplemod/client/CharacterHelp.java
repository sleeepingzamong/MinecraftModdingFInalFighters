package com.example.examplemod.client;

import com.example.examplemod.combat.CharacterType;
import com.example.examplemod.registry.ModItems;
import net.minecraft.world.item.Item;

import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

// [`] 캐릭터 도움말에 쓰는 설명 글 (2026-11-21) — 코드의 실제 수치 기준으로 씀 (데미지는 체력 기준, 2 = 하트 1칸).
// 체력·스태미나·스킬 쿨타임은 CharacterStats에서 자동으로 붙으니 여기엔 안 적음 (cooldown = null이면 자동).
// ※ 캐릭터 선택창 문구(CharacterType)와 다른 곳: 갬블러 궁 수치(코드는 나 +40% / 상대 -50%), 도적 X(돌진은 X를 다시 눌러야 함)
// 스킬을 바꾸면 여기 글도 같이 고칠 것
public final class CharacterHelp {

    // cooldown: 오른쪽에 보일 글 (null = CharacterStats 쿨타임 자동, "" = 안 보임)
    public record Skill(String name, String desc, @Nullable String cooldown) {
    }

    public record Info(int color, Supplier<? extends Item> weapon, String weaponName, String basicRight, String basicDesc,
                       List<Skill> passives, Skill z, Skill x, Skill ult) {
    }

    private static final Map<CharacterType, Info> HELP = new EnumMap<>(CharacterType.class);

    private CharacterHelp() {
    }

    @Nullable
    public static Info get(CharacterType type) {
        return HELP.get(type);
    }

    private static Skill s(String name, String desc) {
        return new Skill(name, desc, null);
    }

    private static Skill s(String name, String desc, String cooldown) {
        return new Skill(name, desc, cooldown);
    }

    static {
        HELP.put(CharacterType.MONKEY, new Info(0xE8B84A, ModItems.RUYI_JINGU_BANG, "여의봉", "6연타",
                "데미지 6 · 사거리 5칸으로 가장 긺 · 맞히면 살짝 밀침",
                List.of(),
                s("여의봉 밀치기", "누르고 있다 떼면 발사 (최대 2초 모을수록 강함) · 앞 4칸 데미지 4~6 + 넉백"),
                s("여의봉 끌어오기", "모았다 발사 · 앞 8칸의 적을 내 쪽으로 끌어옴 · 데미지 2~5"),
                s("여래신장", "2초 동안 제자리에서 기를 모은 뒤 거대한 부처 발사 · 처음 닿은 하나에게 데미지 18")));

        HELP.put(CharacterType.CYBORG, new Info(0x3FD4E8, ModItems.POWER_KNUCKLE, "사이버 너클", "양손",
                "데미지 3 · 초당 2회 빠른 연타 · 맞히면 살짝 밀림",
                List.of(),
                s("부스터 돌진", "약 6칸 돌진, 처음 부딪힌 적에게 4 + 강한 넉백 · 돌진 중 받는 피해 30% 감소"),
                s("분신 소환", "10초 동안 싸우는 분신 (체력 20, 한 대 5) · 최대 2개 · 분신이 때려도 궁 게이지 충전"),
                s("레이저", "2초 충전 후 3초 발사 (조준만 가능) · 빔에 닿은 적 모두 0.5초마다 5, 최대 30")));

        HELP.put(CharacterType.DOJUK, new Info(0x9A6BD8, ModItems.KNIFE, "단검", "2연타",
                "데미지 3.5 · 초당 3회로 가장 빠름 · 사거리 3칸",
                List.of(),
                s("순간이동", "시선 11칸 안 적의 등 뒤로 순간이동 (대상이 없으면 안 써짐)"),
                s("표창 → 돌진", "표창(2, 15칸)이 맞으면 3초 표식 · 그 안에 X를 다시 누르면 추적 돌진해 6 (한 번 더 누르면 취소)",
                        "표창 쿨 1초"),
                s("투명화", "15초 투명 (3초마다 연기 잔상이 남음) · 투명 중 첫 공격 데미지 +5, 그 뒤 모습이 드러남")));

        HELP.put(CharacterType.GAMBLER, new Info(0xD8443A, ModItems.REVOLVER, "리볼버", "6발",
                "좌클릭 사격 · 발마다 데미지 1~7 랜덤 (다음 탄환은 화면에 표시) · 우클릭 재장전 3초",
                List.of(s("헤드샷", "탄이 머리 높이에 맞으면 데미지 +1")),
                s("코인 토스", "7 또는 해골 코인 반반 · 20초 동안 7은 내 데미지 +15%, 해골은 -15% · 최대 3개"),
                s("블랙잭 카드", "카드(1)를 맞힌 적에게 20초 붙음 · 그 적에게 맞힌 탄환 숫자 합이 정확히 21이면 12 폭발"),
                s("룰렛", "8칸 안 상대와 4초 결투 (둘 다 고정·무적) · 7이 2개 이상: 내 데미지 +40% / 아니면 상대 데미지 -50%, 30초")));

        HELP.put(CharacterType.SWORDSMAN, new Info(0x4A8EF0, ModItems.KATANA, "장검", "4연타",
                "데미지 5 · 가로·세로로 번갈아 베는 4연타 · 사거리 3.5칸",
                List.of(),
                s("연격", "5초 안에 다음 평타 1회가 0.15초 뒤 같은 데미지로 한 번 더 들어감"),
                s("패링", "5초 동안 공격 2번을 완전히 막음 (평타·투사체·스킬 모두, 낙하·용암은 제외)"),
                s("강화", "15초 동안 공격력 +1 · 이동 속도 +20% · 공격 속도 +15% · 준 피해의 20% 회복")));

        HELP.put(CharacterType.HACKER, new Info(0x3BE07A, ModItems.CYBER_SCYTHE, "사이버 낫", "",
                "데미지 6 · 넓은 가로 베기 · 사거리 3.75칸",
                List.of(),
                s("롤백", "3초 전 위치로 되돌아감 · 떠난 자리가 0.5초 뒤 터져 근처 적 1.5초 스턴"),
                s("버그 무시", "2초 동안 모든 피해 무시 + 스턴·둔화 면역 (걸려 있던 둔화도 풀림)"),
                s("시스템 해킹", "12칸 안 적 플레이어의 앞뒤·좌우 조작을 13초 동안 반대로 + 화면 글리치")));

        HELP.put(CharacterType.HAMMER, new Info(0xE89A2E, ModItems.HAMMER, "망치", "",
                "데미지 6.5 · 느리지만 묵직함 · 사거리 4.25칸",
                List.of(),
                s("해머 투척", "포물선으로 날아가는 망치 · 맞으면 데미지 2 + 2초 스턴"),
                s("회전 베기", "켜고 끄는 회전 · 주변 3.5칸 적에게 0.4초마다 4 · 이동 속도 증가 · 1초마다 스태미나 1",
                        "끈 뒤 1초"),
                s("대지 균열", "1.5초 동안 내려찍기 → 앞쪽 90° 14칸 부채꼴의 적에게 8 + 3초 스턴 (맞으면 깨어남)")));

        HELP.put(CharacterType.BERSERKER, new Info(0xC8322A, ModItems.BATTLE_AXE, "도끼", "",
                "데미지 6 · 가로 베기·한 바퀴 베기 · 사거리 4칸",
                List.of(s("분노", "때리거나 맞을 때마다 +1 (최대 6) · 5초 동안 전투가 없으면 2초마다 1씩 줄어듦")),
                s("돌진 찍기", "앞으로 돌진하며 부딪힌 적 모두에게 5 + 넉백"),
                s("피의 격노", "분노 4 소모 · 5초 동안 공격 속도 +40%, 이동 속도 +25%"),
                s("광폭화", "분노 전부 소모 · 15초 동안 데미지 +10% + 분노 1당 10% (최대 +70%), 받는 피해 -20% · 주변 적 3초 둔화")));

        HELP.put(CharacterType.PHOENIX, new Info(0xF0782E, ModItems.FEATHER_FAN, "깃털 부채", "2연타",
                "데미지 3 · 맞히면 화상 (2초 동안 초당 1, 겹치지 않고 시간만 갱신)",
                List.of(),
                s("불꽃 깃털", "날아가는 깃털 · 데미지 4 + 화상"),
                s("비상", "보는 방향으로 날아오름 (하늘 가능) · 나와 5칸 안 아군 회복 3 + 보호막 4 (10초) · 천천히 떨어짐",
                        "착지 후 4초"),
                s("재생의 불꽃", "8초 동안 반경 7칸 불꽃 장판 · 안의 아군은 초당 1 회복, 적은 계속 화상")));
    }
}
