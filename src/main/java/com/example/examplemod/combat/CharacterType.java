package com.example.examplemod.combat;
public enum CharacterType {
    // 괄호 안 = 화면·채팅에 보일 한글 이름, 그 뒤 = 선택창 오른쪽에 표시될 설명 줄들.
    // 캐릭터 추가/스킬 변경 시 여기만 고치면 선택창 버튼·설명에 자동 반영됨.
    NONE("선택 안 됨"),
    MONKEY("손오공",
            "무기 : 여의봉","Z: 여의봉 밀치기",
            "X: 여의봉 끌어오기",
            "궁: 여래신장 - 부처를 발사하여 적을 공격함"),
    CYBORG("사이보그",
            "무기: 사이버 너클",
            "Z: 부스터 돌진 - 처음 부딪힌 적을 들이받아 날려버림",
            "X: 분신 소환",
            "궁: 레이저 - 2초 충전 후 발사"),
    DOJUK("도적",
            "무기: 단검",
            "Z: 대상 등 뒤로 순간이동",
            "X: 표창 - 명중 시 돌진",
            "궁: 15초 투명화, 기습 강화"),
    GAMBLER("갬블러",
            "무기: 리볼버",
            "패시브: 리볼버 데미지 매 발 1~7 랜덤",
            "패시브: 헤드샷 시 추가 데미지 +1",
            "Z: 코인 토스 - 공격 ±15%",
            "X: 블랙잭 카드 - 적에게 맞춘 평타 데미지가 21이 되는 순간 폭발하여 12의 데미지를 입힘",
            "궁: 룰렛 - 도박사의 룰렛을 소환하여 도박을 시작함, 적의 공격력 -40% or 나의 공격력 +50%"),
    SWORDSMAN("검사",
            "무기: 장검",
            "Z: 연격 - 다음 평타 1회가 두 번 타격",
            "X: 패링 - 공격 2회 완전 무효",
            "궁: 강화 - 공·이속·공속·흡혈 증가"),
    HACKER("해커",
            "무기: 낫",
            "Z: 롤백 - 3초 전 위치로, 원래 위치의 적들은 스턴에 걸림",
            "X: 버그 무시 - 2초 무적·CC 면역",
            "궁: 시스템 해킹 - 적의 조작키 반전 + 화면의 글리치가 발생함"),
    HAMMER("해머",
            "무기: 망치",
            "Z: 해머 투척 - 명중 시 적은 스턴에 걸림",
            "X: 회전 베기 - 주변 적에게 지속 피해를 입힘",
            "궁: 대지 균열 - 부채꼴 광역 범위의 적이 스턴에 걸림"),
    BERSERKER("광전사",
            "무기: 도끼",
            "패시브: 때리거나 맞으면 분노 +1 (최대 6)",
            "Z: 돌진 찍기 - 도끼 돌진, 넉백",
            "X: 피의 격노 - 분노 4 소모, 공속·이속 증가",
            "궁: 광폭화 - 분노 전부 소모, 소모량 비례 공격력"),
    PHOENIX("불사조",
            "무기: 깃털 부채 - 명중한 적을 불태움 (화상 2)",
            "Z: 불꽃 깃털 - 원거리 공격, 명중 시 화상",
            "X: 비상 - 시선 방향 돌진(하늘 가능) + 아군 힐 2·보호막 2",
            "궁: 재생의 불꽃 - 8초 장판, 아군 회복·적 화상");

    private final String displayName;
    private final String[] description;

    CharacterType(String displayName, String... description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String[] getDescription() {
        return description;
    }
}
