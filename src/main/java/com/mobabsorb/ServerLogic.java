package com.mobabsorb;

import com.mobabsorb.network.Network;
import com.mobabsorb.network.SyncAbsorbedPacket;
import com.mobabsorb.network.SyncMorphPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.LargeFireball;
import net.minecraft.world.entity.projectile.WitherSkull;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Серверная часть: поглощение мобов, список поглощённых, превращение.
 * Всё работает только у игроков с правами оператора (то есть когда включены читы).
 */
@Mod.EventBusSubscriber(modid = MobAbsorb.MODID)
public final class ServerLogic {

    private static final String KEY = "mobabsorb";
    private static final String K_ABSORBED = "absorbed";
    private static final String K_MORPH = "morph";
    private static final String K_FLY = "fly";
    private static final String K_WATER = "water";
    private static final String K_FIRE = "fire";

    private static final Attribute[] ATTRS = {
            Attributes.MAX_HEALTH,
            Attributes.MOVEMENT_SPEED,
            Attributes.ATTACK_DAMAGE,
            Attributes.ARMOR,
            Attributes.ARMOR_TOUGHNESS,
            Attributes.KNOCKBACK_RESISTANCE
    };

    private static final class Progress {
        int targetId;
        int ticks;
        long lastTick;
        boolean frozen;
    }

    private static final Map<UUID, Progress> PROGRESS = new HashMap<>();

    private ServerLogic() {
    }

    // ------------------------------------------------------------ права

    public static boolean cheats(ServerPlayer player) {
        return player.hasPermissions(MobAbsorb.PERMISSION_LEVEL);
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    // ------------------------------------------------------- поглощение

    public static boolean canAbsorb(Mob mob) {
        return mob.isAlive() && mob.getType() != EntityType.ENDER_DRAGON;
    }

    private static void cancel(ServerPlayer player) {
        Progress p = PROGRESS.remove(player.getUUID());
        if (p == null || !p.frozen) {
            return;
        }
        Entity e = ((ServerLevel) player.level()).getEntity(p.targetId);
        if (e instanceof Mob mob) {
            mob.setNoAi(false);
        }
    }

    public static void onAbsorbHold(ServerPlayer player, int entityId) {
        if (!cheats(player)) {
            cancel(player);
            say(player, "Читы выключены: поглощение недоступно");
            return;
        }

        ServerLevel level = (ServerLevel) player.level();
        Entity target = level.getEntity(entityId);
        if (!(target instanceof Mob mob) || !canAbsorb(mob)) {
            cancel(player);
            return;
        }

        boolean unlocked = pullUnlocked(player);
        Vec3 eye = player.getEyePosition();
        double dist = Morphs.distanceToBox(eye, mob.getBoundingBox());
        double maxDist = unlocked ? MobAbsorb.PULL_RANGE + 1.0D : MobAbsorb.BASE_RANGE + 0.7D;
        if (dist > maxDist) {
            cancel(player);
            return;
        }

        long now = level.getGameTime();
        Progress p = PROGRESS.get(player.getUUID());
        if (p == null || p.targetId != entityId || now - p.lastTick > 3) {
            cancel(player);
            p = new Progress();
            p.targetId = entityId;
            PROGRESS.put(player.getUUID(), p);
        }
        p.lastTick = now;

        if (!mob.isNoAi()) {
            mob.setNoAi(true);
            p.frozen = true;
        }

        // Способность открыта и моб далеко: тянем его к игроку, поглощение начнётся, когда он будет рядом
        if (unlocked && dist > MobAbsorb.PULL_STOP) {
            pull(level, mob, eye, dist);
            beam(level, mob.getBoundingBox().getCenter(), eye.subtract(0.0D, 0.5D, 0.0D));
            return;
        }
        // Притянулся: останавливаем и сразу начинаем поглощение
        if (unlocked) {
            mob.setDeltaMovement(0.0D, Math.min(mob.getDeltaMovement().y, 0.0D), 0.0D);
        }
        p.ticks++;

        double w = mob.getBbWidth();
        double h = mob.getBbHeight();
        double cx = mob.getX();
        double cy = mob.getY() + h * 0.5D;
        double cz = mob.getZ();

        // Моб постепенно "рассыпается" на кусочки
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, Blocks.BONE_BLOCK.defaultBlockState()),
                cx, cy, cz, 3 + p.ticks / 4, w * 0.4D, h * 0.4D, w * 0.4D, 0.05D);
        if (p.ticks % 5 == 0) {
            level.sendParticles(ParticleTypes.SOUL, cx, cy, cz, 2, w * 0.3D, h * 0.3D, w * 0.3D, 0.02D);
        }

        if (p.ticks >= MobAbsorb.ABSORB_TICKS) {
            PROGRESS.remove(player.getUUID());
            finishAbsorb(player, level, mob);
        }
    }

    private static void pull(ServerLevel level, Mob mob, Vec3 eye, double dist) {
        Vec3 center = mob.getBoundingBox().getCenter();
        Vec3 dir = eye.subtract(center).normalize();
        double speed = Mth.clamp((dist - MobAbsorb.PULL_STOP) * 0.5D, 0.3D, 0.8D);
        mob.setDeltaMovement(dir.scale(speed));
        mob.hasImpulse = true;
        mob.fallDistance = 0.0F;
        level.sendParticles(ParticleTypes.PORTAL, center.x, center.y, center.z, 6,
                mob.getBbWidth() * 0.3D, mob.getBbHeight() * 0.3D, mob.getBbWidth() * 0.3D, 0.2D);
    }

    /** Светящаяся линия от моба к игроку: так видно, что моб притягивается. */
    private static void beam(ServerLevel level, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        double len = delta.length();
        if (len < 0.5D) {
            return;
        }
        int steps = Math.max(2, (int) (len / 0.3D));
        for (int i = 0; i <= steps; i++) {
            Vec3 p = from.add(delta.scale(i / (double) steps));
            level.sendParticles(ParticleTypes.WITCH, p.x, p.y, p.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            if (i % 4 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }

    private static void finishAbsorb(ServerPlayer player, ServerLevel level, Mob mob) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
        Component name = mob.getType().getDescription();

        double w = mob.getBbWidth();
        double h = mob.getBbHeight();
        level.sendParticles(ParticleTypes.POOF, mob.getX(), mob.getY() + h * 0.5D, mob.getZ(),
                40, w * 0.5D, h * 0.5D, w * 0.5D, 0.1D);
        level.sendParticles(ParticleTypes.SOUL, mob.getX(), mob.getY() + h * 0.5D, mob.getZ(),
                20, w * 0.5D, h * 0.5D, w * 0.5D, 0.08D);
        level.playSound(null, mob.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8F, 0.6F);

        mob.discard();

        List<String> list = getAbsorbed(player);
        int before = list.size();
        boolean isNew = !list.contains(id);
        if (isNew) {
            list.add(id);
            saveAbsorbed(player, list);
        }
        int total = list.size();

        Network.sendToPlayer(new SyncAbsorbedPacket(list, total), player);
        player.displayClientMessage(
                Component.literal(isNew ? "Поглощён: " : "Уже в списке: ").append(name), true);

        if (before < MobAbsorb.PULL_UNLOCK && total >= MobAbsorb.PULL_UNLOCK) {
            player.sendSystemMessage(Component.literal(
                    "Ты поглотил 5 разных мобов, открыта способность: притягивание! Зажми C на мобе "
                            + "в пределах 7 блоков, и он притянется к тебе и будет поглощён."));
        }
    }

    // ---------------------------------------------------- список в NBT

    public static List<String> getAbsorbed(Player player) {
        ListTag tags = player.getPersistentData().getCompound(KEY).getList(K_ABSORBED, Tag.TAG_STRING);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < tags.size(); i++) {
            out.add(tags.getString(i));
        }
        return out;
    }

    /** Сколько РАЗНЫХ видов мобов поглощено (повторы не считаются). */
    public static int getTotal(Player player) {
        return getAbsorbed(player).size();
    }

    public static boolean pullUnlocked(Player player) {
        return getTotal(player) >= MobAbsorb.PULL_UNLOCK;
    }

    private static void saveAbsorbed(Player player, List<String> list) {
        CompoundTag data = player.getPersistentData();
        CompoundTag root = data.getCompound(KEY);
        ListTag tags = new ListTag();
        for (String s : list) {
            tags.add(StringTag.valueOf(s));
        }
        root.put(K_ABSORBED, tags);
        data.put(KEY, root);
    }

    // ------------------------------------------------------ превращение

    public static void onMorphRequest(ServerPlayer player, String id) {
        if (!cheats(player)) {
            say(player, "Читы выключены: превращение недоступно");
            return;
        }
        if (!id.isEmpty() && !getAbsorbed(player).contains(id)) {
            return;
        }
        setMorph(player, id, true);
    }

    /** id пустой = вернуться в человека. */
    public static void setMorph(ServerPlayer player, String id, boolean adjustHealth) {
        CompoundTag data = player.getPersistentData();
        CompoundTag root = data.getCompound(KEY);

        float oldMax = player.getMaxHealth();
        float ratio = oldMax > 0.0F ? player.getHealth() / oldMax : 1.0F;

        clearEffects(player, root);

        if (id.isEmpty()) {
            root.remove(K_MORPH);
            MorphState.MORPHS.remove(player.getUUID());
        } else {
            root.putString(K_MORPH, id);
            MorphState.MORPHS.put(player.getUUID(), id);
            applyEffects(player, id, root);
        }
        data.put(KEY, root);

        player.refreshDimensions();
        if (player.isAlive()) {
            if (adjustHealth) {
                player.setHealth(Math.max(1.0F, player.getMaxHealth() * ratio));
            } else {
                player.setHealth(player.getMaxHealth());
            }
        }

        Network.sendToAll(new SyncMorphPacket(player.getUUID(), id));

        ServerLevel level = (ServerLevel) player.level();
        level.sendParticles(ParticleTypes.POOF, player.getX(), player.getY() + player.getBbHeight() * 0.5D,
                player.getZ(), 30, 0.4D, player.getBbHeight() * 0.4D, 0.4D, 0.08D);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.6F, 1.4F);
    }

    private static UUID modUuid(Attribute attribute) {
        return UUID.nameUUIDFromBytes(("mobabsorb:" + attribute.getDescriptionId()).getBytes(StandardCharsets.UTF_8));
    }

    private static void clearEffects(ServerPlayer player, CompoundTag root) {
        for (Attribute attribute : ATTRS) {
            AttributeInstance mine = player.getAttribute(attribute);
            if (mine != null) {
                mine.removeModifier(modUuid(attribute));
            }
        }
        if (root.getBoolean(K_FLY)) {
            if (!player.isCreative() && !player.isSpectator()) {
                player.getAbilities().mayfly = false;
                player.getAbilities().flying = false;
                player.onUpdateAbilities();
            }
            root.remove(K_FLY);
        }
        if (root.getBoolean(K_WATER)) {
            player.removeEffect(MobEffects.WATER_BREATHING);
            root.remove(K_WATER);
        }
        if (root.getBoolean(K_FIRE)) {
            player.removeEffect(MobEffects.FIRE_RESISTANCE);
            root.remove(K_FIRE);
        }
    }

    private static void applyEffects(ServerPlayer player, String id, CompoundTag root) {
        Optional<EntityType<?>> type = EntityType.byString(id);
        if (type.isEmpty()) {
            return;
        }
        Entity created = type.get().create(player.level());
        if (!(created instanceof LivingEntity mob)) {
            if (created != null) {
                created.discard();
            }
            return;
        }

        for (Attribute attribute : ATTRS) {
            AttributeInstance mine = player.getAttribute(attribute);
            if (mine == null || !mob.getAttributes().hasAttribute(attribute)) {
                continue;
            }
            double mobValue = mob.getAttributeValue(attribute);
            double amount;
            AttributeModifier.Operation op = AttributeModifier.Operation.ADDITION;

            if (attribute == Attributes.MOVEMENT_SPEED) {
                // 0.25 у моба примерно равно обычной скорости игрока
                double factor = Mth.clamp(mobValue / 0.25D, 0.4D, 2.5D);
                amount = factor - 1.0D;
                op = AttributeModifier.Operation.MULTIPLY_TOTAL;
            } else if (attribute == Attributes.MAX_HEALTH) {
                amount = Math.max(1.0D, mobValue) - mine.getBaseValue();
            } else if (attribute == Attributes.ATTACK_DAMAGE) {
                amount = mobValue - mine.getBaseValue();
            } else {
                amount = mobValue;
            }

            mine.removeModifier(modUuid(attribute));
            mine.addTransientModifier(new AttributeModifier(modUuid(attribute), "mobabsorb", amount, op));
        }

        if (canFly(mob)) {
            player.getAbilities().mayfly = true;
            player.onUpdateAbilities();
            root.putBoolean(K_FLY, true);
        }
        if (isAquatic(mob)) {
            player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING,
                    MobEffectInstance.INFINITE_DURATION, 0, false, false, false));
            root.putBoolean(K_WATER, true);
        }
        if (mob.fireImmune()) {
            player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE,
                    MobEffectInstance.INFINITE_DURATION, 0, false, false, false));
            root.putBoolean(K_FIRE, true);
        }

        mob.discard();
    }

    private static boolean canFly(LivingEntity mob) {
        if (mob instanceof FlyingAnimal || mob instanceof FlyingMob || mob instanceof Bat
                || mob instanceof Allay || mob instanceof Vex || mob instanceof Blaze
                || mob instanceof WitherBoss) {
            return true;
        }
        return mob instanceof Mob m && m.getNavigation() instanceof FlyingPathNavigation;
    }

    private static boolean isAquatic(LivingEntity mob) {
        return mob instanceof WaterAnimal || mob instanceof Guardian || mob instanceof Axolotl;
    }

    // ------------------------------------------------------- синхронизация

    private static void syncAll(ServerPlayer player) {
        Network.sendToPlayer(new SyncAbsorbedPacket(getAbsorbed(player), getTotal(player)), player);
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            String id = MorphState.MORPHS.get(other.getUUID());
            if (id != null) {
                Network.sendToPlayer(new SyncMorphPacket(other.getUUID(), id), player);
            }
        }
    }

    // ------------------------------------------------------------- события

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String morph = player.getPersistentData().getCompound(KEY).getString(K_MORPH);
        if (!morph.isEmpty()) {
            setMorph(player, morph, false);
        }
        syncAll(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        cancel(player);
        TELEPORT_READY.remove(player.getUUID());
        SHOOT_READY.remove(player.getUUID());
        BOW.remove(player.getUUID());
        MorphState.MORPHS.remove(player.getUUID());
        Network.sendToAll(new SyncMorphPacket(player.getUUID(), ""));
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag old = event.getOriginal().getPersistentData().getCompound(KEY);
        event.getEntity().getPersistentData().put(KEY, old.copy());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String morph = player.getPersistentData().getCompound(KEY).getString(K_MORPH);
        if (!morph.isEmpty()) {
            setMorph(player, morph, false);
        }
        syncAll(player);
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        player.refreshDimensions();
        syncAll(player);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }

        // Игрок отпустил C: моб оживает
        Progress p = PROGRESS.get(player.getUUID());
        if (p != null && player.level().getGameTime() - p.lastTick > 3) {
            cancel(player);
        }

        // Читы выключили: превращение снимается
        if (player.tickCount % 20 == 0 && MorphState.MORPHS.containsKey(player.getUUID()) && !cheats(player)) {
            setMorph(player, "", true);
            say(player, "Читы выключены: превращение снято");
        }

        String morph = MorphState.MORPHS.get(player.getUUID());
        if (morph == null) {
            return;
        }

        // Если режим игры сменили (креатив -> выживание), способность лететь сбрасывается: возвращаем её
        if (player.tickCount % 20 == 0 && !player.getAbilities().mayfly
                && player.getPersistentData().getCompound(KEY).getBoolean(K_FLY)) {
            player.getAbilities().mayfly = true;
            player.onUpdateAbilities();
        }

        // Паук на стене (Shift + идти в стену): падение не копится, пока лезешь
        if (Morphs.isSpider(morph) && player.isShiftKeyDown() && player.horizontalCollision) {
            player.fallDistance = 0.0F;
        }

        // Зомби и скелеты горят на солнце без шлема
        if (Morphs.burnsInSun(morph)) {
            sunBurn(player);
        }

        // Эндермен получает урон от воды и дождя, как в обычной игре
        if (Morphs.isEnderman(morph) && !player.isCreative() && !player.isSpectator()
                && player.isInWaterRainOrBubble()) {
            player.hurt(player.damageSources().drown(), 1.0F);
        }

        // Железные големы нападают на тебя, если ты монстр (кроме крипера и эндермена)
        if (player.tickCount % 10 == 0 && !player.isCreative() && !player.isSpectator() && golemsHunt(morph)) {
            for (IronGolem golem : player.level().getEntitiesOfClass(IronGolem.class,
                    player.getBoundingBox().inflate(16.0D), g -> g.isAlive() && g.getTarget() != player)) {
                golem.setTarget(player);
            }
        }
    }

    /** Монстры в обычной игре (категория "монстр"), кроме крипера и эндермена. */
    private static boolean golemsHunt(String morph) {
        if (Morphs.isCreeper(morph) || Morphs.isEnderman(morph)) {
            return false;
        }
        Optional<EntityType<?>> type = EntityType.byString(morph);
        return type.isPresent() && type.get().getCategory() == MobCategory.MONSTER;
    }

    // ------------------------------------------------------------ горение

    /** Повторяет обычную механику: днём под открытым небом, без шлема, не в воде и не под дождём. */
    private static void sunBurn(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator()) {
            return;
        }
        Level level = player.level();
        if (!level.isDay()) {
            return;
        }
        float light = player.getLightLevelDependentMagicValue();
        BlockPos eyePos = BlockPos.containing(player.getX(), player.getEyeY(), player.getZ());
        boolean wet = player.isInWaterRainOrBubble() || player.isInPowderSnow || player.wasInPowderSnow;
        if (light <= 0.5F || wet || !level.canSeeSky(eyePos)) {
            return;
        }
        if (player.getRandom().nextFloat() * 30.0F >= (light - 0.4F) * 2.0F) {
            return;
        }

        ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
        if (!helmet.isEmpty()) {
            // Шлем защищает, но от солнца изнашивается
            if (helmet.isDamageableItem()) {
                helmet.setDamageValue(helmet.getDamageValue() + player.getRandom().nextInt(2));
                if (helmet.getDamageValue() >= helmet.getMaxDamage()) {
                    player.broadcastBreakEvent(EquipmentSlot.HEAD);
                    player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                }
            }
            return;
        }

        if (!player.fireImmune() && player.getRemainingFireTicks() < 160) {
            player.setRemainingFireTicks(160);
        }
    }

    // ------------------------------------------------ эндермен: телепорт

    /** Игрок -> игровой тик, когда телепорт снова будет доступен. */
    private static final Map<UUID, Long> TELEPORT_READY = new HashMap<>();

    public static void onTeleport(ServerPlayer player, BlockPos pos, Direction face) {
        if (!cheats(player)) {
            say(player, "Читы выключены: телепорт недоступен");
            return;
        }
        if (!Morphs.isEnderman(MorphState.MORPHS.get(player.getUUID()))) {
            return;
        }
        // Телепорт работает только с пустыми руками
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) {
            return;
        }

        ServerLevel level = (ServerLevel) player.level();
        if (!level.isLoaded(pos) || level.getBlockState(pos).isAir()) {
            return;
        }
        if (player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > MobAbsorb.TELEPORT_RANGE + 2.0D) {
            return;
        }

        long now = level.getGameTime();
        Long ready = TELEPORT_READY.get(player.getUUID());
        if (ready != null && now < ready) {
            long seconds = (ready - now + 19L) / 20L;
            say(player, "Телепорт перезаряжается: " + seconds + " с");
            return;
        }

        // Ищем место, куда влезет игрок: рядом с кликнутой стороной блока, затем над блоком
        BlockPos[] candidates = {pos.relative(face), pos.above(), pos.above(2)};
        Vec3 dest = null;
        for (BlockPos c : candidates) {
            if (!level.getWorldBorder().isWithinBounds(c)) {
                continue;
            }
            double x = c.getX() + 0.5D;
            double y = c.getY();
            double z = c.getZ() + 0.5D;
            AABB box = player.getBoundingBox().move(x - player.getX(), y - player.getY(), z - player.getZ());
            if (level.noCollision(player, box)) {
                dest = new Vec3(x, y, z);
                break;
            }
        }
        if (dest == null) {
            say(player, "Там нет места для телепорта");
            return;
        }

        double h = player.getBbHeight() * 0.5D;
        level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + h, player.getZ(),
                40, 0.3D, h, 0.3D, 0.3D);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);

        player.teleportTo(dest.x, dest.y, dest.z);
        player.fallDistance = 0.0F;

        level.sendParticles(ParticleTypes.PORTAL, dest.x, dest.y + h, dest.z, 40, 0.3D, h, 0.3D, 0.3D);
        level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);

        TELEPORT_READY.put(player.getUUID(), now + MobAbsorb.TELEPORT_COOLDOWN_TICKS);
    }

    // ---------------------------------------------------- крипер: взрыв

    /** Крипер бьёт сущность или игрока: вместо удара происходит взрыв. */
    @SubscribeEvent
    public static void onAttack(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String morph = MorphState.MORPHS.get(player.getUUID());
        if (morph == null || !cheats(player)) {
            return;
        }
        if (Morphs.isCreeper(morph)) {
            event.setCanceled(true);
            explodeCreeper(player);
        } else if (Morphs.isIronGolem(morph) && event.getTarget() instanceof LivingEntity target) {
            event.setCanceled(true);
            golemSmash(player, target);
        } else if (Morphs.isZombieKind(morph)
                && (event.getTarget() instanceof Player || event.getTarget() instanceof Villager
                || event.getTarget() instanceof Pig)) {
            // Зомби "ест": удар по игроку, жителю или свинье восполняет голод
            player.getFoodData().eat(4, 0.3F);
            player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EAT,
                    SoundSource.PLAYERS, 0.8F, 0.8F);
        }
    }

    // ------------------------------------------ железный голем: удар

    /** Удар голема: фиксированный урон и подбрасывание цели вверх. */
    private static void golemSmash(ServerPlayer player, LivingEntity target) {
        // Как у обычной атаки: слабый удар до перезарядки наносит меньше урона
        float scale = player.getAttackStrengthScale(0.5F);
        float damage = MobAbsorb.GOLEM_DAMAGE * (0.2F + scale * scale * 0.8F);
        player.resetAttackStrengthTicker();

        if (target.hurt(player.damageSources().playerAttack(player), damage)) {
            target.setDeltaMovement(target.getDeltaMovement().add(0.0D, MobAbsorb.GOLEM_LAUNCH, 0.0D));
            target.hurtMarked = true;
            player.level().playSound(null, target.blockPosition(), SoundEvents.IRON_GOLEM_ATTACK,
                    SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    // --------------------------------------- гаст и иссушитель: стрельба

    /** Игрок -> игровой тик, когда стрельба снова будет доступна. */
    private static final Map<UUID, Long> SHOOT_READY = new HashMap<>();

    public static void onShoot(ServerPlayer player) {
        if (!cheats(player)) {
            say(player, "Читы выключены: стрельба недоступна");
            return;
        }
        String morph = MorphState.MORPHS.get(player.getUUID());
        boolean ghast = Morphs.isGhast(morph);
        boolean wither = Morphs.isWither(morph);
        if (!ghast && !wither) {
            return;
        }
        // Стреляем только с пустой рукой
        if (!player.getMainHandItem().isEmpty()) {
            return;
        }

        ServerLevel level = (ServerLevel) player.level();
        long now = level.getGameTime();
        Long ready = SHOOT_READY.get(player.getUUID());
        if (ready != null && now < ready) {
            long seconds = (ready - now + 19L) / 20L;
            say(player, "Перезарядка: " + seconds + " с");
            return;
        }

        Vec3 look = player.getLookAngle();
        Vec3 start = player.getEyePosition().add(look.scale(1.5D));

        if (ghast) {
            LargeFireball fireball = new LargeFireball(level, player, look.x, look.y, look.z, 1);
            fireball.setPos(start.x, start.y, start.z);
            level.addFreshEntity(fireball);
            level.levelEvent((Player) null, 1016, player.blockPosition(), 0);
            SHOOT_READY.put(player.getUUID(), now + MobAbsorb.GHAST_COOLDOWN_TICKS);
        } else {
            WitherSkull skull = new WitherSkull(level, player, look.x, look.y, look.z);
            skull.setPos(start.x, start.y, start.z);
            level.addFreshEntity(skull);
            level.levelEvent((Player) null, 1024, player.blockPosition(), 0);
            SHOOT_READY.put(player.getUUID(), now + MobAbsorb.WITHER_COOLDOWN_TICKS);
        }
    }

    // ------------------------------------------ скелет: лук без стрел

    private static final class BowState {
        long lastTick = -100L;
        int ticks;
        long nextShot;
    }

    private static final Map<UUID, BowState> BOW = new HashMap<>();

    /**
     * Скелет или зимогор с пустой рукой держит ПКМ: через 3 секунды вылетает первая стрела,
     * дальше стрелы летят сами с интервалом скелета, пока кнопка зажата. Стрелы не нужны и не тратятся.
     */
    public static void onBowHold(ServerPlayer player) {
        String morph = MorphState.MORPHS.get(player.getUUID());
        if (!cheats(player) || !Morphs.isBowMob(morph) || !Morphs.bowHand(player.getMainHandItem())) {
            BOW.remove(player.getUUID());
            return;
        }

        ServerLevel level = (ServerLevel) player.level();
        long now = level.getGameTime();
        BowState s = BOW.computeIfAbsent(player.getUUID(), k -> new BowState());
        if (now - s.lastTick > 3L) {
            s.ticks = 0;
            s.nextShot = 0L;
        }
        s.lastTick = now;
        s.ticks++;

        if (s.ticks < MobAbsorb.BOW_CHARGE_TICKS || now < s.nextShot) {
            return;
        }

        Arrow arrow = new Arrow(level, player);
        arrow.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 2.0F, 1.0F);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        if ("minecraft:stray".equals(morph)) {
            arrow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 600));
        }
        level.addFreshEntity(arrow);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SKELETON_SHOOT,
                SoundSource.PLAYERS, 1.0F, 1.0F / (level.getRandom().nextFloat() * 0.4F + 0.8F));

        // Интервал, как у настоящего скелета: 2 секунды (на сложном 1 секунда)
        s.nextShot = now + (level.getDifficulty() == Difficulty.HARD ? 20L : 40L);
    }

    private static void explodeCreeper(ServerPlayer player) {
        ServerLevel level = (ServerLevel) player.level();
        // Игрок указан источником взрыва, поэтому сам от него не страдает
        level.explode(player, player.getX(), player.getY(0.5D), player.getZ(), 3.0F,
                Level.ExplosionInteraction.MOB);
        // Облик крипера "расходуется": возвращаемся человеком и теряем немного здоровья
        setMorph(player, "", true);
        player.hurt(level.damageSources().explosion(null, null), 6.0F);
    }

    // --------------------------------------------- монстры нейтральны

    /** Пока ты в облике моба, монстры тебя не выбирают целью. Если ударишь монстра, он ответит. */
    @SubscribeEvent
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getNewTarget() instanceof ServerPlayer player)
                || !MorphState.MORPHS.containsKey(player.getUUID())) {
            return;
        }
        LivingEntity attacker = event.getEntity();
        if (!(attacker instanceof Enemy)) {
            return;
        }
        boolean provoked = attacker.getLastHurtByMob() == player
                && attacker.tickCount - attacker.getLastHurtByMobTimestamp() < 100;
        if (!provoked) {
            event.setNewTarget(null);
        }
    }
}
