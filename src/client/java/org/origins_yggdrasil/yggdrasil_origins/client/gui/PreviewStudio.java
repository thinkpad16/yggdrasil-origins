package org.origins_yggdrasil.yggdrasil_origins.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * Shared 3D mannequin & depth-safe renderer for GUI character previews.
 * <p>
 * Solves two GUI-rendering issues:
 * <ul>
 *   <li><b>FPS-independent running animation:</b> {@code WalkAnimationState.update} normally ticks
 *       at 20 Hz; advancing it by real frame delta keeps stride speed natural at any FPS.</li>
 *   <li><b>Depth-buffer "invisible wall" clipping:</b> 2D panel fills write {@code z = 0}, while
 *       {@code InventoryScreen.renderEntityInInventory} centres the model at {@code z = +50} and
 *       scales Z by {@code -size}, causing horns/wings/tails to sink behind {@code z = 0}.
 *       Clearing depth strictly inside the active scissor rect and pushing Z forward eliminates
 *       all clipping cleanly.</li>
 * </ul>
 */
public final class PreviewStudio {

    public static final int POSE_STAND = 0;
    public static final int POSE_SNEAK = 1;
    public static final int POSE_RUN = 2;
    public static final int POSE_AIR = 3;
    public static final int POSE_COUNT = 4;

    public static final int ARMOUR_NONE = 0;
    public static final int ARMOUR_IRON = 1;
    public static final int ARMOUR_ELYTRA = 2;
    public static final int ARMOUR_COUNT = 3;

    private static final ItemStack PREVIEW_HELMET = new ItemStack(Items.IRON_HELMET);
    private static final ItemStack PREVIEW_CHEST  = new ItemStack(Items.IRON_CHESTPLATE);
    private static final ItemStack PREVIEW_LEGS   = new ItemStack(Items.IRON_LEGGINGS);
    private static final ItemStack PREVIEW_BOOTS  = new ItemStack(Items.IRON_BOOTS);
    private static final ItemStack PREVIEW_ELYTRA = new ItemStack(Items.ELYTRA);

    /** Stride phase rate in WalkAnimationState units per second (~0.75 per 50ms tick). */
    private static final float RUN_PHASE_PER_SEC = 15.0F;
    private static final float RUN_AMPLITUDE = 0.78F;

    private PreviewStudio() { }

    /**
     * The stand-in drawn in the wardrobe and the pickers: the local player's skin and layers,
     * no cape, and always the armour it is asked to preview, whatever armour the player hides.
     */
    public static final class Mannequin extends RemotePlayer {

        Mannequin(net.minecraft.client.multiplayer.ClientLevel level, com.mojang.authlib.GameProfile profile) {
            super(level, profile);
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isModelPartShown(PlayerModelPart part) {
            if (part == PlayerModelPart.CAPE) return false;
            var self = Minecraft.getInstance().player;
            return self != null && self.isModelPartShown(part);
        }
    }

    /**
     * Returns a clean stand-in {@link RemotePlayer} mirroring the local player's skin layers
     * (without capes or armour interference), rebuilding only if the client level changed.
     */
    public static RemotePlayer ensureMannequin(RemotePlayer existing) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        RemotePlayer stand = existing;
        if (stand == null || stand.level() != mc.level) {
            stand = new Mannequin(mc.level, mc.player.getGameProfile());
        }
        stand.setSilent(true);
        var self = mc.player;
        // the stand lives where the player is (for the light), but it must never look as if it
        // moved: animation mods (Smooth Player Animations and the like) read the distance from
        // the last position, the velocity and the fall distance, and a stand dragged along with a
        // player who flies or falls leaned, flailed and jittered in the menu
        stand.setPos(self.getX(), self.getY(), self.getZ());
        stand.setYRot(180.0F);
        stand.yHeadRot = 180.0F;
        stand.yHeadRotO = 180.0F;
        stand.yBodyRot = 180.0F;
        stand.yBodyRotO = 180.0F;
        stand.setXRot(0.0F);
        stand.setOldPosAndRot();
        stand.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        stand.fallDistance = 0.0F;
        stand.setOnGround(true);
        stand.walkDist = 0.0F;
        stand.walkDistO = 0.0F;
        stand.tickCount = 0;
        return stand;
    }

    /**
     * Applies one of the 4 studio poses ({@link #POSE_STAND}, {@link #POSE_SNEAK},
     * {@link #POSE_RUN}, {@link #POSE_AIR}) with smooth FPS-independent limb animation.
     */
    public static void applyPose(RemotePlayer stand, int pose, float dtSeconds) {
        if (stand == null) return;
        boolean sneaking = pose == POSE_SNEAK;
        boolean running = pose == POSE_RUN;
        boolean airborne = pose == POSE_AIR;
        stand.setShiftKeyDown(sneaking);
        stand.setPose(sneaking ? Pose.CROUCHING : Pose.STANDING);
        stand.setSprinting(running);
        stand.setOnGround(!airborne);
        if (running) {
            float dt = Mth.clamp(dtSeconds, 0.0F, 0.1F);
            float step = dt * RUN_PHASE_PER_SEC;
            stand.walkAnimation.setSpeed(step);
            stand.walkAnimation.update(step, 1.0F);
            stand.walkAnimation.setSpeed(RUN_AMPLITUDE);
        } else {
            stand.walkAnimation.setSpeed(0.0F);
            stand.walkAnimation.update(0.0F, 1.0F);
        }
    }

    /**
     * Renders {@code entity} inside an active GUI scissor box without depth-buffer clipping
     * against background fills or subsequent 2D overlay badges.
     * <p>
     * Callers MUST have {@link GuiGraphics#enableScissor(int, int, int, int)} active so the
     * depth buffer clears are strictly scoped to the preview viewport.
     */
    public static void renderEntity(GuiGraphics graphics, int centerX, int bottomY, int size,
                                    float yawDeg, float pitchDeg, LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        graphics.flush();
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);

        Quaternionf spin = new Quaternionf()
            .rotateX((float) Math.toRadians(pitchDeg))
            .rotateY((float) Math.toRadians(yawDeg));
        Quaternionf tilt = new Quaternionf().rotateZ((float) Math.PI);
        tilt.mul(spin);

        boolean names = mc.options.hideGui;
        mc.options.hideGui = true;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        try {
            InventoryScreen.renderEntityInInventory(
                graphics, centerX, bottomY, size, new Vector3f(), tilt, null, entity);
        } finally {
            graphics.pose().popPose();
            mc.options.hideGui = names;
        }

        // Reset depth inside the scissor region so 2D overlays (badges, banners, tooltips)
        // always render cleanly in front of protruding 3D parts.
        RenderSystem.depthMask(true);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    public static String poseTranslationKey(int pose) {
        return switch (pose) {
            case POSE_SNEAK -> "gui.yggdrasil_origins.picker.pose.sneak";
            case POSE_RUN -> "gui.yggdrasil_origins.picker.pose.run";
            case POSE_AIR -> "gui.yggdrasil_origins.picker.pose.fly";
            default -> "gui.yggdrasil_origins.picker.pose.stand";
        };
    }

    /**
     * Silently equips preview armour or elytra onto the studio mannequin without triggering
     * equip sounds, allowing players to inspect how cosmetics interact with helmets,
     * chestplates, and elytra before applying.
     */
    public static void applyArmourPreview(RemotePlayer stand, int armourMode) {
        if (stand == null) return;
        boolean iron = armourMode == ARMOUR_IRON;
        boolean elytra = armourMode == ARMOUR_ELYTRA;
        var armor = stand.getInventory().armor;
        armor.set(EquipmentSlot.HEAD.getIndex(), iron ? PREVIEW_HELMET : ItemStack.EMPTY);
        armor.set(EquipmentSlot.CHEST.getIndex(), iron ? PREVIEW_CHEST : (elytra ? PREVIEW_ELYTRA : ItemStack.EMPTY));
        armor.set(EquipmentSlot.LEGS.getIndex(), iron ? PREVIEW_LEGS : ItemStack.EMPTY);
        armor.set(EquipmentSlot.FEET.getIndex(), iron ? PREVIEW_BOOTS : ItemStack.EMPTY);
    }

    public static String armourTranslationKey(int armourMode) {
        return switch (armourMode) {
            case ARMOUR_IRON -> "gui.yggdrasil_origins.customise.studio.armour_iron";
            case ARMOUR_ELYTRA -> "gui.yggdrasil_origins.customise.studio.armour_elytra";
            default -> "gui.yggdrasil_origins.customise.studio.armour_none";
        };
    }
}
