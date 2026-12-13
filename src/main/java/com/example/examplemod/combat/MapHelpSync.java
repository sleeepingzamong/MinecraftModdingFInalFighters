package com.example.examplemod.combat;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.MapS2CPacket;
import com.example.examplemod.network.ModMessages;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 맵 번호 알림 (2026-12-13): 맵 쪽 명령어가 쓰는 스코어보드 값(score map map)을 1초마다 읽어,
// 값이 바뀌었거나 새로 들어온 플레이어에게만 보냄 → 클라이언트 맵 도움말(MapHelp)이 씀.
// 스코어보드 점수는 화면에 띄운 목표가 아니면 클라이언트로 안 가서 따로 보내야 함.
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public class MapHelpSync {

    private static final String OBJECTIVE = "map";   // execute if score map map ... 의 뒤쪽 map (목표 이름)
    private static final String HOLDER = "map";      // 앞쪽 map (점수 주인 이름)

    private static final Map<UUID, Integer> SENT = new HashMap<>();   // 플레이어별 마지막으로 보낸 값

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) {
            return;
        }
        int map = readMap(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Integer last = SENT.put(player.getUUID(), map);
            if (last == null || last != map) {
                ModMessages.sendToPlayer(new MapS2CPacket(map), player);
            }
        }
    }

    // 목표나 점수가 없으면 0 (맵 안 정해짐)
    private static int readMap(MinecraftServer server) {
        Scoreboard board = server.getScoreboard();
        Objective objective = board.getObjective(OBJECTIVE);
        if (objective == null || !board.hasPlayerScore(HOLDER, objective)) {
            return 0;
        }
        return board.getOrCreatePlayerScore(HOLDER, objective).getScore();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SENT.clear();
    }
}
