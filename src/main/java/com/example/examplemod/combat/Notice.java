package com.example.examplemod.combat;

import com.example.examplemod.network.ModMessages;
import com.example.examplemod.network.NoticeS2CPacket;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// 실패 알림 보내기 (예전엔 채팅으로 보내서 도배됐음 → 화면 가운데 짧은 문구, 클라 ClientNotice가 그림).
// 같은 문구를 0.5초 안에 또 보내면 생략 (연타해도 패킷이 쌓이지 않게 — 클라는 남아 있는 문구를 흔들어 보여 줌)
public final class Notice {

    private static final int SAME_TEXT_GAP = 10;   // 틱
    private static final Map<UUID, Long> LAST_TICK = new HashMap<>();
    private static final Map<UUID, String> LAST_TEXT = new HashMap<>();

    private Notice() {
    }

    public static void fail(ServerPlayer player, String text) {
        long now = player.level().getGameTime();
        UUID id = player.getUUID();
        Long last = LAST_TICK.get(id);
        if (last != null && now - last < SAME_TEXT_GAP && text.equals(LAST_TEXT.get(id))) {
            return;
        }
        LAST_TICK.put(id, now);
        LAST_TEXT.put(id, text);
        ModMessages.sendToPlayer(new NoticeS2CPacket(text), player);
        // 실패 "뚝뚝" — 본인에게만, 작게 (같은 문구 연타는 위에서 걸러져 소리도 안 겹침)
        player.playNotifySound(com.example.examplemod.registry.ModSounds.SKILL_FAIL.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.5F, 1.0F);
    }
}
