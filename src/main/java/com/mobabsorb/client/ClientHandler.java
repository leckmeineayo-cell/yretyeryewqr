package com.mobabsorb.client;

import com.mobabsorb.MobAbsorb;
import com.mobabsorb.MorphState;
import com.mobabsorb.Morphs;
import com.mobabsorb.network.AbsorbHoldPacket;
import com.mobabsorb.network.Network;
import com.mobabsorb.network.BowPacket;
import com.mobabsorb.network.ShootPacket;
import com.mobabsorb.network.TeleportPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;

@Mod.EventBusSubscriber(modid = MobAbsorb.MODID, value = Dist.CLIENT)
public final class ClientHandler {

    public static final KeyMapping ABSORB_KEY = new KeyMapping(
            "key.mobabsorb.absorb", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.mobabsorb");

    public static final KeyMapping MENU_KEY = new KeyMapping(
            "key.mobabsorb.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F7, "key.categories.mobabsorb");

    private static int holdTicks;
    private static boolean pulling;
    /** Моб, которого тянем: пока держишь C, он остаётся целью, даже если выходит из-под прицела. */
    private static int lockedId = -1;
    /** Игрок-скелет сейчас держит ПКМ (лук натянут). Нужно для позы куклы. */
    static volatile boolean bowDrawing;

    private ClientHandler() {
    }

    private static void say(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    /** Ищем моба, на которого смотрит игрок, в пределах range блоков (стены загораживают). */
    private static Mob findTarget(LocalPlayer player, double range) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F);
        Vec3 end = eye.add(look.scale(range));

        BlockHitResult block = player.level().clip(
                new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double maxSqr = block.getType() == HitResult.Type.MISS
                ? range * range
                : block.getLocation().distanceToSqr(eye);

        AABB box = player.getBoundingBox().expandTowards(look.scale(range)).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, end, box,
                e -> !e.isSpectator() && e.isPickable() && e instanceof Mob m
                        && m.isAlive() && m.getType() != EntityType.ENDER_DRAGON,
                maxSqr);
        if (hit != null && hit.getEntity() instanceof Mob mob) {
            return mob;
        }
        return null;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            holdTicks = 0;
            pulling = false;
            return;
        }

        MorphRenderer.tick(mc);

        String morph = MorphState.MORPHS.get(player.getUUID());

        // Камеру переключаешь сам (F5): при превращении включается 3 лицо, но первое лицо тоже доступно

        // Паук: зажми Shift и иди в стену, и полезешь вверх
        if (morph != null && Morphs.isSpider(morph) && mc.screen == null
                && player.isShiftKeyDown() && player.horizontalCollision
                && !player.getAbilities().flying && !player.isInWater() && !player.isInLava()) {
            Vec3 dm = player.getDeltaMovement();
            player.setDeltaMovement(dm.x, Math.max(dm.y, 0.2D), dm.z);
            player.fallDistance = 0.0F;
        }

        // F7: меню
        while (MENU_KEY.consumeClick()) {
            if (mc.screen != null) {
                continue;
            }
            if (!player.hasPermissions(MobAbsorb.PERMISSION_LEVEL)) {
                say(player, "Читы выключены: меню недоступно");
            } else {
                mc.setScreen(new MorphScreen());
            }
        }

        // C: зажать на мобе
        boolean cheats = player.hasPermissions(MobAbsorb.PERMISSION_LEVEL);

        // Скелет: зажатая правая кнопка с пустой рукой натягивает лук, стрелы летят сами (см. сервер)
        bowDrawing = morph != null && Morphs.isBowMob(morph) && cheats && mc.screen == null
                && mc.options.keyUse.isDown() && !player.isShiftKeyDown() && Morphs.bowHand(player.getMainHandItem());
        if (bowDrawing) {
            Network.sendToServer(new BowPacket());
        }
        while (ABSORB_KEY.consumeClick()) {
            if (!cheats && mc.screen == null) {
                say(player, "Читы выключены: поглощение недоступно");
            }
        }

        boolean holding = ABSORB_KEY.isDown() && cheats && mc.screen == null;
        boolean unlocked = ClientState.total >= MobAbsorb.PULL_UNLOCK;
        double range = unlocked ? MobAbsorb.PULL_RANGE : MobAbsorb.BASE_RANGE;

        Mob target = null;
        if (holding) {
            if (unlocked && lockedId != -1 && mc.level.getEntity(lockedId) instanceof Mob locked
                    && locked.isAlive()
                    && Morphs.distanceToBox(player.getEyePosition(), locked.getBoundingBox()) <= range + 1.0D) {
                target = locked;
            } else {
                target = findTarget(player, range);
                lockedId = unlocked && target != null ? target.getId() : -1;
            }
        } else {
            lockedId = -1;
        }
        pulling = false;

        if (target != null) {
            Network.sendToServer(new AbsorbHoldPacket(target.getId()));

            double dist = Morphs.distanceToBox(player.getEyePosition(), target.getBoundingBox());
            double closeEnough = unlocked ? MobAbsorb.PULL_STOP : MobAbsorb.BASE_RANGE;
            if (dist <= closeEnough) {
                holdTicks = Math.min(holdTicks + 1, MobAbsorb.ABSORB_TICKS);
            } else {
                pulling = true;
            }
        } else {
            holdTicks = 0;
        }
    }

    /** ПКМ пустой рукой: эндермен телепортируется к далёкому блоку, гаст и иссушитель стреляют. */
    @SubscribeEvent
    public static void onInteract(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.screen != null) {
            return;
        }
        String morph = MorphState.MORPHS.get(player.getUUID());
        if (morph == null || !player.hasPermissions(MobAbsorb.PERMISSION_LEVEL)) {
            return;
        }

        // Гаст и иссушитель: ПКМ пустой рукой стреляет (Shift + ПКМ работает как обычно)
        if (Morphs.isGhast(morph) || Morphs.isWither(morph)) {
            if (player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) {
                return;
            }
            event.setCanceled(true);
            Network.sendToServer(new ShootPacket());
            return;
        }

        // Скелет и зимогор: ПКМ пустой рукой натягивает лук (обычное действие руки отключаем)
        if (Morphs.isBowMob(morph)) {
            if (!player.isShiftKeyDown() && Morphs.bowHand(player.getMainHandItem())) {
                event.setCanceled(true);
            }
            return;
        }

        if (!Morphs.isEnderman(morph)) {
            return;
        }
        if (!player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty()) {
            return;
        }

        HitResult hit = player.pick(MobAbsorb.TELEPORT_RANGE, 1.0F, false);
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return;
        }
        // Близкие блоки работают как обычно (двери, сундуки, кнопки)
        if (player.getEyePosition().distanceTo(hit.getLocation()) <= MobAbsorb.TELEPORT_MIN_DISTANCE) {
            return;
        }

        event.setCanceled(true);
        event.setSwingHand(false);
        Network.sendToServer(new TeleportPacket(blockHit.getBlockPos(), blockHit.getDirection()));
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        GuiGraphics g = event.getGuiGraphics();
        Minecraft mc = Minecraft.getInstance();

        if (holdTicks <= 0) {
            return;
        }
        int w = 80;
        int x = g.guiWidth() / 2 - w / 2;
        int y = g.guiHeight() / 2 + 22;
        float fraction = Math.min(1.0F, holdTicks / (float) MobAbsorb.ABSORB_TICKS);
        g.fill(x - 1, y - 1, x + w + 1, y + 5, 0xFF000000);
        g.fill(x, y, x + (int) (w * fraction), y + 4, 0xFF9B30FF);
    }

    /** Скелет медленно двигается, пока натягивает лук (как настоящий скелет при стрельбе). */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (bowDrawing) {
            event.getInput().forwardImpulse *= 0.35F;
            event.getInput().leftImpulse *= 0.35F;
        }
    }

    /** В облике моба FOV не меняется от скорости (иначе быстрый или медленный моб "растягивает" экран). */
    @SubscribeEvent
    public static void onFov(ComputeFovModifierEvent event) {
        if (MorphState.MORPHS.containsKey(event.getPlayer().getUUID())) {
            event.setNewFovModifier(1.0F);
        }
    }

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        MorphRenderer.render(event);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        holdTicks = 0;
        pulling = false;
        bowDrawing = false;
        lockedId = -1;
        MorphState.MORPHS.clear();
        MorphRenderer.clear();
        ClientState.absorbed = new ArrayList<>();
        ClientState.total = 0;
    }
}
