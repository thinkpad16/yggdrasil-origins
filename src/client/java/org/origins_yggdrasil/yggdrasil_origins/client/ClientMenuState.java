package org.origins_yggdrasil.yggdrasil_origins.client;

import net.minecraft.resources.ResourceLocation;

/**
 * Ephemeral frame-0 hints sent by the server right before {@code ClientboundOpenScreenPacket}
 * for {@code yggdrasil_origins:customise} (onboarding vs standalone) and custom 3rd+ datapack
 * layers using {@code yggdrasil_origins:layer_select}.
 */
public final class ClientMenuState {

    private static boolean pendingCustomiseOnboarding;
    /** The look the wardrobe step of a selection starts from (JSON), or empty. */
    private static String pendingCustomiseStart = "";
    private static ResourceLocation pendingLayer;
    /** The skin the next standalone wardrobe opens on (a scroll's preview, a chat link), or null. */
    private static WardrobeFocus pendingFocus;
    /** A focus older than this was for a wardrobe that never came: it is not put on a later one. */
    private static final long FOCUS_TTL_MS = 8000L;

    /** A skin to open the wardrobe on: the whole set ({@code slot} null) or one piece of it. */
    public record WardrobeFocus(String skinId, org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot slot, long at) {
    }

    private ClientMenuState() { }

    public static void setWardrobeFocus(String skinId, org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot slot) {
        pendingFocus = skinId == null ? null : new WardrobeFocus(skinId, slot, net.minecraft.Util.getMillis());
    }

    public static WardrobeFocus consumeWardrobeFocus() {
        WardrobeFocus value = pendingFocus;
        pendingFocus = null;
        return value != null && net.minecraft.Util.getMillis() - value.at() <= FOCUS_TTL_MS ? value : null;
    }

    public static void setPendingCustomiseOnboarding(boolean onboarding) {
        pendingCustomiseOnboarding = onboarding;
    }

    public static boolean consumeCustomiseOnboarding() {
        boolean value = pendingCustomiseOnboarding;
        pendingCustomiseOnboarding = false;
        return value;
    }

    public static void setPendingCustomiseStart(String styleJson) {
        pendingCustomiseStart = styleJson == null ? "" : styleJson;
    }

    public static String consumeCustomiseStart() {
        String value = pendingCustomiseStart;
        pendingCustomiseStart = "";
        return value;
    }

    public static void setPendingLayer(ResourceLocation layerId) {
        pendingLayer = layerId;
    }

    public static ResourceLocation consumePendingLayer() {
        ResourceLocation value = pendingLayer;
        pendingLayer = null;
        return value;
    }

    public static void clear() {
        pendingCustomiseOnboarding = false;
        pendingCustomiseStart = "";
        pendingLayer = null;
        pendingFocus = null;
    }
}
