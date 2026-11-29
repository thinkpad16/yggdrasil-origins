package org.origins_yggdrasil.yggdrasil_origins.visual;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Multi-season external persistence for player skins, stored directly in the server/game root
 * directory ({@code <server_root>/yggdrasil_skins/}, outside {@code world/}).
 * <p>
 * When a seasonal server resets {@code world/}, every player's unlocked skins and per-origin
 * loadouts survive in {@code yggdrasil_skins/players/<uuid>.json} and restore automatically on join.
 * Meaningful transitions (startup summary, unlocks, locks, cross-season restores, migrations, and
 * skin equips) are recorded in a concise, auto-rotated audit file {@code yggdrasil_skins/skins.log}.
 */
public final class SkinStorage {

    public static final String DIR_NAME = "yggdrasil_skins";
    private static final int FORMAT_VERSION = 1;
    private static final long MAX_LOG_BYTES = 2L * 1024L * 1024L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter LOG_TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter BACKUP_TIME =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT).withZone(ZoneOffset.UTC);

    private static final Object IO_LOCK = new Object();

    private static volatile Path rootDir;

    private static Path activeRootDir() {
        Path dir = rootDir;
        if (dir == null) {
            dir = FabricLoader.getInstance().getGameDir().resolve(DIR_NAME);
            rootDir = dir;
        }
        return dir;
    }

    public record PlayerRecord(UUID uuid, String playerName, Set<String> unlockedSkins,
                               VisualStyle activeStyle, Map<String, VisualStyle> stylesByOrigin) {
    }

    public record BackupResult(boolean success, Path archivePath, int fileCount, long sizeBytes, String error) {
    }

    public record OfflineIdentity(UUID uuid, String name) {
    }

    private SkinStorage() { }

    /** Initializes {@code <server_root>/yggdrasil_skins/} on server start and logs one summary line. */
    public static void init(Path serverDir) {
        if (!YggdrasilOrigins.config().enableExternalSkinStorage) return;
        synchronized (IO_LOCK) {
            Path base = (serverDir != null ? serverDir : FabricLoader.getInstance().getGameDir())
                .toAbsolutePath().normalize().resolve(DIR_NAME);
            rootDir = base;
            try {
                Files.createDirectories(playersDir());
                long count;
                try (var stream = Files.list(playersDir())) {
                    count = stream.filter(p -> p.getFileName().toString().endsWith(".json")).count();
                }
                Map<String, Boolean> modes = loadSkinModesUnlocked();
                SkinCatalog.loadWholeSetOnlyOverrides(modes);
                logUnlocked("INIT", "dir=" + base + " profiles=" + count
                    + " whole_only_overrides=" + modes.size(), true);
            } catch (IOException e) {
                YggdrasilOrigins.LOGGER.error("Failed to initialize skin storage at {}: {}", base, e.toString());
            }
        }
    }

    public static Path rootDir() {
        return activeRootDir();
    }

    /** Counts stored external player skin profiles ({@code yggdrasil_skins/players/*.json}). */
    public static long profileCount() {
        if (!YggdrasilOrigins.config().enableExternalSkinStorage) return 0L;
        synchronized (IO_LOCK) {
            Path dir = playersDir();
            if (!Files.isDirectory(dir)) return 0L;
            try (var stream = Files.list(dir)) {
                return stream.filter(p -> p.getFileName().toString().endsWith(".json")).count();
            } catch (IOException e) {
                return -1L;
            }
        }
    }

    /**
     * Creates an atomic ZIP snapshot of {@code yggdrasil_skins/players/*.json} and
     * {@code yggdrasil_skins/skin_modes.json} under {@code yggdrasil_skins/backups/}.
     */
    public static BackupResult createBackup() {
        return createBackup("skins-backup", 0);
    }

    /**
     * Creates a prefixed atomic ZIP snapshot (e.g. {@code "pre-wipe"}) and optionally prunes
     * older archives with the same prefix beyond {@code maxKeep} (0 = keep all).
     */
    public static BackupResult createBackup(String prefix, int maxKeep) {
        if (!YggdrasilOrigins.config().enableExternalSkinStorage) {
            return new BackupResult(false, null, 0, 0L, "External skin storage is disabled in config");
        }
        String safePrefix = (prefix == null || prefix.isBlank())
            ? "skins-backup" : prefix.replaceAll("[^a-zA-Z0-9_-]", "");
        if (safePrefix.isEmpty()) safePrefix = "skins-backup";
        synchronized (IO_LOCK) {
            try {
                Path backupsDir = activeRootDir().resolve("backups");
                Files.createDirectories(backupsDir);
                String stamp = BACKUP_TIME.format(Instant.now());
                Path target = backupsDir.resolve(safePrefix + "-" + stamp + ".zip");
                Path tmp = backupsDir.resolve(safePrefix + "-" + stamp + ".zip.tmp");
                int files = 0;

                try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
                    Path modes = modesFile();
                    if (Files.isRegularFile(modes)) {
                        zip.putNextEntry(new ZipEntry("skin_modes.json"));
                        Files.copy(modes, zip);
                        zip.closeEntry();
                        files++;
                    }
                    Path pDir = playersDir();
                    if (Files.isDirectory(pDir)) {
                        List<Path> jsonFiles;
                        try (var stream = Files.list(pDir)) {
                            jsonFiles = stream
                                .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                                .sorted()
                                .toList();
                        }
                        for (Path file : jsonFiles) {
                            zip.putNextEntry(new ZipEntry("players/" + file.getFileName().toString()));
                            Files.copy(file, zip);
                            zip.closeEntry();
                            files++;
                        }
                    }
                }

                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
                if (maxKeep > 0) {
                    pruneBackupsUnlocked(backupsDir, safePrefix + "-", maxKeep);
                }
                long bytes = Files.size(target);
                logUnlocked("BACKUP", target.getFileName() + " files=" + files + " bytes=" + bytes, true);
                return new BackupResult(true, target, files, bytes, "");
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Failed to create skin storage backup: {}", e.toString());
                return new BackupResult(false, null, 0, 0L, e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }
    }

    private static void pruneBackupsUnlocked(Path backupsDir, String filePrefix, int maxKeep) {
        try (var stream = Files.list(backupsDir)) {
            List<Path> matches = stream
                .filter(p -> Files.isRegularFile(p)
                    && p.getFileName().toString().startsWith(filePrefix)
                    && p.getFileName().toString().endsWith(".zip"))
                .sorted(java.util.Comparator.comparing(p -> p.getFileName().toString()))
                .toList();
            int excess = matches.size() - maxKeep;
            for (int i = 0; i < excess; i++) {
                Files.deleteIfExists(matches.get(i));
            }
        } catch (IOException ignored) {
        }
    }

    private static Path playersDir() {
        return activeRootDir().resolve("players");
    }

    private static Path playerFile(UUID uuid) {
        return playersDir().resolve(uuid.toString() + ".json");
    }

    private static Path logFile() {
        return activeRootDir().resolve("skins.log");
    }

    private static Path modesFile() {
        return activeRootDir().resolve("skin_modes.json");
    }

    /** Reads runtime Whole-Only skin overrides from {@code yggdrasil_skins/skin_modes.json}. */
    public static Map<String, Boolean> loadSkinModes() {
        synchronized (IO_LOCK) {
            return loadSkinModesUnlocked();
        }
    }

    private static Map<String, Boolean> loadSkinModesUnlocked() {
        Path file = modesFile();
        if (!Files.exists(file)) return Map.of();
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                throw new com.google.gson.JsonParseException("the modes file is not a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            JsonObject modes = root.has("whole_set_only") && root.get("whole_set_only").isJsonObject()
                ? root.getAsJsonObject("whole_set_only") : root;
            Map<String, Boolean> out = new LinkedHashMap<>();
            for (var entry : modes.entrySet()) {
                if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isBoolean()) continue;
                String id = entry.getKey().trim().toLowerCase(Locale.ROOT);
                if (SkinCatalog.isValid(id)) out.put(id, entry.getValue().getAsBoolean());
            }
            return Map.copyOf(out);
        } catch (java.nio.charset.CharacterCodingException | RuntimeException broken) {
            // the next /ygg skin mode would overwrite every override an admin ever set
            quarantineUnlocked(file, broken);
            return Map.of();
        } catch (IOException e) {
            YggdrasilOrigins.LOGGER.error("Failed to read skin modes file: {}", e.toString());
            return Map.of();
        }
    }

    /** Persists runtime Whole-Only skin overrides atomically to {@code yggdrasil_skins/skin_modes.json}. */
    public static void saveSkinModes(Map<String, Boolean> overrides) {
        synchronized (IO_LOCK) {
            try {
                Files.createDirectories(activeRootDir());
                JsonObject root = new JsonObject();
                root.addProperty("format", FORMAT_VERSION);
                root.addProperty("updated_at", Instant.now().toString());
                JsonObject mapObj = new JsonObject();
                List<String> keys = new ArrayList<>(overrides.keySet());
                Collections.sort(keys);
                for (String k : keys) {
                    if (SkinCatalog.isValid(k)) mapObj.addProperty(k, Boolean.TRUE.equals(overrides.get(k)));
                }
                root.add("whole_set_only", mapObj);
                Path target = modesFile();
                Path tmp = activeRootDir().resolve("skin_modes.json.tmp");
                Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Failed to save skin modes: {}", e.toString());
            }
        }
    }

    /** Reads a player's saved skin profile from {@code yggdrasil_skins/players/<uuid>.json}. */
    public static Optional<PlayerRecord> load(UUID uuid) {
        if (uuid == null || !YggdrasilOrigins.config().enableExternalSkinStorage) return Optional.empty();
        synchronized (IO_LOCK) {
            Path file = playerFile(uuid);
            if (!Files.exists(file)) return Optional.empty();
            try {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) {
                    throw new com.google.gson.JsonParseException("the profile is not a JSON object");
                }
                JsonObject obj = parsed.getAsJsonObject();

                String name = obj.has("player_name") && obj.get("player_name").isJsonPrimitive()
                    ? obj.get("player_name").getAsString() : "";

                Set<String> unlocked = new LinkedHashSet<>();
                if (obj.has("unlocked_skins") && obj.get("unlocked_skins").isJsonArray()) {
                    for (JsonElement el : obj.getAsJsonArray("unlocked_skins")) {
                        if (!el.isJsonPrimitive()) continue;
                        String id = el.getAsString().trim().toLowerCase(Locale.ROOT);
                        if (!id.isEmpty()) unlocked.add(id);
                    }
                }
                // normalize keeps the unlocks of skins that are away right now (hidden, renamed,
                // being fixed) - filtering by the current catalog here erased them on the next save
                unlocked = new LinkedHashSet<>(SkinUnlocks.normalize(unlocked));

                VisualStyle active = (obj.has("equipped") && obj.get("equipped").isJsonObject())
                    ? VisualStyle.fromJson(obj.getAsJsonObject("equipped"))
                    : VisualStyle.EMPTY;

                Map<String, VisualStyle> byOrigin = new LinkedHashMap<>();
                if (obj.has("equipped_by_origin") && obj.get("equipped_by_origin").isJsonObject()) {
                    for (var entry : obj.getAsJsonObject("equipped_by_origin").entrySet()) {
                        String origin = SkinCatalog.originPathOf(entry.getKey());
                        if (origin.isEmpty() || !entry.getValue().isJsonObject()) continue;
                        VisualStyle st = VisualStyle.fromJson(entry.getValue().getAsJsonObject());
                        if (!st.isEmpty()) byOrigin.put(origin, st);
                    }
                }

                return Optional.of(new PlayerRecord(
                    uuid, name, Set.copyOf(unlocked), active, Map.copyOf(byOrigin)));
            } catch (java.nio.charset.CharacterCodingException | RuntimeException broken) {
                // the file was read and is not a profile: the next save would overwrite it
                quarantineUnlocked(file, broken);
                return Optional.empty();
            } catch (IOException e) {
                // possibly fine and merely busy (an editor, a backup tool): leave it where it is
                YggdrasilOrigins.LOGGER.error("Failed to read skin profile {}: {}", file.getFileName(), e.toString());
                return Optional.empty();
            }
        }
    }

    /**
     * Moves an unreadable file aside instead of letting the next save overwrite it. A player
     * profile may be a hand edit with one stray comma, or a write cut short by a crash - and it is
     * everything that player ever unlocked. The copy keeps a name outside {@code *.json}, so
     * profile counts, backups and name lookups pass it by. Caller holds {@link #IO_LOCK}.
     */
    private static void quarantineUnlocked(Path file, Exception why) {
        Path aside = file.resolveSibling(file.getFileName() + ".corrupt-" + BACKUP_TIME.format(Instant.now()));
        try {
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            YggdrasilOrigins.LOGGER.error("{} is unreadable ({}) - moved aside to {} so it is not overwritten;"
                    + " fix it and rename it back to restore what it held",
                file.getFileName(), why.toString(), aside.getFileName());
            logUnlocked("CORRUPT", file.getFileName() + " -> " + aside.getFileName() + " (" + why + ")", false);
        } catch (IOException moveFailed) {
            YggdrasilOrigins.LOGGER.error("Failed to read {}: {} (and could not move it aside: {})",
                file.getFileName(), why.toString(), moveFailed.toString());
        }
    }

    /**
     * Atomically writes the player's unlocks and equipped style to
     * {@code yggdrasil_skins/players/<uuid>.json}, preserving saved loadouts for other origins.
     */
    public static void save(UUID uuid, String playerName, Set<String> unlockedSkins,
                            String originPath, VisualStyle activeStyle) {
        if (uuid == null || !YggdrasilOrigins.config().enableExternalSkinStorage) return;
        synchronized (IO_LOCK) {
            try {
                Files.createDirectories(playersDir());

                // Preserve per-origin loadouts for origins other than the current one
                Map<String, VisualStyle> byOrigin = new LinkedHashMap<>();
                Optional<PlayerRecord> existing = load(uuid);
                if (existing.isPresent()) {
                    byOrigin.putAll(existing.get().stylesByOrigin());
                }
                String cleanOrigin = SkinCatalog.originPathOf(originPath);
                VisualStyle cleanStyle = activeStyle == null ? VisualStyle.EMPTY : activeStyle;
                if (!cleanOrigin.isEmpty()) {
                    if (cleanStyle.isEmpty()) byOrigin.remove(cleanOrigin);
                    else byOrigin.put(cleanOrigin, cleanStyle);
                }

                List<String> sortedUnlocks = new ArrayList<>(SkinUnlocks.normalize(unlockedSkins));
                Collections.sort(sortedUnlocks);

                JsonObject root = new JsonObject();
                root.addProperty("format", FORMAT_VERSION);
                root.addProperty("uuid", uuid.toString());
                root.addProperty("player_name", playerName == null ? "" : playerName);
                root.addProperty("updated_at", Instant.now().toString());

                JsonArray unlockArr = new JsonArray();
                for (String id : sortedUnlocks) unlockArr.add(id);
                root.add("unlocked_skins", unlockArr);

                if (!cleanStyle.isEmpty()) {
                    root.add("equipped", cleanStyle.toJson());
                }
                if (!byOrigin.isEmpty()) {
                    JsonObject perOrigin = new JsonObject();
                    byOrigin.forEach((origin, st) -> {
                        if (!st.isEmpty()) perOrigin.add(origin, st.toJson());
                    });
                    if (!perOrigin.isEmpty()) root.add("equipped_by_origin", perOrigin);
                }

                Path target = playerFile(uuid);
                Path tmp = playersDir().resolve(uuid.toString() + ".json.tmp");
                Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException fallback) {
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Failed to save skin profile for {} ({}): {}",
                    playerName, uuid, e.toString());
            }
        }
    }

    /**
     * Resolves a player identity from a raw UUID or username by checking online players,
     * Minecraft's {@code UserCache}, and stored {@code yggdrasil_skins/players/*.json} profiles.
     */
    public static Optional<OfflineIdentity> resolveOfflinePlayer(net.minecraft.server.MinecraftServer server,
                                                                 String nameOrUuid) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) return Optional.empty();
        String trimmed = nameOrUuid.trim();
        try {
            UUID parsed = UUID.fromString(trimmed);
            if (server != null) {
                var online = server.getPlayerList().getPlayer(parsed);
                if (online != null) return Optional.of(new OfflineIdentity(parsed, online.getGameProfile().getName()));
                var cache = server.getProfileCache();
                if (cache != null) {
                    var cached = cache.get(parsed);
                    if (cached.isPresent()) return Optional.of(new OfflineIdentity(parsed, cached.get().getName()));
                }
            }
            Optional<PlayerRecord> rec = load(parsed);
            String label = rec.map(PlayerRecord::playerName).filter(n -> !n.isBlank()).orElse(parsed.toString());
            return Optional.of(new OfflineIdentity(parsed, label));
        } catch (IllegalArgumentException ignored) {
            // Not a UUID — fall through to username lookup
        }

        if (server != null) {
            var online = server.getPlayerList().getPlayerByName(trimmed);
            if (online != null) {
                return Optional.of(new OfflineIdentity(online.getUUID(), online.getGameProfile().getName()));
            }
            var cache = server.getProfileCache();
            if (cache != null) {
                var cached = cache.get(trimmed);
                if (cached.isPresent()) {
                    return Optional.of(new OfflineIdentity(cached.get().getId(), cached.get().getName()));
                }
            }
        }

        // Fallback: scan stored external skin profiles by saved player_name (case-insensitive)
        synchronized (IO_LOCK) {
            Path dir = playersDir();
            if (!Files.isDirectory(dir)) return Optional.empty();
            try (var stream = Files.list(dir)) {
                List<Path> files = stream
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                    .toList();
                for (Path file : files) {
                    String fname = file.getFileName().toString();
                    String uuidStr = fname.substring(0, fname.length() - ".json".length());
                    UUID id;
                    try {
                        id = UUID.fromString(uuidStr);
                    } catch (IllegalArgumentException bad) {
                        continue;
                    }
                    Optional<PlayerRecord> rec = load(id);
                    if (rec.isPresent() && trimmed.equalsIgnoreCase(rec.get().playerName())) {
                        return Optional.of(new OfflineIdentity(id, rec.get().playerName()));
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return Optional.empty();
    }

    /**
     * Grants a full skin set (when {@code slot == null}) or a single piece directly to external
     * storage ({@code yggdrasil_skins/players/<uuid>.json}) for an offline player.
     *
     * @return {@code true} if the player's unlocks changed.
     */
    public static boolean grantOffline(UUID uuid, String playerName, String skinId, CosmeticSlot slot) {
        if (uuid == null || !YggdrasilOrigins.config().enableExternalSkinStorage) return false;
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return false;
        SkinCatalog.Entry entry = entryOpt.get();
        if (slot != null && (entry.isWholeSetOnly() || !entry.hasSlot(slot))) return false;

        synchronized (IO_LOCK) {
            Optional<PlayerRecord> existing = load(uuid);
            Set<String> owned = existing.map(PlayerRecord::unlockedSkins).orElse(Set.of());
            Set<String> next;
            if (slot == null) {
                if (SkinUnlocks.hasFullSet(owned, entry.id())) return false;
                next = SkinUnlocks.addFullSet(owned, entry.id());
            } else {
                if (SkinUnlocks.hasSlot(owned, entry.id(), slot)) return false;
                next = SkinUnlocks.addPiece(owned, entry.id(), slot);
            }
            String savedName = (playerName != null && !playerName.isBlank())
                ? playerName : existing.map(PlayerRecord::playerName).orElse("");
            VisualStyle active = existing.map(PlayerRecord::activeStyle).orElse(VisualStyle.EMPTY);
            save(uuid, savedName, next, "", active);
            logUnlocked("OFFLINE_UNLOCK",
                (savedName.isEmpty() ? uuid.toString() : savedName + " (" + uuid + ")")
                    + " +[" + entry.id() + (slot != null ? "@" + slot.key() : "") + "] tokens=" + next.size(),
                true);
            return true;
        }
    }

    /**
     * Revokes a full skin set (when {@code slot == null}) or a single piece directly from external
     * storage ({@code yggdrasil_skins/players/<uuid>.json}) for an offline player.
     *
     * @return {@code true} if the player's unlocks changed.
     */
    public static boolean revokeOffline(UUID uuid, String playerName, String skinId, CosmeticSlot slot) {
        if (uuid == null || !YggdrasilOrigins.config().enableExternalSkinStorage) return false;
        Optional<SkinCatalog.Entry> entryOpt = SkinCatalog.byId(skinId);
        if (entryOpt.isEmpty()) return false;
        SkinCatalog.Entry entry = entryOpt.get();
        if (slot != null && entry.isWholeSetOnly()) return false;

        synchronized (IO_LOCK) {
            Optional<PlayerRecord> existing = load(uuid);
            if (existing.isEmpty()) return false;
            Set<String> owned = existing.get().unlockedSkins();
            Set<String> next;
            if (slot == null) {
                if (!SkinUnlocks.hasAnyPiece(owned, entry.id())) return false;
                next = SkinUnlocks.removeFullSet(owned, entry.id());
            } else {
                if (!SkinUnlocks.hasSlot(owned, entry.id(), slot)) return false;
                next = SkinUnlocks.removePiece(owned, entry.id(), slot);
            }
            String savedName = (playerName != null && !playerName.isBlank())
                ? playerName : existing.get().playerName();
            save(uuid, savedName, next, "", existing.get().activeStyle());
            logUnlocked("OFFLINE_LOCK",
                (savedName.isEmpty() ? uuid.toString() : savedName + " (" + uuid + ")")
                    + " -[" + entry.id() + (slot != null ? "@" + slot.key() : "") + "] tokens=" + next.size(),
                true);
            return true;
        }
    }

    /** Restores an exact set of unlock tokens directly into external storage (used by {@code /ygg skin undo}). */
    public static boolean restoreOfflineUnlocks(UUID uuid, String playerName, Set<String> restoredTokens) {
        if (uuid == null || !YggdrasilOrigins.config().enableExternalSkinStorage) return false;
        synchronized (IO_LOCK) {
            Optional<PlayerRecord> existing = load(uuid);
            Set<String> merged = new LinkedHashSet<>(existing.map(PlayerRecord::unlockedSkins).orElse(Set.of()));
            if (restoredTokens != null) merged.addAll(restoredTokens);
            Set<String> normalized = SkinUnlocks.normalize(merged);
            String savedName = (playerName != null && !playerName.isBlank())
                ? playerName : existing.map(PlayerRecord::playerName).orElse("");
            VisualStyle active = existing.map(PlayerRecord::activeStyle).orElse(VisualStyle.EMPTY);
            save(uuid, savedName, normalized, "", active);
            logUnlocked("UNDO_OFFLINE",
                (savedName.isEmpty() ? uuid.toString() : savedName + " (" + uuid + ")")
                    + " restored tokens=" + normalized.size(), true);
            return true;
        }
    }

    /** Appends one concise line to {@code yggdrasil_skins/skins.log} (and optionally server log). */
    public static void logEvent(String event, String detail, boolean alsoServerLog) {
        synchronized (IO_LOCK) {
            logUnlocked(event, detail, alsoServerLog);
        }
    }

    private static void logUnlocked(String event, String detail, boolean alsoServerLog) {
        if (alsoServerLog) {
            YggdrasilOrigins.LOGGER.info("Skins [{}] {}", event, detail);
        }
        if (!YggdrasilOrigins.config().enableExternalSkinStorage
            || !YggdrasilOrigins.config().enableSkinAuditLog) return;
        try {
            Files.createDirectories(activeRootDir());
            Path log = logFile();
            if (Files.exists(log) && Files.size(log) > MAX_LOG_BYTES) {
                Path old = activeRootDir().resolve("skins.log.old");
                Files.move(log, old, StandardCopyOption.REPLACE_EXISTING);
            }
            String line = LOG_TIME.format(Instant.now()) + " [" + event + "] " + detail + "\n";
            Files.writeString(log, line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // Never fail gameplay over an audit log write.
        }
    }
}
