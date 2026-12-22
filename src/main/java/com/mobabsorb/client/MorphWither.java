package com.mobabsorb.client;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/**
 * Кукла иссушителя для отрисовки. Боковые головы смотрят на двух ближайших существ в радиусе 30 блоков,
 * а если таких нет, то туда же, куда смотрит игрок.
 */
final class MorphWither extends WitherBoss {

    private static final double RADIUS = 30.0D;

    private final float[] yaw = new float[2];
    private final float[] pitch = new float[2];
    private final Entity[] targets = new Entity[2];
    private long lastNanos = System.nanoTime();

    MorphWither(Level level) {
        super(EntityType.WITHER, level);
    }

    @Override
    public float getHeadYRot(int head) {
        return head >= 0 && head < 2 ? yaw[head] : 0.0F;
    }

    @Override
    public float getHeadXRot(int head) {
        return head >= 0 && head < 2 ? pitch[head] : 0.0F;
    }

    /** Раз в тик: выбираем двух ближайших существ. */
    void pickTargets(Player p) {
        List<LivingEntity> list = p.level().getEntitiesOfClass(LivingEntity.class,
                p.getBoundingBox().inflate(RADIUS),
                e -> e != p && e.isAlive() && !e.isSpectator() && !(e instanceof ArmorStand)
                        && e.distanceToSqr(p) <= RADIUS * RADIUS);
        list.sort(Comparator.comparingDouble(e -> e.distanceToSqr(p)));
        targets[0] = list.size() > 0 ? list.get(0) : null;
        targets[1] = list.size() > 1 ? list.get(1) : null;
    }

    /** Каждый кадр: плавно поворачиваем головы. */
    void updateHeads(Player p) {
        long now = System.nanoTime();
        float dt = Math.min((now - lastNanos) / 1.0E9F, 0.1F);
        lastNanos = now;
        float yawStep = 300.0F * dt;
        float pitchStep = 600.0F * dt;

        for (int i = 0; i < 2; i++) {
            float targetYaw;
            float targetPitch;
            Entity t = targets[i];
            if (t != null && t.isAlive()) {
                float a = (p.yBodyRot + 180.0F * i) * ((float) Math.PI / 180.0F);
                Vec3 head = new Vec3(p.getX() + Mth.cos(a) * 1.3D, p.getY() + 2.2D, p.getZ() + Mth.sin(a) * 1.3D);
                Vec3 to = t.getEyePosition().subtract(head);
                double horizontal = Math.sqrt(to.x * to.x + to.z * to.z);
                targetYaw = (float) (Mth.atan2(to.z, to.x) * 180.0D / Math.PI) - 90.0F;
                targetPitch = (float) (-(Mth.atan2(to.y, horizontal) * 180.0D / Math.PI));
            } else {
                targetYaw = p.getYHeadRot();
                targetPitch = p.getXRot();
            }
            yaw[i] += Mth.clamp(Mth.wrapDegrees(targetYaw - yaw[i]), -yawStep, yawStep);
            pitch[i] += Mth.clamp(targetPitch - pitch[i], -pitchStep, pitchStep);
        }
    }
}
