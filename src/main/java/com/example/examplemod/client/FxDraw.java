package com.example.examplemod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

// 스킬 연출 그리기 도구 (월드 좌표로 받아서 카메라 기준으로 바꿔 그림)
// 위치+색 형식(FX_GLOW·FX_TINT·FX_SOLID)과 그림 판(decal) 둘 다 지원. 매 프레임 begin() 먼저.
final class FxDraw {

    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static Matrix4f m;
    private static Matrix3f n;
    private static Vec3 cam = Vec3.ZERO;

    private FxDraw() {
    }

    static void begin(PoseStack ps, Vec3 cameraPos) {
        m = ps.last().pose();
        n = ps.last().normal();
        cam = cameraPos;
    }

    static Vec3 camera() {
        return cam;
    }

    // 지금 화면에 실제로 그려지는 범위(시야 상자) — 화면 밖 연출을 건너뛸 때 씀 (2026-12-13 최적화).
    // frustum.isVisible(월드 좌표 상자)가 false면 그 상자는 화면에 전혀 안 걸림.
    // 이벤트의 getFrustum()을 안 쓰는 이유: 그건 지형·엔티티 컬링용이라 피격 기울임(맞으면 화면이 최대 14도 기움)·
    // 걷기 흔들림·멀미 일그러짐이 빠져 있어서, 맞는 순간 화면 가장자리에 들어온 연출이 잠깐 사라질 수 있음.
    // 여기서는 연출을 그릴 때 쓰는 행렬(시점 회전 + 진짜 투영)을 그대로 써서 "화면에 걸리는가"가 정확히 맞음
    static Frustum viewFrustum(RenderLevelStageEvent event) {
        Vec3 c = event.getCamera().getPosition();
        Frustum frustum = new Frustum(event.getPoseStack().last().pose(), event.getProjectionMatrix());
        frustum.prepare(c.x, c.y, c.z);
        return frustum;
    }

    // ===== 위치+색 =====

    static void v(VertexConsumer vc, Vec3 p, float r, float g, float b, float a) {
        vc.vertex(m, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z)).color(r, g, b, a).endVertex();
    }

    static void quad(VertexConsumer vc, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float r, float g, float b, float a) {
        v(vc, p0, r, g, b, a);
        v(vc, p1, r, g, b, a);
        v(vc, p2, r, g, b, a);
        v(vc, p3, r, g, b, a);
    }

    // 카메라를 향한 띠 (선 굵기 w0 → w1, 투명도 a0 → a1)
    static void ribbon(VertexConsumer vc, Vec3 p0, Vec3 p1, double w0, double w1,
                       float r, float g, float b, float a0, float a1) {
        Vec3 seg = p1.subtract(p0);
        Vec3 toCam = cam.subtract(p0.add(p1).scale(0.5));
        Vec3 side = seg.cross(toCam);
        double len = side.length();
        if (len < 1.0E-7) {
            return;
        }
        side = side.scale(1.0 / len);
        Vec3 s0 = side.scale(w0 / 2), s1 = side.scale(w1 / 2);
        v(vc, p0.subtract(s0), r, g, b, a0);
        v(vc, p0.add(s0), r, g, b, a0);
        v(vc, p1.add(s1), r, g, b, a1);
        v(vc, p1.subtract(s1), r, g, b, a1);
    }

    static void ribbon(VertexConsumer vc, Vec3 p0, Vec3 p1, double w, float r, float g, float b, float a) {
        ribbon(vc, p0, p1, w, w, r, g, b, a, a);
    }

    // 바닥에 눕힌 띠 (균열) — 위에서 보이게 수평으로 폭을 줌
    static void flatRibbon(VertexConsumer vc, Vec3 p0, Vec3 p1, double w, float r, float g, float b, float a) {
        Vec3 seg = p1.subtract(p0);
        Vec3 side = seg.cross(UP);
        double len = side.length();
        if (len < 1.0E-7) {
            return;
        }
        side = side.scale(w / 2 / len);
        quad(vc, p0.subtract(side), p0.add(side), p1.add(side), p1.subtract(side), r, g, b, a);
    }

    // 고리 (중심 c, 법선 normal, 반지름 radius, 두께 thick)
    static void ring(VertexConsumer vc, Vec3 c, Vec3 normal, double radius, double thick, int segs,
                     float r, float g, float b, float a) {
        Vec3[] uv = basis(normal);
        double inner = Math.max(0, radius - thick / 2), outer = radius + thick / 2;
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            Vec3 d0 = uv[0].scale(Math.cos(t0)).add(uv[1].scale(Math.sin(t0)));
            Vec3 d1 = uv[0].scale(Math.cos(t1)).add(uv[1].scale(Math.sin(t1)));
            quad(vc, c.add(d0.scale(inner)), c.add(d0.scale(outer)), c.add(d1.scale(outer)), c.add(d1.scale(inner)), r, g, b, a);
        }
    }

    // 꽉 찬 원판 (번쩍임) — 가운데 진하고 가장자리 투명
    static void disk(VertexConsumer vc, Vec3 c, Vec3 normal, double radius, int segs, float r, float g, float b, float a) {
        Vec3[] uv = basis(normal);
        for (int i = 0; i < segs; i++) {
            double t0 = Math.PI * 2 * i / segs, t1 = Math.PI * 2 * (i + 1) / segs;
            Vec3 d0 = uv[0].scale(Math.cos(t0) * radius).add(uv[1].scale(Math.sin(t0) * radius));
            Vec3 d1 = uv[0].scale(Math.cos(t1) * radius).add(uv[1].scale(Math.sin(t1) * radius));
            v(vc, c, r, g, b, a);
            v(vc, c, r, g, b, a);
            v(vc, c.add(d0), r, g, b, 0F);
            v(vc, c.add(d1), r, g, b, 0F);
        }
    }

    // 방향 dir(단위)으로 p0에서 len만큼 뻗은 각진 막대 (단면 폭 w). 면마다 밝기를 달리해 입체감
    static void box(VertexConsumer vc, Vec3 p0, Vec3 dir, double len, double w, float r, float g, float b) {
        Vec3[] uv = basis(dir);
        Vec3 su = uv[0].scale(w / 2), sv = uv[1].scale(w / 2);
        Vec3 p1 = p0.add(dir.scale(len));
        Vec3 a0 = p0.add(su).add(sv), b0 = p0.subtract(su).add(sv), c0 = p0.subtract(su).subtract(sv), d0 = p0.add(su).subtract(sv);
        Vec3 a1 = p1.add(su).add(sv), b1 = p1.subtract(su).add(sv), c1 = p1.subtract(su).subtract(sv), d1 = p1.add(su).subtract(sv);
        quad(vc, a0, b0, b1, a1, r, g, b, 1F);                               // 윗면
        quad(vc, b0, c0, c1, b1, r * 0.8F, g * 0.8F, b * 0.8F, 1F);           // 옆
        quad(vc, c0, d0, d1, c1, r * 0.55F, g * 0.55F, b * 0.55F, 1F);        // 아랫면
        quad(vc, d0, a0, a1, d1, r * 0.8F, g * 0.8F, b * 0.8F, 1F);           // 옆
        quad(vc, a1, b1, c1, d1, r * 0.92F, g * 0.92F, b * 0.92F, 1F);        // 끝
        quad(vc, a0, d0, c0, b0, r * 0.7F, g * 0.7F, b * 0.7F, 1F);           // 뿌리
    }

    // 법선에 수직인 두 단위 벡터 (첫 번째는 되도록 수평)
    static Vec3[] basis(Vec3 normal) {
        Vec3 nn = normal.normalize();
        Vec3 u = nn.cross(UP);
        if (u.lengthSqr() < 1.0E-6) {
            u = nn.cross(new Vec3(1, 0, 0));
        }
        u = u.normalize();
        Vec3 w = u.cross(nn).normalize();
        return new Vec3[]{u, w};
    }

    // ===== 그림 판 (decal: NEW_ENTITY 형식) — 네 꼭짓점 + uv 범위 =====
    static void texQuad(VertexConsumer vc, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3,
                        float u0, float v0, float u1, float v1, float bright, float a) {
        tv(vc, p0, u0, v1, bright, a);   // 왼쪽 아래
        tv(vc, p1, u1, v1, bright, a);   // 오른쪽 아래
        tv(vc, p2, u1, v0, bright, a);   // 오른쪽 위
        tv(vc, p3, u0, v0, bright, a);   // 왼쪽 위
    }

    private static void tv(VertexConsumer vc, Vec3 p, float u, float vv, float bright, float a) {
        vc.vertex(m, (float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z))
                .color(bright, bright, bright, a)
                .uv(u, vv)
                .overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT)
                .normal(n, 0F, 1F, 0F)
                .endVertex();
    }
}
