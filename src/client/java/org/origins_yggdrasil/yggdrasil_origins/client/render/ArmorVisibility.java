package org.origins_yggdrasil.yggdrasil_origins.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.PreviewStudio;
import org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor;

import java.util.Locale;

/**
 * This client's choice of whose armour to leave out (see {@link HiddenArmor}). The armour layer
 * asks {@link #hides} before it draws a player's armour, and the race parts ask {@link #wears}
 * so that a part hidden under a helmet or chestplate shows again when that armour is not drawn.
 * The wardrobe's mannequin always wears the armour it is asked to preview.
 */
public final class ArmorVisibility {

    private ArmorVisibility() {
    }

    public static HiddenArmor mode() {
        return HiddenArmor.parse(YggdrasilOrigins.config().hideArmor);
    }

    public static void set(HiddenArmor mode) {
        YggdrasilOrigins.config().hideArmor = mode.key();
        YggdrasilOrigins.config().save();
    }

    /**
     * Whether this client leaves out {@code entity}'s armour. Only the players of this world are
     * meant: this one, and the others the level counts among its players. Armour stands, target
     * dummies, mannequins, NPCs and mobs always wear theirs, and so does any stand-in player drawn
     * in a screen (the wardrobe's mannequin, previews of other mods), which no world counts.
     */
    public static boolean hides(Entity entity) {
        if (!(entity instanceof Player player) || player instanceof PreviewStudio.Mannequin) return false;
        HiddenArmor mode = mode();
        if (mode == HiddenArmor.NONE) return false;
        Minecraft client = Minecraft.getInstance();
        if (player == client.player) return mode.hidesOn(true);
        return mode.hidesOn(false) && client.level != null && client.level.players().contains(player);
    }

    /** Whether {@code player} is drawn wearing a piece of armour in {@code slot}. */
    public static boolean wears(Player player, EquipmentSlot slot) {
        return player.getItemBySlot(slot).getItem() instanceof ArmorItem && !hides(player);
    }

    /**
     * Whether a layer of another mod draws armour of its own beside vanilla's, as Create's
     * backtank does: such layers are named for it. A hat is not armour, so it stays.
     */
    public static boolean isArmourLayer(RenderLayer<?, ?> layer) {
        return ARMOUR_LAYERS.get(layer.getClass());
    }

    private static final ClassValue<Boolean> ARMOUR_LAYERS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (HumanoidArmorLayer.class.isAssignableFrom(type)) return true;
            String name = type.getSimpleName().toLowerCase(Locale.ROOT);
            return (name.endsWith("armorlayer") || name.endsWith("armourlayer")) && !name.contains("hat");
        }
    };
}
