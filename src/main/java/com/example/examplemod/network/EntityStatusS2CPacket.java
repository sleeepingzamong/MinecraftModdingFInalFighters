package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 엔티티 상태 알림 (StatusSync가 바뀔 때만 보냄) — 그 엔티티를 보는 모든 클라 + 본인
// mask: StatusSync.TRACKED 순서의 비트 (스턴·해킹·버프들), amps: 켜진 비트 순서대로 단계(0부터), rage: 광전사 분노
// 클라는 이걸로 머리 위 버프 아이콘, 스턴 전기, 해킹 글리치를 그림
public class EntityStatusS2CPacket {

    private final int entityId;
    private final int mask;
    private final byte[] amps;
    private final byte rage;

    public EntityStatusS2CPacket(int entityId, int mask, byte[] amps, int rage) {
        this.entityId = entityId;
        this.mask = mask;
        this.amps = amps;
        this.rage = (byte) rage;
    }

    public EntityStatusS2CPacket(FriendlyByteBuf buf) {
        this.entityId = buf.readInt();
        this.mask = buf.readVarInt();
        this.amps = buf.readByteArray(32);
        this.rage = buf.readByte();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeVarInt(mask);
        buf.writeByteArray(amps);
        buf.writeByte(rage);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.example.examplemod.client.ClientEntityStatus.apply(entityId, mask, amps, rage)
                )
        );
        context.setPacketHandled(true);
    }
}
