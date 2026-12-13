package com.example.examplemod.event;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.block.SkyBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// 관전 모드도 하늘 블록은 통과 못 하게 (2026-11-29) — 바닐라 관전자는 모든 블록을 그냥 지나감.
// 하늘 블록으로 둘러싼 경기장 밖으로 관전자가 빠져나가지 못하게 하는 용도 (월드보더 막기 SpectatorBorderEvents와 같은 방식)
//  - 본인 클라: 이번 틱에 움직인 만큼을 하늘 블록하고만 충돌 검사해서, 막힌 방향으로는 벽 앞에서 멈춤
//    (지나온 길 전체를 검사하므로 빠르게 날아도 얇은 벽을 건너뛰지 못함. 다른 블록은 예전처럼 통과)
//    한 틱에 8칸 넘게 움직인 건 순간이동(/tp, 관전 텔레포트)으로 보고 그대로 둠
//  - 서버: 안전장치 — 몸 한가운데가 하늘 블록 안에 들어가 있으면 마지막으로 멀쩡했던 자리로 되돌림
// 클라에서 위치를 고친 뒤에 이동 패킷이 나가므로(플레이어 틱 끝 → 위치 전송) 서버도 고친 위치를 받음
// 다른 엔티티 시점으로 보는 중(관전자가 엔티티를 클릭)엔 건드리지 않음
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class SpectatorSkyBlockEvents {

    private static final double TELEPORT_DIST_SQR = 8.0 * 8.0;   // 한 틱에 이보다 멀리 가면 순간이동으로 봄
    private static final double SERVER_CORE = 0.25;              // 서버는 몸 상자를 이만큼 줄여서 검사 (클라 보정과 다투지 않게)

    private record Spot(ResourceKey<Level> dimension, Vec3 pos) {
    }

    private static Spot clientLast;                                        // 본인 클라: 지난 틱 끝의 (멀쩡한) 자리
    private static final Map<UUID, Spot> SERVER_LAST = new HashMap<>();    // 서버: 관전자별 마지막 멀쩡한 자리

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Player player = event.player;
        Level level = player.level();
        if (level.isClientSide()) {
            if (player.isLocalPlayer()) {
                clientTick(player, level);
            }
        } else if (player instanceof ServerPlayer serverPlayer) {
            serverTick(serverPlayer, level);
        }
    }

    private static void clientTick(Player player, Level level) {
        if (!player.isSpectator()) {
            clientLast = null;
            return;
        }
        Vec3 cur = player.position();
        Spot last = clientLast;
        if (last == null || last.dimension() != level.dimension() || cur.distanceToSqr(last.pos()) > TELEPORT_DIST_SQR) {
            clientLast = new Spot(level.dimension(), cur);   // 처음·차원 이동·순간이동: 여기서부터 다시
            return;
        }
        Vec3 move = cur.subtract(last.pos());
        if (move.lengthSqr() < 1.0E-12) {
            return;
        }
        AABB startBox = player.getBoundingBox().move(-move.x, -move.y, -move.z);   // 지난 틱 끝의 몸 상자
        List<VoxelShape> walls = skyShapes(level, startBox.expandTowards(move));
        if (walls.isEmpty()) {
            clientLast = new Spot(level.dimension(), cur);
            return;
        }
        Vec3 allowed = collide(move, startBox, walls);
        if (allowed.x != move.x || allowed.y != move.y || allowed.z != move.z) {
            Vec3 v = player.getDeltaMovement();
            // 막힌 방향의 속도만 없앰 → 튕기지 않고 벽을 타고 미끄러짐
            player.setDeltaMovement(allowed.x != move.x ? 0.0 : v.x, allowed.y != move.y ? 0.0 : v.y, allowed.z != move.z ? 0.0 : v.z);
            cur = last.pos().add(allowed);
            player.setPos(cur);
        }
        clientLast = new Spot(level.dimension(), cur);
    }

    private static void serverTick(ServerPlayer player, Level level) {
        UUID id = player.getUUID();
        if (!player.isSpectator() || player.getCamera() != player) {
            SERVER_LAST.remove(id);
            return;
        }
        AABB core = player.getBoundingBox().deflate(SERVER_CORE);
        if (skyShapes(level, core).isEmpty()) {
            SERVER_LAST.put(id, new Spot(level.dimension(), player.position()));
            return;
        }
        Spot back = SERVER_LAST.get(id);
        if (back != null && back.dimension() == level.dimension()) {
            player.connection.teleport(back.pos().x, back.pos().y, back.pos().z, player.getYRot(), player.getXRot());
        }
    }

    // 이 영역에 걸치는 하늘 블록들 (한 칸짜리 꽉 찬 상자)
    private static List<VoxelShape> skyShapes(Level level, AABB region) {
        List<VoxelShape> list = new ArrayList<>();
        int x0 = Mth.floor(region.minX), x1 = Mth.floor(region.maxX);
        int y0 = Mth.floor(region.minY), y1 = Mth.floor(region.maxY);
        int z0 = Mth.floor(region.minZ), z1 = Mth.floor(region.maxZ);
        for (BlockPos pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) {
            if (level.getBlockState(pos).getBlock() instanceof SkyBlock) {
                list.add(Shapes.block().move(pos.getX(), pos.getY(), pos.getZ()));
            }
        }
        return list;
    }

    // 바닐라 Entity.collideWithShapes와 같은 순서 (세로 → 가로 중 많이 움직인 축 먼저)
    private static Vec3 collide(Vec3 move, AABB box, List<VoxelShape> shapes) {
        double dx = move.x, dy = move.y, dz = move.z;
        if (dy != 0.0) {
            dy = Shapes.collide(Direction.Axis.Y, box, shapes, dy);
            if (dy != 0.0) {
                box = box.move(0.0, dy, 0.0);
            }
        }
        boolean zFirst = Math.abs(dx) < Math.abs(dz);
        if (zFirst && dz != 0.0) {
            dz = Shapes.collide(Direction.Axis.Z, box, shapes, dz);
            if (dz != 0.0) {
                box = box.move(0.0, 0.0, dz);
            }
        }
        if (dx != 0.0) {
            dx = Shapes.collide(Direction.Axis.X, box, shapes, dx);
            if (!zFirst && dx != 0.0) {
                box = box.move(dx, 0.0, 0.0);
            }
        }
        if (!zFirst && dz != 0.0) {
            dz = Shapes.collide(Direction.Axis.Z, box, shapes, dz);
        }
        return new Vec3(dx, dy, dz);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SERVER_LAST.remove(event.getEntity().getUUID());
    }
}
