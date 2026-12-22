package com.mobabsorb;

import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

import com.mobabsorb.network.Network;

@Mod(MobAbsorb.MODID)
public class MobAbsorb {
    public static final String MODID = "mobabsorb";

    /** Сколько тиков надо держать C на мобе (20 тиков = 1 секунда). */
    public static final int ABSORB_TICKS = 40;

    /** Обычная дальность поглощения (до ближайшей точки хитбокса моба), в блоках. */
    public static final double BASE_RANGE = 3.0D;

    /** Дальность притягивания, когда способность открыта, в блоках. */
    public static final double PULL_RANGE = 7.0D;

    /** До какого расстояния притягиваем моба, после этого он начинает поглощаться. */
    public static final double PULL_STOP = 2.5D;

    /** Сколько мобов надо поглотить, чтобы открылось притягивание. */
    public static final int PULL_UNLOCK = 5;
    /** Сколько тиков надо держать ПКМ скелетом, чтобы вылетела первая стрела (3 секунды). */
    public static final int BOW_CHARGE_TICKS = 60;

    /** Дальность телепорта эндермена, в блоках. */
    public static final double TELEPORT_RANGE = 100.0D;

    /** Перезарядка телепорта: 20 секунд. */
    public static final int TELEPORT_COOLDOWN_TICKS = 400;

    /** Ближе этого расстояния ПКМ по блоку работает как обычно (двери, сундуки), а не телепортирует. */
    public static final double TELEPORT_MIN_DISTANCE = 5.0D;

    /** Перезарядка стрельбы гаста: 10 секунд. */
    public static final int GHAST_COOLDOWN_TICKS = 200;

    /** Перезарядка стрельбы иссушителя: 2 секунды. */
    public static final int WITHER_COOLDOWN_TICKS = 40;

    /** Урон удара железного голема (в полсердцах: 5 = 2,5 сердца). */
    public static final float GOLEM_DAMAGE = 5.0F;

    /** Насколько сильно голем подбрасывает цель вверх (0.4 как у настоящего голема, 0.8 заметно выше). */
    public static final double GOLEM_LAUNCH = 0.8D;

    /** Нужный уровень прав: 2 = "читы включены" (оператор). */
    public static final int PERMISSION_LEVEL = 2;

    public MobAbsorb() {
        // Всё регистрируется через @Mod.EventBusSubscriber в остальных классах.
    }

    @Mod.EventBusSubscriber(modid = MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {
        }

        @SubscribeEvent
        public static void onCommonSetup(FMLCommonSetupEvent event) {
            event.enqueueWork(Network::register);
        }
    }
}
