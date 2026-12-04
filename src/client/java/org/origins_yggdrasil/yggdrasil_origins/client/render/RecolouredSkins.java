package org.origins_yggdrasil.yggdrasil_origins.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Textures in the colours players picked for them (see {@link SkinRecolour}): custom skins, and
 * the sheet of standard parts. Each texture and colour is made once, on the render thread, and
 * kept while it is in use: the least recently drawn ones are freed past {@link #MOST}. A texture
 * that cannot be read is drawn in its own colours. Everything is dropped when resources reload,
 * so a resource pack's new texture is recoloured afresh.
 */
public final class RecolouredSkins {

    private RecolouredSkins() {
    }

    /** {@code pieces}: each piece of the sheet is measured on its own, not the sheet as a whole. */
    private record Key(ResourceLocation texture, int tint, boolean pieces) {
    }

    /** Plenty for a full server of players, each with five coloured slots. */
    private static final int MOST = 192;

    private static final Map<Key, ResourceLocation> MADE = new LinkedHashMap<>(32, 0.75F, true);
    private static final Set<Key> FAILED = new HashSet<>();

    /** {@code texture} in {@code tint}, or {@code texture} itself for no colour or when it cannot be made. */
    public static ResourceLocation texture(ResourceLocation texture, int tint) {
        return made(texture, tint, false);
    }

    /**
     * A sheet of many parts in {@code tint}, each part measured on its own so that each takes the
     * colour, light parts and dark ones alike; {@code texture} itself for no colour or on failure.
     */
    public static ResourceLocation pieces(ResourceLocation texture, int tint) {
        return made(texture, tint, true);
    }

    private static ResourceLocation made(ResourceLocation texture, int tint, boolean pieces) {
        if (texture == null || tint == VisualStyle.NO_TINT) return texture;
        Key key = new Key(texture, tint & 0xFFFFFF, pieces);
        ResourceLocation made = MADE.get(key);
        if (made != null) return made;
        if (FAILED.contains(key)) return texture;
        made = make(key);
        if (made == null) {
            FAILED.add(key);
            return texture;
        }
        MADE.put(key, made);
        trim();
        return made;
    }

    private static ResourceLocation make(Key key) {
        Minecraft mc = Minecraft.getInstance();
        Optional<Resource> resource = mc.getResourceManager().getResource(key.texture());
        if (resource.isEmpty()) return null;
        try (InputStream in = resource.get().open(); NativeImage source = NativeImage.read(in)) {
            int width = source.getWidth();
            int height = source.getHeight();
            // NativeImage pixels are ABGR; the recolouring reads 0xAARRGGBB
            int[] argb = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int abgr = source.getPixelRGBA(x, y);
                    argb[y * width + x] = (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
                }
            }
            float[] means = key.pieces() ? SkinRecolour.pieceBrightness(argb, width, height) : null;
            float mean = key.pieces() ? 1.0F : meanBrightness(argb);
            NativeImage out = new NativeImage(width, height, false);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int at = y * width + x;
                    int alpha = (argb[at] >>> 24) & 0xFF;
                    if (alpha == 0) {
                        out.setPixelRGBA(x, y, 0);
                        continue;
                    }
                    int painted = SkinRecolour.pixel(argb[at] & 0xFFFFFF, key.tint(), means != null ? means[at] : mean);
                    out.setPixelRGBA(x, y, (alpha << 24)
                        | ((painted & 0xFF) << 16) | (painted & 0xFF00) | ((painted >> 16) & 0xFF));
                }
            }
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID,
                "recoloured/" + key.texture().getNamespace() + "/" + key.texture().getPath()
                    + "/" + (key.pieces() ? "pieces_" : "") + String.format(Locale.ROOT, "%06x", key.tint()));
            mc.getTextureManager().register(id, new DynamicTexture(out));
            return id;
        } catch (Exception | LinkageError failed) {
            YggdrasilOrigins.LOGGER.warn("Could not recolour {}: it is drawn in its own colours", key.texture(), failed);
            return null;
        }
    }

    /** The mean brightness of the visible pixels; 1 when none is. */
    private static float meanBrightness(int[] argb) {
        double sum = 0.0D;
        int seen = 0;
        for (int c : argb) {
            if (((c >>> 24) & 0xFF) <= 16) continue;
            sum += SkinRecolour.luma((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF);
            seen++;
        }
        return seen == 0 ? 1.0F : (float) (sum / seen);
    }

    /** Frees the least recently drawn colours past {@link #MOST}. */
    private static void trim() {
        if (MADE.size() <= MOST) return;
        Iterator<Map.Entry<Key, ResourceLocation>> it = MADE.entrySet().iterator();
        while (MADE.size() > MOST && it.hasNext()) {
            ResourceLocation id = it.next().getValue();
            it.remove();
            Minecraft.getInstance().getTextureManager().release(id);
        }
    }

    /** Frees every recoloured texture: resources reloaded, so the sources may have changed. */
    public static void clear() {
        if (!MADE.isEmpty()) {
            var textures = Minecraft.getInstance().getTextureManager();
            for (ResourceLocation id : MADE.values()) textures.release(id);
            MADE.clear();
        }
        FAILED.clear();
    }
}
