package com.mobabsorb;

import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Общие правила: какие облики что умеют. Используется и клиентом, и сервером. */
public final class Morphs {

    private Morphs() {
    }

    /** Любой паук (обычный, пещерный и паук из другого мода, если в названии есть "spider"). */
    public static boolean isSpider(String typeId) {
        return typeId != null && typeId.contains("spider");
    }

    public static boolean isCreeper(String typeId) {
        return "minecraft:creeper".equals(typeId);
    }

    public static boolean isGhast(String typeId) {
        return "minecraft:ghast".equals(typeId);
    }

    public static boolean isWither(String typeId) {
        return "minecraft:wither".equals(typeId);
    }

    public static boolean isIronGolem(String typeId) {
        return "minecraft:iron_golem".equals(typeId);
    }

    public static boolean isEnderman(String typeId) {
        return "minecraft:enderman".equals(typeId);
    }

    /** Зомби всех видов: голод им восполняют удары по игрокам, жителям и свиньям. */
    public static boolean isZombieKind(String typeId) {
        if (typeId == null) {
            return false;
        }
        switch (typeId) {
            case "minecraft:zombie":
            case "minecraft:zombie_villager":
            case "minecraft:husk":
            case "minecraft:drowned":
                return true;
            default:
                return false;
        }
    }

    /** Скелет и зимогор (stray) умеют стрелять из лука. */
    public static boolean isBowMob(String typeId) {
        return "minecraft:skeleton".equals(typeId) || "minecraft:stray".equals(typeId);
    }

    /** Для стрельбы скелетом в руке должен быть лук или ничего (стрелы при этом не нужны). */
    public static boolean bowHand(ItemStack stack) {
        return stack.isEmpty() || stack.is(Items.BOW);
    }

    /** Мобы, которые днём горят на солнце, если на голове ничего нет (как в обычной игре). */
    public static boolean burnsInSun(String typeId) {
        if (typeId == null) {
            return false;
        }
        switch (typeId) {
            case "minecraft:zombie":
            case "minecraft:zombie_villager":
            case "minecraft:drowned":
            case "minecraft:skeleton":
            case "minecraft:stray":
                return true;
            default:
                return false;
        }
    }

    /** Расстояние от глаз до ближайшей точки хитбокса (для больших мобов честнее, чем до центра). */
    public static double distanceToBox(Vec3 eye, AABB box) {
        double x = Mth.clamp(eye.x, box.minX, box.maxX);
        double y = Mth.clamp(eye.y, box.minY, box.maxY);
        double z = Mth.clamp(eye.z, box.minZ, box.maxZ);
        return eye.distanceTo(new Vec3(x, y, z));
    }
}
