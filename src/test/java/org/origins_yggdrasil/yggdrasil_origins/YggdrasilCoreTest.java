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
import java.util.List;
import java.util.Set;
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
        assertEquals(76, checked, "Expected 76 shipped origin/path definitions");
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
}
