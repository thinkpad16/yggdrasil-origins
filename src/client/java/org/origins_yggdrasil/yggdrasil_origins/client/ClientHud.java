package org.origins_yggdrasil.yggdrasil_origins.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.GuiIcons;
import org.origins_yggdrasil.yggdrasil_origins.client.gui.UiSounds;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ability bars and active conditional status pills beside the hotbar.
 * The server sends only changes; progress is filled in smoothly from world time.
 */
public final class ClientHud {

    private static final Gson GSON = new Gson();

    private static final int RGB_PANEL = 0x11131C;
    private static final int RGB_EDGE = 0x2E3344;
    private static final int RGB_GAIN = 0x7BE08A;
    private static final int RGB_COST = 0xF2807E;
    private static final int RGB_MIXED = 0xFFD479;
    private static final int RGB_COOL = 0x7FD1FF;

    /** kind: cooldown - until/length in world ticks; resource - value within min..max. */
    public record Bar(ResourceLocation id, String kind, long until, int length,
                      int value, int min, int max) {

        public Component label() {
            return Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".name");
        }
    }

    private static final List<Bar> BARS = new ArrayList<>();
    /** Conditional powers the server says are in force right now. */
    private static final List<ResourceLocation> MARKS = new ArrayList<>();
    /** Active cooldown expiry ticks (>= 2s) tracked to trigger a subtle ready cue on natural finish. */
    private static final Map<ResourceLocation, Long> TRACKED_COOLDOWNS = new HashMap<>();
    /** Last seen bar snapshot so fading ready cues still render even after server drops expired bars. */
    private static final Map<ResourceLocation, Bar> LAST_BARS = new HashMap<>();
    private static long lastReadySoundAt = 0L;

    private ClientHud() { }

    /** Returns true if the given conditional power is currently active on the local player. */
    public static boolean isMarkActive(ResourceLocation powerId) {
        return powerId != null && MARKS.contains(powerId);
    }

    public static void accept(String json) {
        try {
            parse(json);
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error(
                "Broken packet from server, keeping previous data: {}", e.toString());
        }
    }

    private static void parse(String json) {
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        if (root == null || !root.has("bars")) return;
        List<Bar> parsed = new ArrayList<>();
        for (var element : root.getAsJsonArray("bars")) {
            JsonObject bar = element.getAsJsonObject();
            parsed.add(new Bar(
                ResourceLocation.parse(bar.get("id").getAsString()),
                bar.get("kind").getAsString(),
                bar.has("until") ? bar.get("until").getAsLong() : 0L,
                bar.has("length") ? bar.get("length").getAsInt() : 0,
                bar.has("value") ? bar.get("value").getAsInt() : 0,
                bar.has("min") ? bar.get("min").getAsInt() : 0,
                bar.has("max") ? bar.get("max").getAsInt() : 1));
        }
        BARS.clear();
        BARS.addAll(parsed);
        MARKS.clear();
        if (root.has("marks")) {
            for (var element : root.getAsJsonArray("marks")) {
                MARKS.add(ResourceLocation.parse(element.getAsString()));
            }
        }
    }

    public static void clear() {
        BARS.clear();
        MARKS.clear();
        ANIMS.clear();
        MARK_ANIMS.clear();
        TRACKED_COOLDOWNS.clear();
        LAST_BARS.clear();
    }

    private static int alpha(int rgb, float a) {
        return (Mth.clamp((int) (a * 255f), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    /** Animation state of a bar or pill: client-only, disappears together with it. */
    private static final class Anim {
        private float alpha;
        private float fill = -1f;
        private float flash;
        private boolean readyCue;
        private boolean seen;
    }

    private static final Map<ResourceLocation, Anim> ANIMS = new HashMap<>();
    private static final Map<ResourceLocation, Anim> MARK_ANIMS = new HashMap<>();
    private static final float FADE_PER_TICK = 0.14f;

    public static void render(GuiGraphics graphics, float delta) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;
        var config = YggdrasilOrigins.config();
        if (!config.enableHud || minecraft.options.hideGui || minecraft.player.isSpectator()) {
            ANIMS.clear();
            MARK_ANIMS.clear();
            return;
        }

        long now = minecraft.level.getGameTime();
        List<Bar> visible = new ArrayList<>();
        for (Bar bar : BARS) {
            if (bar.kind().equals("cooldown")) {
                if (now >= bar.until()) continue;
                if (bar.length() >= 40) TRACKED_COOLDOWNS.put(bar.id(), bar.until());
            } else if (bar.kind().equals("resource") && bar.value() <= bar.min()) {
                continue;
            }
            visible.add(bar);
            LAST_BARS.put(bar.id(), bar);
        }

        // Fire a gentle ready cue when a tracked cooldown (>= 2s) naturally reaches zero
        boolean playReadySound = false;
        var trackedIt = TRACKED_COOLDOWNS.entrySet().iterator();
        while (trackedIt.hasNext()) {
            var entry = trackedIt.next();
            long until = entry.getValue();
            if (now < until) continue;
            trackedIt.remove();
            if (now - until <= 40L) {
                Anim anim = ANIMS.get(entry.getKey());
                if (anim != null) {
                    anim.flash = 1.0f;
                    anim.readyCue = true;
                    anim.alpha = Math.max(anim.alpha, 0.95f);
                }
                playReadySound = true;
            }
        }
        if (playReadySound) {
            long ms = Util.getMillis();
            if (ms - lastReadySoundAt >= 900L) {
                lastReadySoundAt = ms;
                UiSounds.ready();
            }
        }

        for (Anim anim : ANIMS.values()) anim.seen = false;
        for (Bar bar : visible) {
            Anim anim = ANIMS.computeIfAbsent(bar.id(), id -> new Anim());
            anim.seen = true;
            anim.readyCue = false;
        }
        List<Bar> drawn = new ArrayList<>(visible);
        for (var entry : ANIMS.entrySet()) {
            Anim anim = entry.getValue();
            if (anim.seen) continue;
            float fadeRate = anim.readyCue ? FADE_PER_TICK * 0.45f : FADE_PER_TICK;
            anim.alpha = Math.max(0f, anim.alpha - fadeRate * delta);
            if (anim.alpha > 0.01f) {
                Bar fading = fading(entry.getKey());
                if (fading != null) drawn.add(fading);
            }
        }
        ANIMS.entrySet().removeIf(entry -> !entry.getValue().seen && entry.getValue().alpha <= 0.01f);
        LAST_BARS.keySet().retainAll(ANIMS.keySet());

        // Active conditional power pills (Night Hunter, Bloodlust, Sunburn, Beaten Track...)
        List<ResourceLocation> drawnMarks = new ArrayList<>();
        if (config.showActiveMarks) {
            for (Anim anim : MARK_ANIMS.values()) anim.seen = false;
            for (ResourceLocation id : MARKS) {
                MARK_ANIMS.computeIfAbsent(id, k -> new Anim()).seen = true;
                drawnMarks.add(id);
            }
            for (var entry : MARK_ANIMS.entrySet()) {
                Anim anim = entry.getValue();
                if (anim.seen) continue;
                anim.alpha = Math.max(0f, anim.alpha - FADE_PER_TICK * delta);
                if (anim.alpha > 0.01f && !drawnMarks.contains(entry.getKey())) {
                    drawnMarks.add(entry.getKey());
                }
            }
            MARK_ANIMS.entrySet().removeIf(entry -> !entry.getValue().seen && entry.getValue().alpha <= 0.01f);
            // Sort buffs first, then mixed, then active curses at the bottom closest to eye-line
            drawnMarks.sort(java.util.Comparator.comparingInt(ClientClasses::powerSense).reversed());
        } else {
            MARK_ANIMS.clear();
        }

        if (drawn.isEmpty() && drawnMarks.isEmpty()) return;

        int width = 88;
        int height = 7;
        int row = height + 14;
        // Never overlap the offhand slot on the left of the hotbar when holding an offhand item
        boolean offhandOnLeft = !minecraft.player.getOffhandItem().isEmpty()
            && minecraft.player.getMainArm() == HumanoidArm.RIGHT;
        int x = graphics.guiWidth() / 2 - 91 - (offhandOnLeft ? 32 : 8) - width;
        if (x < 6) x = 6;

        int barsTop = graphics.guiHeight() - 28 - drawn.size() * row;
        int y = barsTop + 10;

        for (Bar bar : drawn) {
            Anim anim = ANIMS.get(bar.id());
            if (anim == null) continue;
            if (anim.seen) anim.alpha = Math.min(1f, anim.alpha + FADE_PER_TICK * delta);
            float in = easeOut(anim.alpha);

            float target;
            int color;
            int rightColor;
            String right;
            if (bar.kind().equals("cooldown")) {
                long left = bar.until() - now;
                target = bar.length() <= 0 ? 1f : 1f - Mth.clamp(left / (float) bar.length(), 0f, 1f);
                if (left <= 0 || anim.readyCue) {
                    color = RGB_GAIN;
                    rightColor = RGB_GAIN;
                    right = Component.translatable("hud.yggdrasil_origins.ready").getString();
                } else {
                    int sec = Math.max(1, (int) Math.ceil(left / 20.0));
                    color = sec <= 3 ? RGB_MIXED : RGB_COOL;
                    rightColor = sec <= 3 ? RGB_MIXED : RGB_COOL;
                    right = formatCooldown(sec);
                }
            } else {
                int span = Math.max(1, bar.max() - bar.min());
                target = Mth.clamp((bar.value() - bar.min()) / (float) span, 0f, 1f);
                color = RGB_MIXED;
                rightColor = RGB_MIXED;
                right = bar.value() + "/" + bar.max();
            }
            if (anim.fill < 0f) {
                anim.fill = target;
            } else if (bar.kind().equals("resource")) {
                anim.fill += (target - anim.fill) * Math.min(1f, 0.25f * delta);
                if (Math.abs(target - anim.fill) < 0.002f) anim.fill = target;
            } else {
                anim.fill = target;
            }
            float fill = anim.fill;
            if (bar.kind().equals("cooldown") && target > 0.985f) anim.flash = 1f;
            anim.flash = Math.max(0f, anim.flash - 0.06f * delta);

            String label = bar.label().getString();
            int rightWidth = minecraft.font.width(right);
            int labelMax = width - rightWidth - 4;
            if (minecraft.font.width(label) > labelMax) {
                label = minecraft.font.plainSubstrByWidth(label, Math.max(6, labelMax - 4)) + "…";
            }
            int textAlpha = (int) (0.94f * in * 255f);
            graphics.drawString(minecraft.font, label, x, y - 10, (textAlpha << 24) | 0xE0E5F2, true);
            graphics.drawString(minecraft.font, right, x + width - rightWidth, y - 10,
                (textAlpha << 24) | rightColor, true);

            // Sleek framed pill bar
            graphics.fill(x - 1, y, x + width + 1, y + height, alpha(0x05060C, 0.72f * in));
            graphics.fill(x, y - 1, x + width, y + height + 1, alpha(0x05060C, 0.72f * in));
            graphics.fill(x, y, x + width, y + height, alpha(RGB_PANEL, 0.92f * in));
            graphics.fill(x, y, x + width, y + 1, alpha(RGB_EDGE, 0.55f * in));
            int filled = (int) (width * fill);
            if (filled > 0) {
                graphics.fill(x, y, x + filled, y + height, alpha(color, 0.92f * in));
                graphics.fill(x, y, x + filled, y + 1, alpha(lighten(color), 0.92f * in));
                graphics.fill(x, y + height - 1, x + filled, y + height, alpha(darken(color), 0.78f * in));
                if (filled >= 3 && filled < width) {
                    graphics.fill(x + filled - 2, y, x + filled, y + height, alpha(0xFFFFFF, 0.45f * in));
                }
            }
            if (anim.flash > 0.01f) {
                graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1,
                    alpha(0xFFFFFF, 0.45f * anim.flash * in));
            }

            if (bar.kind().equals("resource")) {
                int span = Math.max(1, bar.max() - bar.min());
                if (span <= 12) {
                    for (int i = 1; i < span; i++) {
                        int tick = x + width * i / span;
                        graphics.fill(tick, y, tick + 1, y + height, alpha(0x05060C, 0.8f * in));
                    }
                }
            }
            y += row;
        }

        // Render active conditional status pills stacked cleanly above the bars
        if (!drawnMarks.isEmpty()) {
            int pillH = 16;
            int pillGap = 3;
            int maxPills = Math.min(drawnMarks.size(), 5);
            int overflow = Math.max(0, drawnMarks.size() - maxPills);
            int py = (drawn.isEmpty() ? graphics.guiHeight() - 28 : barsTop - 4) - maxPills * (pillH + pillGap);
            float dangerPulse = 0.5f + 0.5f * Mth.sin((Util.getMillis() % 1600L) / 1600f * (float) Math.PI * 2f);

            if (overflow > 0) {
                String more = "+" + overflow;
                int mw = minecraft.font.width(more) + 10;
                int mx = Math.max(6, x + width - mw);
                int my = py - 14;
                if (my >= 4) {
                    graphics.fill(mx + 1, my, mx + mw - 1, my + 12, alpha(RGB_PANEL, 0.86f));
                    graphics.fill(mx, my + 1, mx + mw, my + 11, alpha(RGB_PANEL, 0.86f));
                    graphics.fill(mx + 1, my, mx + mw - 1, my + 1, alpha(RGB_EDGE, 0.85f));
                    graphics.fill(mx + 1, my + 11, mx + mw - 1, my + 12, alpha(RGB_EDGE, 0.85f));
                    graphics.drawString(minecraft.font, more, mx + 5, my + 2, 0xE8CBD4FF, true);
                }
            }

            for (int i = 0; i < maxPills; i++) {
                ResourceLocation id = drawnMarks.get(i);
                Anim anim = MARK_ANIMS.get(id);
                if (anim == null) continue;
                if (anim.seen) anim.alpha = Math.min(1f, anim.alpha + FADE_PER_TICK * delta);
                float in = easeOut(anim.alpha);
                if (in <= 0.02f) continue;

                int sense = ClientClasses.powerSense(id);
                int accent = sense > 0 ? RGB_GAIN : sense < 0 ? RGB_COST : RGB_MIXED;
                String name = Component.translatable("power." + id.getNamespace() + "." + id.getPath() + ".name").getString();
                int maxTextW = width + 28;
                if (minecraft.font.width(name) > maxTextW) {
                    name = minecraft.font.plainSubstrByWidth(name, maxTextW - 5) + "…";
                }
                int pillW = Math.max(width, minecraft.font.width(name) + 25);
                int px = Math.max(6, x + width - pillW);
                int slide = (int) ((1f - in) * 6f);
                px -= slide;

                float borderBoost = sense < 0 ? (0.48f + 0.45f * dangerPulse) : 0.46f;
                // Rounded pill backdrop
                graphics.fill(px + 1, py, px + pillW - 1, py + pillH, alpha(RGB_PANEL, 0.88f * in));
                graphics.fill(px, py + 1, px + pillW, py + pillH - 1, alpha(RGB_PANEL, 0.88f * in));
                // Subtle sense tint wash + top sheen
                graphics.fill(px + 2, py + 1, px + pillW - 1, py + pillH - 1,
                    alpha(accent, (sense < 0 ? 0.11f + 0.06f * dangerPulse : 0.09f) * in));
                graphics.fill(px + 2, py + 1, px + pillW - 2, py + 2, alpha(0xFFFFFF, 0.05f * in));
                // Hairline frame + bright left accent bar
                graphics.fill(px + 1, py, px + pillW - 1, py + 1, alpha(accent, borderBoost * in));
                graphics.fill(px + 1, py + pillH - 1, px + pillW - 1, py + pillH, alpha(RGB_EDGE, 0.78f * in));
                graphics.fill(px, py + 1, px + 2, py + pillH - 1, alpha(accent, 0.96f * in));
                graphics.fill(px + pillW - 1, py + 1, px + pillW, py + pillH - 1, alpha(RGB_EDGE, 0.78f * in));

                // Crisp 9x9 pixel-art status badge inside subtle icon well
                int iconX = px + 5;
                int iconY = py + (pillH - 9) / 2;
                int iconCol = alpha(accent, 0.96f * in);
                graphics.fill(iconX - 1, iconY - 1, iconX + 10, iconY + 10, alpha(0x090B12, 0.48f * in));
                if (sense > 0) GuiIcons.badgeGain(graphics, iconX, iconY, iconCol);
                else if (sense < 0) GuiIcons.badgeWarn(graphics, iconX, iconY, iconCol);
                else GuiIcons.badgeMixed(graphics, iconX, iconY, iconCol);

                int textAlpha = (int) (0.96f * in * 255f);
                graphics.drawString(minecraft.font, name, px + 18, py + (pillH - 8) / 2,
                    (textAlpha << 24) | 0xEDF0F8, true);
                py += pillH + pillGap;
            }
        }
    }

    private static String formatCooldown(int seconds) {
        if (seconds >= 60) {
            return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        }
        return Component.translatable("hud.yggdrasil_origins.seconds", seconds).getString();
    }

    /** A bar no longer present in the data but still fading out. */
    private static Bar fading(ResourceLocation id) {
        Bar found = null;
        for (Bar bar : BARS) {
            if (bar.id().equals(id)) {
                found = bar;
                break;
            }
        }
        if (found == null) found = LAST_BARS.get(id);
        if (found == null) return null;
        return found.kind().equals("cooldown")
            ? new Bar(id, "cooldown", found.until(), found.length(), 0, 0, 1)
            : new Bar(id, "resource", 0L, 0, found.min(), found.min(), found.max());
    }

    private static float easeOut(float t) {
        float clamped = Mth.clamp(t, 0f, 1f);
        return 1f - (1f - clamped) * (1f - clamped);
    }

    private static int lighten(int rgb) {
        int r = Math.min(255, ((rgb >> 16) & 0xFF) + 60);
        int g = Math.min(255, ((rgb >> 8) & 0xFF) + 60);
        int b = Math.min(255, (rgb & 0xFF) + 60);
        return (r << 16) | (g << 8) | b;
    }

    private static int darken(int rgb) {
        int r = Math.max(0, ((rgb >> 16) & 0xFF) - 48);
        int g = Math.max(0, ((rgb >> 8) & 0xFF) - 48);
        int b = Math.max(0, (rgb & 0xFF) - 48);
        return (r << 16) | (g << 8) | b;
    }
}
