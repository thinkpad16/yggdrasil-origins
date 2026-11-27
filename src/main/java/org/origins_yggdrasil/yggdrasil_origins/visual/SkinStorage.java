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

    private static final Object IO_LOCK = new Object();

    private static volatile Path rootDir = FabricLoader.getInstance().getGameDir().resolve(DIR_NAME);

    public record PlayerRecord(UUID uuid, String playerName, Set<String> unlockedSkins,
                               VisualStyle activeStyle, Map<String, VisualStyle> stylesByOrigin) {
    }

    private SkinStorage() { }

    /** Initializes {@code <server_root>/yggdrasil_skins/} on server start and logs one summary line. */
    public static void init(Path serverDir) {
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
                logUnlocked("INIT", "dir=" + base + " profiles=" + count, true);
            } catch (IOException e) {
                YggdrasilOrigins.LOGGER.error("Failed to initialize skin storage at {}: {}", base, e.toString());
            }
        }
    }

    public static Path rootDir() {
        return rootDir;
    }

    private static Path playersDir() {
        return rootDir.resolve("players");
    }

    private static Path playerFile(UUID uuid) {
        return playersDir().resolve(uuid.toString() + ".json");
    }

    private static Path logFile() {
        return rootDir.resolve("skins.log");
    }

    /** Reads a player's saved skin profile from {@code yggdrasil_skins/players/<uuid>.json}. */
    public static Optional<PlayerRecord> load(UUID uuid) {
        if (uuid == null) return Optional.empty();
        synchronized (IO_LOCK) {
            Path file = playerFile(uuid);
            if (!Files.exists(file)) return Optional.empty();
            try {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                JsonElement parsed = JsonParser.parseString(text);
                if (!parsed.isJsonObject()) return Optional.empty();
                JsonObject obj = parsed.getAsJsonObject();

                String name = obj.has("player_name") && obj.get("player_name").isJsonPrimitive()
                    ? obj.get("player_name").getAsString() : "";

                Set<String> unlocked = new LinkedHashSet<>();
                if (obj.has("unlocked_skins") && obj.get("unlocked_skins").isJsonArray()) {
                    for (JsonElement el : obj.getAsJsonArray("unlocked_skins")) {
                        if (!el.isJsonPrimitive()) continue;
                        String id = el.getAsString().trim().toLowerCase(Locale.ROOT);
                        if (SkinCatalog.isValid(id)) unlocked.add(id);
                    }
                }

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
            } catch (Exception e) {
                YggdrasilOrigins.LOGGER.error("Failed to read skin profile {}: {}", file.getFileName(), e.toString());
                return Optional.empty();
            }
        }
    }

    /**
     * Atomically writes the player's unlocks and equipped style to
     * {@code yggdrasil_skins/players/<uuid>.json}, preserving saved loadouts for other origins.
     */
    public static void save(UUID uuid, String playerName, Set<String> unlockedSkins,
                            String originPath, VisualStyle activeStyle) {
        if (uuid == null) return;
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

                List<String> sortedUnlocks = new ArrayList<>();
                if (unlockedSkins != null) {
                    for (String id : unlockedSkins) {
                        String clean = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
                        if (SkinCatalog.isValid(clean) && !sortedUnlocks.contains(clean)) {
                            sortedUnlocks.add(clean);
                        }
                    }
                    Collections.sort(sortedUnlocks);
                }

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
        try {
            Files.createDirectories(rootDir);
            Path log = logFile();
            if (Files.exists(log) && Files.size(log) > MAX_LOG_BYTES) {
                Path old = rootDir.resolve("skins.log.old");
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
