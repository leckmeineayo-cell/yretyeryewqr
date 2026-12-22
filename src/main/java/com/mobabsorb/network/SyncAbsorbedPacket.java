package com.mobabsorb.network;

import com.mobabsorb.client.ClientPacketHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.event.network.CustomPayloadEvent;

import java.util.ArrayList;
import java.util.List;

/** Сервер -> клиент: список поглощённых видов мобов и сколько мобов поглощено всего. */
public final class SyncAbsorbedPacket {
    public final List<String> ids;
    public final int total;

    public SyncAbsorbedPacket(List<String> ids, int total) {
        this.ids = ids;
        this.total = total;
    }

    public static void encode(SyncAbsorbedPacket msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.ids.size());
        for (String id : msg.ids) {
            buf.writeUtf(id, 256);
        }
        buf.writeVarInt(msg.total);
    }

    public static SyncAbsorbedPacket decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<String> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(buf.readUtf(256));
        }
        int total = buf.readVarInt();
        return new SyncAbsorbedPacket(list, total);
    }

    public static void handle(SyncAbsorbedPacket msg, CustomPayloadEvent.Context ctx) {
        ClientPacketHandler.onAbsorbed(msg.ids, msg.total);
    }
}
