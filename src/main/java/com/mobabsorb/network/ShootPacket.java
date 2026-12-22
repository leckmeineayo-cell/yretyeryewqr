package com.mobabsorb.network;

import com.mobabsorb.ServerLogic;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.network.CustomPayloadEvent;

/** Клиент -> сервер: гаст или иссушитель стреляет туда, куда смотрит игрок. Данных не несёт. */
public final class ShootPacket {

    public ShootPacket() {
    }

    public static void encode(ShootPacket msg, FriendlyByteBuf buf) {
    }

    public static ShootPacket decode(FriendlyByteBuf buf) {
        return new ShootPacket();
    }

    public static void handle(ShootPacket msg, CustomPayloadEvent.Context ctx) {
        ServerPlayer sender = ctx.getSender();
        if (sender != null) {
            ServerLogic.onShoot(sender);
        }
    }
}
