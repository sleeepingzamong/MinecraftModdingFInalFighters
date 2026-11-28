package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.Set;

// 하늘 블록 렌더링: 하늘을 그린 직후(지형을 그리기 전)에 블록 면의 깊이만 기록한다.
// → 그 픽셀에는 이후 지형·엔티티·구름이 그려지지 않아 하늘만 보인다.
//
// "창문 모드": 하늘 블록이 화면에서 차지하는 실루엣만 정확히 하늘로 뚫린다.
// 실루엣은 원근 투영이 시점에 맞춰 알아서 계산하므로 시선 추적이 필요 없고,
// 예전처럼 시선 광선을 따라 뒤쪽 칸을 골라 지우던 방식의 팝핑·틈·거리 제한이 없다.
@Mod.EventBusSubscriber(
        modid = ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE,
        value = Dist.CLIENT
)
public class SkyBlockRenderEvents {

    /** 마스크 큐브를 살짝 부풀려 가려질 블록 면과 깊이가 같아지는(z-파이팅) 걸 막는다 */
    private static final float INFLATE = 0.01F;

    // 마스킹할 칸들 (BlockPos.asLong) — 붙어 있는 하늘 블록끼리 맞닿은 면 생략용. 렌더 스레드 전용.
    private static final LongOpenHashSet MASK = new LongOpenHashSet();

    // 마스크 전용 "바로 그리는" 버퍼 (2026-11-22). 마스크는 지형보다 먼저 그려져야 의미가 있는데,
    // Oculus(Iris)가 깔리면 월드 렌더 중 공용 bufferSource()가 "모아 뒀다 나중에 한꺼번에 그리는" 버퍼로 바뀌고
    // endBatch(렌더타입)을 무시함 → 마스크가 지형 뒤에 그려져 아무것도 못 가림
    // (빌드 파일 + Oculus·Embeddium 환경에서 "바로 뒤 칸 블록만 가려짐" = 하늘 블록이 옆 블록 면만 지운 모습).
    // 전용 버퍼는 Oculus가 가로채지 않아 개발 환경과 똑같이 그 자리에서 그려짐
    private static final MultiBufferSource.BufferSource OWN_BUFFERS =
            MultiBufferSource.immediate(new BufferBuilder(4096));

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        Set<BlockPos> blocks = ClientSkyBlocks.all();
        if (blocks.isEmpty()) {
            return;
        }

        Vec3 cam = event.getCamera().getPosition();

        MASK.clear();
        for (BlockPos pos : blocks) {
            MASK.add(pos.asLong());
        }

        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = OWN_BUFFERS;
        VertexConsumer vc = buffers.getBuffer(ModRenderTypes.SKY_MASK);

        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        LongIterator it = MASK.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            addCube(vc, m, BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
        }
        pose.popPose();
        buffers.endBatch(ModRenderTypes.SKY_MASK);
    }

    // 큐브 6면. 이웃 칸도 마스킹 대상이면 그 사이 면은 생략 (붙어 있을 때 낭비 제거)
    private static void addCube(VertexConsumer vc, Matrix4f m, int px, int py, int pz) {
        float x0 = px - INFLATE, y0 = py - INFLATE, z0 = pz - INFLATE;
        float x1 = px + 1 + INFLATE, y1 = py + 1 + INFLATE, z1 = pz + 1 + INFLATE;
        if (!MASK.contains(BlockPos.asLong(px, py - 1, pz))) {
            quad(vc, m, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        }
        if (!MASK.contains(BlockPos.asLong(px, py + 1, pz))) {
            quad(vc, m, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        }
        if (!MASK.contains(BlockPos.asLong(px, py, pz - 1))) {
            quad(vc, m, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
        }
        if (!MASK.contains(BlockPos.asLong(px, py, pz + 1))) {
            quad(vc, m, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        }
        if (!MASK.contains(BlockPos.asLong(px - 1, py, pz))) {
            quad(vc, m, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
        }
        if (!MASK.contains(BlockPos.asLong(px + 1, py, pz))) {
            quad(vc, m, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
        }
    }

    private static void quad(VertexConsumer vc, Matrix4f m,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz) {
        vc.vertex(m, ax, ay, az).endVertex();
        vc.vertex(m, bx, by, bz).endVertex();
        vc.vertex(m, cx, cy, cz).endVertex();
        vc.vertex(m, dx, dy, dz).endVertex();
    }

    // 월드에서 나가면 위치 기억을 비움
    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientSkyBlocks.clearAll();
        MASK.clear();
    }
}
