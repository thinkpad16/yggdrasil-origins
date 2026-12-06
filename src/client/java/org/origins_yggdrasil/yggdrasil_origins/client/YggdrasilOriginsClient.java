package org.origins_yggdrasil.yggdrasil_origins.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.resources.ResourceLocation;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.ClassSelectScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.CustomiseScreen;
import org.origins_yggdrasil.yggdrasil_origins.client.render.VisualParts;
import org.origins_yggdrasil.yggdrasil_origins.client.render.VisualPartsLayer;
import org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus;
import org.origins_yggdrasil.yggdrasil_origins.net.YggPackets;

public class YggdrasilOriginsClient implements ClientModInitializer {

    /**
     * Runs a packet's work right now, in packet order.
     * <p>
     * Fabric already calls play payload handlers on the client thread, from inside the task that
     * handles the packet; {@code client.execute} there does not run the work but queues it behind
     * every packet that already arrived. The server sends the new choices and then opens the next
     * picker - deferred, the picker was built before the choices landed and listed the paths of
     * the origin the player was leaving.
     */
    private static void onMain(net.minecraft.client.Minecraft client, Runnable work) {
        if (client.isSameThread()) {
            work.run();
        } else {
            client.execute(work);
        }
    }

    @Override
    public void onInitializeClient() {

        // the Wardrobe Scroll's tooltip says what the reader already owns and which origin they have
        org.origins_yggdrasil.yggdrasil_origins.item.SkinScrollTooltip.reader =
            new org.origins_yggdrasil.yggdrasil_origins.item.SkinScrollTooltip.Reader() {
                @Override
                public String originPath() {
                    return ClientClasses.currentOriginPath();
                }

                @Override
                public java.util.Set<String> owned() {
                    return net.minecraft.client.Minecraft.getInstance().player == null ? null : ClientClasses.unlockedSkins();
                }

                @Override
                public boolean showAll() {
                    return net.minecraft.client.gui.screens.Screen.hasShiftDown();
                }

                @Override
                public String originForName() {
                    return net.minecraft.client.Minecraft.getInstance().isSameThread()
                        ? ClientClasses.currentOriginPath() : null;
                }

                @Override
                public boolean previewKeyBound() {
                    return ScrollPreviewKey.bound();
                }
            };

        MenuScreens.<org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu, ClassSelectScreen>register(
            YggMenus.ORIGIN_SELECT, (menu, inv, title) ->
                ClassSelectScreen.fromPickerMenu(menu, inv, title, YggMenus.ORIGIN_LAYER_ID));
        MenuScreens.<org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu, ClassSelectScreen>register(
            YggMenus.PATH_SELECT, (menu, inv, title) ->
                ClassSelectScreen.fromPickerMenu(menu, inv, title, YggMenus.PATH_LAYER_ID));
        MenuScreens.<org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu, ClassSelectScreen>register(
            YggMenus.LAYER_SELECT, (menu, inv, title) -> {
                ResourceLocation layerId = ClientMenuState.consumePendingLayer();
                if (layerId == null) {
                    layerId = ClientClasses.pending()
                        .map(ClientClasses.LayerInfo::id)
                        .orElse(YggMenus.ORIGIN_LAYER_ID);
                }
                return ClassSelectScreen.fromPickerMenu(menu, inv, title, layerId);
            });
        MenuScreens.<org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu, ClassSelectScreen>register(
            YggMenus.MY_ORIGIN, ClassSelectScreen::fromMyOriginMenu);
        MenuScreens.<org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu, CustomiseScreen>register(
            YggMenus.CUSTOMISE, (menu, inv, title) ->
                CustomiseScreen.fromMenu(menu, inv, title, ClientMenuState.consumeCustomiseOnboarding(),
                    ClientMenuState.consumeCustomiseStart()));

        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Skins.TYPE, (payload, context) ->
            onMain(context.client(), () -> {
                org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.acceptSyncedCatalog(payload.json());
                if (context.client().screen instanceof CustomiseScreen custom) {
                    custom.synced();
                }
            }));

        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Sync.TYPE, (payload, context) ->
            onMain(context.client(), () -> {
                ClientClasses.accept(payload.json());
                // a picker waiting on its own choice learns here whether anything is left
                if (context.client().screen instanceof ClassSelectScreen picker) picker.synced();
                if (context.client().screen instanceof CustomiseScreen custom) {
                    custom.synced();
                }
            }));

        // Hint packet preceding ClientboundOpenScreenPacket for custom 3rd+ datapack layers.
        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Open.TYPE, (payload, context) ->
            onMain(context.client(), () -> {
                ResourceLocation layerId = ResourceLocation.tryParse(payload.layer());
                if (layerId != null) ClientMenuState.setPendingLayer(layerId);
            }));

        // the status packet now only feeds the ACTIVE badges in My Origin: no bars are drawn in the world
        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Hud.TYPE, (payload, context) ->
            onMain(context.client(), () -> ClientHud.accept(payload.json())));

        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
            (handler, client) -> {
                ClientHud.clear();
                ClientVisuals.clear();
                ClientClasses.clear();
                ClientMenuState.clear();
                // the next server or world must not inherit lava walking, dimmed night
                // vision or lava sight from this one
                org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.reset();
            });

        // a blank Wardrobe Scroll was used: the player picks which of their skins to write onto it
        ClientPlayNetworking.registerGlobalReceiver(YggPackets.OpenScrollWriter.TYPE, (payload, context) ->
            onMain(context.client(), () -> org.origins_yggdrasil.yggdrasil_origins.client.gui.ScrollWriterScreen
                .open(payload.hand(), payload.tokens())));

        // Hint packet preceding ClientboundOpenScreenPacket for yggdrasil_origins:customise.
        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Customise.TYPE, (payload, context) ->
            onMain(context.client(), () -> {
                ClientMenuState.setPendingCustomiseOnboarding(!payload.forced());
                ClientMenuState.setPendingCustomiseStart(payload.style());
            }));

        ClientPlayNetworking.registerGlobalReceiver(YggPackets.Visuals.TYPE, (payload, context) ->
            onMain(context.client(), () -> {
                ClientVisuals.accept(payload.json());
                if (context.client().screen instanceof CustomiseScreen custom) {
                    custom.synced();
                }
            }));
        org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.bindLocalPlayer(
            player -> player == net.minecraft.client.Minecraft.getInstance().player);
        org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog.bindClientThread(
            () -> net.minecraft.client.Minecraft.getInstance().isSameThread());
        org.origins_yggdrasil.yggdrasil_origins.visual.VisualSource.bindClient(ClientVisuals::raw);
        VisualToggle.register();
        org.origins_yggdrasil.yggdrasil_origins.client.gui.HideArmorButton.register();
        ClassScreenKey.register();
        ActiveAbilityKey.register();
        PreviewCommands.register();
        ScrollPreviewKey.register();
        org.origins_yggdrasil.yggdrasil_origins.client.compat.OverlayCompat.register();
        org.origins_yggdrasil.yggdrasil_origins.client.compat.AnimationModCompat.register();
        // Wardrobe Scroll look follows what it gives: piece, whole skin, random skin, ... (see its item model)
        net.minecraft.client.renderer.item.ItemProperties.register(
            org.origins_yggdrasil.yggdrasil_origins.item.YggItems.SKIN_SCROLL,
            ResourceLocation.fromNamespaceAndPath(org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins.MOD_ID, "scroll_kind"),
            (stack, level, entity, seed) -> {
                var data = stack.get(org.origins_yggdrasil.yggdrasil_origins.item.YggItems.SKIN_GRANT);
                var kind = data == null ? null : data.kind();
                return kind == null ? 0.0F : kind.modelValue();
            });
        org.origins_yggdrasil.yggdrasil_origins.client.render.AmbientParticles.register();

        net.fabricmc.fabric.api.resource.ResourceManagerHelper.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES)
            .registerReloadListener(org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels.INSTANCE);

        // the player left our view - drop the profile so the map does not grow forever
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents.ENTITY_UNLOAD.register(
            (entity, world) -> {
                if (entity instanceof net.minecraft.world.entity.player.Player player) {
                    // never our own: a respawn or a change of dimension unloads the old body
                    // of this very player, and the server sends the profile only on join -
                    // forgetting it here left the new body with a vanilla hitbox and no looks
                    var self = net.minecraft.client.Minecraft.getInstance().getUser().getProfileId();
                    if (player.getUUID().equals(self)) return;
                    ClientVisuals.forget(player.getUUID());
                }
            });

        net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry.registerModelLayer(
            VisualParts.SKIN_LAYER, VisualParts::skinMesh);
        net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry.registerModelLayer(
            VisualParts.PROP_LAYER, VisualParts::propMesh);
        net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry.registerModelLayer(
            VisualParts.BODY_LAYER, VisualParts::bodyMesh);
        net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry.registerModelLayer(
            VisualParts.DETAIL_LAYER, VisualParts::detailMesh);

        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT
            .register((entityType, renderer, helper, context) -> {
                if (!(renderer instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer)) return;
                // the callback hands us a raw RenderLayerParent; the instanceof above is what
                // guarantees the player type, so the unchecked cast is the only way through
                @SuppressWarnings("unchecked")
                net.minecraft.client.renderer.entity.RenderLayerParent<
                    net.minecraft.client.player.AbstractClientPlayer,
                    net.minecraft.client.model.PlayerModel<
                        net.minecraft.client.player.AbstractClientPlayer>> parent =
                    (net.minecraft.client.renderer.entity.RenderLayerParent<
                        net.minecraft.client.player.AbstractClientPlayer,
                        net.minecraft.client.model.PlayerModel<
                            net.minecraft.client.player.AbstractClientPlayer>>) renderer;
                helper.register(new VisualPartsLayer(
                    parent,
                    context.bakeLayer(VisualParts.SKIN_LAYER),
                    context.bakeLayer(VisualParts.PROP_LAYER),
                    context.bakeLayer(VisualParts.BODY_LAYER),
                    context.bakeLayer(VisualParts.DETAIL_LAYER)));
            });
    }
}
