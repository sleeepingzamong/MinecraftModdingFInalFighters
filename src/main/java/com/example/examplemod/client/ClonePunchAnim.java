package com.example.examplemod.client;

import com.example.examplemod.entity.CloneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer;
import dev.kosmx.playerAnim.api.layered.modifier.MirrorModifier;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.data.gson.AnimationSerializing;
import dev.kosmx.playerAnim.core.util.MathHelper;
import dev.kosmx.playerAnim.core.util.Vec3f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import javax.annotation.Nullable;
import java.io.InputStream;

// 분신의 평타 모션 (2026-12-13) — 본체(사이보그)가 평타를 칠 때 나오는 주먹 모션을 분신에게도 똑같이 입힘
//
// 본체의 평타 모션은 Better Combat(BC)이 재생하는 "one_handed_punch" (너클 = BC의 주먹 무기).
// 그런데 BC와 playerAnimator는 "플레이어"에게만 모션을 입히고, 분신은 플레이어가 아니라 몹이라서 자동으로는 안 나옴.
// 그래서 같은 모션 파일을 직접 읽어서, BC가 플레이어에게 하는 것과 같은 방식으로 분신 모델에 입힘:
//  - 같은 모션 파일 (BC 안에 든 것 그대로)
//  - 같은 빠르기 (너클 공격속도 + 양손 보너스로 정해지는 한 번 휘두르는 시간, 준비 동작은 빠르게 → 뻗고 나서는 천천히)
//  - 왼손 차례에는 좌우를 뒤집음 (본체가 양손을 번갈아 칠 때와 같음)
//  - 위·아래에 있는 적을 칠 때 윗몸을 그쪽으로 기울임
// 이 모션은 "몸 전체를 비틀고(applyBody), 머리·팔·다리는 그만큼 반대로 되돌려서(apply) 결국 몸통만 비틀리게" 만들어져 있음.
// 그래서 두 가지(몸 전체 돌리기 + 부위별 움직임)를 반드시 같이 써야 함 — 하나만 쓰면 다리·머리만 엉뚱하게 돌아감
// 언제·어느 손으로 휘둘렀는지는 CloneEntity가 서버 신호를 받아 적어 두고, 여기서는 그걸 보고 "지금 모션의 몇 번째 순간인지"를
// 시간으로 계산함 → 매 틱 따로 돌릴 것이 없고, 그릴 때만 일함
//
// 주의: 아래 숫자 3개는 BC 쪽 값을 옮겨 적은 것 (BC는 실행할 때만 붙는 모드라 여기서 값을 직접 읽을 수 없음).
//       BC 설정(config/bettercombat/server.json5)이나 너클의 공격 모션(power_knuckle.json)을 바꾸면 여기도 같이 바꿀 것
final class ClonePunchAnim {

    private static final ResourceLocation PUNCH_FILE =
            new ResourceLocation("bettercombat", "attack_animations/one_handed_punch.json");
    private static final float UPSWING = 0.5F;             // BC fist.json의 "upswing" (공격 시간 중 준비 동작 비율)
    private static final float UPSWING_MULTIPLIER = 0.5F;  // BC 서버 설정 upswing_multiplier (기본값)
    private static final float DUAL_WIELD_SPEED = 1.2F;    // BC 서버 설정 dual_wielding_attack_speed_multiplier (기본값)
    private static final double PLAYER_ATTACK_SPEED = 4.0; // 플레이어 기본 공격속도 (여기에 무기 보정이 더해짐)
    private static final float FALLBACK_LENGTH = 8.33F;    // 한 번 휘두르는 시간(틱) — 계산이 안 될 때 쓰는 값 (너클 기준)

    private static KeyframeAnimation punch;
    private static boolean loadTried;

    // 분신 하나의 재생 상태 (CloneEntity에 붙여 둠 → 분신이 사라지면 같이 사라짐)
    static final class State {
        private int serial = -1;                  // 몇 번째 주먹을 재생 중인지
        private float length;                     // 한 번 휘두르는 시간(틱)
        private KeyframeAnimationPlayer player;
        private final MirrorModifier mirror = new MirrorModifier();   // 왼손 주먹이면 좌우 뒤집기
        private float delta;                      // 모션 시각의 소수 부분
        private float pitch;                      // 위아래로 보는 각도(라디안) × 모션이 섞인 정도
    }

    private ClonePunchAnim() {
    }

    // 이 분신이 지금 주먹 모션 중이면 그 상태(모션 시각까지 맞춰 둔 것), 아니면 null.
    // 한 프레임에 여러 번(렌더러·모델) 불러도 같은 결과
    @Nullable
    static State current(CloneEntity clone, float partialTick) {
        KeyframeAnimation anim = animation();
        if (anim == null || clone.getPunchSerial() == 0) {
            return null;
        }
        State s = clone.getClientPunchState() instanceof State st ? st : null;
        if (s == null) {
            s = new State();
            clone.setClientPunchState(s);
        }
        if (s.serial != clone.getPunchSerial()) {   // 새 주먹 시작
            s.serial = clone.getPunchSerial();
            s.length = swingLength(clone);
            s.player = null;
            s.mirror.setEnabled(clone.isPunchLeft() != clone.isLeftHanded());
        }
        float elapsed = Math.max(clone.tickCount - clone.getPunchStartAge() + partialTick, 0F);
        float time = animTime(anim, s.length, elapsed);
        if (time >= anim.stopTick) {
            return null;   // 모션 끝 → 평소 자세(가드)
        }
        // 모션 재생기를 지금 시각까지 돌려 둠 (재생기는 "정수 틱 + 소수" 로 시각을 받음)
        int whole = (int) time;
        if (s.player == null || s.player.getTick() > whole) {
            s.player = new KeyframeAnimationPlayer(anim, whole);
            s.mirror.setAnim(s.player);
        }
        while (s.player.getTick() < whole && s.player.isActive()) {
            s.player.tick();
        }
        s.delta = time - whole;
        s.player.setupAnim(s.delta);
        // 기울임은 모션이 시작될 때 서서히 들어오고 끝날 때 서서히 빠짐 (playerAnimator AdjustmentModifier와 같은 식)
        float in = anim.beginTick > 0 ? Math.min(time / anim.beginTick, 1F) : 1F;
        float out = anim.stopTick > anim.endTick ? Math.min((anim.stopTick - time) / (anim.stopTick - anim.endTick), 1F) : 1F;
        s.pitch = clone.getViewXRot(partialTick) * Mth.DEG_TO_RAD * in * out;
        return s;
    }

    // 모델에 모션 입히기 — 지금 모델 자세(가드)를 바탕으로, 모션 파일에 있는 부위(머리·팔·다리)를 움직임.
    // 뒤의 숫자는 위아래를 볼 때의 보정 (BC와 같은 값): 팔은 보는 쪽으로 조금, 다리는 윗몸 기울임을 되돌려 똑바로 서 있게
    static void apply(State s, HumanoidModel<?> model) {
        part(s, "head", model.head, 0F);
        part(s, "torso", model.body, 0F);
        part(s, "rightArm", model.rightArm, s.pitch * 0.25F);
        part(s, "leftArm", model.leftArm, s.pitch * 0.25F);
        part(s, "rightLeg", model.rightLeg, -s.pitch * 0.75F);
        part(s, "leftLeg", model.leftLeg, -s.pitch * 0.75F);
    }

    // 몸 전체 돌리기 — 모션 파일의 "몸 전체" 값(허리 비틀기·앞으로 숙이기) + 위아래를 볼 때의 윗몸 기울임(BC와 같은 값).
    // 허리 높이(0.7칸)를 축으로 돌림. playerAnimator가 플레이어에게 하는 것(PlayerRendererMixin.applyBodyTransforms)과
    // 같은 자리(렌더러의 setupRotations 바로 뒤)·같은 순서
    static void applyBody(State s, PoseStack poseStack) {
        Vec3f pos = s.mirror.get3DTransform("body", TransformType.POSITION, s.delta, Vec3f.ZERO);
        Vec3f rot = s.mirror.get3DTransform("body", TransformType.ROTATION, s.delta, Vec3f.ZERO);
        poseStack.translate(pos.getX(), pos.getY() + 0.7F, pos.getZ());
        poseStack.mulPose(Axis.ZP.rotation(rot.getZ()));
        poseStack.mulPose(Axis.YP.rotation(rot.getY()));
        poseStack.mulPose(Axis.XP.rotation(rot.getX() - s.pitch * 0.75F));
        poseStack.translate(0.0F, -0.7F, 0.0F);
    }

    // playerAnimator가 플레이어 모델에 하는 것(AnimationApplier.updatePart)과 같은 순서: 자리 → 회전
    private static void part(State s, String name, ModelPart part, float extraPitch) {
        Vec3f pos = s.mirror.get3DTransform(name, TransformType.POSITION, s.delta, new Vec3f(part.x, part.y, part.z));
        part.x = pos.getX();
        part.y = pos.getY();
        part.z = pos.getZ();
        Vec3f rot = s.mirror.get3DTransform(name, TransformType.ROTATION, s.delta, new Vec3f(
                MathHelper.clampToRadian(part.xRot), MathHelper.clampToRadian(part.yRot), MathHelper.clampToRadian(part.zRot)));
        part.setRotation(rot.getX() + extraPitch, rot.getY(), rot.getZ());
    }

    // 휘두르기 시작 후 지난 시간(틱) → 모션 파일 안의 시각. BC와 같은 3단 빠르기:
    //  ① 준비(주먹을 당김): 빠르게  ② 뻗은 뒤 ~ 다음 공격이 가능해질 때까지: 천천히  ③ 그 뒤 자세 풀기: 보통
    private static float animTime(KeyframeAnimation anim, float length, float elapsed) {
        float speed = anim.endTick / length;
        float upswing = UPSWING * UPSWING_MULTIPLIER;
        float upSpeed = speed / UPSWING_MULTIPLIER;
        float downSpeed = speed * Mth.lerp(Math.max(UPSWING_MULTIPLIER - 0.5F, 0F) / 0.5F,
                1F - upswing, upswing / (1F - upswing));
        float hitAt = length * upswing;
        if (elapsed <= hitAt) {
            return elapsed * upSpeed;
        }
        float time = hitAt * upSpeed;
        if (elapsed <= length) {
            return time + (elapsed - hitAt) * downSpeed;
        }
        return time + (length - hitAt) * downSpeed + (elapsed - length) * speed;
    }

    // 한 번 휘두르는 시간(틱) = 20 ÷ 공격속도. 본체와 같게: (플레이어 기본 4 + 손에 든 무기 보정) × 양손 보너스
    // 너클(보정 -2): (4 - 2) × 1.2 = 초당 2.4회 → 8.33틱. 너클 공격속도를 바꾸면 분신 모션 빠르기도 따라감
    private static float swingLength(CloneEntity clone) {
        double attackSpeed = PLAYER_ATTACK_SPEED;
        for (AttributeModifier modifier : clone.getMainHandItem()
                .getAttributeModifiers(EquipmentSlot.MAINHAND).get(Attributes.ATTACK_SPEED)) {
            if (modifier.getOperation() == AttributeModifier.Operation.ADDITION) {
                attackSpeed += modifier.getAmount();
            }
        }
        attackSpeed *= DUAL_WIELD_SPEED;
        return attackSpeed > 0.1 ? Math.max((float) (20.0 / attackSpeed), 2F) : FALLBACK_LENGTH;
    }

    // BC의 주먹 모션 파일을 한 번만 읽어 둠. 못 읽으면(BC가 없거나 파일 이름이 바뀜) null → 바닐라 팔 휘두르기로 대신함
    @Nullable
    private static KeyframeAnimation animation() {
        if (!loadTried) {
            loadTried = true;
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(PUNCH_FILE)) {
                // BC가 재생 전에 하는 손질 그대로: 몸통은 모션 값으로 완전히 덮고, 머리 위아래 각도는 모션이 안 건드림(보던 곳을 계속 봄)
                KeyframeAnimation.AnimationBuilder copy = AnimationSerializing.deserializeAnimation(in).get(0).mutableCopy();
                copy.torso.fullyEnablePart(true);
                copy.head.pitch.setEnabled(false);
                punch = copy.build();
            } catch (Throwable t) {
                punch = null;
                LogUtils.getLogger().warn("분신 평타 모션({})을 읽지 못해 바닐라 팔 휘두르기로 대신합니다", PUNCH_FILE, t);
            }
        }
        return punch;
    }
}
