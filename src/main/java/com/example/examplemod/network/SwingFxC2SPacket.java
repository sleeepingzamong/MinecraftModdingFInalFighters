package com.example.examplemod.network;

import com.example.examplemod.combat.SwordsmanEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 검사 궁 강화 중 칼을 휘둘렀다고 서버에 알림 (클라 → 서버, 2026-11-15)
// 본인 화면엔 이미 직접 그렸고, 서버가 확인 후 주변 사람에게 푸른 초승달 검기를 퍼뜨림. seed = 검기 모양(기울기) 씨앗
public class SwingFxC2SPacket {

    private final int seed;

    public SwingFxC2SPacket(int seed) {
        this.seed = seed;
    }

    public SwingFxC2SPacket(FriendlyByteBuf buf) {
        this.seed = buf.readInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(seed);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            if (context.getSender() != null) {
                SwordsmanEvents.onClientSwing(context.getSender(), seed);
            }
        });
        context.setPacketHandled(true);
    }
}
