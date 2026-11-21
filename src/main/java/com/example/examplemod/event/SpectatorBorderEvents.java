package com.example.examplemod.event;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 관전 모드도 월드보더 밖으로 못 나가게 (바닐라는 관전자가 보더를 그냥 통과함)
//  - 본인 클라: 보더에 닿으면 벽에 막힌 것처럼 그 자리에서 멈춤 (바깥으로 가는 속도만 없앰 → 튕김 없이 부드럽게)
//  - 서버: 안전장치 — 보더를 1.5칸 넘게 벗어나 있으면 안쪽으로 되돌림 (명령어 tp 등)
// 클라에서 위치를 고친 뒤에 이동 패킷이 나가므로(플레이어 틱 끝 → 위치 전송) 서버도 고친 위치를 받음
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class SpectatorBorderEvents {

    private static final double MARGIN = 0.5;        // 보더 선에서 이만큼 안쪽까지만 갈 수 있음
    private static final double SERVER_SLACK = 1.5;  // 서버는 이만큼 넘어가야 되돌림 (클라 보정과 다투지 않게)

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Player player = event.player;
        if (!player.isSpectator()) {
            return;
        }
        WorldBorder border = player.level().getWorldBorder();
        double minX = border.getMinX() + MARGIN, maxX = border.getMaxX() - MARGIN;
        double minZ = border.getMinZ() + MARGIN, maxZ = border.getMaxZ() - MARGIN;
        if (minX > maxX || minZ > maxZ) {
            return;   // 보더가 너무 작으면 건드리지 않음
        }
        double x = player.getX(), z = player.getZ();
        double cx = Mth.clamp(x, minX, maxX), cz = Mth.clamp(z, minZ, maxZ);
        if (cx == x && cz == z) {
            return;
        }

        if (player.level().isClientSide()) {
            if (!player.isLocalPlayer()) {
                return;   // 남의 위치는 서버가 알려 주는 대로
            }
            Vec3 v = player.getDeltaMovement();
            player.setDeltaMovement(cx != x ? 0.0 : v.x, v.y, cz != z ? 0.0 : v.z);
            player.setPos(cx, player.getY(), cz);
        } else if (player instanceof ServerPlayer serverPlayer
                && (Math.abs(cx - x) > SERVER_SLACK || Math.abs(cz - z) > SERVER_SLACK)) {
            serverPlayer.connection.teleport(cx, serverPlayer.getY(), cz, serverPlayer.getYRot(), serverPlayer.getXRot());
        }
    }
}
