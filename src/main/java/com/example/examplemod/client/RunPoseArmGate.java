package com.example.examplemod.client;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractModifier;
import dev.kosmx.playerAnim.core.util.Vec3f;

// 달리기 팔 자세(RUN_LOWER_LAYER)에서 "팔 회전"만 잠깐 빼 주는 모디파이어 (2026-12-13)
//
// 달리기 팔 자세는 두 가지를 한다:
//   1) 팔 회전 — 무기를 들고 뛰는 자세
//   2) 팔 위치 — 어깨를 아래로 4px, 앞으로 3px 옮김. Animation Overhaul의 달리기 모션이 몸통을
//      아래·앞으로 옮기기 때문에, 팔을 몸통에 붙여 두려면 이 위치 보정이 반드시 있어야 한다.
// 스킬 모션(해머 던지기) 중에는 1)만 빼야 던지는 팔 동작이 보이고, 2)는 남겨야 팔이 몸에 붙어 있다.
// (달리기 팔 자세를 통째로 끄면 팔이 몸통 뒤쪽 허공에 떨어져 보인다 — 실제로 그렇게 했다가 되돌림)
//
// 값 1 = 달리기 자세의 팔 회전을 그대로 적용, 0 = 적용 안 함(아래 층의 팔 회전이 그대로 보임)
// 닫을 땐 즉시(던지기는 0.5초라 첫 동작이 묻히면 안 됨), 열 땐 5틱에 걸쳐 부드럽게.
public class RunPoseArmGate extends AbstractModifier {

    private static final float OPEN_STEP = 0.2F;   // 다시 열릴 때 한 틱에 20%씩 (5틱 = 0.25초)

    private float prev = 1F;   // 직전 틱의 값 (틱 사이 보간용)
    private float cur = 1F;

    // 스킬 모션이 시작되는 순간 호출 — 다음 프레임부터 바로 팔 회전이 빠짐
    public void closeNow() {
        prev = 0F;
        cur = 0F;
    }

    // 클라 틱마다 한 번 호출. open = 스킬 모션이 재생 중이 아님
    public void step(boolean open) {
        if (open) {
            prev = cur;
            cur = Math.min(1F, cur + OPEN_STEP);
        } else {
            prev = 0F;
            cur = 0F;
        }
    }

    @Override
    public Vec3f get3DTransform(String modelName, TransformType type, float tickDelta, Vec3f value0) {
        Vec3f value = super.get3DTransform(modelName, type, tickDelta, value0);
        if (type != TransformType.ROTATION || (prev >= 1F && cur >= 1F)) {
            return value;   // 위치·굽힘은 항상 그대로 / 완전히 열려 있으면 계산 생략
        }
        if (!"rightArm".equals(modelName) && !"leftArm".equals(modelName)) {
            return value;
        }
        float w = prev + (cur - prev) * tickDelta;
        w = w * w * (3F - 2F * w);   // 부드러운 시작·끝
        return value.scale(w).add(value0.scale(1F - w));
    }
}
