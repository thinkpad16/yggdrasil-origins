package org.origins_yggdrasil.yggdrasil_origins.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.ClassSelectScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.CustomiseScreen;

/**
 * Tells optional overlay mods to stay off our screens through their own public API.
 * <p>
 * Our menus are plain screens rather than container screens, which already keeps FTB Library's
 * sidebar, recipe viewers and inventory sorters away; this is the second line, for a future
 * version of such a mod that starts looking at every menu screen. Nothing here is a dependency:
 * each mod is only touched when it is loaded, and only by reflection.
 */
public final class OverlayCompat {

    private OverlayCompat() {
    }

    public static void register() {
        if (FabricLoader.getInstance().isModLoaded("ftblibrary")) {
            blacklistFtbSidebar(ClassSelectScreen.class.getName(), CustomiseScreen.class.getName());
        }
    }

    /** {@code FTBLibraryClientApi.get().addSidebarScreenBlacklist(String...)}, matched by class name. */
    private static void blacklistFtbSidebar(String... screens) {
        try {
            Class<?> api = Class.forName("dev.ftb.mods.ftblibrary.api.client.FTBLibraryClientApi");
            Object instance = api.getMethod("get").invoke(null);
            api.getMethod("addSidebarScreenBlacklist", String[].class).invoke(instance, (Object) screens);
        } catch (ReflectiveOperationException | LinkageError e) {
            YggdrasilOrigins.LOGGER.debug("FTB Library has no sidebar blacklist API in this version: {}", e.toString());
        }
    }
}
