package com.example.examplemod.client;

import java.util.UUID;

import com.example.examplemod.entity.CloneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * 분신 렌더러. 바닐라 플레이어 모델(WIDE)로 그리고, 소환자 UUID로 그 플레이어의 스킨을 찾아 입힌다.
 *
 * MobRenderer를 쓰는 이유:
 *  - PlayerRenderer는 AbstractClientPlayer 전용이라 CapeLayer 등이 캐스팅 크래시(CCE)를 낸다.
 *  - HumanoidMobRenderer도 쓸 수 있으나(레이어가 캐스팅하지 않음) 분신은 손에 든 것/엘리트라가
 *    없으므로 ItemInHandLayer/ElytraLayer는 불필요. 가장 단순한 MobRenderer로 충분하다.
 *
 * ModelLayers.PLAYER는 바닐라가 항상 굽는 전역 레이어라 어떤 렌더러에서도 bakeLayer 가능하다.
 * 커스텀 모델 레이어 등록(RegisterLayerDefinitions)은 필요 없다.
 */
@OnlyIn(Dist.CLIENT)
public class CloneRenderer extends MobRenderer<CloneEntity, PlayerModel<CloneEntity>> {

    public CloneRenderer(EntityRendererProvider.Context context) {
        // 분신 전용 모델(복싱 가드 자세 포함). 0.5F = 플레이어와 같은 그림자 크기.
        super(context, new CloneModel(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        // 손에 든 아이템(너클)을 그리는 레이어
        this.addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
        // 갑옷 레이어 — 흉갑(외골격 커스텀 모델)이 본체처럼 그려지게
        this.addLayer(new net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer<>(this,
                new net.minecraft.client.model.HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new net.minecraft.client.model.HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
    }

    // ===== 소환·소멸 연출 (2026-11-15) =====
    //  - 소환 0.4초: 청록 홀로그램(반투명, 깜빡임)으로 그려지다가 스캔선(ClientImpactFx)이 머리까지 오면 실체로 + 하얀 번쩍임
    //  - 소멸 0.35초(체력 0): 본체가 점점 깜빡이며 사라지고 청록·흰 잔상이 가로로 어긋나 지직거림 → 픽셀로 부서짐(ClientImpactFx)
    @Override
    public void render(CloneEntity entity, float yaw, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack,
                       net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        if (GhostRender.isRendering()) {
            super.render(entity, yaw, partialTick, poseStack, buffers, light);   // 덧그리기 안쪽 호출
            return;
        }
        ResourceLocation skin = getTextureLocation(entity);
        if (entity.isDeadOrDying()) {
            renderGlitch(entity, skin, yaw, partialTick, poseStack, buffers, light);
            return;
        }
        float spawn = ClientImpactFx.cloneSpawnProgress(entity.getId(), partialTick);
        if (spawn >= 0F && spawn < 1F) {
            float flicker = 0.75F + 0.25F * net.minecraft.util.Mth.sin((ClientSkillFx.now() + partialTick) * 2.7F);
            GhostRender.renderWith(this, entity, partialTick, poseStack,
                    GhostRender.skinOnly(buffers, skin, 0.35F, 0.95F, 1.0F, (0.22F + 0.45F * spawn) * flicker), light, 0, 0, 0);
            return;
        }
        super.render(entity, yaw, partialTick, poseStack, buffers, light);
        if (spawn >= 1F) {   // 실체가 된 직후 짧은 하얀 번쩍임
            float a = 0.55F * (1F - (spawn - 1F) / 0.5F);
            GhostRender.renderWith(this, entity, partialTick, poseStack,
                    GhostRender.skinOnly(buffers, skin, 0.85F, 1F, 1F, a), light, 0, 0, 0);
        }
    }

    private void renderGlitch(CloneEntity entity, ResourceLocation skin, float yaw, float partialTick,
                              com.mojang.blaze3d.vertex.PoseStack poseStack,
                              net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        float t = net.minecraft.util.Mth.clamp((entity.getGlitchTicks() + partialTick) / CloneEntity.GLITCH_TICKS, 0F, 1F);
        java.util.Random rng = new java.util.Random(entity.getId() * 131L + ClientSkillFx.now() * 524287L);
        if (rng.nextFloat() > t * 0.95F) {   // 본체: 처음엔 거의 그대로, 끝으로 갈수록 자주 꺼짐
            super.render(entity, yaw, partialTick, poseStack, buffers, light);
        }
        org.joml.Vector3f l = Minecraft.getInstance().gameRenderer.getMainCamera().getLeftVector();
        double shift = 0.05 + 0.3 * t + rng.nextDouble() * 0.08;
        double jy = rng.nextFloat() < 0.3F ? (rng.nextDouble() - 0.5) * 0.12 : 0;
        float a = 0.55F * (1F - 0.4F * t);
        GhostRender.renderWith(this, entity, partialTick, poseStack,
                GhostRender.skinOnly(buffers, skin, 0.2F, 1F, 1F, a), light, l.x() * shift, jy, l.z() * shift);        // 청록 (왼쪽)
        GhostRender.renderWith(this, entity, partialTick, poseStack,
                GhostRender.skinOnly(buffers, skin, 1F, 1F, 1F, a * 0.7F), light, -l.x() * shift, -jy, -l.z() * shift); // 흰빛 (오른쪽)
    }

    // 평타 모션 (2026-12-13): 주먹을 뻗을 때 몸 전체를 비틀고 숙임 (허리 높이 0.7칸을 축으로, ClonePunchAnim.applyBody).
    // 머리·팔·다리의 움직임은 CloneModel 쪽에서 입힘. 주먹 모션 중이 아니면 아무것도 안 함
    @Override
    protected void setupRotations(CloneEntity entity, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                  float ageInTicks, float bodyYaw, float partialTick) {
        super.setupRotations(entity, poseStack, ageInTicks, bodyYaw, partialTick);
        ClonePunchAnim.State punch = ClonePunchAnim.current(entity, partialTick);
        if (punch != null) {
            ClonePunchAnim.applyBody(punch, poseStack);
        }
    }

    @Override
    public ResourceLocation getTextureLocation(CloneEntity entity) {
        UUID owner = entity.getOwnerUUID();
        if (owner == null) {
            // 소환자 정보가 없으면 엔티티 UUID 기준 기본 스킨(스티브/알렉스).
            return DefaultPlayerSkin.getDefaultSkin(entity.getUUID());
        }
        // 바닐라 AbstractClientPlayer.getSkinTextureLocation()과 동일한 null-safe 체인.
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null) {
            return DefaultPlayerSkin.getDefaultSkin(owner);
        }
        PlayerInfo info = connection.getPlayerInfo(owner); // @Nullable: 탭리스트 맵 조회
        // getSkinLocation()은 내부적으로 non-null(로딩 중엔 기본 스킨으로 폴백), 미싱 텍스처 프레임 없음.
        return info == null ? DefaultPlayerSkin.getDefaultSkin(owner) : info.getSkinLocation();
    }
}
