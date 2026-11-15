package com.example.examplemod.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 실패 알림 한 줄 ("스태미나가 부족합니다." 등) — 채팅 대신 화면 가운데(조준점 아래)에 잠깐 떴다 사라짐
public class NoticeS2CPacket {

    private final String text;

    public NoticeS2CPacket(String text) {
        this.text = text;
    }

    public NoticeS2CPacket(FriendlyByteBuf buf) {
        this.text = buf.readUtf(256);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeUtf(text, 256);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        com.example.examplemod.client.ClientNotice.show(text)
                )
        );
        context.setPacketHandled(true);
    }
}
