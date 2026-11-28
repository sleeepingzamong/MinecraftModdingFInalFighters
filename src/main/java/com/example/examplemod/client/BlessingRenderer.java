package com.example.examplemod.client;

import com.example.examplemod.entity.BlessingEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

// 신전 가호 렌더러 — 빈 껍데기. 결정·금 고리·빛기둥은 ClientBlessingFx가 다른 연출과 함께 그림
// (흡수 줄기·보호막처럼 가호 밖으로 뻗는 연출과 한 곳에서 순서를 맞춰 그리려고)
public class BlessingRenderer extends EntityRenderer<BlessingEntity> {

    public BlessingRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public boolean shouldRender(BlessingEntity entity, Frustum frustum, double x, double y, double z) {
        return false;
    }

    @Override
    public void render(BlessingEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
    }

    @Override
    public ResourceLocation getTextureLocation(BlessingEntity entity) {
        return TextureAtlas.LOCATION_BLOCKS;   // 쓰이지 않음
    }
}
