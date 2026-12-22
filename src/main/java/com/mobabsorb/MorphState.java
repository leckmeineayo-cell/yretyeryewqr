package com.mobabsorb;

import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Общее состояние "кто в кого превращён". Используется и клиентом, и сервером.
 */
@Mod.EventBusSubscriber(modid = MobAbsorb.MODID)
public final class MorphState {

    /** UUID игрока -> id типа моба, например "minecraft:zombie". */
    public static final Map<UUID, String> MORPHS = new ConcurrentHashMap<>();

    private MorphState() {
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MORPHS.clear();
    }
}
