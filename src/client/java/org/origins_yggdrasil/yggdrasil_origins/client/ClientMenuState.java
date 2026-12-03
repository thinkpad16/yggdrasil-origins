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

    private ClientMenuState() { }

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
    }
}
