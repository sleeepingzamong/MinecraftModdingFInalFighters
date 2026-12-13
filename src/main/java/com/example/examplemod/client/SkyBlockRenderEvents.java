package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Set;

// 하늘 블록 렌더링: 하늘을 그린 직후(지형을 그리기 전)에 블록 면의 깊이만 기록한다.
// → 그 픽셀에는 이후 지형·엔티티·구름이 그려지지 않아 하늘만 보인다.
//
// "창문 모드": 하늘 블록이 화면에서 차지하는 실루엣만 정확히 하늘로 뚫린다.
// 실루엣은 원근 투영이 시점에 맞춰 알아서 계산하므로 시선 추적이 필요 없고,
// 예전처럼 시선 광선을 따라 뒤쪽 칸을 골라 지우던 방식의 팝핑·틈·거리 제한이 없다.
//
// 최적화 (2026-11-29, 사용자 "하늘을 하늘 블록으로 뒤덮으면 프레임이 떨어져"):
// 예전엔 매 프레임 모든 블록의 면을 하나씩 새로 만들어 그렸음 (블록 수만 개면 프레임마다 수만 번 계산).
//  - 가림막 모양을 한 번만 만들어 그래픽 카드에 올려 두고(VertexBuffer), 매 프레임엔 그것만 그림
//  - 하늘 블록 목록이 바뀔 때만(ClientSkyBlocks.version) 다시 만듦 — 청크가 연달아 로딩될 땐 0.1초에 한 번만
//  - 한 평면에 붙어 있는 면들은 큰 사각형 하나로 합침 (100x100 천장 = 면 2만 개 → 몇 개)
// 전용 버퍼로 그 자리에서 바로 그리는 건 그대로 — Oculus(Iris)가 공용 버퍼를 모았다 나중에 그려서
// 가림막이 지형 뒤에 그려지던 문제(2026-11-22) 때문에, 공용 bufferSource는 쓰지 않음
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class SkyBlockRenderEvents {

    /** 가림막을 살짝 부풀려 가려질 블록 면과 깊이가 같아지는(z-파이팅) 걸 막는다 */
    private static final float INFLATE = 0.01F;
    private static final long REBUILD_INTERVAL_MS = 100;   // 목록이 계속 바뀌는 동안엔 이 간격으로만 다시 만듦

    private static VertexBuffer mesh;             // 그래픽 카드에 올려 둔 가림막 (하늘 블록이 없으면 null)
    private static int builtVersion = -1;         // mesh가 반영한 목록 번호
    private static long lastBuildMs;
    private static int originX, originY, originZ; // mesh 좌표의 기준 칸 (큰 월드 좌표를 그대로 쓰면 소수 정밀도가 떨어져서)

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        int version = ClientSkyBlocks.version();
        if (version != builtVersion) {
            long now = Util.getMillis();
            if (mesh == null || now - lastBuildMs >= REBUILD_INTERVAL_MS) {
                rebuild();
                builtVersion = version;
                lastBuildMs = now;
            }
        }
        if (mesh == null) {
            return;
        }

        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(originX - cam.x, originY - cam.y, originZ - cam.z);
        // SKY_MASK의 상태(색은 안 쓰고 깊이만 기록, 양면)를 그대로 쓰고, 그리는 것만 올려 둔 버퍼로
        ModRenderTypes.SKY_MASK.setupRenderState();
        mesh.bind();
        mesh.drawWithShader(pose.last().pose(), event.getProjectionMatrix(), RenderSystem.getShader());
        VertexBuffer.unbind();
        ModRenderTypes.SKY_MASK.clearRenderState();
        pose.popPose();
    }

    // 가림막을 처음부터 다시 만듦 (하늘 블록 목록이 바뀌었을 때만 불림)
    private static void rebuild() {
        discard();
        Set<BlockPos> blocks = ClientSkyBlocks.all();
        if (blocks.isEmpty()) {
            return;
        }
        LongOpenHashSet mask = new LongOpenHashSet(blocks.size());
        boolean first = true;
        for (BlockPos pos : blocks) {
            if (first) {
                originX = pos.getX();
                originY = pos.getY();
                originZ = pos.getZ();
                first = false;
            }
            mask.add(pos.asLong());
        }

        // 바깥으로 드러난 면만 (이웃도 하늘 블록이면 그 사이 면은 필요 없음) — (방향, 평면 위치)별로 칸을 모음
        // 방향: 0 아래 / 1 위 (칸 = x,z) · 2 북 / 3 남 (칸 = x,y) · 4 서 / 5 동 (칸 = z,y)
        Long2ObjectOpenHashMap<LongOpenHashSet> planes = new Long2ObjectOpenHashMap<>();
        LongIterator it = mask.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
            if (!mask.contains(BlockPos.asLong(x, y - 1, z))) {
                face(planes, 0, y, x, z);
            }
            if (!mask.contains(BlockPos.asLong(x, y + 1, z))) {
                face(planes, 1, y + 1, x, z);
            }
            if (!mask.contains(BlockPos.asLong(x, y, z - 1))) {
                face(planes, 2, z, x, y);
            }
            if (!mask.contains(BlockPos.asLong(x, y, z + 1))) {
                face(planes, 3, z + 1, x, y);
            }
            if (!mask.contains(BlockPos.asLong(x - 1, y, z))) {
                face(planes, 4, x, z, y);
            }
            if (!mask.contains(BlockPos.asLong(x + 1, y, z))) {
                face(planes, 5, x + 1, z, y);
            }
        }

        BufferBuilder builder = new BufferBuilder(1 << 16);
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (Long2ObjectMap.Entry<LongOpenHashSet> e : planes.long2ObjectEntrySet()) {
            mergePlane(builder, (int) (e.getLongKey() >>> 32), (int) e.getLongKey(), e.getValue());
        }
        BufferBuilder.RenderedBuffer rendered = builder.endOrDiscardIfEmpty();
        if (rendered == null) {
            return;
        }
        mesh = new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.bind();
        mesh.upload(rendered);
        VertexBuffer.unbind();
    }

    private static void face(Long2ObjectOpenHashMap<LongOpenHashSet> planes, int dir, int plane, int u, int v) {
        long key = ((long) dir << 32) | (plane & 0xFFFFFFFFL);
        LongOpenHashSet cells = planes.get(key);
        if (cells == null) {
            cells = new LongOpenHashSet();
            planes.put(key, cells);
        }
        cells.add(cell(u, v));
    }

    private static long cell(int u, int v) {
        return ((long) u << 32) | (v & 0xFFFFFFFFL);
    }

    // 한 평면 위의 칸들을 큰 사각형들로 합쳐서 내보냄: 한 칸에서 시작해 가로로 끝까지, 그 줄이 통째로 있는 동안 세로로 늘림
    private static void mergePlane(BufferBuilder builder, int dir, int plane, LongOpenHashSet left) {
        long[] all = left.toLongArray();
        for (long start : all) {
            if (!left.remove(start)) {
                continue;   // 이미 다른 사각형에 들어감
            }
            int u0 = (int) (start >> 32), v0 = (int) start, u1 = u0, v1 = v0;
            while (left.remove(cell(u0 - 1, v0))) {
                u0--;
            }
            while (left.remove(cell(u1 + 1, v0))) {
                u1++;
            }
            while (takeRow(left, u0, u1, v1 + 1)) {
                v1++;
            }
            while (takeRow(left, u0, u1, v0 - 1)) {
                v0--;
            }
            quad(builder, dir, plane, u0, v0, u1 + 1, v1 + 1);
        }
    }

    // v줄의 u0..u1 칸이 전부 남아 있으면 가져가고 true
    private static boolean takeRow(LongOpenHashSet left, int u0, int u1, int v) {
        for (int u = u0; u <= u1; u++) {
            if (!left.contains(cell(u, v))) {
                return false;
            }
        }
        for (int u = u0; u <= u1; u++) {
            left.remove(cell(u, v));
        }
        return true;
    }

    // 합친 사각형 하나 (칸 범위 u0..u1, v0..v1 — 끝은 포함 안 함). 바깥쪽으로, 그리고 가장자리도 INFLATE만큼 부풀림
    private static void quad(BufferBuilder b, int dir, int plane, int u0, int v0, int u1, int v1) {
        // double로 계산 → 기준 칸을 뺀 뒤에야 float가 됨 (월드 좌표가 아주 커도 INFLATE가 뭉개지지 않게)
        double p = plane + ((dir & 1) == 1 ? INFLATE : -INFLATE);
        double a0 = u0 - INFLATE, a1 = u1 + INFLATE, c0 = v0 - INFLATE, c1 = v1 + INFLATE;
        switch (dir >> 1) {
            case 0 -> {   // 아래·위: 칸 = (x, z), 평면 = y
                vertex(b, a0, p, c0);
                vertex(b, a1, p, c0);
                vertex(b, a1, p, c1);
                vertex(b, a0, p, c1);
            }
            case 1 -> {   // 북·남: 칸 = (x, y), 평면 = z
                vertex(b, a0, c0, p);
                vertex(b, a1, c0, p);
                vertex(b, a1, c1, p);
                vertex(b, a0, c1, p);
            }
            default -> {  // 서·동: 칸 = (z, y), 평면 = x
                vertex(b, p, c0, a0);
                vertex(b, p, c0, a1);
                vertex(b, p, c1, a1);
                vertex(b, p, c1, a0);
            }
        }
    }

    private static void vertex(BufferBuilder b, double x, double y, double z) {
        b.vertex(x - originX, y - originY, z - originZ).endVertex();
    }

    private static void discard() {
        if (mesh != null) {
            mesh.close();
            mesh = null;
        }
    }

    // 월드에서 나가면 위치 기억과 가림막을 비움
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientSkyBlocks.clearAll();
        discard();
        builtVersion = -1;
    }
}
