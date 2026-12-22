package com.mobabsorb.client;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Кукла железного голема: проигрывает анимацию удара, когда игрок машет рукой. */
final class MorphGolem extends IronGolem {

    private int swing;

    MorphGolem(Level level) {
        super(EntityType.IRON_GOLEM, level);
    }

    @Override
    public int getAttackAnimationTick() {
        return swing;
    }

    /** Раз в тик. */
    void tickSwing(Player p) {
        if (swing > 0) {
            swing--;
        }
        if (p.swinging && p.swingTime == 0) {
            swing = 10;
        }
    }
}
