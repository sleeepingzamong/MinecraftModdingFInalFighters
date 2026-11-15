package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

// 가드 중인 플레이어 몸 앞(가슴 높이)에 반투명 방패 문양 — 상대가 가드를 알아챌 수 있게.
// HUD 방패 아이콘과 같은 색·모양. 막아내면 밝아지며 살짝 커졌다 돌아옴.
// 엔티티·파티클을 다 그린 뒤에 깊이 기록 없이 그림 → 문양 뒤에서 막고 있는 무기가 가려지지 않고 비쳐 보임.
// 본인 1인칭에선 안 그림(시야 안 가림), 3인칭(F5)에선 보임. 투명(도적 궁 등)이면 숨김.
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public class GuardEmblemRenderEvents {

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final float WIDTH = 0.9F, HEIGHT = 0.95F;     // 문양 크기 (블록)
    private static final float FORWARD = 0.7F;                   // 몸에서 앞으로 떨어진 거리 (막는 무기 바로 앞)
    private static final float CHEST_Y = 1.05F, CHEST_Y_SNEAK = 0.85F;
    private static final float BASE_ALPHA = 0.8F;

    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || !ClientGuardStates.any()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        LocalPlayer me = mc.player;
        Vec3 cam = event.getCamera().getPosition();
        float pt = event.getPartialTick();
        PoseStack ps = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        boolean drew = false;
        for (AbstractClientPlayer player : mc.level.players()) {
            if (!ClientGuardStates.isGuarding(player) || player.isSpectator()) {
                continue;
            }
            if (me != null && player.isInvisibleTo(me)) {
                continue;   // 투명 중이면 문양도 숨김 — 위치가 들키지 않게
            }
            if (player == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson()) {
                continue;   // 본인 1인칭: 시야를 가리지 않게
            }
            float bodyYaw = Mth.rotLerp(pt, player.yBodyRotO, player.yBodyRot);
            float flash = ClientGuardStates.flash(player.getId(), pt);
            float pulse = (Mth.sin((player.tickCount + pt) * 0.25F) + 1F) / 2F;   // 은은한 맥동
            float alpha = Math.min(1F, BASE_ALPHA + 0.1F * pulse + 0.3F * flash);
            float scale = 1F + 0.15F * flash;
            double x = Mth.lerp(pt, player.xo, player.getX()) - cam.x;
            double y = Mth.lerp(pt, player.yo, player.getY()) - cam.y;
            double z = Mth.lerp(pt, player.zo, player.getZ()) - cam.z;

            ps.pushPose();
            ps.translate(x, y, z);
            ps.mulPose(Axis.YP.rotationDegrees(-bodyYaw));                  // 몸이 향한 방향 기준
            ps.translate(0F, player.isCrouching() ? CHEST_Y_SNEAK : CHEST_Y, FORWARD);
            ps.scale(scale, scale, scale);
            VertexConsumer vc = buffer.getBuffer(ModRenderTypes.GUARD_EMBLEM);
            Matrix4f m = ps.last().pose();
            Matrix3f n = ps.last().normal();
            float hw = WIDTH / 2F, hh = HEIGHT / 2F, bright = 0.85F + 0.15F * flash;
            // 앞에서 마주 보는 사람 기준으로 좌우가 뒤집히지 않게 (그 사람 오른쪽 = +X)
            vertex(vc, m, n, -hw, -hh, 0F, 1F, bright, alpha);
            vertex(vc, m, n, hw, -hh, 1F, 1F, bright, alpha);
            vertex(vc, m, n, hw, hh, 1F, 0F, bright, alpha);
            vertex(vc, m, n, -hw, hh, 0F, 0F, bright, alpha);
            ps.popPose();
            drew = true;
        }
        if (drew) {
            buffer.endBatch(ModRenderTypes.GUARD_EMBLEM);
        }
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v,
                               float bright, float alpha) {
        vc.vertex(m, x, y, 0F)
                .color(bright, bright, bright, alpha)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(FULL_BRIGHT)
                .normal(n, 0F, 0F, 1F)
                .endVertex();
    }
}
