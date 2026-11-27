package org.origins_yggdrasil.yggdrasil_origins.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientClasses;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags;

/**
 * Renders a compact, crisp origin crest icon right before a player's overhead nickname.
 * <p>
 * Called exclusively from {@code PlayerNameplateMixin} inside {@code PlayerRenderer.renderNameTag},
 * so it automatically obeys every vanilla nameplate visibility rule (distance, invisibility,
 * F1 HUD hide, scoreboard team visibility, sneaking height, and {@code BELOW_NAME} offset) and
 * never renders when the player's nickname itself is hidden.
 */
public final class NameplateOriginBadge {

    private static final double MAX_DIST_SQR = 4096.0;
    private static final ResourceLocation ORIGIN_LAYER =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "origin");
    private static final float BOX_SIZE = 10.0F;
    private static final float GAP_TO_NAME = 2.5F;
    private static final float BORDER_THICKNESS = 0.65F;
    private static final float ICON_SIZE = 8.4F;
    private static final int DEFAULT_BORDER_RGB = 0xD4B876;
    private static final int BACKDROP_RGB = 0x0B0D16;

    private NameplateOriginBadge() { }

    public static void render(AbstractClientPlayer player, Component displayName, PoseStack poseStack,
                              MultiBufferSource buffer, int packedLight, float partialTick,
                              EntityRenderDispatcher dispatcher, Font font) {
        if (!ClientFlags.nameplateIconsServer || !YggdrasilOrigins.config().showNameplateIcons) return;
        if (ClientVisuals.previewing() || player.isSpectator()) return;
        if (dispatcher.distanceToSqr(player) > MAX_DIST_SQR) return;

        Vec3 attachment = player.getAttachments().getNullable(
            EntityAttachment.NAME_TAG, 0, player.getViewYRot(partialTick));
        if (attachment == null) return;

        ClientClasses.ClassInfo info = resolveOriginInfo(player);
        if (info == null) return;
        ItemStack icon = info.icon();
        if (icon == null || icon.isEmpty()) return;

        Minecraft client = Minecraft.getInstance();
        boolean sneaking = player.isDiscrete();
        float sneakAlpha = sneaking ? 0.45F : 1.0F;
        int yOffset = "deadmau5".equals(displayName.getString()) ? -10 : 0;
        float halfNameW = font.width(displayName) / 2.0F;

        float x1 = -halfNameW - GAP_TO_NAME;
        float x0 = x1 - BOX_SIZE;
        float y0 = yOffset - 1.0F;
        float y1 = y0 + BOX_SIZE;

        poseStack.pushPose();
        poseStack.translate(attachment.x, attachment.y + 0.5, attachment.z);
        poseStack.mulPose(dispatcher.cameraOrientation());
        poseStack.scale(0.025F, -0.025F, 0.025F);

        float bgSetting = client.options.getBackgroundOpacity(0.25F);
        if (bgSetting > 0.01F) {
            Matrix4f mat = poseStack.last().pose();
            VertexConsumer vc = buffer.getBuffer(RenderType.textBackground());

            float bgA = Math.min(0.75F, bgSetting * 1.45F) * sneakAlpha;
            float br = ((BACKDROP_RGB >> 16) & 0xFF) / 255.0F;
            float bg = ((BACKDROP_RGB >> 8) & 0xFF) / 255.0F;
            float bb = (BACKDROP_RGB & 0xFF) / 255.0F;
            fillQuad(vc, mat, x0, y0, x1, y1, 0.0F, br, bg, bb, bgA, packedLight);

            int tint = info.visual().tint();
            int borderRgb = (tint == 0xFFFFFF || tint == 0) ? DEFAULT_BORDER_RGB : tint;
            float r = ((borderRgb >> 16) & 0xFF) / 255.0F;
            float g = ((borderRgb >> 8) & 0xFF) / 255.0F;
            float b = (borderRgb & 0xFF) / 255.0F;
            float borderA = 0.78F * sneakAlpha;
            float t = BORDER_THICKNESS;
            float bz = 0.02F;

            // Crisp 4-edge hairline crest frame
            fillQuad(vc, mat, x0, y0, x1, y0 + t, bz, r, g, b, borderA, packedLight);
            fillQuad(vc, mat, x0, y1 - t, x1, y1, bz, r, g, b, borderA, packedLight);
            fillQuad(vc, mat, x0, y0 + t, x0 + t, y1 - t, bz, r, g, b, borderA, packedLight);
            fillQuad(vc, mat, x1 - t, y0 + t, x1, y1 - t, bz, r, g, b, borderA, packedLight);
        }

        ItemRenderer itemRenderer = client.getItemRenderer();
        BakedModel model = itemRenderer.getModel(icon, player.level(), player, player.getId());
        float zLift = model.isGui3d() ? 2.8F : 0.65F;

        poseStack.pushPose();
        poseStack.translate((x0 + x1) * 0.5F, (y0 + y1) * 0.5F, zLift);
        // Net world scale flips Y back upright (+1 determinant: correct front faces and normals)
        poseStack.scale(ICON_SIZE, -ICON_SIZE, ICON_SIZE);
        itemRenderer.renderStatic(icon, ItemDisplayContext.GUI, packedLight, OverlayTexture.NO_OVERLAY,
            poseStack, buffer, player.level(), player.getId());
        poseStack.popPose();

        poseStack.popPose();
    }

    private static ClientClasses.ClassInfo resolveOriginInfo(AbstractClientPlayer player) {
        ResourceLocation originId = ClientVisuals.originOf(player.getUUID());
        if (originId == null) {
            Minecraft client = Minecraft.getInstance();
            if (client.player != null && client.player.getUUID().equals(player.getUUID())) {
                originId = ClientClasses.chosen(ORIGIN_LAYER).orElseGet(() -> {
                    var layers = ClientClasses.layers();
                    return layers.isEmpty() ? null : ClientClasses.chosen(layers.get(0).id()).orElse(null);
                });
            }
        }
        return ClientClasses.findById(originId).orElse(null);
    }

    /** Emits a CCW front-facing quad in nametag coordinates (+X right, +Y down, +Z toward camera). */
    private static void fillQuad(VertexConsumer vc, Matrix4f mat,
                                 float x0, float y0, float x1, float y1, float z,
                                 float r, float g, float b, float a, int light) {
        vc.addVertex(mat, x0, y1, z).setColor(r, g, b, a).setLight(light);
        vc.addVertex(mat, x1, y1, z).setColor(r, g, b, a).setLight(light);
        vc.addVertex(mat, x1, y0, z).setColor(r, g, b, a).setLight(light);
        vc.addVertex(mat, x0, y0, z).setColor(r, g, b, a).setLight(light);
    }
}
