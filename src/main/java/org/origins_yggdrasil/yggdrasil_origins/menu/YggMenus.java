package org.origins_yggdrasil.yggdrasil_origins.menu;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.List;

/**
 * Registered {@link MenuType} IDs in {@link BuiltInRegistries#MENU} for all Yggdrasil Origins
 * screens, so servers, NPC dialogues, quest systems, and tutorial mods can detect and target
 * each screen individually:
 * <ul>
 *   <li>{@code yggdrasil_origins:origin_select} — Race / Origin picker</li>
 *   <li>{@code yggdrasil_origins:path_select} — Path picker</li>
 *   <li>{@code yggdrasil_origins:customise} — Appearance / Wardrobe customisation</li>
 *   <li>{@code yggdrasil_origins:my_origin} — My Origin / Encyclopedia hub</li>
 *   <li>{@code yggdrasil_origins:layer_select} — Fallback picker for custom datapack layers</li>
 * </ul>
 */
public final class YggMenus {

    public static final ResourceLocation ORIGIN_LAYER_ID = id("origin");
    public static final ResourceLocation PATH_LAYER_ID = id("path");

    public static final ResourceLocation ORIGIN_SELECT_ID = id("origin_select");
    public static final ResourceLocation PATH_SELECT_ID = id("path_select");
    public static final ResourceLocation CUSTOMISE_ID = id("customise");
    public static final ResourceLocation MY_ORIGIN_ID = id("my_origin");
    public static final ResourceLocation LAYER_SELECT_ID = id("layer_select");

    /** Allowed tokens for C2S {@code RequestMenu} packets (read-only / player-allowed menus only). */
    public static final String REQUEST_MY_ORIGIN = "my_origin";
    public static final String REQUEST_CUSTOMISE = "customise";

    public static final MenuType<YggMenu> ORIGIN_SELECT = createType(ORIGIN_SELECT_ID);
    public static final MenuType<YggMenu> PATH_SELECT = createType(PATH_SELECT_ID);
    public static final MenuType<YggMenu> CUSTOMISE = createType(CUSTOMISE_ID);
    public static final MenuType<YggMenu> MY_ORIGIN = createType(MY_ORIGIN_ID);
    public static final MenuType<YggMenu> LAYER_SELECT = createType(LAYER_SELECT_ID);

    private static volatile boolean registered;

    private YggMenus() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, path);
    }

    private static MenuType<YggMenu> createType(ResourceLocation menuId) {
        // Defer type reference via menuTypeById so each menu carries its exact registered MenuType.
        return new MenuType<>(
            (syncId, inv) -> new YggMenu(menuTypeById(menuId), syncId, inv, menuId),
            FeatureFlags.VANILLA_SET);
    }

    public static void register() {
        if (registered) return;
        registered = true;
        Registry.register(BuiltInRegistries.MENU, ORIGIN_SELECT_ID, ORIGIN_SELECT);
        Registry.register(BuiltInRegistries.MENU, PATH_SELECT_ID, PATH_SELECT);
        Registry.register(BuiltInRegistries.MENU, CUSTOMISE_ID, CUSTOMISE);
        Registry.register(BuiltInRegistries.MENU, MY_ORIGIN_ID, MY_ORIGIN);
        Registry.register(BuiltInRegistries.MENU, LAYER_SELECT_ID, LAYER_SELECT);
    }

    /** Returns every Yggdrasil menu ID registered in {@link BuiltInRegistries#MENU}. */
    public static List<ResourceLocation> allIds() {
        return List.of(ORIGIN_SELECT_ID, PATH_SELECT_ID, CUSTOMISE_ID, MY_ORIGIN_ID, LAYER_SELECT_ID);
    }

    /** Whether a menu ID is one of the origin / path / custom-layer pickers. */
    public static boolean isLayerMenu(ResourceLocation menuId) {
        return ORIGIN_SELECT_ID.equals(menuId) || PATH_SELECT_ID.equals(menuId) || LAYER_SELECT_ID.equals(menuId);
    }

    /** Maps a selection layer ID to its dedicated registered {@link MenuType}. */
    public static MenuType<YggMenu> menuTypeForLayer(ResourceLocation layerId) {
        if (ORIGIN_LAYER_ID.equals(layerId)) return ORIGIN_SELECT;
        if (PATH_LAYER_ID.equals(layerId)) return PATH_SELECT;
        return LAYER_SELECT;
    }

    /** Maps a selection layer ID to its dedicated registered menu {@link ResourceLocation}. */
    public static ResourceLocation menuIdForLayer(ResourceLocation layerId) {
        if (ORIGIN_LAYER_ID.equals(layerId)) return ORIGIN_SELECT_ID;
        if (PATH_LAYER_ID.equals(layerId)) return PATH_SELECT_ID;
        return LAYER_SELECT_ID;
    }

    public static MenuType<YggMenu> menuTypeById(ResourceLocation menuId) {
        if (ORIGIN_SELECT_ID.equals(menuId)) return ORIGIN_SELECT;
        if (PATH_SELECT_ID.equals(menuId)) return PATH_SELECT;
        if (CUSTOMISE_ID.equals(menuId)) return CUSTOMISE;
        if (MY_ORIGIN_ID.equals(menuId)) return MY_ORIGIN;
        return LAYER_SELECT;
    }

    public static MenuProvider layerProvider(ResourceLocation layerId, Component title) {
        ResourceLocation menuId = menuIdForLayer(layerId);
        MenuType<YggMenu> type = menuTypeForLayer(layerId);
        Component safeTitle = title != null ? title : Component.translatable("layer." + layerId.getNamespace() + "." + layerId.getPath() + ".name");
        return new SimpleMenuProvider(
            (syncId, inv, player) -> new YggMenu(type, syncId, inv, menuId, false),
            safeTitle);
    }

    public static MenuProvider customiseProvider(boolean onboarding) {
        return new SimpleMenuProvider(
            (syncId, inv, player) -> new YggMenu(CUSTOMISE, syncId, inv, CUSTOMISE_ID, onboarding),
            Component.translatable("gui.yggdrasil_origins.customise.title"));
    }

    public static MenuProvider myOriginProvider() {
        return new SimpleMenuProvider(
            (syncId, inv, player) -> new YggMenu(MY_ORIGIN, syncId, inv, MY_ORIGIN_ID, false),
            Component.translatable("gui.yggdrasil_origins.picker.mine"));
    }
}
