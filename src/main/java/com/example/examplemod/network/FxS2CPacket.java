package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 한 번 터지고 끝나는 스킬 연출 (클라가 받아서 직접 그림 — 파티클 수백 개를 서버가 보내는 대신 패킷 1개)
// 종류마다 쓰는 칸이 다름 — 아래 상수 주석 참고. 안 쓰는 칸은 0
public class FxS2CPacket {

    // 도적 Z: 출발 자리 가로선 — 위치 = 출발 발밑, (a,b,c) = 도착 방향(수평 단위벡터)
    public static final byte DOJUK_TP_LINES = 1;
    // 도적 궁 기습: 맞은 자리 X자 그림자 베기 — 위치 = 맞은 가슴, (a,b,c) = 공격자→대상 방향
    public static final byte DOJUK_AMBUSH = 2;
    // 화면 흔들림 (받는 사람만) — a = 세기(도), duration = 틱
    public static final byte SHAKE = 3;
    // 손오공 Z/X 발동: 여의봉이 늘어났다 줄어듦 — entityId = 손오공, (a,b,c) = 방향×길이, seed = 1(Z)/2(X)
    public static final byte STAFF_EXTEND = 4;
    // 해머 궁: 노란 균열 — 위치 = 시전자 발밑, a = 정면 각도(라디안), b = 길이, seed = 무작위 씨앗
    public static final byte HAMMER_CRACK = 5;
    // 사이보그 궁 충전: 머리 위 배터리 — entityId, duration = 충전 틱
    public static final byte CYBORG_BATTERY = 6;
    // 손오공 궁 준비: 머리 뒤 광배 + 큰 종 — entityId, duration = 준비 틱
    public static final byte MONKEY_HALO = 7;
    // 손오공 Z/X 차징 시작·끝 (본인 제외 주변에게) — entityId, seed = 0(끝)/1(Z)/2(X)
    public static final byte CHARGE = 8;
    // 사이보그 레이저 끝: 빔이 가늘어지며 꺼짐 — entityId = 사이보그, duration = 꺼지는 틱
    public static final byte LASER_END = 9;

    // ===== 2026-11-15 연출 3차 (ClientImpactFx·ClientMotionTrails가 그림) =====
    // 도적 X 돌진 궤적: 그림자 잔상 — entityId = 도적, seed = 1(시작)/0(끝)
    public static final byte DOJUK_DASH = 10;
    // 사이보그 Z 부스터 꼬리 — entityId, (a,b,c) = 돌진 방향, 위치 = 끝난 자리,
    // seed = 1(시작) / 0(명중·스턴으로 끝: 꼬리만 사라짐) / 2(빗나감: 연기 피식) / 3(벽: 불꽃)
    public static final byte BOOSTER = 11;
    // 리볼버 총알 명중 — 위치 = 맞은 점, (a,b,c) = 몸: 날아온 방향 / 블록: 면 법선, seed = 0(몸)/1(블록)
    public static final byte BULLET_HIT = 12;
    // 손오공 궁 부처 — seed = 0(맞음: 위치 = 맞은 대상 발밑, (a,b,c) = 날아온 방향)
    //                  / 1(벽: 위치 = 닿은 점, (a,b,c) = 면 법선) / 2(사라짐: 위치 = 부처 위치)
    public static final byte BUDDHA = 13;
    // 사이보그 분신 소환: 홀로그램 스캔 — entityId = 분신
    public static final byte CLONE_SPAWN = 14;
    // 검사 궁 푸른 초승달 검기 — entityId = 검사, seed = 휘두름 모양 씨앗
    public static final byte SWORD_ARC = 15;
    // 해커 Z 롤백 — seed 0: 떠난 자리 초록 격자 잔상 + 흩어지는 픽셀 / 1: 도착한 자리로 모여드는 픽셀.
    // 위치 = 발밑, (a) = 바라보던 각도(라디안)
    public static final byte HACKER_GRID = 16;
    // 캐릭터별 평타 타격 이펙트 — 위치 = 맞은 점, (a,b,c) = 공격 방향, seed = HIT_* 종류
    public static final byte HIT_FX = 17;

    public static final int HIT_MONKEY = 1, HIT_HACKER = 2, HIT_SWORDSMAN = 3, HIT_DOJUK = 4,
            HIT_HAMMER = 5, HIT_BERSERKER = 6, HIT_GAMBLER = 7;

    public final byte type;
    public final int entityId;
    public final float x, y, z;
    public final float a, b, c;
    public final int duration;
    public final int seed;

    public FxS2CPacket(byte type, int entityId, double x, double y, double z,
                       double a, double b, double c, int duration, int seed) {
        this.type = type;
        this.entityId = entityId;
        this.x = (float) x;
        this.y = (float) y;
        this.z = (float) z;
        this.a = (float) a;
        this.b = (float) b;
        this.c = (float) c;
        this.duration = duration;
        this.seed = seed;
    }

    // 엔티티에 붙는 연출용 짧은 생성자
    public static FxS2CPacket onEntity(byte type, int entityId, int duration, int seed) {
        return new FxS2CPacket(type, entityId, 0, 0, 0, 0, 0, 0, duration, seed);
    }

    public FxS2CPacket(FriendlyByteBuf buf) {
        this.type = buf.readByte();
        this.entityId = buf.readInt();
        this.x = buf.readFloat();
        this.y = buf.readFloat();
        this.z = buf.readFloat();
        this.a = buf.readFloat();
        this.b = buf.readFloat();
        this.c = buf.readFloat();
        this.duration = buf.readVarInt();
        this.seed = buf.readInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(type);
        buf.writeInt(entityId);
        buf.writeFloat(x);
        buf.writeFloat(y);
        buf.writeFloat(z);
        buf.writeFloat(a);
        buf.writeFloat(b);
        buf.writeFloat(c);
        buf.writeVarInt(duration);
        buf.writeInt(seed);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.example.examplemod.client.ClientSkillFx.handle(this)
                )
        );
        context.setPacketHandled(true);
    }
}
