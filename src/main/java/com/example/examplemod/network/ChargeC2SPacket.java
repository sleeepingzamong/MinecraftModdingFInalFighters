package com.example.examplemod.network;

import com.example.examplemod.combat.MonkeyChargeSync;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

// 손오공 Z/X 차징 시작·끝 알림 (클라 → 서버). 서버가 확인 후 주변 사람들에게 퍼뜨려
// 상대 화면에도 차징 자세·기 모으는 빛이 보이게 함. skill = 0(끝) / 1(Z) / 2(X)
public class ChargeC2SPacket {

    private final byte skill;

    public ChargeC2SPacket(int skill) {
        this.skill = (byte) skill;
    }

    public ChargeC2SPacket(FriendlyByteBuf buf) {
        this.skill = buf.readByte();
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(skill);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            if (context.getSender() != null) {
                MonkeyChargeSync.onClientCharge(context.getSender(), skill);
            }
        });
        context.setPacketHandled(true);
    }
}
