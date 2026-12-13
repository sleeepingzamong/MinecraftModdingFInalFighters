package com.example.examplemod.client;

import com.example.examplemod.entity.CloneEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

// 분신 전용 모델: 바닐라 플레이어 모델 + 복싱 가드 자세
//  - 평소: 양팔을 앞으로 들어 가드 (숨쉬듯 살짝 흔들림 — 살아있는 느낌)
//  - 공격할 때: 본체(사이보그)와 같은 주먹 모션 (ClonePunchAnim, 2026-12-13). 가드 자세에서 시작해 가드 자세로 돌아옴
//    (모션 파일을 못 읽으면 바닐라 팔 휘두르기로 대신함)
@OnlyIn(Dist.CLIENT)
public class CloneModel extends PlayerModel<CloneEntity> {

    public CloneModel(ModelPart root) {
        super(root, false);   // false = 넓은 팔(WIDE)
    }

    @Override
    public void setupAnim(CloneEntity entity, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        // ageInTicks = tickCount + 부분 틱 (LivingEntityRenderer.getBob) → 부분 틱만 떼어 냄
        float partialTick = Mth.clamp(ageInTicks - entity.tickCount, 0.0F, 1.0F);
        ClonePunchAnim.State punch = ClonePunchAnim.current(entity, partialTick);
        if (punch != null) {
            this.attackTime = 0.0F;   // 주먹 모션이 나가는 동안 바닐라 팔 휘두르기는 끔 (둘이 섞이면 팔이 이상하게 꺾임)
        }
        super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);

        // 바닐라 팔 휘두르기 중엔 그걸 살리고, 아닐 때만 가드 자세로 덮어씀
        if (this.attackTime <= 0.0F) {
            float breathe = Mth.sin(ageInTicks * 0.15F) * 0.06F;   // 숨쉬기 흔들림
            float walkDamp = 1.0F - Mth.clamp(limbSwingAmount * 1.5F, 0.0F, 0.55F);   // 걸을 땐 가드 살짝 풀림

            this.rightArm.xRot = (-1.15F + breathe) * walkDamp
                    + this.rightArm.xRot * (1.0F - walkDamp) * 0.4F;
            this.rightArm.yRot = -0.35F * walkDamp;
            this.rightArm.zRot = 0.08F;

            this.leftArm.xRot = (-1.15F - breathe) * walkDamp
                    + this.leftArm.xRot * (1.0F - walkDamp) * 0.4F;
            this.leftArm.yRot = 0.35F * walkDamp;
            this.leftArm.zRot = -0.08F;
        }

        // 주먹 모션: 위에서 잡은 자세(가드)를 바탕으로 머리·몸통·팔·다리를 모션 파일대로 움직임
        if (punch != null) {
            ClonePunchAnim.apply(punch, this);
        }

        // PlayerModel은 super.setupAnim 끝에서 겉옷 층(모자·재킷·소매·바지)을 몸에 맞춰 복사하므로,
        // 그 뒤에 몸을 고친 우리는 다시 맞춰 줘야 겉옷이 몸에서 안 벗어남
        this.hat.copyFrom(this.head);
        this.jacket.copyFrom(this.body);
        this.rightSleeve.copyFrom(this.rightArm);
        this.leftSleeve.copyFrom(this.leftArm);
        this.rightPants.copyFrom(this.rightLeg);
        this.leftPants.copyFrom(this.leftLeg);
    }
}
