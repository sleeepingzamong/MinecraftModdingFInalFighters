package com.example.examplemod.client;

import com.example.examplemod.entity.LaserBeamEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

// 레이저 빔 "닻" 엔티티 렌더러 — 빔 자체는 ClientSkillFx가 다른 스킬 연출과 함께 그림
// (빨간 에너지 빔: 흰 심 + 빨간 빛 + 흐르는 빛 줄무늬, 가슴 코어 섬광, 착탄 불꽃·그을음, 끝날 때 가늘어지며 꺼짐).
// 예전엔 여기서 1칸짜리 laser 아이템 모델(빨간 상자)을 이어 붙여 그렸음
public class LaserBeamRenderer extends EntityRenderer<LaserBeamEntity> {

    public LaserBeamRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(LaserBeamEntity entity, Frustum frustum, double x, double y, double z) {
        return false;   // 그릴 것 없음 (ClientSkillFx가 그림)
    }

    @Override
    public void render(LaserBeamEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
    }

    @Override
    public ResourceLocation getTextureLocation(LaserBeamEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;   // 쓰이지 않음
    }
}
