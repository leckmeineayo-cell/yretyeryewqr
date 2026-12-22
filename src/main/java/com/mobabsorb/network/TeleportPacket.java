package com.mobabsorb.network;

import com.mobabsorb.ServerLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.network.CustomPayloadEvent;

/** Клиент -> сервер: эндермен хочет телепортироваться к этому блоку (с этой стороны). */
public final class TeleportPacket {
    public final BlockPos pos;
    public final Direction face;

    public TeleportPacket(BlockPos pos, Direction face) {
        this.pos = pos;
        this.face = face;
    }

    public static void encode(TeleportPacket msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.face);
    }

    public static TeleportPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        Direction face = buf.readEnum(Direction.class);
        return new TeleportPacket(pos, face);
    }

    public static void handle(TeleportPacket msg, CustomPayloadEvent.Context ctx) {
        ServerPlayer sender = ctx.getSender();
        if (sender != null) {
            ServerLogic.onTeleport(sender, msg.pos, msg.face);
        }
    }
}
