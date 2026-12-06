package org.origins_yggdrasil.yggdrasil_origins;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilPowerRegistry;
import org.origins_yggdrasil.yggdrasil_origins.clazz.PowerSense;
import org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinCatalog;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualStyle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fast, standalone unit tests verifying core Yggdrasil Origins data structures, progression/unlock
 * invariants, Whole-Only set rules, PowerSense classification, external storage backups, and
 * third-party Java API registries without requiring a full Minecraft runtime.
 */
class YggdrasilCoreTest {

    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void skinCatalogLoadsAllBundledOriginsAndLegendaries() {
        List<SkinCatalog.Entry> all = SkinCatalog.all();
        assertTrue(all.size() >= 260, "Expected at least 260 bundled skins, got " + all.size());
        assertEquals(25, SkinCatalog.origins().size(), "Expected skins for all 25 origins");

        List<SkinCatalog.Entry> legendaries = SkinCatalog.byRarity(SkinCatalog.Rarity.LEGENDARY);
        assertEquals(25, legendaries.size(), "Expected exactly 1 Legendary set per origin");

        String syncJson = SkinCatalog.toSyncJson();
        assertNotNull(syncJson);
        assertTrue(syncJson.contains("\"skins\""));
        assertSame(syncJson, SkinCatalog.toSyncJson(), "Sync JSON snapshot should be cached per catalog build");
    }

    @Test
    void bundledSkinCatalogFitsInOnePacket() {
        String syncJson = SkinCatalog.toSyncJson();
        int bytes = syncJson.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        // vanilla drops the connection on a payload over 1 MiB: keep well clear of it, so a
        // server's own datapack skins still have room
        assertTrue(bytes < org.origins_yggdrasil.yggdrasil_origins.net.YggPackets.MAX_PAYLOAD_BYTES / 2,
            "Skin catalog sync is " + bytes + " bytes");
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.net.YggPackets.fits(syncJson));
    }

    @Test
    void pieceByPieceUnlocksPromoteAutomaticallyToFullSet() {
        SkinCatalog.Entry multiSlot = SkinCatalog.all().stream()
            .filter(e -> e.slotCount() >= 3 && !e.isWholeSetOnly())
            .findFirst()
            .orElseThrow();

        Set<String> tokens = Set.of();
        int added = 0;
        for (CosmeticSlot slot : multiSlot.slots()) {
            assertFalse(SkinUnlocks.hasFullSet(tokens, multiSlot.id()));
            tokens = SkinUnlocks.addPiece(tokens, multiSlot.id(), slot);
            added++;
            assertTrue(SkinUnlocks.hasSlot(tokens, multiSlot.id(), slot));
            if (added < multiSlot.slotCount()) {
                assertFalse(SkinUnlocks.hasFullSet(tokens, multiSlot.id()));
            }
        }
        assertTrue(SkinUnlocks.hasFullSet(tokens, multiSlot.id()),
            "Collecting all slots must auto-promote to Full Set ownership");
        assertTrue(tokens.contains(multiSlot.id()),
            "Auto-promoted set should collapse partial tokens into the full skin ID");

        // Removing a single piece from a Full Set splits it into the remaining pieces
        CosmeticSlot firstSlot = multiSlot.slots().iterator().next();
        Set<String> reduced = SkinUnlocks.removePiece(tokens, multiSlot.id(), firstSlot);
        assertFalse(SkinUnlocks.hasFullSet(reduced, multiSlot.id()));
        assertFalse(SkinUnlocks.hasSlot(reduced, multiSlot.id(), firstSlot));
        assertEquals(multiSlot.slotCount() - 1, SkinUnlocks.ownedSlots(reduced, multiSlot.id()).size());
    }

    @Test
    void wholeSetOnlyOverrideTogglesCleanly() {
        SkinCatalog.Entry entry = SkinCatalog.all().get(0);
        boolean original = SkinCatalog.isWholeSetOnly(entry.id());
        try {
            SkinCatalog.setWholeSetOnlyOverride(entry.id(), !original);
            assertEquals(!original, SkinCatalog.isWholeSetOnly(entry.id()));
            SkinCatalog.setWholeSetOnlyOverride(entry.id(), null);
            assertEquals(original, SkinCatalog.isWholeSetOnly(entry.id()));
        } finally {
            SkinCatalog.clearRuntimeOverrides();
        }
    }

    @Test
    void visualStyleFiveSlotRoundtrip() {
        VisualStyle style = VisualStyle.EMPTY
            .withSlot(CosmeticSlot.HEAD, "elf_01_classic")
            .withSlot(CosmeticSlot.BACK, "elf_05_cloak")
            .withSlot(CosmeticSlot.RIGHT_ARM, "elf_07_bracer")
            .withSlot(CosmeticSlot.LEFT_ARM, "elf_09_gauntlet");

        VisualStyle fromJson = VisualStyle.fromJson(style.toJson());
        assertEquals(style, fromJson);
        assertEquals("elf_01_classic", fromJson.slotSkin(CosmeticSlot.HEAD));
        assertEquals("", fromJson.slotSkin(CosmeticSlot.TORSO));
        assertEquals("elf_05_cloak", fromJson.slotSkin(CosmeticSlot.BACK));
        assertEquals("elf_07_bracer", fromJson.slotSkin(CosmeticSlot.RIGHT_ARM));
        assertEquals("elf_09_gauntlet", fromJson.slotSkin(CosmeticSlot.LEFT_ARM));

        VisualStyle fromStorage = VisualStyle.fromStorage(style.toStorage());
        assertEquals(style, fromStorage);
        assertFalse(fromStorage.withSkin("").hasSkin());
    }

    @Test
    void powerSenseDetectsConditionBadgesAndIgnoresPureWardClauses() {
        JsonObject nightPower = JsonParser.parseString("""
            {
              "type": "apoli:conditioned_attribute",
              "condition": {
                "type": "apoli:all_of",
                "conditions": [
                  { "type": "apoli:status_effect", "effect": "yggdrasil_origins:warded", "inverted": true },
                  { "type": "apoli:daytime", "inverted": true }
                ]
              },
              "modifier": { "attribute": "minecraft:generic.movement_speed", "operation": "add_multiplied_base", "amount": 0.1 }
            }
            """).getAsJsonObject();

        assertEquals(1, PowerSense.of(nightPower));
        assertEquals("night", PowerSense.conditionTag(nightPower));

        JsonObject explicitTag = JsonParser.parseString("""
            { "type": "apoli:simple", "condition_tag": "lava" }
            """).getAsJsonObject();
        assertEquals("lava", PowerSense.conditionTag(explicitTag));
    }

    @Test
    void customPowerRegistryResolvesExactAndShortNames() {
        ResourceLocation condId = ResourceLocation.fromNamespaceAndPath("test_addon", "unit_cond");
        ResourceLocation actId = ResourceLocation.fromNamespaceAndPath("test_addon", "unit_act");
        ResourceLocation powId = ResourceLocation.fromNamespaceAndPath("test_addon", "unit_pow");

        YggdrasilPowerRegistry.registerEntityCondition(condId, json -> player -> true);
        YggdrasilPowerRegistry.registerEntityAction(actId, json -> (owner, target) -> { });
        YggdrasilPowerRegistry.registerPowerType(powId, json -> new YggdrasilPowerRegistry.CustomPower() {
            @Override
            public int tickInterval() {
                return 20;
            }
        });

        assertNotNull(YggdrasilPowerRegistry.parseEntityCondition("test_addon:unit_cond", new JsonObject()));
        assertNotNull(YggdrasilPowerRegistry.parseEntityCondition("unit_cond", new JsonObject()));
        assertNotNull(YggdrasilPowerRegistry.parseEntityAction("test_addon:unit_act", new JsonObject()));
        var parsedPower = YggdrasilPowerRegistry.parsePowerType("test_addon:unit_pow", new JsonObject());
        assertNotNull(parsedPower);
        assertEquals(20, parsedPower.tickInterval());
        assertTrue(YggdrasilPowerRegistry.totalRegisteredExtensions() >= 3);
    }

    @Test
    void offlineSkinStorageGrantRevokeAndZipBackup(@TempDir Path tempServerDir) throws Exception {
        SkinStorage.init(tempServerDir);
        UUID playerId = UUID.randomUUID();
        SkinCatalog.Entry sample = SkinCatalog.all().stream()
            .filter(e -> e.slotCount() >= 2 && !e.isWholeSetOnly())
            .findFirst()
            .orElseThrow();
        CosmeticSlot slot = sample.slots().iterator().next();

        assertTrue(SkinStorage.grantOffline(playerId, "TestHero", sample.id(), slot));
        assertFalse(SkinStorage.grantOffline(playerId, "TestHero", sample.id(), slot), "Duplicate piece grant should return false");

        var loaded = SkinStorage.load(playerId);
        assertTrue(loaded.isPresent());
        assertEquals("TestHero", loaded.get().playerName());
        assertTrue(SkinUnlocks.hasSlot(loaded.get().unlockedSkins(), sample.id(), slot));

        assertTrue(SkinStorage.grantOffline(playerId, "TestHero", sample.id(), null));
        var loadedFull = SkinStorage.load(playerId).orElseThrow();
        assertTrue(SkinUnlocks.hasFullSet(loadedFull.unlockedSkins(), sample.id()));
        assertEquals(1L, SkinStorage.profileCount());

        var backup = SkinStorage.createBackup();
        assertTrue(backup.success(), "Backup should succeed: " + backup.error());
        assertNotNull(backup.archivePath());
        assertTrue(Files.isRegularFile(backup.archivePath()));
        assertTrue(backup.fileCount() >= 1);

        assertTrue(SkinStorage.revokeOffline(playerId, "TestHero", sample.id(), null));
        var afterRevoke = SkinStorage.load(playerId).orElseThrow();
        assertFalse(SkinUnlocks.hasAnyPiece(afterRevoke.unlockedSkins(), sample.id()));

        // Undo recovery restores revoked tokens cleanly
        assertTrue(SkinStorage.restoreOfflineUnlocks(playerId, "TestHero", Set.of(sample.id())));
        var afterUndo = SkinStorage.load(playerId).orElseThrow();
        assertTrue(SkinUnlocks.hasFullSet(afterUndo.unlockedSkins(), sample.id()));

        // Prefixed pre-wipe backup auto-prunes older pre-wipe archives to maxKeep
        Path backupsDir = tempServerDir.resolve("yggdrasil_skins").resolve("backups");
        Files.writeString(backupsDir.resolve("pre-wipe-20250101-000001.zip"), "old1");
        Files.writeString(backupsDir.resolve("pre-wipe-20250101-000002.zip"), "old2");
        Files.writeString(backupsDir.resolve("pre-wipe-20250101-000003.zip"), "old3");
        var preWipe = SkinStorage.createBackup("pre-wipe", 2);
        assertTrue(preWipe.success(), "Pre-wipe safety backup should succeed: " + preWipe.error());
        try (var stream = Files.list(backupsDir)) {
            long preWipeCount = stream
                .filter(p -> p.getFileName().toString().startsWith("pre-wipe-")
                    && p.getFileName().toString().endsWith(".zip"))
                .count();
            assertEquals(2L, preWipeCount, "Pre-wipe backups must prune to maxKeep");
        }
    }

    @Test
    void clientFlagsSetAndResetCoversFluidAndWaterPushFlags() {
        var flags = org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.class;
        assertNotNull(flags);
        org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.set(
            true, true, true, 0.45f, 1.35f, true, true, true, 1.25f, true);
        org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.setFeatures(
            true, true, true, true, true, true, true, true, false, false);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.walkOnLava);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaSwim);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaSight);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaImmune);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.ignoreWaterPush);
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.skinParticlesServer);
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.nameplateIconsServer);
        assertEquals(1.25f, org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaSwimSpeed, 0.001f);

        org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.reset();
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.walkOnLava);
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaSwim);
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.ignoreWaterPush);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.skinParticlesServer);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.nameplateIconsServer);
        assertEquals(1.0f, org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.swimSpeed, 0.001f);
        assertEquals(1.0f, org.origins_yggdrasil.yggdrasil_origins.power.ClientFlags.lavaSwimSpeed, 0.001f);
    }

    @Test
    void configDefaultsAndSurvivalRewardModesWorkCleanly() {
        YggdrasilOriginsConfig cfg = new YggdrasilOriginsConfig();
        assertFalse(cfg.unlockAllSkinsByDefault, "Must never unlock all skins by default");
        assertFalse(cfg.unlockSkinsInCreative, "Creative auto-unlock must default to false for server safety");
        assertTrue(cfg.requireConfirmForBulkSkinRevoke, "Bulk skin revoke safeguard must default to true");
        assertTrue(cfg.enableSkinParticles, "Skin particles must default to true");
        assertTrue(cfg.enableNameplateIcons, "Server nameplate origin icons must default to true");
        assertTrue(cfg.showNameplateIcons, "Client nameplate origin icons must default to true");
        assertEquals("singleplayer", cfg.survivalSkinRewards);
        assertFalse(cfg.survivalSkinRewardsActive(null));

        cfg.survivalSkinRewards = "always";
        assertTrue(cfg.survivalSkinRewardsActive(null));

        cfg.enableSkins = false;
        assertFalse(cfg.survivalSkinRewardsActive(null), "Disabling skins must also disable progression rewards");

        cfg.enableSkins = true;
        cfg.survivalSkinRewards = "off";
        assertFalse(cfg.survivalSkinRewardsActive(null));
    }

    @Test
    void freeOriginChangeDefaultsToPrivateSoloWorldsOnly() {
        YggdrasilOriginsConfig cfg = new YggdrasilOriginsConfig();
        assertEquals("singleplayer", cfg.freeOriginChange,
            "Changing a finished choice without an Orb must default to private solo worlds only");
        // no server at hand is not a private solo world: the change stays locked
        assertFalse(cfg.freeOriginChangeActive(null));

        cfg.freeOriginChange = "always";
        assertTrue(cfg.freeOriginChangeActive(null));

        cfg.freeOriginChange = "off";
        assertFalse(cfg.freeOriginChangeActive(null));

        // the same spellings every other scope setting accepts
        cfg.freeOriginChange = " TRUE ";
        assertTrue(cfg.freeOriginChangeActive(null));
        cfg.freeOriginChange = null;
        assertFalse(cfg.freeOriginChangeActive(null), "A missing value falls back to the solo-only default");
    }

    @Test
    void unlocksOfSkinsThatAreAwayAreKeptButGrantNothing(@TempDir Path tempServerDir) {
        SkinStorage.init(tempServerDir);
        // a skin hidden with disabled_skins, renamed, or held back by a broken datapack while its
        // textures are being fixed
        String away = "fixme_99_retextured_crown";
        assertFalse(SkinCatalog.isValid(away));
        SkinCatalog.Entry known = SkinCatalog.all().stream()
            .filter(e -> !e.isWholeSetOnly() && e.slotCount() < CosmeticSlot.values().length)
            .findFirst()
            .orElseThrow();
        CosmeticSlot lostSlot = java.util.Arrays.stream(CosmeticSlot.values())
            .filter(s -> !known.hasSlot(s))
            .findFirst()
            .orElseThrow();
        String reslotted = SkinUnlocks.pieceToken(known.id(), lostSlot);

        Set<String> tokens = SkinUnlocks.normalize(List.of(
            away, away + "@head", reslotted, "  ", "not a token", "ghost@no_such_slot"));
        assertTrue(tokens.contains(away), "An unlock of a skin that is away must be kept");
        assertFalse(tokens.contains(away + "@head"), "A piece of a set owned whole adds nothing");
        assertTrue(tokens.contains(reslotted), "A piece on a slot the set lost is kept for when it returns");
        assertFalse(tokens.contains("not a token"), "Text that cannot be a token is still dropped");
        assertFalse(tokens.contains("ghost@no_such_slot"), "A piece of no real slot is still dropped");
        assertFalse(SkinUnlocks.hasFullSet(tokens, away), "A kept unlock grants nothing while its skin is away");
        assertFalse(SkinUnlocks.hasSlot(tokens, known.id(), lostSlot));
        assertFalse(SkinUnlocks.hasAnyPiece(tokens, known.id()), "Nor any piece of the set that lost the slot");

        UUID playerId = UUID.randomUUID();
        SkinStorage.save(playerId, "Keeper", tokens, "", VisualStyle.EMPTY);
        Set<String> reloaded = SkinStorage.load(playerId).orElseThrow().unlockedSkins();
        assertTrue(reloaded.contains(away), "A kept unlock survives a save and a load");
        assertTrue(reloaded.contains(reslotted));
    }

    @Test
    void unreadableSkinProfileIsKeptAsideInsteadOfOverwritten(@TempDir Path tempServerDir) throws Exception {
        SkinStorage.init(tempServerDir);
        UUID playerId = UUID.randomUUID();
        Path players = tempServerDir.resolve("yggdrasil_skins").resolve("players");
        Path profile = players.resolve(playerId + ".json");
        // a write cut short by a crash, or a hand edit gone wrong
        String broken = "{\"format\": 1, \"unlocked_skins\": [\"elf_0";
        Files.writeString(profile, broken);

        assertTrue(SkinStorage.load(playerId).isEmpty(), "A broken profile reads as no profile");
        assertFalse(Files.exists(profile), "The broken file must be moved out of the way of the next save");
        List<Path> aside;
        try (var stream = Files.list(players)) {
            aside = stream
                .filter(p -> p.getFileName().toString().startsWith(playerId + ".json.corrupt-"))
                .toList();
        }
        assertEquals(1, aside.size(), "The broken file must be kept for manual recovery");
        assertEquals(broken, Files.readString(aside.get(0)), "The kept copy must be byte-for-byte what was there");
        assertEquals(0L, SkinStorage.profileCount(), "A kept-aside file is not counted as a profile");

        // the next save starts a fresh profile and leaves the kept copy alone
        SkinStorage.save(playerId, "Hero", Set.of(), "", VisualStyle.EMPTY);
        assertTrue(SkinStorage.load(playerId).isPresent());
        assertEquals(1L, SkinStorage.profileCount());
        assertTrue(Files.exists(aside.get(0)));
    }

    @Test
    void strictSkinIsolationGuaranteesNoAccidentalUnlocks() {
        Set<String> empty = Set.of();
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            assertFalse(SkinUnlocks.hasFullSet(empty, entry.id()),
                "Fresh player must never own full set " + entry.id());
            assertFalse(SkinUnlocks.hasAnyPiece(empty, entry.id()),
                "Fresh player must never own any piece of " + entry.id());
            for (CosmeticSlot slot : entry.slots()) {
                assertFalse(SkinUnlocks.hasSlot(empty, entry.id(), slot),
                    "Fresh player must never own slot " + slot + " of " + entry.id());
            }
        }

        // Granting one piece of one multi-slot skin must unlock ONLY that exact slot of that exact skin
        SkinCatalog.Entry target = SkinCatalog.all().stream()
            .filter(e -> e.slotCount() >= 2 && !e.isWholeSetOnly())
            .findFirst()
            .orElseThrow();
        CosmeticSlot grantedSlot = target.slots().iterator().next();
        Set<String> onePiece = SkinUnlocks.addPiece(empty, target.id(), grantedSlot);

        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            if (entry.id().equals(target.id())) {
                assertFalse(SkinUnlocks.hasFullSet(onePiece, entry.id()));
                for (CosmeticSlot slot : entry.slots()) {
                    assertEquals(slot == grantedSlot, SkinUnlocks.hasSlot(onePiece, entry.id(), slot));
                }
            } else {
                assertFalse(SkinUnlocks.hasAnyPiece(onePiece, entry.id()),
                    "Granting a piece of " + target.id() + " must never unlock " + entry.id());
            }
        }
    }

    @Test
    void powerEngineLoadsConditionalSwimLavaBornAndCustomPower() {
        ResourceLocation customType = ResourceLocation.fromNamespaceAndPath("test_addon", "engine_custom_test");
        YggdrasilPowerRegistry.registerPowerType(customType, json -> new YggdrasilPowerRegistry.CustomPower() {
            @Override
            public int tickInterval() {
                return 10;
            }
        });

        ResourceLocation swimId = ResourceLocation.fromNamespaceAndPath("test_pack", "cond_swim");
        ResourceLocation lavaId = ResourceLocation.fromNamespaceAndPath("test_pack", "lava_swim");
        ResourceLocation customId = ResourceLocation.fromNamespaceAndPath("test_pack", "custom_pow");

        java.util.Map<ResourceLocation, JsonObject> powers = new java.util.LinkedHashMap<>();
        powers.put(swimId, JsonParser.parseString("""
            {
              "type": "apoli:conditioned_attribute",
              "condition": { "type": "apoli:constant", "value": true },
              "modifier": {
                "attribute": "yggdrasil_origins:swim_speed",
                "operation": "add_multiplied_base",
                "amount": -0.5
              }
            }
            """).getAsJsonObject());
        powers.put(lavaId, JsonParser.parseString("""
            { "type": "apoli:lava_born", "swim": true, "sight": true, "lava_immune": true, "speed": 1.2 }
            """).getAsJsonObject());
        powers.put(customId, JsonParser.parseString("""
            { "type": "test_addon:engine_custom_test" }
            """).getAsJsonObject());

        var engine = org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine.INSTANCE;
        engine.load(powers);
        assertTrue(engine.supports(swimId), "Conditional swim_speed power must parse cleanly");
        assertTrue(engine.supports(lavaId), "lava_born power must parse cleanly");
        assertTrue(engine.supports(customId), "Registered custom API power type must parse cleanly");
        assertTrue(engine.unsupportedPowers().isEmpty(), "No valid test powers should be marked unsupported");
    }

    @Test
    void allShippedPowersHaveValidSenseAndTranslatedConditionBadges() throws Exception {
        Path powersDir = Path.of("src/main/resources/data/yggdrasil_origins/powers");
        Path enLang = Path.of("src/main/resources/assets/yggdrasil_origins/lang/en_us.json");
        Path ukLang = Path.of("src/main/resources/assets/yggdrasil_origins/lang/uk_ua.json");
        JsonObject en = JsonParser.parseString(Files.readString(enLang)).getAsJsonObject();
        JsonObject uk = JsonParser.parseString(Files.readString(ukLang)).getAsJsonObject();

        int checked = 0;
        try (var stream = Files.list(powersDir)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                int sense = PowerSense.of(json);
                assertTrue(sense >= -1 && sense <= 1, "Invalid sense for " + file.getFileName() + ": " + sense);
                String tag = PowerSense.conditionTag(json);
                if (!tag.isEmpty()) {
                    String key = "gui.yggdrasil_origins.cond." + tag;
                    assertTrue(en.has(key), "Missing EN translation for condition badge '" + tag + "' from " + file.getFileName());
                    assertTrue(uk.has(key), "Missing UK translation for condition badge '" + tag + "' from " + file.getFileName());
                }
                checked++;
            }
        }
        assertTrue(checked >= 330, "Expected at least 330 shipped powers, checked " + checked);
    }

    @Test
    void everyShippedPowerRunsOnOurOwnEngineWithoutOrigins() throws Exception {
        // the README promises the mod works without Origins/Apoli: every power we ship, Apoli
        // spelling or not, has to be understood by our engine, or /ygg doctor reports it.
        // The ward effect and gem are ours and exist in the game before data loads; vanilla froze
        // the registries in this test, so they stand in as vanilla ones here
        java.util.Map<String, String> ownContent = java.util.Map.of(
            "yggdrasil_origins:warded", "minecraft:luck",
            "yggdrasil_origins:ward_gem", "minecraft:emerald");
        Path powersDir = Path.of("src/main/resources/data/yggdrasil_origins/powers");
        java.util.Map<ResourceLocation, JsonObject> powers = new java.util.LinkedHashMap<>();
        try (var stream = Files.list(powersDir)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                String name = file.getFileName().toString().replace(".json", "");
                String text = Files.readString(file);
                for (var own : ownContent.entrySet()) {
                    text = text.replace("\"" + own.getKey() + "\"", "\"" + own.getValue() + "\"");
                }
                powers.put(ResourceLocation.fromNamespaceAndPath("yggdrasil_origins", name),
                    JsonParser.parseString(text).getAsJsonObject());
            }
        }
        var engine = org.origins_yggdrasil.yggdrasil_origins.power.PowerEngine.INSTANCE;
        engine.load(powers);
        assertTrue(engine.unsupportedPowers().isEmpty(),
            "Shipped powers our engine does not understand: " + engine.unsupportedPowers());

        // and every power an origin or path names is one we ship (or a vanilla Origins one)
        Path originsDir = Path.of("src/main/resources/data/yggdrasil_origins/origins");
        java.util.List<String> missing = new java.util.ArrayList<>();
        try (var stream = Files.list(originsDir)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                JsonObject origin = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                if (!origin.has("powers")) continue;
                for (var element : origin.getAsJsonArray("powers")) {
                    ResourceLocation id = ResourceLocation.parse(element.getAsString());
                    if (id.getNamespace().equals("yggdrasil_origins") && !powers.containsKey(id)) {
                        missing.add(file.getFileName() + " -> " + id);
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), "Origins name powers that do not exist: " + missing);
    }

    @Test
    void allShippedOriginVisualProfilesFitTwoBlockCeilingsAndRoundtrip() throws Exception {
        Path originsDir = Path.of("src/main/resources/data/yggdrasil_origins/origins");
        int checked = 0;
        try (var stream = Files.list(originsDir)) {
            for (Path file : stream.filter(p -> p.toString().endsWith(".json")).toList()) {
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                if (json.has("visual") && json.get("visual").isJsonObject()) {
                    var profile = org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile
                        .parse(json.getAsJsonObject("visual"));
                    assertTrue(profile.height() <= 1.115f,
                        file.getFileName() + " height " + profile.height() + " exceeds 2-block ceiling cap (1.11)");
                    assertTrue(profile.width() >= 0.5f && profile.width() <= 1.5f,
                        file.getFileName() + " width out of safe bounds: " + profile.width());
                    var roundtrip = org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile
                        .fromJson(profile.toJson());
                    assertEquals(profile, roundtrip, "VisualProfile JSON roundtrip mismatch in " + file.getFileName());

                    // Verify Visuals packet wrapper fields ("id", "oid", "s") never collide with VisualProfile keys
                    JsonObject packetEntry = profile.toJson();
                    assertFalse(packetEntry.has("id"), "VisualProfile.toJson() must not collide with packet 'id'");
                    assertFalse(packetEntry.has("oid"), "VisualProfile.toJson() must not collide with packet 'oid'");
                    assertFalse(packetEntry.has("s"), "VisualProfile.toJson() must not collide with packet 's'");
                    packetEntry.addProperty("id", UUID.randomUUID().toString());
                    packetEntry.addProperty("oid", "yggdrasil_origins:" + file.getFileName().toString().replace(".json", ""));
                    packetEntry.add("s", VisualStyle.EMPTY.toJson());
                    assertEquals(profile, org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile.fromJson(packetEntry),
                        "Packet wrapper fields must not corrupt VisualProfile in " + file.getFileName());
                }
                checked++;
            }
        }
        assertEquals(84, checked, "Expected 84 shipped origin/path definitions");
    }

    @Test
    void skinCatalogIsolatesClientSyncedOverridesFromServerThreadAndHandlesInvalidInputs() {
        String id = "elf_11_starleaf_sovereign";
        try {
            // Simulate integrated server thread (onClientThread = false) vs client thread (onClientThread = true)
            SkinCatalog.bindClientThread(() -> false);
            SkinCatalog.setWholeSetOnlyOverride(id, true);
            SkinCatalog.applySyncedClientWholeOnly(Set.of()); // stale empty client set

            // Server thread must read authoritative WHOLE_OVERRIDES, never stale client set
            assertTrue(SkinCatalog.isWholeSetOnly(id),
                "Server thread must not be shadowed by stale client-synced Whole-Only set");

            // Client thread reads synced client set
            SkinCatalog.bindClientThread(() -> true);
            assertFalse(SkinCatalog.isWholeSetOnly(id),
                "Client thread must read synced client Whole-Only set");

            // PowerSense must tolerate malformed effect IDs in custom datapacks without throwing
            JsonObject badEffectPower = JsonParser.parseString("""
                {
                  "type": "apoli:modify_status_effect_duration",
                  "status_effect": "NOT A VALID ID!!!",
                  "modifier": { "amount": 0.5 }
                }
                """).getAsJsonObject();
            assertEquals(PowerSense.NEUTRAL, PowerSense.of(badEffectPower));

            // Public API null guards
            assertTrue(org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilOriginsApi.getChosen(null).isEmpty());
        } finally {
            SkinCatalog.bindClientThread(() -> false);
            SkinCatalog.clearSyncedClientWholeOnly();
            SkinCatalog.setWholeSetOnlyOverride(id, null);
        }
    }

    @Test
    void registeredMenusExposeDistinctIdsAndValidMenuContracts() {
        var ids = org.origins_yggdrasil.yggdrasil_origins.api.YggdrasilOriginsApi.menuIds();
        assertEquals(5, ids.size(), "Expected 5 distinct Yggdrasil menu IDs");
        assertTrue(ids.contains(ResourceLocation.parse("yggdrasil_origins:origin_select")));
        assertTrue(ids.contains(ResourceLocation.parse("yggdrasil_origins:path_select")));
        assertTrue(ids.contains(ResourceLocation.parse("yggdrasil_origins:customise")));
        assertTrue(ids.contains(ResourceLocation.parse("yggdrasil_origins:my_origin")));
        assertTrue(ids.contains(ResourceLocation.parse("yggdrasil_origins:layer_select")));

        assertSame(org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.ORIGIN_SELECT,
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.menuTypeForLayer(
                ResourceLocation.parse("yggdrasil_origins:origin")));
        assertSame(org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.PATH_SELECT,
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.menuTypeForLayer(
                ResourceLocation.parse("yggdrasil_origins:path")));
        assertSame(org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.LAYER_SELECT,
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.menuTypeForLayer(
                ResourceLocation.parse("custom_pack:subrace")));

        // Verify every MenuType creates a valid slotless YggMenu whose getType() matches
        for (ResourceLocation id : ids) {
            var type = org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.menuTypeById(id);
            var clientMenu = type.create(7, null);
            assertNotNull(clientMenu);
            assertSame(type, clientMenu.getType(), "getType() must match registered MenuType for " + id);
            assertEquals(id, clientMenu.menuId());
            assertTrue(clientMenu.slots.isEmpty(), "YggMenu must be slotless");
            assertTrue(clientMenu.quickMoveStack(null, 0).isEmpty());
            assertFalse(clientMenu.stillValid(null));
            assertTrue(clientMenu.syncedOnboarding().isEmpty(), "Client menu onboarding starts unset until synced");
        }

        // Verify MenuProvider factories produce server menus with synced onboarding state
        var standalone = (org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu)
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.customiseProvider(false).createMenu(1, null, null);
        assertEquals(java.util.Optional.of(false), standalone.syncedOnboarding());

        var onboarding = (org.origins_yggdrasil.yggdrasil_origins.menu.YggMenu)
            org.origins_yggdrasil.yggdrasil_origins.menu.YggMenus.customiseProvider(true).createMenu(2, null, null);
        assertEquals(java.util.Optional.of(true), onboarding.syncedOnboarding());
    }

    @Test
    void skinGrantAcceptsEveryCommandFormAndRejectsMalformedOnes() {
        for (String ok : List.of("all", "legendary", "rarity epic", "origin elf", "current random_piece",
                "current random_set", "current 3 head", "current legendary next", "elf 3 next",
                "dwarf random_set", "dwarf_01_classic_bronze full", "yggdrasil_origins:elf 2 random")) {
            assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.shapeProblem(ok), ok);
        }
        for (String bad : List.of("", "   ", "rarity shiny", "rarity", "all extra", "legendary 3",
                "origin", "current", "elf 1 head extra", "elf;say hi", "elf \"3\"")) {
            assertNotNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.shapeProblem(bad), bad);
        }
        var decoded = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.CODEC.parse(
            com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonPrimitive("  Elf  3   NEXT "));
        assertEquals("elf 3 next", decoded.getOrThrow());
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.CODEC.parse(
            com.mojang.serialization.JsonOps.INSTANCE, new com.google.gson.JsonPrimitive("rarity shiny")).isError());
    }

    @Test
    void skinGrantDescribesEachFormWithItsOwnText() {
        java.util.function.Function<String, String> key = grant -> {
            var contents = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.describe(grant).getContents();
            return contents instanceof net.minecraft.network.chat.contents.TranslatableContents t ? t.getKey() : "";
        };
        assertEquals("skin_grant.yggdrasil_origins.all", key.apply("all"));
        assertEquals("skin_grant.yggdrasil_origins.rarity", key.apply("rarity rare"));
        assertEquals("skin_grant.yggdrasil_origins.current.random_piece", key.apply("current random_piece"));
        assertEquals("skin_grant.yggdrasil_origins.of.random_set", key.apply("elf random_set"));
        assertEquals("skin_grant.yggdrasil_origins.mode.next", key.apply("elf 3 next"));
        assertEquals("skin_grant.yggdrasil_origins.mode.slot", key.apply("current 2 head"));
        assertEquals("skin_grant.yggdrasil_origins.mode.full", key.apply("dwarf legendary"));
        String first = SkinCatalog.all().get(0).id();
        assertEquals("skin_grant.yggdrasil_origins.mode.random", key.apply(first + " random"));
    }

    @Test
    void skinGrantRandomFormsAndScrollKinds() {
        for (String ok : List.of("random_set", "random_piece", "rarity epic random_set",
                "legendary random_piece", "elf random_piece")) {
            assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.shapeProblem(ok), ok);
        }
        for (String bad : List.of("random_set extra", "rarity epic full", "legendary full",
                "current random_set head", "elf random_set full")) {
            assertNotNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.shapeProblem(bad), bad);
        }

        java.util.function.Function<String, org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.Kind> kind =
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant::kind;
        var K = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.Kind.class;
        String first = SkinCatalog.all().get(0).id();
        assertEquals(Enum.valueOf(K, "PIECE"), kind.apply("elf 3 head"));
        assertEquals(Enum.valueOf(K, "PIECE"), kind.apply("current 2 next"));
        assertEquals(Enum.valueOf(K, "SET"), kind.apply("elf 3"));
        assertEquals(Enum.valueOf(K, "SET"), kind.apply(first));
        assertEquals(Enum.valueOf(K, "SET"), kind.apply("dwarf legendary full"));
        assertEquals(Enum.valueOf(K, "RANDOM_PIECE"), kind.apply(first + " random"));
        assertEquals(Enum.valueOf(K, "RANDOM_PIECE"), kind.apply("random_piece"));
        assertEquals(Enum.valueOf(K, "RANDOM_SET"), kind.apply("random_set"));
        assertEquals(Enum.valueOf(K, "RANDOM_SET"), kind.apply("rarity epic random_set"));
        assertEquals(Enum.valueOf(K, "RANDOM_SET"), kind.apply("current random_set"));
        assertEquals(Enum.valueOf(K, "COLLECTION"), kind.apply("origin elf"));
        assertEquals(Enum.valueOf(K, "COLLECTION"), kind.apply("legendary"));
        assertNull(kind.apply("rarity shiny"));
        assertNull(kind.apply(null));

        java.util.function.Function<String, String> key = grant -> {
            var contents = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.describe(grant).getContents();
            return contents instanceof net.minecraft.network.chat.contents.TranslatableContents t ? t.getKey() : "";
        };
        assertEquals("skin_grant.yggdrasil_origins.random_set", key.apply("random_set"));
        assertEquals("skin_grant.yggdrasil_origins.rarity.random_piece", key.apply("rarity rare random_piece"));
        assertEquals("skin_grant.yggdrasil_origins.rarity.random_set", key.apply("legendary random_set"));
    }

    @Test
    void skinScrollSaysWhetherItIsRandomAndWhatItGives() {
        var data = (java.util.function.Function<String, org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData>)
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData::of;
        SkinCatalog.Entry entry = SkinCatalog.all().stream().filter(e -> !e.isWholeSetOnly()).findFirst().orElseThrow();
        String origin = entry.origin();
        for (String random : List.of("random_set", "random_piece", "legendary random_set", "rarity epic random_piece",
                "current random_piece", origin + " random_set", entry.id() + " random")) {
            assertTrue(data.apply(random).isRandom(), random);
        }
        for (String fixed : List.of(entry.id(), entry.id() + " head", origin + " " + entry.index() + " next",
                "origin " + origin, "legendary", "all", "current 1 full")) {
            assertFalse(data.apply(fixed).isRandom(), fixed);
        }
        var pool = grantData("{pool:['" + entry.id() + "','" + origin + " legendary']}").getOrThrow();
        assertTrue(pool.isRandom(), "a choice of two is random");
        var single = grantData("{pool:['" + entry.id() + "']}").getOrThrow();
        assertFalse(single.isRandom(), "a pool of one names one skin");
        // a scroll whose random part was fixed when it dropped (resolve: on_drop) is not random any more
        assertFalse(data.apply("random_set").withGrant(entry.id()).isRandom());

        var none = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.Filter.NONE;
        var service = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.class;
        assertNotNull(service);
        var exact = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview(entry.id(), none, null, null);
        assertEquals("EXACT", exact.unit().name());
        assertEquals(List.of(entry), exact.skins());
        assertEquals(-1, exact.fresh(), "unknown ownership is not guessed");
        assertEquals(1, org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview(entry.id(), none, null, java.util.Set.of()).fresh());
        assertEquals(0, org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview(entry.id(), none, null, java.util.Set.of(entry.id())).fresh());

        var sets = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview("random_set", none, null, null);
        assertEquals("ONE_SET", sets.unit().name());
        assertEquals(SkinCatalog.all().size(), sets.choices());
        int pieces = SkinCatalog.all().stream().filter(e -> !e.isWholeSetOnly()).mapToInt(SkinCatalog.Entry::slotCount).sum();
        var randomPiece = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview("random_piece", none, null,
            java.util.Set.of(entry.id()));
        assertEquals(pieces, randomPiece.choices());
        assertEquals(pieces - entry.slotCount(), randomPiece.fresh(), "the owned set's pieces are not new");
        var legendary = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview("legendary", none, null, null);
        assertEquals("EVERY", legendary.unit().name());
        assertEquals(SkinCatalog.byRarity(SkinCatalog.Rarity.LEGENDARY), legendary.skins());

        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview("current random_set", none, "", null),
            "no origin, nothing to show");
        assertEquals(SkinCatalog.forOrigin(origin), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview("current random_set", none, origin, null).skins());
        for (String unknown : List.of("no_such_origin 1", origin + " 999", "no_such_skin")) {
            var missing = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.preview(unknown, none, null, null);
            assertEquals("EXACT", missing.unit().name(), unknown);
            assertEquals(0, missing.named(), "unknown skins are told apart: " + unknown);
        }
        var otherTier = grantData("{grant:'" + entry.id() + "',rarity:'"
            + (entry.rarity() == SkinCatalog.Rarity.COMMON ? "epic" : "common") + "'}").getOrThrow();
        var filtered = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview(entry.id(), otherTier.filter(), null, null);
        assertTrue(filtered.skins().isEmpty());
        assertEquals(1, filtered.named(), "...from skins the filters rule out");

        java.util.function.Function<org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData, List<String>> keys = scroll -> {
            List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
            org.origins_yggdrasil.yggdrasil_origins.item.SkinScrollTooltip.append(scroll, lines);
            List<String> out = new java.util.ArrayList<>();
            java.util.ArrayDeque<net.minecraft.network.chat.Component> todo = new java.util.ArrayDeque<>(lines);
            while (!todo.isEmpty()) {
                var part = todo.pop();
                if (part.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t) {
                    out.add(t.getKey());
                    for (Object arg : t.getArgs()) {
                        if (arg instanceof net.minecraft.network.chat.Component c) todo.add(c);
                    }
                }
                todo.addAll(part.getSiblings());
            }
            return out;
        };
        List<String> fixedLines = keys.apply(data.apply(entry.id()));
        assertTrue(fixedLines.contains("item.yggdrasil_origins.skin_scroll.fixed"), fixedLines::toString);
        assertTrue(fixedLines.contains("item.yggdrasil_origins.skin_scroll.detail.skin"), fixedLines::toString);
        assertTrue(fixedLines.contains("item.yggdrasil_origins.skin_scroll.detail.set"), fixedLines::toString);
        assertTrue(fixedLines.contains("item.yggdrasil_origins.skin_scroll.detail.part.full"), fixedLines::toString);
        assertTrue(fixedLines.contains(entry.translationKey()), "the set is named: " + fixedLines);
        CosmeticSlot firstSlot = entry.slots().iterator().next();
        List<String> pieceLines = keys.apply(data.apply(entry.id() + " " + firstSlot.key()));
        assertTrue(pieceLines.contains("item.yggdrasil_origins.skin_scroll.detail.part.slot"), pieceLines::toString);
        assertTrue(pieceLines.contains("gui.yggdrasil_origins.customise.zone." + firstSlot.key()), pieceLines::toString);
        List<String> nextLines = keys.apply(data.apply(origin + " " + entry.index() + " next"));
        assertTrue(nextLines.contains("item.yggdrasil_origins.skin_scroll.detail.part.next_any"), nextLines::toString);
        List<String> piecesLines = keys.apply(data.apply("random_piece"));
        assertTrue(piecesLines.contains("item.yggdrasil_origins.skin_scroll.detail.entry"), piecesLines::toString);
        assertTrue(piecesLines.stream().anyMatch(k -> k.startsWith("gui.yggdrasil_origins.customise.zone.")),
            "every listed set names its pieces: " + piecesLines);

        // the name of a scroll for one named skin says which set and which piece
        var grant = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.class;
        assertNotNull(grant);
        assertEquals(java.util.Optional.of(entry), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.namedSkin(entry.id()));
        assertEquals(java.util.Optional.of(entry), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant
            .namedSkin(origin + " " + entry.index() + " head"));
        for (String notOne : List.of("random_set", "current 1", "origin " + origin, "legendary", origin + " random_piece",
                origin + " 999")) {
            assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.namedSkin(notOne).isEmpty(), notOne);
        }
        assertEquals(java.util.Optional.of(entry), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant
            .namedSkin("current " + entry.index() + " head", origin), "a reader's own set names a current scroll");
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.namedSkin("current random_set", origin).isEmpty());
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.namedSkin("current 1", "").isEmpty());
        assertEquals("full", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.modeWord(entry.id()));
        assertEquals("full", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.modeWord(entry.id() + " set"));
        assertEquals("next", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.modeWord(origin + " 2 piece"));
        assertEquals("head", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.modeWord(origin + " legendary head"));
        assertEquals("random", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.modeWord(entry.id() + " random"));
        List<String> randomLines = keys.apply(data.apply("random_set"));
        assertTrue(randomLines.contains("item.yggdrasil_origins.skin_scroll.random"), randomLines::toString);
        assertTrue(randomLines.contains("item.yggdrasil_origins.skin_scroll.detail.sets"), randomLines::toString);
        assertTrue(randomLines.contains("item.yggdrasil_origins.skin_scroll.detail.entry"), randomLines::toString);
        List<String> unknownLines = keys.apply(data.apply(origin + " 999"));
        assertTrue(unknownLines.contains("item.yggdrasil_origins.skin_scroll.detail.missing"), unknownLines::toString);
        var withEmptyChoice = grantData("{pool:['random_set','legendary random_piece'],max_rarity:'common'}").getOrThrow();
        List<String> poolLines = keys.apply(withEmptyChoice);
        assertTrue(poolLines.contains("item.yggdrasil_origins.skin_scroll.detail.skipped"), poolLines::toString);
    }

    @Test
    void scrollTooltipReadsAsPlainUkrainian() throws Exception {
        var scroll = grantData("{grant:'elf random_piece',rarity:'epic'}").getOrThrow();
        assertEquals("\"elf random_piece\" rarity=epic", scroll.summary(), "F3+H names the filter as the data does");

        JsonObject uk = JsonParser.parseString(Files.readString(
            Path.of("src/main/resources/assets/yggdrasil_origins/lang/uk_ua.json"))).getAsJsonObject();
        net.minecraft.locale.Language before = net.minecraft.locale.Language.getInstance();
        net.minecraft.locale.Language.inject(new net.minecraft.locale.Language() {
            @Override
            public String getOrDefault(String key, String fallback) {
                return uk.has(key) ? uk.get(key).getAsString() : fallback;
            }

            @Override
            public boolean has(String key) {
                return uk.has(key);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return false;
            }

            @Override
            public net.minecraft.util.FormattedCharSequence getVisualOrder(net.minecraft.network.chat.FormattedText text) {
                return net.minecraft.util.FormattedCharSequence.EMPTY;
            }
        });
        String text;
        try {
            List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
            org.origins_yggdrasil.yggdrasil_origins.item.SkinScrollTooltip.append(scroll, lines);
            text = String.join("\n", lines.stream().map(net.minecraft.network.chat.Component::getString).toList());
        } finally {
            net.minecraft.locale.Language.inject(before);
        }
        System.out.println(text);
        assertTrue(text.startsWith("Випадковий сувій: "), text);
        assertTrue(text.contains("Випаде одна з частин нижче (усього: "), "a random piece is not picked by you: " + text);
        assertTrue(text.contains("Рідкість: Епічний"), "rarity is \"рідкість\", as in the Wardrobe: " + text);
        assertFalse(text.contains("%s") || text.contains("yggdrasil_origins.") || text.contains("на вибір"), text);
    }

    @Test
    void randomScrollOfOneOriginAndOneRarity() {
        java.util.function.Function<String, String> originOf = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant::originOf;
        assertEquals("elf", originOf.apply("elf random_set"));
        assertEquals("elf", originOf.apply("elf random_piece"));
        assertEquals("elf", originOf.apply("origin elf"));
        assertEquals("current", originOf.apply("current random_piece"));
        for (String none : List.of("random_set", "rarity epic random_set", "legendary", "all", "elf 3", "current 2 head",
                SkinCatalog.all().get(0).id())) {
            assertNull(originOf.apply(none), none);
        }

        // what "/ygg skin scroll @p random elf epic set" writes: the elf sets, epic ones only
        var epic = grantData("{grant:'elf random_set',rarity:'epic'}").getOrThrow();
        assertTrue(epic.isRandom());
        var preview = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview("elf random_set", epic.filter(), null, null);
        List<SkinCatalog.Entry> expected = SkinCatalog.forOrigin("elf").stream()
            .filter(e -> e.rarity() == SkinCatalog.Rarity.EPIC).toList();
        assertFalse(expected.isEmpty());
        assertEquals(expected, preview.skins());
        var pieces = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService
            .preview("elf random_piece", epic.filter(), null, null);
        assertEquals(expected.stream().filter(e -> !e.isWholeSetOnly()).mapToInt(SkinCatalog.Entry::slotCount).sum(),
            pieces.choices());
    }

    @Test
    void scrollCommandReadsTheRandomAndTheSetForms() {
        var dispatcher = new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        dispatcher.register(net.minecraft.commands.Commands.literal("ygg")
            .then(org.origins_yggdrasil.yggdrasil_origins.visual.SkinCommands.branch()));
        var source = new net.minecraft.commands.CommandSourceStack(net.minecraft.commands.CommandSource.NULL,
            net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec2.ZERO, null, 4, "test",
            net.minecraft.network.chat.Component.literal("test"), null, null);
        String id = SkinCatalog.all().get(0).id();
        for (String command : List.of(
                "ygg skin scroll @p random elf epic piece 3", "ygg skin scroll @p random elf",
                "ygg skin scroll @p random any legendary", "ygg skin scroll @p random current rare set",
                "ygg skin scroll @p set \"Moon Silver\" head 2", "ygg skin scroll @p set " + id,
                "ygg skin scroll @p random_set", "ygg skin scroll @p 2 elf 3 head",
                "ygg skin token @a random dwarf rare piece")) {
            var parse = dispatcher.parse(command, source);
            assertTrue(parse.getExceptions().isEmpty(), command + ": " + parse.getExceptions());
            assertFalse(parse.getReader().canRead(), command + ": stopped at " + parse.getReader().getCursor());
            assertNotNull(parse.getContext().build(command).getCommand(), command + " runs");
        }
        // "random_set" is still a grant, not the "random" form
        var grant = dispatcher.parse("ygg skin scroll @p random_set", source);
        assertTrue(grant.getContext().build("ygg skin scroll @p random_set").getNodes().stream()
            .anyMatch(node -> "grant".equals(node.getNode().getName())));

        java.util.function.Function<String, List<String>> suggest = typed -> dispatcher
            .getCompletionSuggestions(dispatcher.parse(typed, source)).join().getList().stream()
            .map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
        List<String> origins = suggest.apply("ygg skin scroll @p random ");
        assertTrue(origins.containsAll(List.of("any", "current", "elf", "dwarf")), origins::toString);
        List<String> rarities = suggest.apply("ygg skin scroll @p random elf ");
        assertTrue(rarities.containsAll(List.of("any", "common", "uncommon", "rare", "epic", "legendary")),
            rarities::toString);
        assertEquals(List.of("piece", "set"), suggest.apply("ygg skin scroll @p random elf epic "));
        assertTrue(suggest.apply("ygg skin scroll @p set " + id.substring(0, 6)).contains(id));
        assertTrue(suggest.apply("ygg skin scroll @p set " + id + " ").contains("full"));
    }

    @Test
    void skinSetsAreFoundByIdOrByTheirName() {
        var names = org.origins_yggdrasil.yggdrasil_origins.visual.SkinSetNames.class;
        assertNotNull(names);
        SkinCatalog.Entry entry = SkinCatalog.all().get(0);
        java.util.function.Function<SkinCatalog.Entry, String> shown = e -> e == entry ? "Золота Підвіска" : e.id();
        java.util.function.Function<String, List<SkinCatalog.Entry>> find =
            typed -> org.origins_yggdrasil.yggdrasil_origins.visual.SkinSetNames.find(typed, shown);
        assertEquals(List.of(entry), find.apply(entry.id()));
        assertEquals(List.of(entry), find.apply(entry.id().toUpperCase(java.util.Locale.ROOT)));
        assertEquals(List.of(entry), find.apply("\"золота  підвіска\""), "quotes, case and spaces do not matter");
        assertEquals(List.of(entry), find.apply("підвіск"), "a unique part of a name is enough");
        assertTrue(find.apply("no such set").isEmpty());
        assertTrue(find.apply("").isEmpty());
        assertTrue(find.apply(entry.origin()).size() > 1, "an origin alone fits several sets");
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinSetNames.matches(entry, "", shown));
        assertEquals("\"a \\\"b\\\"\"", org.origins_yggdrasil.yggdrasil_origins.visual.SkinSetNames.quoted("a \"b\""));
    }

    @Test
    void skinGrantChecksNamesAndSuggestsTheNextWord() {
        var grant = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.class;
        SkinCatalog.Entry entry = SkinCatalog.all().get(0);
        String origin = entry.origin().contains(":") ? entry.origin().substring(entry.origin().indexOf(':') + 1)
            : entry.origin();
        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(entry.id() + " full"));
        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(origin + " " + entry.index()));
        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check("random_set"));
        assertNotNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check("no_such_origin 1"));
        assertNotNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(origin + " 999"));
        assertNotNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check("origin no_such_origin"));
        assertNotNull(grant);

        List<String> start = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.nextWords("");
        assertTrue(start.containsAll(List.of("random_set", "random_piece", "current", origin, entry.id())), start::toString);
        assertEquals(List.of("random_piece", "random_set"),
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.nextWords("rarity epic "));
        List<String> afterOrigin = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.nextWords(origin + " ");
        assertTrue(afterOrigin.containsAll(List.of("legendary", "random_set", Integer.toString(entry.index()))),
            afterOrigin::toString);
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.nextWords(entry.id() + " ").contains("full"));
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.nextWords("random_set ").isEmpty());
    }

    @Test
    void skinGrantLootFunctionReadsItsJson() {
        var json = JsonParser.parseString("{\"grant\": \"current random_piece\", \"direct\": true}");
        var parsed = org.origins_yggdrasil.yggdrasil_origins.item.SkinGrantFunction.CODEC.codec()
            .parse(com.mojang.serialization.JsonOps.INSTANCE, json);
        assertTrue(parsed.isSuccess(), () -> parsed.error().map(Object::toString).orElse(""));
        var broken = JsonParser.parseString("{\"grant\": \"rarity shiny\"}");
        assertTrue(org.origins_yggdrasil.yggdrasil_origins.item.SkinGrantFunction.CODEC.codec()
            .parse(com.mojang.serialization.JsonOps.INSTANCE, broken).isError());
    }

    private static com.mojang.serialization.DataResult<org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData>
            grantData(String json) {
        return org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.CODEC.parse(
            com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(json));
    }

    @Test
    void skinGrantDataReadsTheShortAndTheLongForm() {
        var plain = grantData("'random_set'");
        assertTrue(plain.isSuccess());
        assertTrue(plain.getOrThrow().isPlain());
        // written back as the short form, so old scrolls and /give strings look the same
        var encoded = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.CODEC.encodeStart(
            com.mojang.serialization.JsonOps.INSTANCE, plain.getOrThrow()).getOrThrow();
        assertTrue(encoded.isJsonPrimitive());

        var full = grantData("{pool:[{grant:'random_set',weight:3},'legendary random_piece'],"
            + "min_rarity:'rare',slots:'head',exclude:['elf'],only_missing:false,fallback:'random_piece'}");
        assertTrue(full.isSuccess(), () -> full.error().map(Object::toString).orElse(""));
        var data = full.getOrThrow();
        assertEquals(2, data.pool().size());
        assertEquals(3, data.pool().get(0).weight());
        assertEquals(1, data.pool().get(1).weight());
        assertFalse(data.onlyMissing());
        assertEquals(List.of(org.origins_yggdrasil.yggdrasil_origins.visual.CosmeticSlot.HEAD), data.filter().slots());
        assertEquals(SkinCatalog.Rarity.RARE, data.rarity());

        // clear errors for what a pack author gets wrong
        assertTrue(grantData("{}").isError(), "neither grant nor pool");
        assertTrue(grantData("{grant:'random_set',pool:['random_piece']}").isError(), "both grant and pool");
        assertTrue(grantData("{grant:'random_set',rarity:'shiny'}").isError(), "unknown rarity");
        assertTrue(grantData("{grant:'random_set',slots:['tail']}").isError(), "unknown slot");
        assertTrue(grantData("{grant:'random_set',min_rarity:'epic',max_rarity:'rare'}").isError(), "min above max");
        assertTrue(grantData("{pool:[{grant:'random_set',weight:0}]}").isError(), "weight must be positive");
        assertFalse(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData.problems().isEmpty(),
            "problems are kept for /ygg doctor");
    }

    @Test
    void skinGrantFiltersNarrowWhatIsPicked() {
        var random = net.minecraft.util.RandomSource.create(7L);
        java.util.function.Function<String, List<String>> plan = json ->
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.plan(null, grantData(json).getOrThrow(), random);

        for (int i = 0; i < 10; i++) {
            List<String> legendary = plan.apply("{grant:'random_set',rarity:'legendary'}");
            assertEquals(1, legendary.size());
            assertEquals(SkinCatalog.Rarity.LEGENDARY, SkinCatalog.byId(legendary.get(0)).orElseThrow().rarity());

            List<String> head = plan.apply("{grant:'random_piece',slots:['head'],whole_only:false}");
            assertEquals(1, head.size());
            assertTrue(head.get(0).endsWith(" head"), head::toString);
        }

        SkinCatalog.Entry entry = SkinCatalog.all().get(0);
        List<String> origin = plan.apply("{grant:'origin " + entry.origin() + "',exclude:['" + entry.id() + "']}");
        assertFalse(origin.isEmpty());
        assertFalse(origin.contains(entry.id()), "excluded skin is never given");
        assertTrue(origin.stream().allMatch(id -> SkinCatalog.byId(id).orElseThrow().origin().equals(entry.origin())));

        assertTrue(plan.apply("{grant:'random_set',origins:['no_such_origin']}").isEmpty());
        assertEquals(List.of(entry.id()), plan.apply("{pool:[{grant:'" + entry.id() + "',weight:5}]}"));

        // fixed at the moment the loot is rolled; nothing left -> the fallback is written instead
        var resolved = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.resolveNow(
            grantData("{grant:'random_set',rarity:'legendary'}").getOrThrow(), null, random);
        assertTrue(SkinCatalog.byId(resolved.grant().orElseThrow()).isPresent(), resolved::toString);
        var fallback = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService.resolveNow(
            grantData("{grant:'random_set',origins:['no_such_origin'],fallback:'random_piece'}").getOrThrow(), null, random);
        assertEquals("random_piece", fallback.grant().orElseThrow());
    }

    @Test
    void setSkinGrantLootFunctionTakesEveryOption() {
        var codec = org.origins_yggdrasil.yggdrasil_origins.item.SkinGrantFunction.CODEC.codec();
        var json = JsonParser.parseString("{grant:'legendary random_set',resolve:'on_drop',bind_to_player:true,"
            + "name:{text:'Hoard Scroll',color:'gold'},lore:['Found in the lair'],direct_grant:true,"
            + "all_nearby_players:32,min_rarity:'epic',only_missing:true,fallback:'random_piece',"
            + "conditions:[{condition:'minecraft:random_chance',chance:0.5}]}");
        var parsed = codec.parse(com.mojang.serialization.JsonOps.INSTANCE, json);
        assertTrue(parsed.isSuccess(), () -> parsed.error().map(Object::toString).orElse(""));
        assertTrue(codec.parse(com.mojang.serialization.JsonOps.INSTANCE,
            JsonParser.parseString("{grant:'random_set',resolve:'later'}")).isError());
        assertTrue(codec.parse(com.mojang.serialization.JsonOps.INSTANCE,
            JsonParser.parseString("{grant:'random_set',all_nearby_players:-1}")).isError());
    }

    @Test
    void dragonbornBreathUsesOnlySupportedActions() throws Exception {
        try (var in = YggdrasilCoreTest.class.getResourceAsStream(
                "/data/yggdrasil_origins/powers/dragonborn_breath.json")) {
            assertNotNull(in);
            JsonObject power = JsonParser.parseReader(new java.io.InputStreamReader(in,
                java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            // set off by a melee hit (not a chance, not a key), with its own cooldown
            assertEquals("apoli:self_action_on_hit", power.get("type").getAsString());
            assertFalse(power.has("key"), "the breath is not on the active key");
            assertEquals("minecraft:player_attack",
                power.getAsJsonObject("damage_condition").get("damage_type").getAsString(),
                "only a melee hit breathes: arrows and the breath's own fire do not");
            assertNotNull(org.origins_yggdrasil.yggdrasil_origins.power.DamageConditions.parse(
                power.get("damage_condition")));
            int cooldown = power.get("cooldown").getAsInt();
            assertTrue(cooldown >= 160 && cooldown <= 240, "breath cooldown should be 8-12 s, was " + cooldown);
            JsonObject breath = power.getAsJsonObject("entity_action");
            assertEquals("yggdrasil_origins:breath", breath.get("type").getAsString());
            float range = breath.get("range").getAsFloat();
            float angle = breath.get("angle").getAsFloat();
            assertTrue(range >= 5.0f && range <= 6.0f, "cone 5-6 blocks");
            assertTrue(angle >= 35.0f && angle <= 45.0f, "cone 35-45 degrees");
            assertFalse(breath.get("ignite_blocks").getAsBoolean(), "blocks catch fire only when a pack opts in");
            assertNotNull(org.origins_yggdrasil.yggdrasil_origins.power.Actions.parse(breath),
                "the breath and every modifier condition must be understood");
            assertNotNull(org.origins_yggdrasil.yggdrasil_origins.power.Conditions.entity(power.get("condition")),
                "the hunger and underwater checks must be understood");
        }
    }

    /**
     * A max health whose modifier map was damaged by another mod (an empty entry left by a change
     * from another thread) throws on every read and used to stop the server tick. The guard rebuilds
     * it from the whole modifiers: values, permanence and the ids stay; only the empty entries go.
     */
    @Test
    @SuppressWarnings("unchecked")
    void damagedMaxHealthIsRebuiltInsteadOfStoppingTheTick() throws Exception {
        var instance = new net.minecraft.world.entity.ai.attributes.AttributeInstance(
            net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, changed -> { });
        var add = net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE;
        var times = net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL;
        ResourceLocation ours = ResourceLocation.fromNamespaceAndPath("yggdrasil_origins", "elf_health");
        ResourceLocation theirs = ResourceLocation.fromNamespaceAndPath("other_mod", "bonus");
        ResourceLocation late = ResourceLocation.fromNamespaceAndPath("other_mod", "late");
        instance.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(ours, 4.0D, add));
        instance.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(theirs, 0.5D, times));
        assertEquals(36.0D, instance.getValue(), 1.0E-9);

        var byOperation = (java.util.Map<net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation,
            java.util.Map<ResourceLocation, net.minecraft.world.entity.ai.attributes.AttributeModifier>>) field(instance, "modifiersByOperation");
        var byId = (java.util.Map<ResourceLocation, net.minecraft.world.entity.ai.attributes.AttributeModifier>) field(instance, "modifierById");
        var permanent = (java.util.Map<ResourceLocation, net.minecraft.world.entity.ai.attributes.AttributeModifier>) field(instance, "permanentModifiers");

        // what a race leaves behind: an id with no modifier; the next change makes the value stale
        byOperation.get(add).put(ResourceLocation.fromNamespaceAndPath("other_mod", "torn"), null);
        instance.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(late, 2.0D, add));
        assertThrows(NullPointerException.class, instance::getValue, "the damaged map throws, as in the crash");

        var rebuilt = org.origins_yggdrasil.yggdrasil_origins.power.AttributeGuard.rebuild(instance, byId, byOperation, permanent);
        assertEquals(List.of(ours, theirs, late), rebuilt.kept());
        assertEquals(1, rebuilt.dropped());
        assertEquals((20.0D + 4.0D + 2.0D) * 1.5D, instance.getValue(), 1.0E-9, "the value is right again");
        assertTrue(permanent.containsKey(theirs), "a permanent modifier stays permanent");
        assertFalse(permanent.containsKey(ours), "a transient one stays transient");
        assertEquals(3, instance.getModifiers().size());

        // a rebuilt attribute keeps working normally
        instance.removeModifier(late);
        assertEquals((20.0D + 4.0D) * 1.5D, instance.getValue(), 1.0E-9);
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    /**
     * A colour picked for a custom skin belongs to its slot: it survives JSON (network, external
     * storage) and the player attachment, stays when the slot's skin changes, and only real colours
     * for real slots are read back.
     */
    @Test
    void customSkinColoursAreKeptPerSlot() {
        VisualStyle worn = new VisualStyle(java.util.Map.of(), "tiefling_01_classic_curved")
            .withSkinTint(CosmeticSlot.HEAD, 0x3366CC)
            .withSkinTint(CosmeticSlot.BACK, 0xAA2211);
        assertEquals(0x3366CC, worn.skinTint(CosmeticSlot.HEAD));
        assertEquals(VisualStyle.NO_TINT, worn.skinTint(CosmeticSlot.TORSO), "an unpainted slot keeps the skin's colours");

        assertEquals(worn, VisualStyle.fromJson(worn.toJson()), "JSON round trip");
        assertEquals(worn, VisualStyle.fromStorage(worn.toStorage()), "attachment round trip");

        VisualStyle swapped = worn.withSlot(CosmeticSlot.HEAD, "tiefling_02_other");
        assertEquals(0x3366CC, swapped.skinTint(CosmeticSlot.HEAD), "the colour belongs to the slot");
        assertEquals(VisualStyle.NO_TINT, worn.withSkinTint(CosmeticSlot.HEAD, VisualStyle.NO_TINT)
            .skinTint(CosmeticSlot.HEAD), "no colour gives the skin its own colours back");

        VisualStyle standardHead = worn.withSlot(CosmeticSlot.HEAD, "").skinTintsOnSkins();
        assertEquals(VisualStyle.NO_TINT, standardHead.skinTint(CosmeticSlot.HEAD), "a standard slot has no skin colour");
        assertEquals(0xAA2211, standardHead.skinTint(CosmeticSlot.BACK));

        com.google.gson.JsonObject damaged = worn.toJson();
        damaged.addProperty("_tint_torso", "not a colour");
        damaged.addProperty("_tint_left_arm", -5);
        damaged.addProperty("_tint_wing", 0x123456);
        VisualStyle read = VisualStyle.fromJson(damaged);
        assertEquals(VisualStyle.NO_TINT, read.skinTint(CosmeticSlot.TORSO));
        assertEquals(VisualStyle.NO_TINT, read.skinTint(CosmeticSlot.LEFT_ARM));
        assertEquals(worn.skinTints(), read.skinTints(), "nothing but the real colours is read");
    }

    /** A recoloured pixel keeps its brightness and takes the colour: the pattern and shading stay. */
    @Test
    void skinRecolourKeepsShadingAndTakesTheColour() {
        int tint = 0x3366CC;
        int grey = 0x808080;
        float mean = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.luma(0x80, 0x80, 0x80);
        assertEquals(tint, org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(grey, tint, mean),
            "a pixel of average brightness becomes exactly the colour");
        int darker = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(0x404040, tint, mean);
        assertEquals(0x1A3366, darker, "half as bright, half the colour");
        assertEquals(0, org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(0x000000, tint, mean),
            "black stays black");
        int lighter = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(0xFFFFFF, tint, mean);
        assertTrue(((lighter >> 16) & 0xFF) > 0x33 && (lighter & 0xFF) > 0xCC, "highlights fade towards white");
        // a saturated texture is recoloured, not muddied: its gold turns into the colour's own hue
        int gold = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(0xD4A017, tint,
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.luma(0xD4, 0xA0, 0x17));
        assertEquals(tint, gold);
    }

    /**
     * The standard parts share one sheet, light parts beside dark ones: each part is measured on
     * its own, so each takes the picked colour on average instead of mixing with its own colour.
     */
    @Test
    void sheetPartsEachTakeThePickedColour() {
        int w = 6;
        int h = 2;
        int dark = 0xFF303030;
        int light = 0xFFD0D0D0;
        int none = 0x00000000;
        // a dark part (two columns), a gap, a light part (three columns)
        int[] sheet = {
            dark, dark, none, light, light, light,
            dark, dark, none, light, light, light,
        };
        float[] means = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pieceBrightness(sheet, w, h);
        float darkLuma = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.luma(0x30, 0x30, 0x30);
        float lightLuma = org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.luma(0xD0, 0xD0, 0xD0);
        assertEquals(darkLuma, means[0], 1e-6F);
        assertEquals(darkLuma, means[7], 1e-6F);
        assertEquals(lightLuma, means[3], 1e-6F);
        assertEquals(1.0F, means[2], "a transparent pixel belongs to no part");
        int tint = 0x22AA44;
        assertEquals(tint, org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(dark & 0xFFFFFF, tint, means[0]),
            "the dark part takes the colour itself, not a dark mix of it");
        assertEquals(tint, org.origins_yggdrasil.yggdrasil_origins.visual.SkinRecolour.pixel(light & 0xFFFFFF, tint, means[4]),
            "and so does the light one");
    }

    /**
     * A slot can be taken off: the player's own skin shows there. It needs nothing unlocked, it is
     * kept through JSON and the attachment, and putting a skin or the standard look back ends it.
     */
    @Test
    void slotsCanBeTakenOff() {
        VisualStyle worn = new VisualStyle(java.util.Map.of(), "tiefling_01_classic_curved")
            .withSkinTint(CosmeticSlot.HEAD, 0x3366CC)
            .withBare(CosmeticSlot.HEAD)
            .withBare(CosmeticSlot.LEFT_ARM);
        assertTrue(worn.isBare(CosmeticSlot.HEAD));
        assertTrue(worn.isBare(CosmeticSlot.LEFT_ARM));
        assertFalse(worn.isBare(CosmeticSlot.RIGHT_ARM));
        assertEquals("", worn.slotSkin(CosmeticSlot.HEAD), "a slot taken off wears no skin");
        assertEquals(VisualStyle.NO_TINT, worn.skinTint(CosmeticSlot.HEAD), "nor its colour");
        assertEquals("tiefling_01_classic_curved", worn.slotSkin(CosmeticSlot.TORSO), "the other slots stay");

        assertEquals(worn, VisualStyle.fromJson(worn.toJson()), "JSON round trip");
        assertEquals(worn, VisualStyle.fromStorage(worn.toStorage()), "attachment round trip");
        assertEquals("head,left_arm", worn.toJson().get("_bare").getAsString());

        assertFalse(worn.withSlot(CosmeticSlot.HEAD, "tiefling_02_other").isBare(CosmeticSlot.HEAD),
            "a skin put back ends it");
        assertFalse(worn.withSlot(CosmeticSlot.HEAD, "").isBare(CosmeticSlot.HEAD),
            "so does the standard look");
        assertTrue(worn.withSkin("").bare().isEmpty(), "the standard full look puts every slot back");

        VisualStyle allOff = VisualStyle.EMPTY.withAllBare();
        assertTrue(allOff.isAllBare());
        assertFalse(allOff.isEmpty(), "taking everything off is a look of its own");
        assertFalse(allOff.hasSkin());
        assertEquals(allOff, VisualStyle.fromJson(allOff.toJson()));
        assertFalse(VisualStyle.EMPTY.withBare(CosmeticSlot.BACK).isEmpty());

        com.google.gson.JsonObject mixed = new com.google.gson.JsonObject();
        mixed.addProperty("_head", "tiefling_01_classic_curved");
        mixed.addProperty("_bare", "head,back,wing");
        VisualStyle read = VisualStyle.fromJson(mixed);
        assertFalse(read.isBare(CosmeticSlot.HEAD), "a skin in the slot wins over taking it off");
        assertTrue(read.isBare(CosmeticSlot.BACK));
        assertEquals(java.util.Set.of(CosmeticSlot.BACK), read.bare(), "words that name no slot are passed over");
    }

    /**
     * Origins that may not wear plate may still wear rogue armour: RPG Series tags the rogue and
     * assassin sets "melee" along with the warrior's, so the "melee" tag alone does not make a set
     * heavy. Vanilla pieces stand in for the RPG ones: leather for an assassin's coat, chainmail for
     * a warrior's, a netherite helmet for a well-armoured rogue hood.
     */
    @Test
    void noPlateOriginsMayWearRogueArmourButNotHeavySets() throws Exception {
        String lightTag = Files.readString(
            Path.of("src/main/resources/data/yggdrasil_origins/tags/item/light_melee_armor.json"));
        assertTrue(lightTag.contains("\"#rogues:armor_type/rogue_armor\""), "rogue and assassin sets are light");
        assertTrue(lightTag.contains("armory_rpgs:deathmantle_armor_chest")
            && lightTag.contains("armory_rpgs:slayer_armor_chest"), "Armory's evasion sets are light");

        var items = (net.minecraft.core.MappedRegistry<net.minecraft.world.item.Item>)
            net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var melee = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
            ResourceLocation.parse("rpg_series:armor_type/melee"));
        var light = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
            ResourceLocation.parse("yggdrasil_origins:light_melee_armor"));
        var leather = net.minecraft.world.item.Items.LEATHER_CHESTPLATE;
        var chainmail = net.minecraft.world.item.Items.CHAINMAIL_CHESTPLATE;
        var netheriteHelmet = net.minecraft.world.item.Items.NETHERITE_HELMET;
        items.bindTags(java.util.Map.of(
            melee, List.of(items.wrapAsHolder(leather), items.wrapAsHolder(chainmail),
                items.wrapAsHolder(netheriteHelmet)),
            light, List.of(items.wrapAsHolder(leather), items.wrapAsHolder(netheriteHelmet))));
        try {
            for (String power : List.of("vortan_no_plate", "cantharis_no_plate")) {
                JsonObject json = JsonParser.parseString(Files.readString(
                    Path.of("src/main/resources/data/yggdrasil_origins/powers/" + power + ".json"))).getAsJsonObject();
                var chest = org.origins_yggdrasil.yggdrasil_origins.power.Conditions.item(json.get("chest"));
                var head = org.origins_yggdrasil.yggdrasil_origins.power.Conditions.item(json.get("head"));
                assertNotNull(chest, power);
                assertNotNull(head, power);
                assertFalse(chest.test(new net.minecraft.world.item.ItemStack(leather)),
                    power + ": an assassin's coat is light armour");
                assertTrue(chest.test(new net.minecraft.world.item.ItemStack(chainmail)),
                    power + ": a warrior's set is still forbidden");
                assertTrue(chest.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_CHESTPLATE)),
                    power + ": iron plate is forbidden");
                assertTrue(chest.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE)),
                    power + ": diamond plate is forbidden");
                assertFalse(chest.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_CHESTPLATE)),
                    power + ": light vanilla armour is fine");
                assertFalse(head.test(new net.minecraft.world.item.ItemStack(netheriteHelmet)),
                    power + ": rogue armour stays light whatever its armour value");
                assertTrue(head.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_HELMET)),
                    power + ": a diamond helmet is forbidden");
            }
        } finally {
            items.resetTags();
        }
    }

    /** The inventory button: hidden on everyone, then on yourself only, then shown; others are never asked. */
    @Test
    void hiddenArmourCyclesThroughItsThreeModes() {
        var none = org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.NONE;
        var everyone = org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.EVERYONE;
        var self = org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.SELF;
        assertEquals(everyone, none.next(), "the first press hides armour on everyone");
        assertEquals(self, everyone.next(), "the second hides it on yourself only");
        assertEquals(none, self.next(), "the third shows it again");

        assertFalse(none.hidesOn(true));
        assertFalse(none.hidesOn(false));
        assertTrue(everyone.hidesOn(true));
        assertTrue(everyone.hidesOn(false));
        assertTrue(self.hidesOn(true));
        assertFalse(self.hidesOn(false), "other players keep their armour in the self mode");

        for (var mode : org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.values()) {
            assertEquals(mode, org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.parse(mode.key()));
        }
        assertEquals(everyone, org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.parse(" ALL "));
        assertEquals(none, org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.parse(null));
        assertEquals(none, org.origins_yggdrasil.yggdrasil_origins.visual.HiddenArmor.parse("sometimes"),
            "an unknown value shows armour");
    }

    @Test
    void creativeTabHasAScrollForEverySkin() {
        List<String> grants = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.creativeTabGrants();
        assertEquals(grants.size(), Set.copyOf(grants).size(), "a creative tab may not list one stack twice");
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            assertTrue(grants.contains(entry.id()), "no scroll for " + entry.id());
        }
        for (String origin : SkinCatalog.origins()) {
            assertTrue(grants.contains(origin + " random_set"), "no random scroll for " + origin);
        }
        for (String grant : grants) {
            assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(grant),
                "the creative tab's scroll \"" + grant + "\" would give nothing");
        }
    }

    @Test
    void randomScrollsCoverEveryScope() {
        List<String> scopes = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomScopes("yggdrasil_origins:elf");
        assertEquals(List.of("elf", "", "legendary", "common", "uncommon", "rare", "epic"), scopes);
        assertEquals("elf random_set", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomGrant("elf", false));
        assertEquals("random_piece", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomGrant("", true));
        assertEquals("legendary random_set", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomGrant("legendary", false));
        assertEquals("rarity epic random_piece", org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomGrant("epic", true));
        List<String> tab = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.creativeTabGrants();
        for (String scope : scopes) {
            for (boolean piece : new boolean[]{false, true}) {
                String grant = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomGrant(scope, piece);
                assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(grant), grant);
                assertTrue(tab.contains(grant), "the creative tab lacks " + grant);
            }
        }
        for (String origin : SkinCatalog.origins()) {
            assertTrue(tab.contains(origin + " random_piece"), "no random piece scroll for " + origin);
        }
        SkinCatalog.Entry pieces = SkinCatalog.all().stream()
            .filter(e -> e.slotCount() >= 2 && !SkinCatalog.isWholeSetOnly(e.id()))
            .findFirst().orElseThrow();
        String piece = org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomPieceOf(pieces.id());
        assertEquals(pieces.id() + " random", piece);
        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(piece));
        assertTrue(tab.contains(piece), "the creative tab lacks a random piece of " + pieces.id());
        SkinCatalog.all().stream().filter(e -> e.slotCount() == 1).findFirst().ifPresent(single ->
            assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.randomPieceOf(single.id()),
                "a one-piece skin has no random piece apart from itself"));
    }

    @Test
    void wardrobeScrollIsTheOpenSlotsPiece() {
        SkinCatalog.Entry pieces = SkinCatalog.all().stream()
            .filter(e -> e.hasSlot(CosmeticSlot.HEAD) && !SkinCatalog.isWholeSetOnly(e.id()))
            .findFirst().orElseThrow();
        assertEquals(pieces.id(), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.forWardrobe(pieces.id(), null),
            "Full Sets gives the whole skin");
        assertEquals(pieces.id() + " head",
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.forWardrobe(pieces.id().toUpperCase(), CosmeticSlot.HEAD));
        for (CosmeticSlot slot : CosmeticSlot.values()) {
            if (pieces.hasSlot(slot)) continue;
            assertEquals(pieces.id(), org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.forWardrobe(pieces.id(), slot),
                "a piece the skin lacks gives the whole skin");
        }
        assertNull(org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.check(
            org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant.forWardrobe(pieces.id(), CosmeticSlot.HEAD)));
    }

    @Test
    void paletteSlidersReachEveryColourAndGiveItBack() {
        java.util.Random rng = new java.util.Random(7L);
        int[] fixed = {0x000000, 0xFFFFFF, 0x808080, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0x00FFFF,
            0xFF00FF, 0x9E1B32, 0x2C1628, 0xD9C3B0, 0x010203, 0xFEFDFC};
        for (int i = 0; i < fixed.length + 20000; i++) {
            int rgb = i < fixed.length ? fixed[i] : rng.nextInt(0x1000000);
            float[] hsv = org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.fromRgb(rgb);
            for (float c : hsv) assertTrue(c >= 0.0F && c <= 1.0F, () -> Integer.toHexString(rgb));
            assertEquals(rgb, org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.toRgb(hsv[0], hsv[1], hsv[2]),
                () -> String.format("#%06X", rgb));
        }
        // the hue slider's two ends are both red, and out-of-range sliders stay in the colour range
        assertEquals(0xFF0000, org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.toRgb(0.0F, 1.0F, 1.0F));
        assertEquals(0xFF0000, org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.toRgb(1.0F, 1.0F, 1.0F));
        assertEquals(0xFFFFFF, org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.toRgb(0.5F, -1.0F, 2.0F));
        assertEquals(0x000000, org.origins_yggdrasil.yggdrasil_origins.visual.Hsv.toRgb(0.5F, 1.0F, -1.0F));
    }

    /**
     * The weapon attributes of Attributes_LD and the weapons each one reaches through its item
     * tags. A weapon matched by two of them is multiplied by both, so it is listed here to catch
     * an origin that hands one weapon two bonuses (or two penalties) at once.
     */
    private static final Map<String, Set<String>> WEAPON_ATTRIBUTES = Map.ofEntries(
        Map.entry("warrior_weapon_damage", Set.of("glaive", "double_axe", "claymore", "mace", "sword")),
        Map.entry("axe_damage", Set.of("axe", "double_axe")),
        Map.entry("berserker_weapon_damage", Set.of("berserker_axe", "double_axe")),
        Map.entry("paladin_weapon_damage", Set.of("claymore", "mace", "hammer")),
        Map.entry("claymore_damage", Set.of("claymore")),
        Map.entry("mace_damage", Set.of("mace")),
        Map.entry("hammer_damage", Set.of("hammer")),
        Map.entry("glaive_damage", Set.of("glaive")),
        Map.entry("sword_damage", Set.of("sword")),
        Map.entry("tundra_hunter_weapon_damage", Set.of("sword")),
        Map.entry("rogue_weapon_damage", Set.of("dagger", "sickle")),
        Map.entry("deadeye_weapon_damage", Set.of("dagger", "sickle")),
        Map.entry("dagger_damage", Set.of("dagger")),
        Map.entry("sickle_damage", Set.of("sickle")),
        Map.entry("archer_melee_damage", Set.of("spear")),
        Map.entry("war_archer_weapon_damage", Set.of("axe", "spear")),
        Map.entry("spear_damage", Set.of("spear")),
        Map.entry("knuckles_damage", Set.of("knuckles")),
        Map.entry("forcemaster_weapon_damage", Set.of("knuckles")),
        Map.entry("stave_damage", Set.of("stave")),
        Map.entry("wand_damage", Set.of("wand")),
        Map.entry("bard_weapon_damage", Set.of("rapier")));

    private static final Path DATA = Path.of("src/main/resources/data/yggdrasil_origins");

    /** Every origin's own power list, by origin id; the paths are origins too. */
    private static Map<String, List<String>> powersOfOrigins() throws Exception {
        assertTrue(Files.isDirectory(DATA), "the test reads the data from the project directory");
        Map<String, List<String>> powersOf = new TreeMap<>();
        try (var files = Files.list(DATA.resolve("origins"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                JsonObject origin = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                List<String> powers = new ArrayList<>();
                if (origin.has("powers")) {
                    origin.getAsJsonArray("powers").forEach(p -> {
                        String ref = p.getAsString();
                        if (ref.startsWith("yggdrasil_origins:")) powers.add(ref.substring("yggdrasil_origins:".length()));
                    });
                }
                powersOf.put(file.getFileName().toString().replace(".json", ""), powers);
            }
        }
        return powersOf;
    }

    /** What a player can be: every origin alone, and every origin with each of its paths. */
    private static List<List<String>> builds(Map<String, List<String>> powersOf) {
        List<List<String>> builds = new ArrayList<>();
        for (String origin : powersOf.keySet()) {
            if (origin.startsWith("path_")) continue;
            builds.add(List.of(origin));
            for (String path : powersOf.keySet()) {
                // a path belongs to the origin whose id follows "path_": path_half_giant_stride -> half_giant
                if (path.startsWith("path_" + origin + "_")
                    && powersOf.keySet().stream().noneMatch(o -> !o.startsWith("path_") && o.length() > origin.length()
                        && path.startsWith("path_" + o + "_"))) {
                    builds.add(List.of(origin, path));
                }
            }
        }
        return builds;
    }

    private static JsonObject power(String power) throws Exception {
        Path file = DATA.resolve("powers").resolve(power + ".json");
        assertTrue(Files.isRegularFile(file), power);
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    @Test
    void noOriginOrPathScalesOneWeaponTwice() throws Exception {
        Map<String, List<String>> powersOf = powersOfOrigins();
        List<List<String>> builds = builds(powersOf);
        List<String> clashes = new ArrayList<>();
        for (List<String> combo : builds) {
            Map<String, Set<String>> byWeapon = new TreeMap<>();
            for (String id : combo) {
                for (String power : powersOf.get(id)) {
                    Set<String> attributes = new TreeSet<>();
                    weaponAttributes(power(power), attributes);
                    for (String attribute : attributes) {
                        Set<String> weapons = WEAPON_ATTRIBUTES.get(attribute);
                        assertNotNull(weapons, power + ": attributes_ld:" + attribute
                            + " is not mapped to its weapons in WEAPON_ATTRIBUTES");
                        for (String weapon : weapons) byWeapon.computeIfAbsent(weapon, w -> new TreeSet<>()).add(attribute);
                    }
                }
            }
            byWeapon.forEach((weapon, attributes) -> {
                if (attributes.size() > 1) clashes.add(String.join("+", combo) + ": " + weapon + " <- " + attributes);
            });
        }
        assertTrue(builds.size() > 20, "found the origins and their paths");
        assertTrue(clashes.isEmpty(), () -> "one weapon scaled by two attributes:\n  " + String.join("\n  ", clashes));
    }

    /**
     * The server has no vanilla armour: RPG armour gives Eden's damage reduction, up to 80% for the
     * best set and 90% with everything a player can stack. An origin and its path together may add
     * at most 5 of those points, counted as if every condition held at once.
     */
    @Test
    void anOriginAndItsPathAddAtMostFivePercentDamageReduction() throws Exception {
        Map<String, List<String>> powersOf = powersOfOrigins();
        List<String> over = new ArrayList<>();
        for (List<String> combo : builds(powersOf)) {
            double total = 0;
            for (String id : combo) {
                for (String power : powersOf.get(id)) {
                    List<Double> amounts = new ArrayList<>();
                    amountsOf(power(power), "eden_ld:damage_reduction", amounts);
                    for (double amount : amounts) if (amount > 0) total += amount;
                }
            }
            if (total > 5.0 + 1e-9) over.add(String.join("+", combo) + ": " + total);
        }
        assertTrue(over.isEmpty(), () -> "more than 5% damage reduction:\n  " + String.join("\n  ", over));
    }

    /**
     * Whatever a shield gives an origin and its path together stays at +5% at most: the Shield
     * Bonus attribute (extra damage while a shield is held) plus every bonus of a power that only
     * works with a shield in hand, counted as if every condition held at once.
     */
    @Test
    void anOriginAndItsPathGetAtMostFivePercentFromAShield() throws Exception {
        Map<String, List<String>> powersOf = powersOfOrigins();
        List<String> over = new ArrayList<>();
        for (List<String> combo : builds(powersOf)) {
            double total = 0;
            for (String id : combo) {
                for (String power : powersOf.get(id)) {
                    JsonObject json = power(power);
                    List<Double> amounts = new ArrayList<>();
                    if (json.has("condition") && needsAShield(json.get("condition").toString())) {
                        JsonObject rest = json.deepCopy();
                        rest.remove("condition");
                        allAmounts(rest, amounts);
                    } else {
                        amountsOf(json, "attributes_ld:shield_bonus", amounts);
                    }
                    for (double amount : amounts) if (amount > 0) total += amount;
                }
            }
            if (total > 0.05 + 1e-9) over.add(String.join("+", combo) + ": " + total);
        }
        assertTrue(over.isEmpty(), () -> "more than +5% from a shield:\n  " + String.join("\n  ", over));
    }

    private static boolean needsAShield(String condition) {
        return condition.contains("defense_weapon") || condition.contains("shield");
    }

    /** Every attribute modifier amount in a power's JSON, at any depth. */
    private static void allAmounts(com.google.gson.JsonElement element, List<Double> out) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("attribute") && object.has("amount")) out.add(object.get("amount").getAsDouble());
            object.entrySet().forEach(e -> allAmounts(e.getValue(), out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> allAmounts(e, out));
        }
    }

    @Test
    void noPowerGivesVanillaArmor() throws Exception {
        List<String> found = new ArrayList<>();
        try (var files = Files.list(DATA.resolve("powers"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String power = file.getFileName().toString().replace(".json", "");
                List<Double> amounts = new ArrayList<>();
                amountsOf(power(power), "minecraft:generic.armor", amounts);
                if (!amounts.isEmpty()) found.add(power);
            }
        }
        assertTrue(found.isEmpty(), () -> "vanilla armor instead of eden_ld:damage_reduction: " + found);
    }

    /**
     * Health comes in percent: a flat +4 means nothing next to a set of armour that adds forty, so
     * every max-health bonus or cost scales the player's own health, gear included. The percentages
     * add up (add_multiplied_base), so +50% and +25% are +75%, as the texts say.
     */
    @Test
    void healthBonusesAndCostsAreAlwaysInPercent() throws Exception {
        List<String> flat = new ArrayList<>();
        for (String power : allPowers()) {
            List<JsonObject> modifiers = new ArrayList<>();
            modifiersOf(power(power), "minecraft:generic.max_health", modifiers);
            for (JsonObject modifier : modifiers) {
                if (!"add_multiplied_base".equals(modifier.get("operation").getAsString())) flat.add(power);
            }
        }
        assertTrue(flat.isEmpty(), () -> "max health not in percent (add_multiplied_base): " + flat);
    }

    /** No origin with its path takes more than 30% of a player's health, every condition counted at once. */
    @Test
    void anOriginAndItsPathTakeAtMostThirtyPercentHealth() throws Exception {
        Map<String, List<String>> powersOf = powersOfOrigins();
        List<String> over = new ArrayList<>();
        for (List<String> combo : builds(powersOf)) {
            double lost = 0;
            for (String id : combo) {
                for (String power : powersOf.get(id)) {
                    List<Double> amounts = new ArrayList<>();
                    amountsOf(power(power), "minecraft:generic.max_health", amounts);
                    for (double amount : amounts) if (amount < 0) lost -= amount;
                }
            }
            if (lost > 0.30 + 1e-9) over.add(String.join("+", combo) + ": -" + Math.round(lost * 100) + "%");
        }
        assertTrue(over.isEmpty(), () -> "more than 30% of health taken:\n  " + String.join("\n  ", over));
    }

    /**
     * Nothing asks a player to stand on a certain block or among certain blocks to work: on a
     * server of bases and roads that is a power nobody can use. Sensing ore nearby is fine.
     */
    @Test
    void noPowerAsksToStandOnSomething() throws Exception {
        List<String> found = new ArrayList<>();
        for (String power : allPowers()) {
            List<JsonObject> conditions = new ArrayList<>();
            objectsOfType(power(power), conditions);
            for (JsonObject condition : conditions) {
                String type = condition.get("type").getAsString();
                if (type.endsWith(":on_block")) found.add(power + " (" + type + ")");
                if (type.endsWith(":block_in_radius") && !condition.toString().contains("ores")) {
                    found.add(power + " (" + type + ")");
                }
            }
        }
        assertTrue(found.isEmpty(), () -> "powers that need the right ground: " + found);
    }

    /** Every ability is passive: nothing waits for a key press. */
    @Test
    void noPowerWaitsForTheActiveKey() throws Exception {
        List<String> found = new ArrayList<>();
        for (String power : allPowers()) {
            List<JsonObject> objects = new ArrayList<>();
            objectsOfType(power(power), objects);
            for (JsonObject object : objects) {
                if (object.get("type").getAsString().endsWith(":active_self")) found.add(power);
            }
        }
        assertTrue(found.isEmpty(), () -> "active abilities left: " + found);
    }

    private static List<String> allPowers() throws Exception {
        try (var files = Files.list(DATA.resolve("powers"))) {
            return files.map(f -> f.getFileName().toString())
                .filter(name -> name.endsWith(".json"))
                .map(name -> name.replace(".json", ""))
                .sorted()
                .toList();
        }
    }

    /** Every attribute modifier for one attribute in a power's JSON, at any depth. */
    private static void modifiersOf(com.google.gson.JsonElement element, String attribute, List<JsonObject> out) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("attribute") && object.get("attribute").isJsonPrimitive()
                && attribute.equals(object.get("attribute").getAsString()) && object.has("operation")) {
                out.add(object);
            }
            object.entrySet().forEach(e -> modifiersOf(e.getValue(), attribute, out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> modifiersOf(e, attribute, out));
        }
    }

    /** Every object with a "type" in a power's JSON, at any depth: the power, its conditions and actions. */
    private static void objectsOfType(com.google.gson.JsonElement element, List<JsonObject> out) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("type") && object.get("type").isJsonPrimitive()) out.add(object);
            object.entrySet().forEach(e -> objectsOfType(e.getValue(), out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> objectsOfType(e, out));
        }
    }

    /** Every amount a power's JSON gives to one attribute, at any depth. */
    private static void amountsOf(com.google.gson.JsonElement element, String attribute, List<Double> out) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("attribute") && object.get("attribute").isJsonPrimitive()
                && attribute.equals(object.get("attribute").getAsString()) && object.has("amount")) {
                out.add(object.get("amount").getAsDouble());
            }
            object.entrySet().forEach(e -> amountsOf(e.getValue(), attribute, out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> amountsOf(e, attribute, out));
        }
    }

    /** Collects every Attributes_LD weapon damage attribute a power's JSON touches, at any depth. */
    private static void weaponAttributes(com.google.gson.JsonElement element, Set<String> out) {
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            if (object.has("attribute") && object.get("attribute").isJsonPrimitive()) {
                String attribute = object.get("attribute").getAsString();
                if (attribute.startsWith("attributes_ld:") && attribute.endsWith("_damage")) {
                    out.add(attribute.substring("attributes_ld:".length()));
                }
            }
            object.entrySet().forEach(e -> weaponAttributes(e.getValue(), out));
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(e -> weaponAttributes(e, out));
        }
    }
}
