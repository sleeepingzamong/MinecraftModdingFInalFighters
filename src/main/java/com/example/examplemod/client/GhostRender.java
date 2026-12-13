package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

// 플레이어 몸(스킨만)을 반투명·색 입혀 한 번 더 그리기 — 갑옷·손 아이템·이름표·망토는 빼고.
// 원리: 플레이어 렌더러를 그대로 다시 부르되, 그리기 버퍼를 가로채서
//  - 스킨 렌더 타입(entityTranslucent(스킨))만 유령 렌더 타입으로 보내며 색·투명도를 곱하고
//  - 나머지(갑옷·아이템·이름표 등)는 전부 버림.
// 자세(걷기·Better Combat·playerAnimator 모션)는 렌더러가 평소처럼 계산하므로 그대로 따라옴.
// 쓰는 곳: 도적 궁 투명 페이드·근접 아지랑이·본인 F5 반투명(DojukStealthFx), 해킹 RGB 잔상(StatusFxRenderEvents)
public final class GhostRender {

    private static boolean rendering = false;   // 다시 부른 렌더 안에서 렌더 이벤트가 또 불리므로 재진입 표시

    private GhostRender() {
    }

    // 유령 렌더 중인지 — 렌더 이벤트 핸들러들은 이때 아무것도 하지 말아야 함 (무한 반복·중복 표식 방지)
    public static boolean isRendering() {
        return rendering;
    }

    public static void render(AbstractClientPlayer player, PlayerRenderer renderer, float partialTick,
                              PoseStack poseStack, MultiBufferSource buffers, int light,
                              float r, float g, float b, float a, double dx, double dy, double dz) {
        if (rendering || a <= 0.004F) {
            return;
        }
        MultiBufferSource wrapped = skinOnly(buffers, renderer.getTextureLocation(player), r, g, b, a);
        boolean wasInvisible = player.isInvisible();
        if (wasInvisible) {
            player.setInvisible(false);   // 투명이면 렌더러가 몸을 안 그리므로 이 순간만 잠깐 보이게 (클라 전용, 서버와 무관)
        }
        try {
            renderWith(renderer, player, partialTick, poseStack, wrapped, light, dx, dy, dz);
        } finally {
            if (wasInvisible) {
                player.setInvisible(true);
            }
        }
    }

    // ===== 아무 렌더러로나 "가로챈 버퍼"로 한 번 더 그리기 (2026-11-15: 분신 홀로그램·글리치, 검사 궁 푸른 칼날) =====
    public static <T extends net.minecraft.world.entity.Entity> void renderWith(
            net.minecraft.client.renderer.entity.EntityRenderer<? super T> renderer, T entity, float partialTick,
            PoseStack poseStack, MultiBufferSource wrapped, int light, double dx, double dy, double dz) {
        if (rendering) {
            return;
        }
        rendering = true;
        poseStack.pushPose();
        try {
            poseStack.translate(dx, dy, dz);
            float yaw = Mth.lerp(partialTick, entity.yRotO, entity.getYRot());
            renderer.render(entity, yaw, partialTick, poseStack, wrapped, light);
        } finally {
            poseStack.popPose();
            rendering = false;
        }
    }

    // 스킨 판(entityTranslucent(스킨))만 색·투명도를 곱해 유령 렌더 타입으로, 나머지(갑옷·아이템·이름표)는 버림
    public static MultiBufferSource skinOnly(MultiBufferSource buffers, ResourceLocation skin,
                                             float r, float g, float b, float a) {
        RenderType skinType = RenderType.entityTranslucent(skin);   // PlayerModel이 쓰는 렌더 타입 (같은 객체로 캐시됨)
        VertexConsumer tinted = new Tinted(buffers.getBuffer(ModRenderTypes.ghost(skin)), r, g, b, a);
        return type -> type == skinType ? tinted : new Noop();
    }

    // 손에 든 아이템(블록 아틀라스 그림을 쓰는 판)만 빛나는 색으로 덧그림, 나머지(몸·갑옷·이름표)는 버림
    public static MultiBufferSource itemGlowOnly(MultiBufferSource buffers, float r, float g, float b, float a) {
        VertexConsumer glow = new Tinted(buffers.getBuffer(ModRenderTypes.ITEM_GLOW), r, g, b, a);
        return type -> isAtlasType(type) ? glow : new Noop();
    }

    // 렌더 타입이 블록 아틀라스(아이템 모델 그림)를 쓰는지 — 이름표·스킨·갑옷 그림은 아님. 타입마다 한 번만 문자열 검사
    private static final java.util.Map<RenderType, Boolean> ATLAS_TYPES = new java.util.IdentityHashMap<>();

    private static boolean isAtlasType(RenderType type) {
        return ATLAS_TYPES.computeIfAbsent(type, t -> t.toString().contains("textures/atlas/blocks.png"));
    }

    // 색·투명도를 곱해서 넘기는 정점 소비자
    private static final class Tinted implements VertexConsumer {
        private final VertexConsumer d;
        private final float r, g, b, a;

        Tinted(VertexConsumer delegate, float r, float g, float b, float a) {
            this.d = delegate;
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha,
                           float u, float v, int overlay, int light, float nx, float ny, float nz) {
            d.vertex(x, y, z, red * r, green * g, blue * b, alpha * a, u, v, overlay, light, nx, ny, nz);
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            d.vertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            d.color((int) (red * r), (int) (green * g), (int) (blue * b), (int) (alpha * a));
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            d.uv(u, v);
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            d.overlayCoords(u, v);
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            d.uv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            d.normal(x, y, z);
            return this;
        }

        @Override
        public void endVertex() {
            d.endVertex();
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
            d.defaultColor((int) (red * r), (int) (green * g), (int) (blue * b), (int) (alpha * a));
        }

        @Override
        public void unsetDefaultColor() {
            d.unsetDefaultColor();
        }
    }

    // 아무것도 안 그리는 정점 소비자 (갑옷·아이템·이름표 버리기)
    // 주의: 하나를 돌려쓰면 안 됨 — 인챈트 반짝임이 있는 아이템은 바닐라가 "반짝임 버퍼 + 아이템 버퍼"를
    //  한 쌍으로 묶는데(VertexMultiConsumer), 둘이 같은 객체면 "Duplicate delegates"로 게임이 꺼짐 (2026-12-13 크래시).
    //  그래서 버퍼를 달라고 할 때마다 새로 만들어 줌.
    private static final class Noop implements VertexConsumer {

        @Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha,
                           float u, float v, int overlay, int light, float nx, float ny, float nz) {
        }

        @Override
        public VertexConsumer vertex(double x, double y, double z) {
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        @Override
        public void endVertex() {
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
    }
}
