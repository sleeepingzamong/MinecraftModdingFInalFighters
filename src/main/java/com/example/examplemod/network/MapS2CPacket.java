package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 서버 → 클라: 지금 맵 번호 (스코어보드 score map map 값, 맵 도움말 표시용)
public class MapS2CPacket {

    private final int map;

    public MapS2CPacket(int map) {
        this.map = map;
    }

    public MapS2CPacket(FriendlyByteBuf buf) {
        this.map = buf.readInt();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(map);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.example.examplemod.client.ClientMapData.set(map)
                )
        );
        context.setPacketHandled(true);
    }
}
