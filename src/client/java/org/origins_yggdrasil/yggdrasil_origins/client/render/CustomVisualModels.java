package org.origins_yggdrasil.yggdrasil_origins.client.render;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.ClientVisuals;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads and renders data-driven Blockbench visual parts from
 * {@code assets/<namespace>/visual_parts/*.json}.
 * <p>
 * Supports single-anchor parts as well as complete multi-anchor origin variants (e.g. skin-coloured
 * elf ears + metallic earrings on the head, or angel halo on the head + animated wings on the torso,
 * or dragon horns + tail + claws) from a single {@code .bbmodel}. Reloads live on {@code F3 + T}.
 */
public final class CustomVisualModels implements SimpleSynchronousResourceReloadListener {

    public static final CustomVisualModels INSTANCE = new CustomVisualModels();
    private static final Gson GSON = new Gson();
    private static final ResourceLocation FABRIC_ID =
        ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, "custom_visual_models");

    private volatile Map<String, CustomPart> models = Map.of();

    private CustomVisualModels() { }

    @Override
    public ResourceLocation getFabricId() {
        return FABRIC_ID;
    }

    public CustomPart get(String key) {
        if (key == null) return null;
        String low = key.trim().toLowerCase(Locale.ROOT);
        CustomPart direct = models.get(low);
        if (direct != null) return direct;
        int colon = low.indexOf(':');
        if (colon >= 0) return models.get(low.substring(colon + 1));
        return null;
    }

    public Set<String> keys() {
        return Collections.unmodifiableSet(models.keySet());
    }

    @Override
    public void onResourceManagerReload(ResourceManager manager) {
        RecolouredSkins.clear();
        Map<String, CustomPart> loaded = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, Resource> entry
                : manager.listResources("visual_parts", id -> id.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = entry.getKey();
            String path = file.getPath();
            String shortId = path.substring("visual_parts/".length(), path.length() - ".json".length())
                .toLowerCase(Locale.ROOT);
            try (InputStreamReader reader = new InputStreamReader(entry.getValue().open(), StandardCharsets.UTF_8)) {
                JsonObject json = GSON.fromJson(reader, JsonObject.class);
                if (json == null) continue;
                CustomPart part = parse(shortId, file.getNamespace(), json);
                if (part != null) {
                    loaded.put(shortId, part);
                    loaded.put(file.getNamespace() + ":" + shortId, part);
                }
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Failed to load custom Blockbench visual part {}: {}", file, e.toString());
            }
        }
        models = Map.copyOf(loaded);
        if (!models.isEmpty()) {
            YggdrasilOrigins.LOGGER.info("Loaded {} custom Blockbench visual part(s)", loaded.size() / 2);
        }
    }

    // ---------------------------------------------------------------- data model

    public enum HiddenBy { NONE, HELMET, CHEST, ELYTRA }

    public record BakedQuad(float[] x, float[] y, float[] z, float[] u, float[] v,
                            float nx, float ny, float nz) { }

    public record BakedCube(String name, float px, float py, float pz,
                            float rx, float ry, float rz, List<BakedQuad> quads) { }

    /**
     * A bone/group from Blockbench. Top-level groups may override the model's default anchor,
     * animation, armor hiding rule, skin-coloring, or full-bright flag so one {@code .bbmodel}
     * can carry an entire origin look (e.g. skin ears + metallic earrings, or head halo + body wings).
     * {@code overArmor} marks a group that sticks out of the armour named by {@code hiddenBy}
     * (JSON {@code over_armor}; guessed from the group name when the file does not say).
     */
    public record BakedGroup(String name, String side, VisualPart.Anchor anchor, CosmeticSlot slot,
                             HiddenBy hiddenBy, boolean overArmor, String animation, boolean skinColored,
                             boolean fullBright,
                             float px, float py, float pz, float rx, float ry, float rz,
                             List<BakedCube> cubes, List<BakedGroup> children) {

        public boolean visible(boolean helmet, boolean chest, boolean elytra) {
            // an elytra and a back part take the same place: that is not about armour
            if (hiddenBy == HiddenBy.ELYTRA && elytra) return false;
            VisualPart.Hide hide = switch (hiddenBy) {
                case HELMET -> VisualPart.Hide.HELMET;
                case CHEST -> VisualPart.Hide.CHEST;
                case ELYTRA, NONE -> VisualPart.Hide.NONE;
            };
            return PartsOverArmor.shown(anchor, hide, overArmor, helmet, chest);
        }

        /** True if this top-level group renders when equipping {@code targetSlot}. */
        public boolean matchesSlot(CosmeticSlot targetSlot) {
            if (targetSlot == null) return true;
            if (slot != null) return slot == targetSlot;
            // Universal arm group without explicit side renders on both left and right arm
            return anchor == VisualPart.Anchor.ARM && targetSlot.isArm() && side.isEmpty();
        }
    }

    public record CustomPart(String id, VisualPart.Anchor anchor, HiddenBy hiddenBy, String animation,
                             boolean glow, boolean fullBright, boolean skinColored, boolean detail,
                             boolean wholeSetOnly, String particle, float tintStrength,
                             ResourceLocation texture, ResourceLocation glowTexture,
                             List<BakedGroup> groups, EnumSet<CosmeticSlot> slots,
                             float preferredPreviewYaw) {

        public boolean hasSlot(CosmeticSlot slot) {
            return slot != null && slots.contains(slot);
        }

        public boolean hasHeadGroup()     { return slots.contains(CosmeticSlot.HEAD); }
        public boolean hasTorsoGroup()    { return slots.contains(CosmeticSlot.TORSO); }
        public boolean hasBackGroup()     { return slots.contains(CosmeticSlot.BACK); }
        public boolean hasRightArmGroup() { return slots.contains(CosmeticSlot.RIGHT_ARM); }
        public boolean hasLeftArmGroup()  { return slots.contains(CosmeticSlot.LEFT_ARM); }
        public boolean hasBodyGroup()     { return hasTorsoGroup() || hasBackGroup(); }
        public boolean hasArmGroup()      { return hasRightArmGroup() || hasLeftArmGroup(); }

        /** Returns the ideal turntable yaw for showcasing a specific slot (or the whole set if null). */
        public float preferredPreviewYaw(CosmeticSlot onlySlot) {
            if (onlySlot == null) return preferredPreviewYaw;
            return onlySlot.defaultPreviewYaw();
        }
    }

    // ---------------------------------------------------------------- parsing

    private static VisualPart.Anchor parseAnchor(String raw, VisualPart.Anchor fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "head" -> VisualPart.Anchor.HEAD;
            case "body", "torso" -> VisualPart.Anchor.BODY;
            case "arm", "arms" -> VisualPart.Anchor.ARM;
            default -> fallback;
        };
    }

    private static HiddenBy parseHidden(String raw, HiddenBy fallback) {
        if (raw == null || raw.isEmpty()) return fallback;
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "helmet", "head" -> HiddenBy.HELMET;
            case "chest", "chestplate" -> HiddenBy.CHEST;
            case "elytra", "back" -> HiddenBy.ELYTRA;
            case "none" -> HiddenBy.NONE;
            default -> fallback;
        };
    }

    private static CustomPart parse(String fallbackId, String namespace, JsonObject json) {
        String id = str(json, "id", fallbackId).toLowerCase(Locale.ROOT);
        VisualPart.Anchor anchor = parseAnchor(str(json, "anchor", "body"), VisualPart.Anchor.BODY);
        HiddenBy hiddenBy = parseHidden(str(json, "hidden_by", "none"), HiddenBy.NONE);
        Boolean overArmor = optBool(json, "over_armor");
        String animation = str(json, "animation", "none").toLowerCase(Locale.ROOT);
        boolean glow = bool(json, "glow", false);
        boolean fullBright = bool(json, "full_bright", false);
        boolean skinColored = bool(json, "skin_colored", false);
        boolean detail = bool(json, "detail", false);
        boolean wholeSetOnly = bool(json, "whole_set_only", false) || bool(json, "indivisible", false);
        String particle = str(json, "particle", "").trim().toLowerCase(Locale.ROOT);
        float tintStrength = Mth.clamp(flt(json, "tint_strength", fullBright ? 1.0F : 0.5F), 0.0F, 1.0F);

        ResourceLocation texture = ResourceLocation.tryParse(
            str(json, "texture", namespace + ":textures/visual_parts/" + id + ".png"));
        if (texture == null) {
            texture = ResourceLocation.fromNamespaceAndPath(namespace, "textures/visual_parts/" + id + ".png");
        }
        ResourceLocation glowTexture = json.has("glow_texture")
            ? ResourceLocation.tryParse(json.get("glow_texture").getAsString())
            : null;

        float texW = Math.max(1.0F, flt(json, "texture_width", 64.0F));
        float texH = Math.max(1.0F, flt(json, "texture_height", 64.0F));

        List<BakedGroup> groups = new ArrayList<>();
        if (json.has("groups") && json.get("groups").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("groups")) {
                if (!el.isJsonObject()) continue;
                groups.add(parseGroup(el.getAsJsonObject(), texW, texH, anchor, hiddenBy, overArmor,
                    false, animation, skinColored, fullBright));
            }
        }
        if (groups.isEmpty()) return null;

        List<BakedGroup> immutableGroups = List.copyOf(groups);
        EnumSet<CosmeticSlot> slots = EnumSet.noneOf(CosmeticSlot.class);
        float frontWeight = 0.0F;
        float backWeight = 0.0F;
        float armWeight = 0.0F;
        for (BakedGroup g : immutableGroups) {
            if (g.slot() != null) {
                slots.add(g.slot());
            } else if (g.anchor() == VisualPart.Anchor.ARM) {
                slots.add(CosmeticSlot.RIGHT_ARM);
                slots.add(CosmeticSlot.LEFT_ARM);
            }
            float[] stats = measureGroupZ(g, 0.0F);
            if (g.anchor() == VisualPart.Anchor.ARM) {
                armWeight += stats[0] + stats[1] + stats[2];
            } else {
                frontWeight += stats[0];
                backWeight += stats[1];
            }
        }
        float preferredYaw;
        if (backWeight > 0.35F && backWeight >= frontWeight * 1.35F) {
            preferredYaw = 152.0F;
        } else if (slots.contains(CosmeticSlot.RIGHT_ARM) && !slots.contains(CosmeticSlot.LEFT_ARM)
                && armWeight > (frontWeight + backWeight) * 0.85F) {
            preferredYaw = 68.0F;
        } else if (slots.contains(CosmeticSlot.LEFT_ARM) && !slots.contains(CosmeticSlot.RIGHT_ARM)
                && armWeight > (frontWeight + backWeight) * 0.85F) {
            preferredYaw = 292.0F;
        } else if ((slots.contains(CosmeticSlot.RIGHT_ARM) || slots.contains(CosmeticSlot.LEFT_ARM))
                && armWeight > (frontWeight + backWeight) * 0.85F) {
            preferredYaw = 40.0F;
        } else {
            preferredYaw = 24.0F;
        }

        return new CustomPart(id, anchor, hiddenBy, animation, glow, fullBright, skinColored,
            detail, wholeSetOnly, particle, tintStrength, texture, glowTexture, immutableGroups, slots, preferredYaw);
    }

    /** Infers TORSO (body front) vs BACK for legacy BODY-anchored groups without an explicit JSON {@code slot}. */
    private static CosmeticSlot inferBodySlot(String name, float[] zStats, float[] zBounds) {
        String low = name == null ? "" : name.toLowerCase(Locale.ROOT);
        boolean wraps = zBounds[0] < -1.45F / 16.0F && zBounds[1] > 1.45F / 16.0F;
        if (wraps) {
            if (low.contains("cape") || low.contains("cloak") || low.contains("cowl")
                    || low.contains("pack") || low.contains("quiver") || low.contains("wing")
                    || low.contains("tail") || low.contains("spine") || low.contains("back")
                    || low.contains("dorsal") || low.contains("carapace") || low.contains("vane")
                    || low.contains("streamer") || low.contains("tendril")) {
                return CosmeticSlot.BACK;
            }
            return CosmeticSlot.TORSO;
        }
        if (zStats[1] > zStats[0] * 1.05F) return CosmeticSlot.BACK;
        if (zStats[0] > zStats[1] * 1.05F) return CosmeticSlot.TORSO;
        float mid = (zBounds[0] + zBounds[1]) * 0.5F;
        if (mid > 0.35F / 16.0F) return CosmeticSlot.BACK;
        if (mid < -0.35F / 16.0F) return CosmeticSlot.TORSO;
        return (low.contains("back") || low.contains("wing") || low.contains("tail")
                || low.contains("cape") || low.contains("cloak") || low.contains("pack")
                || low.contains("quiver") || low.contains("spine"))
            ? CosmeticSlot.BACK : CosmeticSlot.TORSO;
    }

    private static float[] measureGroupZBounds(BakedGroup g, float parentZ) {
        float gz = parentZ + g.pz();
        float mn = Float.POSITIVE_INFINITY;
        float mx = Float.NEGATIVE_INFINITY;
        for (BakedCube c : g.cubes()) {
            float cz = gz + c.pz();
            for (BakedQuad q : c.quads()) {
                for (float qz : q.z()) {
                    float v = cz + qz;
                    if (v < mn) mn = v;
                    if (v > mx) mx = v;
                }
            }
        }
        for (BakedGroup ch : g.children()) {
            float[] b = measureGroupZBounds(ch, gz);
            if (b[0] < mn) mn = b[0];
            if (b[1] > mx) mx = b[1];
        }
        if (mn > mx) return new float[]{gz, gz};
        return new float[]{mn, mx};
    }

    /**
     * Estimates front (-Z), back (+Z), and neutral mass of a baked group in block-units so the
     * customisation gallery can automatically present back-centric skins (wings, quivers, cloaks,
     * carapaces, dorsal spines) from a flattering 3/4 rear angle.
     */
    private static float[] measureGroupZ(BakedGroup g, float parentZ) {
        float gz = parentZ + g.pz();
        float front = 0.0F;
        float back = 0.0F;
        float mid = 0.0F;
        for (BakedCube c : g.cubes()) {
            float cz = gz + c.pz();
            float minZ = Float.POSITIVE_INFINITY;
            float maxZ = Float.NEGATIVE_INFINITY;
            for (BakedQuad q : c.quads()) {
                for (float qz : q.z()) {
                    if (qz < minZ) minZ = qz;
                    if (qz > maxZ) maxZ = qz;
                }
            }
            float centerZ = (minZ <= maxZ) ? cz + (minZ + maxZ) * 0.5F : cz;
            float w = Math.max(0.25F, c.quads().size() * 0.25F);
            if (centerZ > 1.2F / 16.0F) {
                back += w * (1.0F + Math.min(2.0F, centerZ * 4.0F));
            } else if (centerZ < -1.0F / 16.0F) {
                front += w * (1.0F + Math.min(2.0F, -centerZ * 4.0F));
            } else {
                mid += w;
            }
        }
        for (BakedGroup child : g.children()) {
            float[] ch = measureGroupZ(child, gz);
            front += ch[0];
            back += ch[1];
            mid += ch[2];
        }
        return new float[]{front, back, mid};
    }

    private static BakedGroup parseGroup(JsonObject json, float texW, float texH,
                                         VisualPart.Anchor parentAnchor, HiddenBy parentHidden,
                                         Boolean statedOverArmor, boolean parentOverArmor,
                                         String parentAnim, boolean parentSkin, boolean parentFullBright) {
        String name = str(json, "name", "group");
        String side = json.has("side") ? str(json, "side", "") : "";
        VisualPart.Anchor anchor = json.has("anchor")
            ? parseAnchor(str(json, "anchor", ""), parentAnchor) : parentAnchor;
        HiddenBy hiddenBy = json.has("hidden_by")
            ? parseHidden(str(json, "hidden_by", ""), parentHidden) : parentHidden;
        // stated in the file (here or above) wins; otherwise a horn, an ear or a fin sticks out
        Boolean stated = json.has("over_armor") ? optBool(json, "over_armor") : statedOverArmor;
        boolean overArmor = stated != null ? stated
            : parentOverArmor || PartsOverArmor.protrudingName(name);
        String anim = json.has("animation")
            ? str(json, "animation", parentAnim).toLowerCase(Locale.ROOT) : parentAnim;
        boolean skin = json.has("skin_colored") ? bool(json, "skin_colored", parentSkin) : parentSkin;
        boolean bright = json.has("full_bright") ? bool(json, "full_bright", parentFullBright) : parentFullBright;
        float uvW = skin ? 64.0F : texW;
        float uvH = skin ? 64.0F : texH;

        float[] pivot = vec3(json, "pivot");
        float[] rot = vec3(json, "rotation");
        List<BakedCube> cubes = new ArrayList<>();
        if (json.has("cubes") && json.get("cubes").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("cubes")) {
                if (!el.isJsonObject()) continue;
                cubes.add(parseCube(el.getAsJsonObject(), uvW, uvH));
            }
        }
        List<BakedGroup> children = new ArrayList<>();
        if (json.has("children") && json.get("children").isJsonArray()) {
            for (JsonElement el : json.getAsJsonArray("children")) {
                if (!el.isJsonObject()) continue;
                children.add(parseGroup(el.getAsJsonObject(), texW, texH, anchor, hiddenBy,
                    stated, overArmor, anim, skin, bright));
            }
        }
        CosmeticSlot explicitSlot = json.has("slot") ? CosmeticSlot.parse(str(json, "slot", "")) : null;
        BakedGroup temp = new BakedGroup(name, side, anchor, explicitSlot, hiddenBy, overArmor, anim, skin, bright,
            pivot[0] / 16.0F, pivot[1] / 16.0F, pivot[2] / 16.0F,
            rot[0], rot[1], rot[2], List.copyOf(cubes), List.copyOf(children));
        if (explicitSlot != null) return temp;

        CosmeticSlot resolved = switch (anchor) {
            case HEAD -> CosmeticSlot.HEAD;
            case BODY -> inferBodySlot(name, measureGroupZ(temp, 0.0F), measureGroupZBounds(temp, 0.0F));
            case ARM  -> "right".equalsIgnoreCase(side) ? CosmeticSlot.RIGHT_ARM
                       : "left".equalsIgnoreCase(side)  ? CosmeticSlot.LEFT_ARM
                       : null;
        };
        return new BakedGroup(name, side, anchor, resolved, hiddenBy, overArmor, anim, skin, bright,
            temp.px(), temp.py(), temp.pz(), temp.rx(), temp.ry(), temp.rz(),
            temp.cubes(), temp.children());
    }

    private static BakedCube parseCube(JsonObject json, float texW, float texH) {
        String name = str(json, "name", "cube");
        float[] from = vec3(json, "from");
        float[] to = vec3(json, "to");
        float[] pivot = vec3(json, "pivot");
        float[] rot = vec3(json, "rotation");
        float inf = flt(json, "inflate", 0.0F);

        float x0 = (Math.min(from[0], to[0]) - inf) / 16.0F;
        float x1 = (Math.max(from[0], to[0]) + inf) / 16.0F;
        float y0 = (Math.min(from[1], to[1]) - inf) / 16.0F;
        float y1 = (Math.max(from[1], to[1]) + inf) / 16.0F;
        float z0 = (Math.min(from[2], to[2]) - inf) / 16.0F;
        float z1 = (Math.max(from[2], to[2]) + inf) / 16.0F;

        List<BakedQuad> quads = new ArrayList<>(6);
        JsonObject faces = json.has("faces") && json.get("faces").isJsonObject()
            ? json.getAsJsonObject("faces") : null;
        if (faces != null) {
            addFace(quads, faces, "north", texW, texH,
                new float[]{x0, x1, x1, x0}, new float[]{y0, y0, y1, y1}, new float[]{z0, z0, z0, z0}, 0, 0, -1);
            addFace(quads, faces, "south", texW, texH,
                new float[]{x1, x0, x0, x1}, new float[]{y0, y0, y1, y1}, new float[]{z1, z1, z1, z1}, 0, 0, 1);
            addFace(quads, faces, "east", texW, texH,
                new float[]{x0, x0, x0, x0}, new float[]{y0, y0, y1, y1}, new float[]{z1, z0, z0, z1}, -1, 0, 0);
            addFace(quads, faces, "west", texW, texH,
                new float[]{x1, x1, x1, x1}, new float[]{y0, y0, y1, y1}, new float[]{z0, z1, z1, z0}, 1, 0, 0);
            addFace(quads, faces, "up", texW, texH,
                new float[]{x1, x0, x0, x1}, new float[]{y0, y0, y0, y0}, new float[]{z1, z1, z0, z0}, 0, -1, 0);
            addFace(quads, faces, "down", texW, texH,
                new float[]{x1, x0, x0, x1}, new float[]{y1, y1, y1, y1}, new float[]{z0, z0, z1, z1}, 0, 1, 0);
        }

        return new BakedCube(name, pivot[0] / 16.0F, pivot[1] / 16.0F, pivot[2] / 16.0F,
            rot[0], rot[1], rot[2], List.copyOf(quads));
    }

    private static void addFace(List<BakedQuad> out, JsonObject faces, String key,
                                float texW, float texH, float[] xs, float[] ys, float[] zs,
                                float nx, float ny, float nz) {
        if (!faces.has(key) || !faces.get(key).isJsonObject()) return;
        JsonObject f = faces.getAsJsonObject(key);
        if (!f.has("uv") || !f.get("uv").isJsonArray()) return;
        JsonArray uv = f.getAsJsonArray("uv");
        if (uv.size() < 4) return;
        float rawU0 = uv.get(0).getAsFloat();
        float rawV0 = uv.get(1).getAsFloat();
        float rawU1 = uv.get(2).getAsFloat();
        float rawV1 = uv.get(3).getAsFloat();
        // Micro-inset UVs inward so OpenGL edge rounding / mipmaps never sample transparent atlas padding
        float padU = Math.abs(rawU1 - rawU0) >= 0.5F ? 0.03F : 0.0F;
        float padV = Math.abs(rawV1 - rawV0) >= 0.5F ? 0.03F : 0.0F;
        float u0 = (rawU0 < rawU1 ? rawU0 + padU : rawU0 - padU) / texW;
        float v0 = (rawV0 < rawV1 ? rawV0 + padV : rawV0 - padV) / texH;
        float u1 = (rawU0 < rawU1 ? rawU1 - padU : rawU1 + padU) / texW;
        float v1 = (rawV0 < rawV1 ? rawV1 - padV : rawV1 + padV) / texH;
        int rot = f.has("rotation") ? Math.floorMod(f.get("rotation").getAsInt(), 360) : 0;
        float[] us = {u0, u1, u1, u0};
        float[] vs = {v0, v0, v1, v1};
        int shift = rot / 90;
        if (shift != 0) {
            float[] ru = new float[4];
            float[] rv = new float[4];
            for (int i = 0; i < 4; i++) {
                int src = (i + shift) & 3;
                ru[i] = us[src];
                rv[i] = vs[src];
            }
            us = ru;
            vs = rv;
        }
        out.add(new BakedQuad(xs, ys, zs, us, vs, nx, ny, nz));
    }

    // ---------------------------------------------------------------- rendering

    /** Renders all top-level groups of a custom part attached to their respective player model bones. */
    public static void renderOnPlayer(CustomPart part, PlayerModel<AbstractClientPlayer> model,
                                      PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                      int originTint, float pulse, AbstractClientPlayer player,
                                      float age, float limbSwing, float limbSwingAmount,
                                      float partialTick, boolean details, boolean helmet,
                                      boolean chest, boolean elytra) {
        renderOnPlayer(part, null, model, pose, buffers, light, overlay,
            originTint, VisualStyle.NO_TINT, pulse, player, age, limbSwing, limbSwingAmount,
            partialTick, details, helmet, chest, elytra);
    }

    /**
     * Renders top-level groups of a custom part, optionally filtered to a single granular
     * {@link CosmeticSlot} ({@code HEAD}, {@code TORSO}, {@code BACK}, {@code RIGHT_ARM}, or
     * {@code LEFT_ARM}) for Dota-style per-slot skin mixing, in the colour the player picked
     * for that slot ({@code skinTint}, {@link VisualStyle#NO_TINT} for the skin's own colours).
     */
    public static void renderOnPlayer(CustomPart part, CosmeticSlot onlySlot,
                                      PlayerModel<AbstractClientPlayer> model,
                                      PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                      int originTint, int skinTint, float pulse, AbstractClientPlayer player,
                                      float age, float limbSwing, float limbSwingAmount,
                                      float partialTick, boolean details, boolean helmet,
                                      boolean chest, boolean elytra) {
        if (part.detail() && !details) return;
        int count = part.groups().size();
        for (int i = 0; i < count; i++) {
            BakedGroup group = part.groups().get(i);
            if (onlySlot != null && !group.matchesSlot(onlySlot)) continue;
            if (!group.visible(helmet, chest, elytra)) continue;
            switch (group.anchor()) {
                case HEAD -> {
                    pose.pushPose();
                    model.head.translateAndRotate(pose);
                    renderTopGroup(part, group, i, count, pose, buffers, light, overlay,
                        originTint, skinTint, pulse, player, age, limbSwing, limbSwingAmount, partialTick);
                    pose.popPose();
                }
                case BODY -> {
                    pose.pushPose();
                    model.body.translateAndRotate(pose);
                    renderTopGroup(part, group, i, count, pose, buffers, light, overlay,
                        originTint, skinTint, pulse, player, age, limbSwing, limbSwingAmount, partialTick);
                    pose.popPose();
                }
                case ARM -> {
                    boolean slim = VisualPartsLayer.slimArms(player);
                    boolean drawRight = (onlySlot == null || onlySlot == CosmeticSlot.RIGHT_ARM)
                        && (group.side().isEmpty() || "right".equalsIgnoreCase(group.side()));
                    boolean drawLeft = (onlySlot == null || onlySlot == CosmeticSlot.LEFT_ARM)
                        && (group.side().isEmpty() || "left".equalsIgnoreCase(group.side()));
                    if (drawRight) {
                        pose.pushPose();
                        model.rightArm.translateAndRotate(pose);
                        applyArmFit(pose, false, slim, chest);
                        renderTopGroup(part, group, i, count, pose, buffers, light, overlay,
                            originTint, skinTint, pulse, player, age, limbSwing, limbSwingAmount, partialTick);
                        pose.popPose();
                    }
                    if (drawLeft) {
                        pose.pushPose();
                        model.leftArm.translateAndRotate(pose);
                        applyArmFit(pose, true, slim, chest);
                        renderTopGroup(part, group, i, count, pose, buffers, light, overlay,
                            originTint, skinTint, pulse, player, age, limbSwing, limbSwingAmount, partialTick);
                        pose.popPose();
                    }
                }
            }
        }
    }

    /**
     * Fits wide-authored arm models onto slim (Alex) arms without stabbing into the torso or
     * floating off the outer edge: scales X by 0.75 around the inner shoulder plane (+-1/16),
     * mapping wide [-3,+1] cleanly onto slim [-2,+1].
     */
    public static void applyArmFit(PoseStack pose, boolean left, boolean slim, boolean chest) {
        if (chest) {
            pose.translate((left ? 0.5F : -0.5F) / 16.0F, 0.0F, 0.0F);
        } else if (slim) {
            float inner = (left ? -1.0F : 1.0F) / 16.0F;
            pose.translate(inner, 0.0F, 0.0F);
            pose.scale(0.75F, 1.0F, 1.0F);
            pose.translate(-inner, 0.0F, 0.0F);
        }
    }

    /** Renders ARM-anchored groups onto the first-person arm with smooth real-time glow pulse and sway. */
    public static void renderArmFirstPerson(CustomPart part, PoseStack pose, MultiBufferSource buffers,
                                            int light, int overlay, int originTint,
                                            AbstractClientPlayer player, boolean left, boolean chest) {
        renderArmFirstPerson(part, pose, buffers, light, overlay, originTint, VisualStyle.NO_TINT,
            player, left, chest);
    }

    /** {@link #renderArmFirstPerson} in the colour the player picked for that arm's skin. */
    public static void renderArmFirstPerson(CustomPart part, PoseStack pose, MultiBufferSource buffers,
                                            int light, int overlay, int originTint, int skinTint,
                                            AbstractClientPlayer player, boolean left, boolean chest) {
        String wantedSide = left ? "left" : "right";
        float age = (net.minecraft.Util.getMillis() % 3_600_000L) / 50.0F;
        float pulse = 0.78F + 0.22F * (0.5F + 0.5F * Mth.sin(age * 0.08F));
        int count = part.groups().size();
        for (int i = 0; i < count; i++) {
            BakedGroup group = part.groups().get(i);
            if (group.anchor() != VisualPart.Anchor.ARM) continue;
            if (!group.visible(false, chest, false)) continue;
            if (!group.side().isEmpty() && !wantedSide.equals(group.side())) continue;
            renderTopGroup(part, group, i, count, pose, buffers, light, overlay,
                originTint, skinTint, pulse, player, age, 0.0F, 0.0F, 0.0F);
        }
    }

    private static void renderTopGroup(CustomPart part, BakedGroup group, int index, int count,
                                       PoseStack pose, MultiBufferSource buffers, int light, int overlay,
                                       int originTint, int skinTint, float pulse, AbstractClientPlayer player,
                                       float age, float limbSwing, float limbSwingAmount, float partialTick) {
        renderGroupNode(part, group, pose, buffers, light, overlay, originTint, skinTint, pulse,
            player, age, limbSwing, limbSwingAmount, partialTick, index, count, 0);
    }

    private static void renderGroupNode(CustomPart part, BakedGroup group, PoseStack pose,
                                        MultiBufferSource buffers, int light, int overlay,
                                        int originTint, int skinTint, float pulse, AbstractClientPlayer player,
                                        float age, float limbSwing, float limbSwingAmount,
                                        float partialTick, int index, int count, int depth) {
        pose.pushPose();
        pose.translate(group.px(), group.py(), group.pz());
        applyAnimation(group.animation(), group, pose, player, age, limbSwing, limbSwingAmount,
            partialTick, index, count, depth);
        if (group.rz() != 0.0F) pose.mulPose(Axis.ZP.rotation(group.rz()));
        if (group.ry() != 0.0F) pose.mulPose(Axis.YP.rotation(group.ry()));
        if (group.rx() != 0.0F) pose.mulPose(Axis.XP.rotation(group.rx()));

        if (!group.cubes().isEmpty()) {
            // a colour the player picked repaints the skin's own texture (pattern and shading stay);
            // parts drawn with the player's skin keep it
            boolean painted = skinTint != VisualStyle.NO_TINT && !group.skinColored();
            ResourceLocation tex = group.skinColored() ? player.getSkin().texture()
                : (painted ? RecolouredSkins.texture(part.texture(), skinTint) : part.texture());
            int tint = group.skinColored() || painted ? 0xFFFFFF : blendTint(originTint, part.tintStrength());
            int drawLight = group.fullBright() ? LightTexture.FULL_BRIGHT : light;
            int drawColor = 0xFF000000 | (group.fullBright() ? scaleRgb(tint, pulse) : tint);

            VertexConsumer base = buffers.getBuffer(RenderType.entityCutoutNoCull(tex));
            drawCubes(group.cubes(), pose, base, drawLight, overlay, drawColor, 0.0F);

            if (!group.skinColored() && !group.fullBright() && part.glow() && part.glowTexture() != null) {
                // the glowing details take the colour too, or a painted skin would still shine in its old one
                VertexConsumer lit = buffers.getBuffer(RenderType.entityCutoutNoCull(painted
                    ? RecolouredSkins.texture(part.glowTexture(), skinTint) : part.glowTexture()));
                int glowColor = 0xFF000000 | scaleRgb(0xFFFFFF, Math.min(1.0F, 0.85F + 0.15F * pulse));
                // Push emissive overlay slightly along each face normal to prevent depth Z-fighting
                drawCubes(group.cubes(), pose, lit, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, glowColor, 0.0025F);
            }
        }

        int chCount = group.children().size();
        for (int ci = 0; ci < chCount; ci++) {
            renderGroupNode(part, group.children().get(ci), pose, buffers, light, overlay, originTint,
                skinTint, pulse, player, age, limbSwing, limbSwingAmount, partialTick, ci, chCount, depth + 1);
        }
        pose.popPose();
    }

    private static void drawCubes(List<BakedCube> cubes, PoseStack pose, VertexConsumer consumer,
                                  int light, int overlay, int color, float normalOffset) {
        for (BakedCube cube : cubes) {
            pose.pushPose();
            if (cube.px() != 0.0F || cube.py() != 0.0F || cube.pz() != 0.0F) {
                pose.translate(cube.px(), cube.py(), cube.pz());
            }
            if (cube.rz() != 0.0F) pose.mulPose(Axis.ZP.rotation(cube.rz()));
            if (cube.ry() != 0.0F) pose.mulPose(Axis.YP.rotation(cube.ry()));
            if (cube.rx() != 0.0F) pose.mulPose(Axis.XP.rotation(cube.rx()));

            PoseStack.Pose last = pose.last();
            for (BakedQuad q : cube.quads()) {
                float ox = normalOffset * q.nx();
                float oy = normalOffset * q.ny();
                float oz = normalOffset * q.nz();
                for (int vi = 0; vi < 4; vi++) {
                    consumer.addVertex(last, q.x()[vi] + ox, q.y()[vi] + oy, q.z()[vi] + oz)
                        .setColor(color)
                        .setUv(q.u()[vi], q.v()[vi])
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(last, q.nx(), q.ny(), q.nz());
                }
            }
            pose.popPose();
        }
    }

    private static final java.util.Map<AbstractClientPlayer, float[]> WING_OPEN =
        new java.util.WeakHashMap<>();

    private static float easedWingOpen(AbstractClientPlayer player, float age) {
        float target = !player.onGround() ? 1.0F : 0.0F;
        float[] state = WING_OPEN.get(player);
        if (state == null) {
            WING_OPEN.put(player, new float[]{target, age});
            return target;
        }
        float ticks = Mth.clamp(age - state[1], 0.0F, 20.0F);
        state[1] = age;
        if (ticks > 0.0F) {
            state[0] += (target - state[0]) * (1.0F - (float) Math.pow(0.83, ticks));
            if (Math.abs(target - state[0]) < 0.004F) state[0] = target;
        }
        return state[0];
    }

    private static void applyAnimation(String anim, BakedGroup group, PoseStack pose,
                                       AbstractClientPlayer player, float age, float limbSwing,
                                       float limbSwingAmount, float partialTick, int index,
                                       int count, int depth) {
        if (anim == null || anim.equals("none")) return;
        String low = group.name().toLowerCase(Locale.ROOT);
        float side = low.contains("left") ? -1.0F : 1.0F;
        switch (anim) {
            case "bob" -> {
                if (depth == 0) {
                    pose.translate(0.0F, Mth.sin(age * 0.08F + index * 1.3F) * 0.5F / 16.0F, 0.0F);
                }
            }
            case "breathe" -> {
                if (depth == 0) {
                    float s = 1.0F + Mth.sin(age * 0.055F) * 0.02F;
                    pose.scale(s, s, s);
                }
            }
            case "sway" -> {
                float scale = depth > 0 ? 0.55F : 1.0F;
                pose.mulPose(Axis.ZP.rotation(Mth.sin(age * 0.065F + depth * 0.6F) * 0.06F * scale * side));
                pose.mulPose(Axis.XP.rotation(Mth.cos(limbSwing * 0.35F) * 0.07F * scale * limbSwingAmount));
            }
            case "spin" -> {
                if (depth == 0) {
                    pose.translate(0.0F, Mth.sin(age * 0.055F) * 0.45F / 16.0F, 0.0F);
                    pose.mulPose(Axis.YP.rotation((age * 0.025F) % ((float) Math.PI * 2.0F)));
                }
            }
            case "spin_z" -> {
                if (depth == 0) {
                    pose.translate(0.0F, Mth.sin(age * 0.055F) * 0.35F / 16.0F, 0.0F);
                    pose.mulPose(Axis.ZP.rotation((age * 0.018F) % ((float) Math.PI * 2.0F)));
                }
            }
            case "orbit" -> {
                if (depth == 0) {
                    float turn = age * 0.032F + index * ((float) Math.PI * 2.0F / Math.max(1, count));
                    pose.translate(Mth.cos(turn) * 1.6F / 16.0F,
                        Mth.sin(age * 0.07F + index * 1.7F) * 0.8F / 16.0F,
                        Mth.sin(turn) * 1.6F / 16.0F);
                    pose.mulPose(Axis.YP.rotation(-turn));
                }
            }
            case "flame" -> {
                if (depth == 0) {
                    float own = age * (0.16F + 0.02F * index) + index * 1.9F;
                    pose.translate(0.0F, -Math.abs(Mth.sin(own)) * 0.9F / 16.0F, 0.0F);
                    pose.mulPose(Axis.XP.rotation(Mth.sin(own * 0.8F) * 0.07F));
                }
            }
            case "ear_flick" -> {
                if (depth == 0) {
                    float phase = ((age + (side < 0 ? 37.0F : 0.0F)) % 95.0F) / 95.0F;
                    if (phase <= 0.07F) {
                        float f = Mth.sin(phase / 0.07F * (float) Math.PI);
                        pose.mulPose(Axis.ZP.rotation(-f * 0.20F * side));
                        pose.mulPose(Axis.XP.rotation(-f * 0.16F));
                    }
                }
            }
            case "wing_flap" -> {
                float open = easedWingOpen(player, age);
                float beat = Mth.sin(age * 0.22F) * (0.035F + 0.14F * open);
                if (depth == 0) {
                    pose.mulPose(Axis.ZP.rotation((Mth.lerp(open, -0.08F, 0.26F) + beat) * side));
                    pose.mulPose(Axis.YP.rotation(Mth.lerp(open, 0.18F, 0.04F) * side));
                    if (player.isCrouching()) pose.mulPose(Axis.XP.rotation(-0.28F));
                } else {
                    pose.mulPose(Axis.YP.rotation(Mth.lerp(open, 0.24F, 0.05F) * side));
                }
            }
            case "tail_wag" -> {
                float beat = age * (0.10F + limbSwingAmount * 0.40F) - depth * 0.55F;
                float amp = (0.10F + limbSwingAmount * 0.35F) * Math.max(0.55F, 1.0F - depth * 0.15F);
                pose.mulPose(Axis.YP.rotation(Mth.sin(beat) * amp));
                if (depth == 0 && player.isCrouching()) pose.mulPose(Axis.XP.rotation(-0.35F));
            }
            case "tail_whip" -> {
                float phase = ((age + 23.0F - depth * 2.0F) % 95.0F) / 95.0F;
                float snap = phase <= 0.07F ? Mth.sin(phase / 0.07F * (float) Math.PI) : 0.0F;
                pose.mulPose(Axis.YP.rotation(Mth.sin(age * 0.045F) * (0.09F + depth * 0.04F) + snap * (0.45F + depth * 0.22F)));
                if (depth == 0 && player.isCrouching()) pose.mulPose(Axis.XP.rotation(-0.35F));
            }
            case "tail_slither" -> {
                float beat = age * (0.07F + limbSwingAmount * 0.10F) - depth * 0.9F;
                pose.mulPose(Axis.YP.rotation(Mth.sin(beat) * (0.16F + depth * 0.05F + limbSwingAmount * 0.14F)));
                pose.mulPose(Axis.ZP.rotation(Mth.cos(beat) * 0.05F));
            }
            case "cape_swing" -> {
                if (depth == 0) {
                    if (ClientVisuals.previewing()) {
                        float runBillow = limbSwingAmount * 0.32F + (player.isCrouching() ? 0.24F : 0.0F);
                        pose.mulPose(Axis.XP.rotation(0.06F + runBillow + Mth.sin(age * 0.062F) * (0.04F + limbSwingAmount * 0.05F)));
                    } else {
                        double dx = Mth.lerp(partialTick, player.xCloakO, player.xCloak) - Mth.lerp(partialTick, player.xo, player.getX());
                        double dy = Mth.lerp(partialTick, player.yCloakO, player.yCloak) - Mth.lerp(partialTick, player.yo, player.getY());
                        double dz = Mth.lerp(partialTick, player.zCloakO, player.zCloak) - Mth.lerp(partialTick, player.zo, player.getZ());
                        float body = Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
                        float back = Mth.clamp((float) (dx * Mth.sin(body) + dz * (-Mth.cos(body))) * 100.0F, 0.0F, 140.0F);
                        float lift = Mth.clamp((float) dy * 10.0F, -6.0F, 30.0F) + (player.isCrouching() ? 22.0F : 0.0F);
                        pose.mulPose(Axis.XP.rotation((back * 0.45F + lift) * Mth.DEG_TO_RAD + Mth.sin(age * 0.06F) * 0.03F));
                    }
                }
            }
            case "stride_swing" -> {
                pose.mulPose(Axis.XP.rotation(Mth.cos(limbSwing * 0.45F) * 0.16F * limbSwingAmount));
                pose.mulPose(Axis.ZP.rotation(Mth.sin(age * 0.055F) * 0.03F));
            }
            default -> { }
        }
    }

    private static int blendTint(int rgb, float strength) {
        if (strength <= 0.001F || rgb == 0xFFFFFF) return 0xFFFFFF;
        int r = Math.round(Mth.lerp(strength, 255.0F, (rgb >> 16) & 0xFF));
        int g = Math.round(Mth.lerp(strength, 255.0F, (rgb >> 8) & 0xFF));
        int b = Math.round(Mth.lerp(strength, 255.0F, rgb & 0xFF));
        return (r << 16) | (g << 8) | b;
    }

    private static int scaleRgb(int rgb, float factor) {
        int r = Math.min(255, Math.max(0, Math.round(((rgb >> 16) & 0xFF) * factor)));
        int g = Math.min(255, Math.max(0, Math.round(((rgb >> 8) & 0xFF) * factor)));
        int b = Math.min(255, Math.max(0, Math.round((rgb & 0xFF) * factor)));
        return (r << 16) | (g << 8) | b;
    }

    // ---------------------------------------------------------------- JSON helpers

    private static String str(JsonObject json, String key, String def) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString() : def;
    }

    private static Boolean optBool(JsonObject json, String key) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsBoolean() : null;
    }

    private static boolean bool(JsonObject json, String key, boolean def) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsBoolean() : def;
    }

    private static float flt(JsonObject json, String key, float def) {
        return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsFloat() : def;
    }

    private static float[] vec3(JsonObject json, String key) {
        if (!json.has(key) || !json.get(key).isJsonArray()) return new float[]{0.0F, 0.0F, 0.0F};
        JsonArray a = json.getAsJsonArray(key);
        return new float[]{
            a.size() > 0 ? a.get(0).getAsFloat() : 0.0F,
            a.size() > 1 ? a.get(1).getAsFloat() : 0.0F,
            a.size() > 2 ? a.get(2).getAsFloat() : 0.0F
        };
    }
}
