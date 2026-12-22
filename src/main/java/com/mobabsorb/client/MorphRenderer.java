package com.mobabsorb.client;

import com.mobabsorb.MorphState;
import com.mobabsorb.Morphs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.event.RenderPlayerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Рисует превращённого игрока как моба: для каждого такого игрока держим
 * "куклу" (обычный объект моба, который не живёт в мире) и подгоняем её
 * позу, повороты и анимацию ног под игрока.
 */
final class MorphRenderer {

    private static final class Dummy {
        String id;
        Level level;
        LivingEntity entity; // null, если такого моба создать не удалось
    }

    private static final Map<UUID, Dummy> DUMMIES = new HashMap<>();

    private MorphRenderer() {
    }

    static void clear() {
        DUMMIES.clear();
    }

    static void forget(UUID uuid) {
        DUMMIES.remove(uuid);
    }

    private static LivingEntity dummyFor(Player player, String id, Level level) {
        Dummy d = DUMMIES.get(player.getUUID());
        if (d != null && d.id.equals(id) && d.level == level) {
            return d.entity;
        }
        d = new Dummy();
        d.id = id;
        d.level = level;
        if (Morphs.isWither(id)) {
            d.entity = new MorphWither(level);
        } else if (Morphs.isIronGolem(id)) {
            d.entity = new MorphGolem(level);
        } else {
            Optional<EntityType<?>> type = EntityType.byString(id);
            if (type.isPresent()) {
                Entity created = type.get().create(level);
                if (created instanceof LivingEntity living) {
                    d.entity = living;
                }
            }
        }
        DUMMIES.put(player.getUUID(), d);
        return d.entity;
    }

    /** Раз в тик: двигаем ноги куклы, когда игрок идёт. */
    static void tick(Minecraft mc) {
        if (mc.level == null) {
            return;
        }
        for (Player player : mc.level.players()) {
            String id = MorphState.MORPHS.get(player.getUUID());
            if (id == null) {
                continue;
            }
            LivingEntity dummy = dummyFor(player, id, mc.level);
            if (dummy == null) {
                continue;
            }
            double dx = player.getX() - player.xo;
            double dy = player.getY() - player.yo;
            double dz = player.getZ() - player.zo;
            double dist = player.getAbilities().flying
                    ? Math.sqrt(dx * dx + dy * dy + dz * dz)
                    : Math.sqrt(dx * dx + dz * dz);
            dummy.walkAnimation.update(Math.min((float) dist * 4.0F, 1.0F), 0.4F);

            if (dummy instanceof MorphWither w) {
                w.pickTargets(player);
            } else if (dummy instanceof MorphGolem g) {
                g.tickSwing(player);
            }
        }
    }

    static void render(RenderPlayerEvent.Pre event) {
        Player player = event.getEntity();
        String id = MorphState.MORPHS.get(player.getUUID());
        if (id == null || player.isInvisible() || player.isSpectator()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LivingEntity dummy = dummyFor(player, id, player.level());
        if (dummy == null) {
            return;
        }

        sync(player, dummy, mc);
        event.setCanceled(true);

        EntityRenderer<?> raw = mc.getEntityRenderDispatcher().getRenderer(dummy);
        @SuppressWarnings("unchecked")
        EntityRenderer<Entity> renderer = (EntityRenderer<Entity>) raw;

        float partial = event.getPartialTick();
        float yaw = Mth.lerp(partial, player.yRotO, player.getYRot());
        renderer.render(dummy, yaw, partial, event.getPoseStack(), event.getMultiBufferSource(),
                event.getPackedLight());

        // У крипера и эндермена нет слоя брони: шапку рисуем отдельно
        if (Morphs.isCreeper(id)) {
            renderHat(player, mc, event, partial, -0.375F);
        } else if (Morphs.isEnderman(id)) {
            renderHat(player, mc, event, partial, 0.875F);
        }
    }

    /** Невидимый зомби с одной шапкой: его голова совпадает с головой крипера или эндермена. */
    private static Zombie hatDummy;
    private static Level hatLevel;

    private static void renderHat(Player player, Minecraft mc, RenderPlayerEvent.Pre event, float partial,
                                  float yOffset) {
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        if (head.isEmpty()) {
            return;
        }
        if (hatDummy == null || hatLevel != player.level()) {
            Entity created = EntityType.ZOMBIE.create(player.level());
            if (!(created instanceof Zombie z)) {
                return;
            }
            hatDummy = z;
            hatLevel = player.level();
            hatDummy.setInvisible(true);
        }

        sync(player, hatDummy, mc);
        hatDummy.setCustomNameVisible(false);
        if (!ItemStack.matches(hatDummy.getItemBySlot(EquipmentSlot.HEAD), head)) {
            hatDummy.setItemSlot(EquipmentSlot.HEAD, head.copy());
        }

        EntityRenderer<?> raw = mc.getEntityRenderDispatcher().getRenderer(hatDummy);
        @SuppressWarnings("unchecked")
        EntityRenderer<Entity> renderer = (EntityRenderer<Entity>) raw;

        float yaw = Mth.lerp(partial, player.yRotO, player.getYRot());
        event.getPoseStack().pushPose();
        event.getPoseStack().translate(0.0D, yOffset, 0.0D);
        renderer.render(hatDummy, yaw, partial, event.getPoseStack(), event.getMultiBufferSource(),
                event.getPackedLight());
        event.getPoseStack().popPose();
    }

    /** Броня, предметы в руках, блок в руках эндермена, поза лука у скелета. */
    private static void syncEquipment(Player p, LivingEntity d, Minecraft mc) {
        if (d == hatDummy) {
            return; // у зомби-шапки только шапка, её ставит renderHat
        }
        String id = MorphState.MORPHS.get(p.getUUID());
        boolean enderman = Morphs.isEnderman(id);
        boolean bowMob = Morphs.isBowMob(id);

        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack want = p.getItemBySlot(slot);
            if (slot == EquipmentSlot.MAINHAND) {
                if (enderman) {
                    want = ItemStack.EMPTY;
                } else if (bowMob && want.isEmpty()) {
                    want = new ItemStack(Items.BOW);
                }
            } else if (slot == EquipmentSlot.OFFHAND && enderman) {
                want = ItemStack.EMPTY;
            }
            if (!ItemStack.matches(d.getItemBySlot(slot), want)) {
                d.setItemSlot(slot, want.copy());
            }
        }

        // Эндермен "несёт" блок, который игрок держит в руке (руки поднимаются, как у обычного эндермена)
        if (d instanceof EnderMan em) {
            BlockState carried = null;
            if (p.getMainHandItem().getItem() instanceof BlockItem bi) {
                carried = bi.getBlock().defaultBlockState();
            }
            if (em.getCarriedBlock() != carried) {
                em.setCarriedBlock(carried);
            }
        }

        // Скелет: лук натянут, пока игрок держит ПКМ (видно только у себя)
        if (d instanceof Mob m) {
            m.setAggressive(bowMob && p == mc.player && ClientHandler.bowDrawing);
        }
    }

    private static void sync(Player p, LivingEntity d, Minecraft mc) {
        d.setPos(p.getX(), p.getY(), p.getZ());
        d.xo = p.xo;
        d.yo = p.yo;
        d.zo = p.zo;

        d.setYRot(p.getYRot());
        d.yRotO = p.yRotO;
        d.setXRot(p.getXRot());
        d.xRotO = p.xRotO;
        d.yBodyRot = p.yBodyRot;
        d.yBodyRotO = p.yBodyRotO;
        d.yHeadRot = p.yHeadRot;
        d.yHeadRotO = p.yHeadRotO;

        d.tickCount = p.tickCount;
        d.hurtTime = p.hurtTime;
        d.deathTime = p.deathTime;

        d.attackAnim = p.attackAnim;
        d.oAttackAnim = p.oAttackAnim;
        d.swinging = p.swinging;
        d.swingTime = p.swingTime;
        d.swingingArm = p.swingingArm;

        d.setOnGround(p.onGround());
        d.setDeltaMovement(p.getDeltaMovement());

        syncEquipment(p, d, mc);
        if (d instanceof MorphWither w) {
            w.updateHeads(p);
        }

        // Над чужими игроками показываем ник, над собой нет
        d.setCustomName(p.getDisplayName());
        d.setCustomNameVisible(p != mc.player);
    }
}
