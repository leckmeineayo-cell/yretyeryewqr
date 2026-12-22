package com.mobabsorb.network;

import com.mobabsorb.ServerLogic;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.network.CustomPayloadEvent;

/** Клиент -> сервер: игрок в облике скелета держит правую кнопку мыши (лук натянут). Шлётся каждый тик. */
public final class BowPacket {

    public BowPacket() {
    }

    public static void encode(BowPacket msg, FriendlyByteBuf buf) {
    }

    public static BowPacket decode(FriendlyByteBuf buf) {
        return new BowPacket();
    }

    public static void handle(BowPacket msg, CustomPayloadEvent.Context ctx) {
        ServerPlayer sender = ctx.getSender();
        if (sender != null) {
            ServerLogic.onBowHold(sender);
        }
    }
}
