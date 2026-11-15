package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 가드 켬 / 끔 / 막아냄 알림 (그 플레이어를 보는 모든 클라 + 본인)
// 클라는 이걸로 그 플레이어 몸 앞에 방패 문양을 띄우고, 무기로 앞을 막는 자세를 재생한다 (막아내면 문양이 번쩍).
public class GuardStateS2CPacket {

    public static final byte OFF = 0, ON = 1, BLOCKED = 2;

    private final int playerId;
    private final byte state;

    public GuardStateS2CPacket(int playerId, byte state) {
        this.playerId = playerId;
        this.state = state;
    }

    public GuardStateS2CPacket(FriendlyByteBuf buf) {
        this.playerId = buf.readInt();
        this.state = buf.readByte();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(playerId);
        buf.writeByte(state);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.example.examplemod.client.ClientGuardStates.apply(playerId, state)
                )
        );
        context.setPacketHandled(true);
    }
}
