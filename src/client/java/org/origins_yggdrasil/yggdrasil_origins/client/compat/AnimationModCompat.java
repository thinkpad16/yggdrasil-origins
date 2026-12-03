package org.origins_yggdrasil.yggdrasil_origins.client.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.AbstractClientPlayer;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.lang.reflect.Method;

/**
 * Soft compatibility with Smooth Player Animations (mod id {@code spa_packs}), which is never a
 * dependency: it is looked at only when loaded, and only through its public {@code SpaApi} class by
 * reflection.
 * <p>
 * What that mod does to the player, as far as our parts care: after {@code setupAnim} it writes its
 * pose back into the vanilla head, body and arm parts, and it draws the player's skin as a bent
 * mesh in place of those parts. Our layer still runs, on the same pose stack, so a part fixed to the
 * head, the body or the upper arm follows it. The forearm (and the upper spine) bend on the mesh
 * only and appear in no vanilla part, so a part on the arm would stay straight while the elbow
 * bends and hang beside the hand. While a player is drawn on that bent model those parts are
 * hidden ({@code hideArmPartsOnBentModel}, on by default), rather than left in the air.
 * <p>
 * The menu preview is left alone: its stand-in never moves, so its arms hang straight.
 */
public final class AnimationModCompat {

    private static final String MOD_ID = "spa_packs";

    private static final boolean LOADED = FabricLoader.getInstance().isModLoaded(MOD_ID);
    private static Method onBentRig;
    private static boolean broken;
    /** Set for the length of one third-person draw of a player's parts (render thread only). */
    private static boolean armsBent;

    private AnimationModCompat() {
    }

    public static void register() {
        if (!LOADED) return;
        try {
            Class<?> api = Class.forName("com.huaxiaosheng.spapacks.api.SpaApi");
            onBentRig = api.getMethod("onBentRig", AbstractClientPlayer.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            broken = true;
            YggdrasilOrigins.LOGGER.warn("Smooth Player Animations is loaded, but its SpaApi.onBentRig was not found ({});"
                + " race parts on the arms may hang beside the hand when its bent model is drawn", e.toString());
            return;
        }
        YggdrasilOrigins.LOGGER.warn("Smooth Player Animations is loaded: race parts follow the head, body and upper arms;"
            + " parts on the arms are hidden while its bent model is drawn (config hideArmPartsOnBentModel)."
            + " See docs/compat/smoothplayeranimations.md");
    }

    /** Called when a player's parts start to be drawn in the world. */
    public static void begin(AbstractClientPlayer player, boolean previewing) {
        armsBent = !previewing && LOADED && !broken && onBentRig != null
            && YggdrasilOrigins.config().hideArmPartsOnBentModel && bent(player);
    }

    /** Called when they are done, so the first-person hand never inherits it. */
    public static void end() {
        armsBent = false;
    }

    /** True while the player being drawn is on the bent model and arm parts are to be hidden. */
    public static boolean armsBent() {
        return armsBent;
    }

    private static boolean bent(AbstractClientPlayer player) {
        try {
            return (boolean) onBentRig.invoke(null, player);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            broken = true;
            YggdrasilOrigins.LOGGER.warn("Smooth Player Animations: SpaApi.onBentRig failed ({}); arm parts are drawn as usual",
                e.toString());
            return false;
        }
    }
}
