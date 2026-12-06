package org.origins_yggdrasil.yggdrasil_origins;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Complete feature-toggle and modpack-author configuration: {@code config/yggdrasil_origins.json}.
 * <p>
 * Every subsystem can be toggled individually on or off, and every server-side setting is re-read
 * on {@code /reload} or {@code /ygg reload} (except {@code remove_vanilla_origins}, which registers
 * a built-in datapack at startup).
 */
public class YggdrasilOriginsConfig {

    private static Path configPath() {
        return FabricLoader.getInstance()
            .getConfigDir()
            .resolve(YggdrasilOrigins.MOD_ID + ".json");
    }

    private static final Gson GSON = new GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .setPrettyPrinting()
        .create();

    /** Inline documentation written into config/yggdrasil_origins.json on every load. */
    private static final String[] README = {
        "=== CORE SYSTEMS (server-authoritative, re-read on /reload) ===",
        "enable_powers: master toggle for all origin/path gameplay powers (attributes, passives, procs).",
        "  Set false for cosmetic/roleplay-only origins.",
        "enable_selection_prompt: auto-open the origin/path picker on first join and respawn.",
        "enable_paths_layer: enable the specialization path layer (yggdrasil_origins:path).",
        "enable_wardrobe: enable the 5-slot Dota-style Customisation Wardrobe (Step 3, K key, /ygg customise).",
        "enable_skins: enable unlockable 3D Blockbench custom skins (equipping, rendering, /ygg skin).",
        "enable_piece_by_piece_unlocks: allow unlocking & mixing individual slot pieces (skin@slot).",
        "  When false, skins are granted and equipped as complete sets only.",
        "enable_whole_only_sets: enforce indivisible Whole-Only sets (whole_set_only / /ygg skin mode).",
        "  When false, even Whole-Only sets can be mixed piece by piece.",
        "unlock_all_skins_by_default: treat every catalog skin as unlocked for all players (creative/sandbox).",
        "unlock_skins_in_creative: allow players in Creative mode to preview & equip every catalog skin freely",
        "  without altering their real Survival unlocks (default false for multiplayer safety).",
        "survival_skin_rewards: automatic cosmetic piece/set unlocks from vanilla Advancements & Boss kills.",
        "  Values: \"singleplayer\" (default: ON only in private solo singleplayer, OFF on dedicated/LAN servers), \"always\", or \"off\".",
        "enable_external_skin_storage: persist unlocks & per-origin loadouts in <server_root>/yggdrasil_skins/",
        "  so player cosmetics survive seasonal world resets.",
        "enable_skin_audit_log: write skin unlock/equip/mode audit entries to yggdrasil_skins/skins.log.",
        "enable_datapack_skins: load & sync custom skins from datapacks (data/<ns>/skins/*.json & skins_catalog.json).",
        "require_confirm_for_bulk_skin_revoke: require /ygg skin confirm (30s) before mass/all skin wipes,",
        "  and capture an automatic pre-wipe backup + /ygg skin undo snapshot.",
        "",
        "=== WARDROBE SCROLLS & DUPE GUARD ===",
        "enable_player_scroll_writing: players may right-click a blank Wardrobe Scroll and write one of their own",
        "  skins (or one piece) onto it. The skin leaves their wardrobe and whoever reads the scroll gets it.",
        "scroll_guard: seal every scroll the server makes and keep a ledger of them (yggdrasil_skins/scrolls/),",
        "  so a batch of scrolls can never be read more often than it was made, copies are seen and admins told.",
        "  Off: scrolls work as before, without any of that (and players cannot write scrolls).",
        "scroll_guard_scan_seconds: how often every scroll online is counted at once (2..600, 0 = only when a",
        "  scroll lands in someone's inventory and on /ygg scrolls scan).",
        "scroll_guard_freeze_duplicates: when more copies of a batch exist than can be read, freeze the whole batch",
        "  until an admin looks (/ygg scrolls info, unfreeze, void). Off (default): the extra copies just cannot be read.",
        "scroll_guard_notify_admins: tell online admins about dupes and forged seals in chat.",
        "",
        "=== PHYSICS & POWER SUBSYSTEMS (server-authoritative, synced to clients) ===",
        "enable_lava_walking: crisp surface collision for apoli:walk_on_fluid (lava & water).",
        "enable_lava_swimming: 3D water-like swimming & lava immunity for apoli:lava_born.",
        "enable_lava_sight: clear underwater-style vision inside lava for apoli:lava_born.sight.",
        "enable_night_vision_dimming: partial night vision brightness scaling (apoli:night_vision.strength).",
        "enable_wounded_glow: wounded-enemy outline highlight (apoli:entity_glow).",
        "enable_ambient_particles_server: server-side switch allowing ambient origin & skin particles.",
        "enable_skin_particles: allow ambient particles emitted by equipped 3D skins (including Legendary sets).",
        "",
        "=== VISUALS, BODY SCALING & CLIENT UI ===",
        "enable_visuals: server master switch for origin looks & body proportions (false = vanilla Steve for all).",
        "enable_body_scaling: scale player model & matching hitbox height/width (false = vanilla hitbox + 3D parts).",
        "enable_visual_parts: draw built-in origin 3D parts (ears, horns, tails, wings, etc.).",
        "enable_first_person_parts: draw arm cosmetics & claws on first-person hands.",
        "enable_nameplate_icons: server-side switch allowing the player's origin crest icon before their overhead nickname.",
        "show_visuals: personal client switch (/yggvisuals); never overrides server hitboxes.",
        "show_nameplate_icons: personal client switch (/yggnameplates) for overhead origin icons before nicknames.",
        "enable_particles: personal client ambient particles (/yggparticles).",
        "show_condition_badges: display [When: ...] condition badges on conditional powers in the Picker & My Origin.",
        "hide_armor: personal client switch (the button by the player in the inventory): \"off\" (armor shown),",
        "  \"all\" (hidden on every player, you included) or \"self\" (hidden on you only). Only armor is hidden:",
        "  origin parts and skins always show. Other players are not affected.",
        "",
        "=== ITEMS, ONBOARDING & COMPATIBILITY ===",
        "remove_vanilla_origins: silence default Origins mod origins if Origins is installed (requires restart).",
        "enable_class_orb: allow right-clicking yggdrasil_origins:class_orb to reset origin & reopen picker.",
        "free_origin_change: may players change an origin/path they already chose through /ygg gui, without an Orb?",
        "  Values: \"singleplayer\" (default: only in private solo worlds), \"always\", or \"off\" (Orb of Origins or admin only).",
        "  A choice that is still missing can always be made, and admins can always change theirs.",
        "enable_ward_items: allow drinking yggdrasil_origins:warding_draught for temporary curse suppression.",
        "grace_seconds: temporary warding grace (0..600s) after picking an origin or respawning. 0 = off.",
        "auto_assign_origin: optional origin ID (e.g. \"yggdrasil_origins:human\") auto-assigned on join.",
        "admin_permission_level: OP permission level (0..4, default 2) required for admin /ygg commands.",
        "",
        "=== MODDER & MODPACK AUTHOR CONTROLS (re-read on /reload) ===",
        "disable_built_in_origins: hide all built-in yggdrasil_origins:* origins/paths (for total-conversion datapacks).",
        "disable_built_in_skins: skip built-in yggdrasil_origins skins and load datapack skins only.",
        "disabled_layers: selection layer IDs to disable, e.g. [\"yggdrasil_origins:path\"].",
        "disabled_origins: origin/path IDs to hide from the picker, e.g. [\"yggdrasil_origins:orc\"].",
        "disabled_powers: power IDs to disable globally, e.g. [\"yggdrasil_origins:tiefling_lava_walker\"].",
        "disabled_skins: skin IDs to hide from catalog & wardrobe, e.g. [\"elf_11_crown\"].",
        "debug_logging: emit verbose datapack/power loading diagnostics to the server log."
    };

    public String[] readme = README;

    // --- Core systems ---
    public boolean enablePowers = true;
    public boolean enableSelectionPrompt = true;
    public boolean enablePathsLayer = true;
    public boolean enableWardrobe = true;
    public boolean enableSkins = true;
    public boolean enablePieceByPieceUnlocks = true;
    public boolean enableWholeOnlySets = true;
    public boolean unlockAllSkinsByDefault = false;
    public boolean unlockSkinsInCreative = false;
    public String survivalSkinRewards = "singleplayer";
    public boolean enableExternalSkinStorage = true;
    public boolean enableSkinAuditLog = true;
    public boolean enableDatapackSkins = true;
    public boolean requireConfirmForBulkSkinRevoke = true;

    // --- Wardrobe scrolls & dupe guard ---
    public boolean enablePlayerScrollWriting = true;
    public boolean scrollGuard = true;
    public int scrollGuardScanSeconds = 10;
    public boolean scrollGuardFreezeDuplicates = false;
    public boolean scrollGuardNotifyAdmins = true;

    // --- Physics & power subsystems ---
    public boolean enableLavaWalking = true;
    public boolean enableLavaSwimming = true;
    public boolean enableLavaSight = true;
    public boolean enableNightVisionDimming = true;
    public boolean enableWoundedGlow = true;
    public boolean enableAmbientParticlesServer = true;
    public boolean enableSkinParticles = true;

    // --- Visuals, scaling & client UI ---
    public boolean enableVisuals = true;
    public boolean enableBodyScaling = true;
    public boolean enableVisualParts = true;
    public boolean enableFirstPersonParts = true;
    public boolean enableNameplateIcons = true;
    /**
     * The player's own switch for seeing class looks on this client. Separate from
     * {@code enableVisuals}: in singleplayer and LAN the client and the server share this
     * file, and a personal preference must not turn hitboxes and looks off for everyone.
     */
    public boolean showVisuals = true;
    public boolean showNameplateIcons = true;
    public boolean enableParticles = true;
    public boolean showConditionBadges = true;
    /**
     * Which race parts this client draws over armour: {@code "all"}, {@code "allowed"} (the
     * parts that stick out - horns, ears, tails, wings, fins, halos, glowing bits) or
     * {@code "none"} (every part is hidden by the armour piece covering it).
     */
    public String partsOverArmor = "allowed";
    /**
     * Whose armour this client leaves out (the button by the player in the inventory):
     * {@code "off"}, {@code "all"} (every player, this one included) or {@code "self"} (this
     * player only). Only armour: origin parts and skins always show. Never sent to the server.
     */
    public String hideArmor = "off";
    /**
     * With Smooth Player Animations: hide race parts on the arms while its bent player model is
     * drawn, because its forearm bends where no part can follow it. Off: they are drawn on the
     * upper arm as usual.
     */
    public boolean hideArmPartsOnBentModel = true;

    // --- Items, onboarding & compatibility ---
    public boolean removeVanillaOrigins = true;
    public boolean enableClassOrb = true;
    /**
     * Where a player may change a choice they already made without an Orb of Origins:
     * {@code "singleplayer"}, {@code "always"} or {@code "off"}. See {@link #freeOriginChangeActive}.
     */
    public String freeOriginChange = "singleplayer";
    public boolean enableWardItems = true;
    public int graceSeconds = 30;
    public String autoAssignOrigin = "";
    public int adminPermissionLevel = 2;

    // --- Modder & modpack author controls ---
    public boolean disableBuiltInOrigins = false;
    public boolean disableBuiltInSkins = false;
    public List<String> disabledLayers = new ArrayList<>();
    public List<String> disabledOrigins = new ArrayList<>();
    public List<String> disabledPowers = new ArrayList<>();
    public List<String> disabledSkins = new ArrayList<>();
    public boolean debugLogging = false;

    public static YggdrasilOriginsConfig load() {
        YggdrasilOriginsConfig config = new YggdrasilOriginsConfig();
        Path path = configPath();

        if (Files.exists(path)) {
            try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                YggdrasilOriginsConfig read = GSON.fromJson(reader, YggdrasilOriginsConfig.class);
                if (read != null) {
                    config = read;
                }
            } catch (Exception e) {
                // A broken file is never rewritten, so one stray comma cannot wipe the settings.
                YggdrasilOrigins.LOGGER.error("Could not read {}: {}. Falling back to defaults.", path, e.toString());
                return new YggdrasilOriginsConfig();
            }
        }

        if (config.disabledLayers == null) config.disabledLayers = new ArrayList<>();
        if (config.disabledOrigins == null) config.disabledOrigins = new ArrayList<>();
        if (config.disabledPowers == null) config.disabledPowers = new ArrayList<>();
        if (config.disabledSkins == null) config.disabledSkins = new ArrayList<>();
        if (config.autoAssignOrigin == null) config.autoAssignOrigin = "";
        config.autoAssignOrigin = config.autoAssignOrigin.trim();
        config.survivalSkinRewards = normalizeScope(config.survivalSkinRewards);
        config.freeOriginChange = normalizeScope(config.freeOriginChange);
        config.graceSeconds = Math.max(0, Math.min(600, config.graceSeconds));
        config.scrollGuardScanSeconds = config.scrollGuardScanSeconds <= 0 ? 0
            : Math.max(2, Math.min(600, config.scrollGuardScanSeconds));
        config.adminPermissionLevel = Math.max(0, Math.min(4, config.adminPermissionLevel));
        config.hideArmor = org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.parse(config.hideArmor).key();
        config.readme = README;
        config.save();

        return config;
    }

    /** The three-way "where does this apply" settings: {@code "always"}, {@code "off"} or {@code "singleplayer"}. */
    private static String normalizeScope(String raw) {
        if (raw == null) return "singleplayer";
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "always", "on", "true", "all" -> "always";
            case "off", "false", "none", "disabled" -> "off";
            default -> "singleplayer";
        };
    }

    /** Whether a scope setting holds on {@code server}: "singleplayer" means a private, unpublished solo world. */
    private static boolean scopeActive(String raw, net.minecraft.server.MinecraftServer server) {
        String mode = normalizeScope(raw);
        if ("always".equals(mode)) return true;
        if ("singleplayer".equals(mode)) {
            return server != null && !server.isDedicatedServer() && !server.isPublished();
        }
        return false;
    }

    /** True when advancement/boss skin progression rewards should fire on {@code server}. */
    public boolean survivalSkinRewardsActive(net.minecraft.server.MinecraftServer server) {
        return enableSkins && scopeActive(survivalSkinRewards, server);
    }

    /**
     * True when players on {@code server} may change an origin or path they already chose through
     * the picker without an Orb of Origins. A choice that is still missing is never locked.
     */
    public boolean freeOriginChangeActive(net.minecraft.server.MinecraftServer server) {
        return scopeActive(freeOriginChange, server);
    }

    /** One writer at a time: in singleplayer the client and the integrated server share this file. */
    private static final Object SAVE_LOCK = new Object();

    /**
     * Public: the client toggles personal settings right in the game.
     * <p>
     * Written to a temporary file and moved over the real one, so a crash or a second writer
     * mid-save never leaves a half-written file behind - {@link #load} would read that as
     * broken and fall back to defaults, quietly switching every setting back.
     */
    public void save() {
        Path path = configPath();
        synchronized (SAVE_LOCK) {
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            try {
                Files.createDirectories(path.getParent());
                try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    GSON.toJson(this, writer);
                }
                try {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Could not write {}: {}", path, e.toString());
                try {
                    Files.deleteIfExists(tmp);
                } catch (Exception ignored) {
                    // the old file is still whole; a stray .tmp is harmless
                }
            }
        }
    }
}
