package org.origins_yggdrasil.yggdrasil_origins.scroll;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The book of every Wardrobe Scroll the server ever made: one entry per serial, saved to disk the
 * moment anything happens to it (an append-only journal, folded into a snapshot now and then).
 * <p>
 * An <b>original</b> serial is a batch of {@code size} scrolls made at once (a loot roll, a command,
 * a reveal, a player writing a skin down); {@code used} counts how many of them were read. A
 * <b>bundle</b> is what two stacks of the same scroll become when the {@link ScrollGuard} merges
 * them so they stack again: it names the original batches it holds units of, and reading from it
 * reads one unit of one of those. Whatever path a unit takes, an original can never be read more
 * than {@code size} times - that is the guarantee against dupes, and copies of copies change
 * nothing about it.
 * <p>
 * <b>Crashes.</b> Skins live in {@code yggdrasil_skins/} and are saved at once; items live in the
 * world and are saved every few minutes. When the server dies between the two, the world goes back
 * in time and the ledger does not. On the next start ({@code running.lock} still there) everything
 * the ledger recorded after the last world save that finished is put right:
 * <ul>
 *   <li>a scroll read after that save comes back with the world; it is a <i>ghost</i>: the skin is
 *       already the reader's, so reading it again tells them so (a random scroll gives back the very
 *       scroll it turned into, which may have been lost).</li>
 *   <li>a scroll a player wrote after that save may be gone with the world: the skin goes back to
 *       its author, and the scroll - if it survived - takes it from the author again when read,
 *       or is void when the author no longer has it.</li>
 * </ul>
 * Where skins are saved with the world ({@code enable_external_skin_storage: false}) both go back
 * together, and so does the ledger: whatever came after the last save is dropped.
 */
public final class ScrollLedger {

    private static final int FORMAT = 1;
    /** Readings kept per serial in full (the count is always exact). */
    private static final int USES_KEPT = 24;
    private static final long COMPACT_BYTES = 4L * 1024L * 1024L;

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    static final DateTimeFormatter TIME =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC);

    private static final SecureRandom RANDOM = new SecureRandom();

    /** One reading of one unit of an original. */
    public record Use(int index, long time, UUID player, String name, String how, String via,
                      List<String> children, long seq) {
    }

    /** Units of one original held by a bundle; {@code taken} of them have been read through it. */
    public static final class Part {
        public final String serial;
        public final int units;
        public int taken;

        Part(String serial, int units, int taken) {
            this.serial = serial;
            this.units = units;
            this.taken = taken;
        }
    }

    /** One serial. Read only outside this class. */
    public static final class Entry {
        public final String serial;
        public final boolean bundle;
        public final int size;
        public final String source;
        public final String grant;
        public final String grantHash;
        public final UUID author;
        public final String authorName;
        /** Player-written: the unlock tokens taken from the author ({@code id} or {@code id@slot}). */
        public final List<String> tokens;
        public final long made;
        public final String madeBy;
        /** A reveal's result: {@code <parent serial>#<reading index>}. */
        public final String parent;
        final long seq;

        int used;
        /** Units of this original that bundles hold (and have not read yet): no direct copy may read them. */
        int held;
        final List<Use> uses = new ArrayList<>();
        /** Readings rolled back by a crash: their scrolls may exist again. */
        int ghosts;
        final List<Integer> ghostIndices = new ArrayList<>();
        final List<Part> parts;
        String voided;
        boolean frozen;
        boolean crashRefunded;
        /** A bundle's moves as the journal has them, until the next snapshot: a crash may undo them. */
        JsonArray moves;

        Entry(String serial, boolean bundle, int size, String source, String grant, UUID author,
              String authorName, List<String> tokens, long made, String madeBy, String parent, long seq,
              List<Part> parts) {
            this.serial = serial;
            this.bundle = bundle;
            this.size = size;
            this.source = source;
            this.grant = grant;
            this.grantHash = hash(grant);
            this.author = author;
            this.authorName = authorName;
            this.tokens = tokens == null ? List.of() : List.copyOf(tokens);
            this.made = made;
            this.madeBy = madeBy == null ? "" : madeBy;
            this.parent = parent;
            this.seq = seq;
            this.parts = parts == null ? List.of() : parts;
        }

        public int used() {
            return used;
        }

        public int ghosts() {
            return ghosts;
        }

        public int held() {
            return held;
        }

        public List<Use> uses() {
            return List.copyOf(uses);
        }

        public List<Part> parts() {
            return List.copyOf(parts);
        }

        public String voided() {
            return voided;
        }

        public boolean frozen() {
            return frozen;
        }

        public boolean crashRefunded() {
            return crashRefunded;
        }
    }

    // ---------------------------------------------------------------- state

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static Path dir;
    private static byte[] secret;
    /** When the key in use was made: a seal older than it was signed by a key that is gone. */
    private static long keySince;
    private static BufferedWriter journal;
    private static long seq;
    private static long confirmedSeq;
    private static long seqAtSave = -1L;
    private static boolean loaded;
    private static boolean skinsOutsideWorld;
    private static final List<String> RECOVERY_NOTES = new ArrayList<>();
    /** Authors whose skin went back to them after a crash, to tell when they join. */
    private static final Map<UUID, List<String>> REFUND_NOTICES = new LinkedHashMap<>();

    private ScrollLedger() {
    }

    public static synchronized boolean loaded() {
        return loaded;
    }

    public static synchronized Path dir() {
        return dir;
    }

    // ---------------------------------------------------------------- start and stop

    /**
     * Loads the ledger when the server has started (before anyone can join): the snapshot, then
     * the journal on top; puts a crash right if the last run did not stop cleanly.
     */
    public static synchronized void start(MinecraftServer server) {
        boolean outside = YggdrasilOrigins.config().enableExternalSkinStorage;
        start(outside
            ? SkinStorage.rootDir().resolve("scrolls")
            : server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("yggdrasil_scrolls"), outside);
    }

    /**
     * {@link #start(MinecraftServer)} on the folder {@code where}; {@code outside}: the skins live
     * in the external storage (saved at once), not in the world (saved with it). For the tests too.
     */
    static synchronized void start(Path where, boolean outside) {
        stopQuietly();
        ENTRIES.clear();
        RECOVERY_NOTES.clear();
        REFUND_NOTICES.clear();
        seq = 0L;
        confirmedSeq = 0L;
        seqAtSave = -1L;
        skinsOutsideWorld = outside;
        dir = where;
        try {
            Files.createDirectories(dir);
            secret = loadSecret(dir.resolve("secret.key"));
            Path snapshot = dir.resolve("ledger.json");
            try {
                readSnapshot(snapshot);
            } catch (Exception broken) {
                // a damaged snapshot must not switch the checks off: set it aside and go on with the
                // journal; scrolls whose serial is lost are taken back in by their signature
                ENTRIES.clear();
                seq = 0L;
                confirmedSeq = 0L;
                Path aside = dir.resolve("ledger.json.damaged-" + System.currentTimeMillis());
                Files.move(snapshot, aside, StandardCopyOption.REPLACE_EXISTING);
                RECOVERY_NOTES.add("ledger.json could not be read (" + broken + "); kept as " + aside.getFileName());
            }
            List<JsonObject> events = readJournal(dir.resolve("journal.log"));
            boolean crashed = Files.exists(dir.resolve("running.lock"));
            long confirmedBefore = confirmedOf(events);
            if (crashed && !skinsOutsideWorld) {
                // the world went back to its last save, and the skins with it: so does the ledger
                int dropped = 0;
                for (JsonObject event : events) {
                    if (seqOf(event) <= confirmedBefore) replay(event);
                    else dropped++;
                }
                if (dropped > 0) RECOVERY_NOTES.add("dropped " + dropped + " event(s) the crashed world never saved");
            } else {
                for (JsonObject event : events) replay(event);
                if (crashed) recoverAfterCrash();
            }
            loaded = true;
            compact();
            Files.writeString(dir.resolve("running.lock"), Instant.now().toString() + "\n", StandardCharsets.UTF_8);
            String summary = "serials=" + ENTRIES.size() + " dir=" + dir + (crashed ? " (after a crash)" : "");
            YggdrasilOrigins.LOGGER.info("Scroll ledger loaded: {}", summary);
            SkinStorage.logEvent("SCROLL_LEDGER", summary, false);
            for (String note : RECOVERY_NOTES) {
                YggdrasilOrigins.LOGGER.warn("Scroll ledger crash recovery: {}", note);
                ScrollGuard.logAlertLine("RECOVERY", note);
            }
        } catch (Exception e) {
            loaded = false;
            YggdrasilOrigins.LOGGER.error("Scroll ledger could not load from {}: {}. Scrolls stay usable as before,"
                + " but nothing is checked for dupes until it loads.", dir, e.toString());
        }
    }

    /** At a clean stop: everything is saved with the world now, fold it into the snapshot. */
    public static synchronized void stop() {
        if (!loaded) return;
        try {
            append(event("confirm").put("upto", seq));
            confirmedSeq = seq;
            compact();
            closeJournal();
            Files.deleteIfExists(dir.resolve("running.lock"));
        } catch (Exception e) {
            YggdrasilOrigins.LOGGER.error("Scroll ledger could not close cleanly: {}", e.toString());
        }
        loaded = false;
        ENTRIES.clear();
    }

    private static void stopQuietly() {
        closeJournal();
        loaded = false;
    }

    /** A world save begins: whatever is in the ledger now goes to disk with it. */
    public static synchronized void beforeSave() {
        if (loaded) seqAtSave = seq;
    }

    /** The world save finished: what was recorded before it no longer needs crash care. */
    public static synchronized void afterSave() {
        if (!loaded || seqAtSave < 0) return;
        long upto = seqAtSave;
        seqAtSave = -1L;
        if (upto <= confirmedSeq) return;
        append(event("confirm").put("upto", upto));
        confirmedSeq = upto;
        try {
            if (Files.size(dir.resolve("journal.log")) > COMPACT_BYTES) compact();
        } catch (IOException ignored) {
            // compaction waits for the next save
        }
    }

    // ---------------------------------------------------------------- making serials

    /** A fresh serial nobody has: 16 hex digits. */
    private static String newSerial() {
        while (true) {
            byte[] raw = new byte[8];
            RANDOM.nextBytes(raw);
            String serial = HexFormat.of().formatHex(raw);
            if (!ENTRIES.containsKey(serial)) return serial;
        }
    }

    /**
     * Records a new batch of {@code size} scrolls giving {@code grant} (its canonical spelling) and
     * returns their seal. {@code author}/{@code tokens}: a player wrote their own skin down.
     * {@code serial}: a fixed serial (a reveal's result), or null for a fresh one.
     */
    public static synchronized ScrollSeal mint(String serial, int size, String source, String grant,
                                               UUID author, String authorName, List<String> tokens,
                                               String madeBy, String parent) {
        String id = serial != null ? serial : newSerial();
        long now = System.currentTimeMillis();
        int units = Math.max(1, size);
        ScrollSeal seal = sign(new ScrollSeal(id, units, source, Optional.ofNullable(author),
            Optional.ofNullable(authorName), now, ""), grant);
        if (!loaded) return seal;
        Entry existing = ENTRIES.get(id);
        if (existing != null) return sealOf(existing);
        long at = ++seq;
        Entry entry = new Entry(id, false, units, source, grant, author, authorName, tokens, now, madeBy, parent, at, null);
        ENTRIES.put(id, entry);
        JsonObjectBuilder out = event("mint").seq(at).put("serial", id).put("size", units).put("source", source)
            .put("grant", grant).put("made", now).put("by", entry.madeBy);
        if (author != null) out.put("author", author.toString()).put("author_name", authorName == null ? "" : authorName);
        if (tokens != null && !tokens.isEmpty()) out.putList("tokens", tokens);
        if (parent != null) out.put("parent", parent);
        append(out);
        return seal;
    }

    /** One stack going into a merge: its serial and how many scrolls it has. */
    public record Source(String serial, int count) {
    }

    /**
     * Records a bundle made of the stacks {@code sources} (all of the same grant) and returns its
     * seal: the merged stack carries it. Units of an original go from free to held by the bundle;
     * units a bundle held go over to the new one. Either way no older copy can read them any more.
     * null when a stack has more scrolls than its serial still has units (then nothing is merged).
     */
    public static synchronized ScrollSeal bundle(List<Source> sources, String grant, String madeBy) {
        if (!loaded) return null;
        List<Part> parts = new ArrayList<>();
        JsonArray moves = new JsonArray();
        // check everything before changing anything
        for (Source source : sources) {
            Entry entry = ENTRIES.get(source.serial());
            if (entry == null || source.count() > available(entry)) return null;
        }
        for (Source source : sources) {
            Entry entry = ENTRIES.get(source.serial());
            if (!entry.bundle) {
                entry.held += source.count();
                addPart(parts, entry.serial, source.count());
                moves.add(move("held", entry.serial, entry.serial, source.count()));
                continue;
            }
            int left = source.count();
            for (Part part : entry.parts) {
                if (left <= 0) break;
                Entry original = ENTRIES.get(part.serial);
                if (original == null) continue;
                int take = Math.min(left, Math.min(part.units - part.taken, original.size - original.used));
                if (take <= 0) continue;
                part.taken += take;
                addPart(parts, part.serial, take);
                moves.add(move("transfer", entry.serial, part.serial, take));
                left -= take;
            }
        }
        String id = newSerial();
        long now = System.currentTimeMillis();
        int total = 0;
        for (Part part : parts) total += part.units;
        ScrollSeal seal = sign(new ScrollSeal(id, total, "merged", Optional.empty(), Optional.empty(), now, ""), grant);
        long at = ++seq;
        Entry made = new Entry(id, true, total, "merged", grant, null, null, null, now, madeBy, null, at, parts);
        made.moves = moves;
        ENTRIES.put(id, made);
        JsonArray partArray = new JsonArray();
        for (Part part : parts) {
            JsonArray one = new JsonArray();
            one.add(part.serial);
            one.add(part.units);
            partArray.add(one);
        }
        JsonObjectBuilder out = event("bundle").seq(at).put("serial", id).put("size", total).put("grant", grant)
            .put("made", now).put("by", madeBy == null ? "" : madeBy);
        out.object.add("parts", partArray);
        out.object.add("moves", moves);
        append(out);
        return seal;
    }

    private static void addPart(List<Part> parts, String serial, int units) {
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).serial.equals(serial)) {
                parts.set(i, new Part(serial, parts.get(i).units + units, 0));
                return;
            }
        }
        parts.add(new Part(serial, units, 0));
    }

    private static JsonArray move(String kind, String from, String original, int units) {
        JsonArray one = new JsonArray();
        one.add(kind);
        one.add(from);
        one.add(original);
        one.add(units);
        return one;
    }

    /** Applies (or, {@code sign} -1, undoes) the moves of a bundle event. */
    private static void applyMoves(JsonArray moves, int sign) {
        if (moves == null) return;
        for (JsonElement element : moves) {
            JsonArray one = element.getAsJsonArray();
            String kind = one.get(0).getAsString();
            Entry from = ENTRIES.get(one.get(1).getAsString());
            String original = one.get(2).getAsString();
            int units = one.get(3).getAsInt() * sign;
            if (from == null) continue;
            if ("held".equals(kind)) {
                from.held = Math.max(0, from.held + units);
            } else {
                for (Part part : from.parts) {
                    if (part.serial.equals(original)) {
                        part.taken = Math.max(0, Math.min(part.units, part.taken + units));
                        break;
                    }
                }
            }
        }
    }

    /**
     * A seal this server signed but the ledger does not know (the ledger was lost or reset): it
     * is entered as it is, unread.
     */
    public static synchronized Entry takeBack(ScrollSeal seal, String grant, String holder) {
        Entry known = ENTRIES.get(seal.serial());
        if (known != null) return known;
        long at = ++seq;
        Entry entry = new Entry(seal.serial(), false, seal.size(), seal.source(), grant, seal.author().orElse(null),
            seal.authorName().orElse(null), null, seal.made(), "recovered from " + holder, null, at, null);
        ENTRIES.put(entry.serial, entry);
        JsonObjectBuilder out = event("mint").seq(at).put("serial", entry.serial).put("size", entry.size)
            .put("source", entry.source).put("grant", grant).put("made", entry.made).put("by", entry.madeBy);
        if (entry.author != null) out.put("author", entry.author.toString()).put("author_name",
            entry.authorName == null ? "" : entry.authorName);
        append(out);
        return entry;
    }

    /** The seal the ledger would put on {@code entry}'s scrolls. */
    public static synchronized ScrollSeal sealOf(Entry entry) {
        return sign(new ScrollSeal(entry.serial, entry.size, entry.bundle ? "merged" : entry.source,
            Optional.ofNullable(entry.author), Optional.ofNullable(entry.authorName), entry.made, ""), entry.grant);
    }

    /** A reveal's result: the same serial every time the same reading is revealed. */
    public static synchronized String childSerial(String parentSerial, int index, int part) {
        byte[] mac = mac(("child|" + parentSerial + "|" + index + "|" + part).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(mac, 0, 8);
    }

    // ---------------------------------------------------------------- reading

    public static synchronized Optional<Entry> get(String serial) {
        return Optional.ofNullable(serial == null ? null : ENTRIES.get(serial.toLowerCase(Locale.ROOT)));
    }

    public static synchronized Collection<Entry> entries() {
        return List.copyOf(ENTRIES.values());
    }

    /** Units still unread: of an original, or of a bundle (as far as its originals still have them). */
    public static synchronized int available(Entry entry) {
        if (!entry.bundle) return Math.max(0, entry.size - entry.used - entry.held);
        int total = 0;
        for (Part part : entry.parts) {
            Entry origin = ENTRIES.get(part.serial);
            if (origin == null) continue;
            total += Math.min(part.units - part.taken, Math.max(0, origin.size - origin.used));
        }
        return total;
    }

    /** Units of the originals behind {@code entry} that no one has read: what every copy together may still read. */
    public static synchronized int unread(String original) {
        Entry entry = ENTRIES.get(original);
        return entry == null ? 0 : Math.max(0, entry.size - entry.used);
    }

    /** Rolled-back readings whose scrolls may legitimately exist again (after a crash). */
    public static synchronized int ghosts(Entry entry) {
        if (!entry.bundle) return entry.ghosts;
        int total = 0;
        for (Part part : entry.parts) {
            Entry origin = ENTRIES.get(part.serial);
            if (origin != null) total += origin.ghosts;
        }
        return total;
    }

    /** The originals a serial reads from: itself, or a bundle's parts. */
    public static synchronized List<String> originals(Entry entry) {
        if (!entry.bundle) return List.of(entry.serial);
        List<String> out = new ArrayList<>();
        for (Part part : entry.parts) out.add(part.serial);
        return out;
    }

    /** What was read: the original and the index of the unit among its {@code size}. */
    public record Taken(Entry original, int index, Entry via) {
    }

    /**
     * Reads one unit: of the original itself, or for a bundle of the first original it holds that
     * has one left. null when nothing is left (check {@link #available} first).
     */
    public static synchronized Taken take(Entry entry, UUID player, String name, String how, List<String> children) {
        Entry original = null;
        Part through = null;
        if (!entry.bundle) {
            if (entry.used + entry.held < entry.size) original = entry;
        } else {
            for (Part part : entry.parts) {
                Entry candidate = ENTRIES.get(part.serial);
                if (candidate != null && part.taken < part.units && candidate.used < candidate.size) {
                    original = candidate;
                    through = part;
                    break;
                }
            }
        }
        if (original == null) return null;
        int index = original.used;
        original.used++;
        if (through != null) {
            through.taken++;
            original.held = Math.max(0, original.held - 1);
        }
        long at = ++seq;
        Use use = new Use(index, System.currentTimeMillis(), player, name, how, entry.bundle ? entry.serial : null,
            children == null ? List.of() : List.copyOf(children), at);
        remember(original, use);
        JsonObjectBuilder out = event("use").seq(at).put("serial", original.serial).put("index", index)
            .put("player", player == null ? "" : player.toString()).put("name", name == null ? "" : name)
            .put("how", how).put("time", use.time());
        if (entry.bundle) out.put("via", entry.serial);
        if (children != null && !children.isEmpty()) out.putList("children", children);
        append(out);
        return new Taken(original, index, entry);
    }

    /** Adds the children a reveal made to the reading that made them (they are known only afterwards). */
    public static synchronized void noteChildren(Taken taken, List<String> children) {
        if (taken == null || children.isEmpty()) return;
        List<Use> uses = taken.original().uses;
        for (int i = 0; i < uses.size(); i++) {
            Use use = uses.get(i);
            if (use.index() == taken.index()) {
                uses.set(i, new Use(use.index(), use.time(), use.player(), use.name(), use.how(), use.via(),
                    List.copyOf(children), use.seq()));
            }
        }
        append(event("children").put("serial", taken.original().serial).put("index", taken.index()).putList("children", children));
    }

    /**
     * Spends one rolled-back reading of {@code entry} (or of an original it holds): the scroll in
     * hand is such a copy. Returns that reading, or null when there is none.
     */
    public static synchronized Use takeGhost(Entry entry, UUID player, String name) {
        for (String serial : originals(entry)) {
            Entry original = ENTRIES.get(serial);
            if (original == null || original.ghosts <= 0 || original.ghostIndices.isEmpty()) continue;
            int index = original.ghostIndices.remove(0);
            original.ghosts--;
            Use found = null;
            for (Use use : original.uses) {
                if (use.index() == index) found = use;
            }
            append(event("ghost").put("serial", original.serial).put("index", index)
                .put("player", player == null ? "" : player.toString()).put("name", name == null ? "" : name));
            return found != null ? found
                : new Use(index, 0L, null, "", "unknown", null, List.of(), 0L);
        }
        return null;
    }

    /** A crash gave a player-written scroll's skin back to its author; it was read now, so that is undone. */
    public static synchronized void reclaimed(Entry entry, String outcome) {
        entry.crashRefunded = false;
        append(event("reclaim").put("serial", entry.serial).put("outcome", outcome));
    }

    public static synchronized void voidSerial(Entry entry, String reason) {
        entry.voided = reason == null || reason.isBlank() ? "voided" : reason;
        append(event("void").put("serial", entry.serial).put("reason", entry.voided));
    }

    public static synchronized void setFrozen(Entry entry, boolean frozen) {
        if (entry.frozen == frozen) return;
        entry.frozen = frozen;
        append(event(frozen ? "freeze" : "unfreeze").put("serial", entry.serial));
    }

    /**
     * Takes {@code units} unread units of {@code entry} out of play without anyone getting a skin:
     * an admin turned the stack into an unsealed template.
     */
    public static synchronized int retire(Entry entry, int units, String by) {
        int done = 0;
        for (int i = 0; i < units; i++) {
            if (available(entry) <= 0) break;
            if (take(entry, null, by, "retired", null) == null) break;
            done++;
        }
        return done;
    }

    /** Who to tell, when they join, that a crash gave their written skin back. Cleared once read. */
    public static synchronized List<String> takeRefundNotices(UUID player) {
        List<String> out = REFUND_NOTICES.remove(player);
        return out == null ? List.of() : out;
    }

    public static synchronized List<String> recoveryNotes() {
        return List.copyOf(RECOVERY_NOTES);
    }

    // ---------------------------------------------------------------- signing

    /** {@code seal} with the server's signature over it and {@code grant}. */
    public static synchronized ScrollSeal sign(ScrollSeal seal, String grant) {
        return seal.withSig(signature(seal, grant));
    }

    /** Whether the seal's signature is the server's own for {@code grant}. */
    public static synchronized boolean signedHere(ScrollSeal seal, String grant) {
        if (secret == null || seal.sig().isEmpty()) return false;
        return MessageDigest.isEqual(signature(seal, grant).getBytes(StandardCharsets.US_ASCII),
            seal.sig().getBytes(StandardCharsets.US_ASCII));
    }

    private static String signature(ScrollSeal seal, String grant) {
        String body = seal.serial() + "|" + seal.size() + "|" + seal.source() + "|"
            + seal.author().map(UUID::toString).orElse("-") + "|" + seal.made() + "|" + grant;
        return HexFormat.of().formatHex(mac(body.getBytes(StandardCharsets.UTF_8)), 0, 16);
    }

    private static byte[] mac(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] key = secret != null ? secret : "yggdrasil-origins-unloaded".getBytes(StandardCharsets.UTF_8);
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(body);
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    static String hash(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12);
        } catch (Exception e) {
            return Integer.toHexString(text == null ? 0 : text.hashCode());
        }
    }

    /** When the key in use was made (milliseconds). */
    public static synchronized long keySince() {
        return keySince;
    }

    /** The key: its first line, hex; then {@code since=<millis>}, when it was made. */
    private static byte[] loadSecret(Path file) throws IOException {
        if (Files.exists(file)) {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            String raw = lines.isEmpty() ? "" : lines.get(0).trim();
            if (raw.matches("[0-9a-fA-F]{32,}")) {
                keySince = Files.getLastModifiedTime(file).toMillis();
                for (String line : lines) {
                    if (line.trim().startsWith("since=")) {
                        try {
                            keySince = Long.parseLong(line.trim().substring(6));
                        } catch (NumberFormatException ignored) {
                            // the file's time stands
                        }
                    }
                }
                return HexFormat.of().parseHex(raw.substring(0, raw.length() - raw.length() % 2));
            }
            // a key that is not ours to read would make every seal look forged: keep it aside
            Files.move(file, file.resolveSibling("secret.key.unreadable-" + System.currentTimeMillis()));
            YggdrasilOrigins.LOGGER.error("Scroll ledger: {} was not a key; a new one was made", file);
        }
        byte[] fresh = new byte[32];
        RANDOM.nextBytes(fresh);
        keySince = System.currentTimeMillis();
        Files.writeString(file, HexFormat.of().formatHex(fresh) + "\nsince=" + keySince + "\n", StandardCharsets.UTF_8);
        return fresh;
    }

    // ---------------------------------------------------------------- crash recovery

    /**
     * Everything recorded after the last finished world save may have been rolled back with the
     * world while the skins (saved at once) stayed: see the class comment.
     */
    private static void recoverAfterCrash() {
        int ghostsMade = 0;
        int refunds = 0;
        int unmerged = 0;
        for (Entry entry : ENTRIES.values()) {
            if (entry.bundle) {
                // the stacks may be unmerged again: their units go back to them; the bundle keeps
                // its own, and whichever of the two exists reads them (never more than the batch)
                if (entry.seq > confirmedSeq && entry.moves != null) {
                    applyMoves(entry.moves, -1);
                    entry.moves = null;
                    unmerged++;
                }
                continue;
            }
            for (Use use : entry.uses) {
                if (use.seq() > confirmedSeq && !"retired".equals(use.how())) {
                    entry.ghosts++;
                    entry.ghostIndices.add(use.index());
                    ghostsMade++;
                }
            }
            boolean written = entry.author != null && !entry.tokens.isEmpty();
            if (written && entry.seq > confirmedSeq && entry.used == 0 && entry.voided == null) {
                // the scroll may not exist any more: the skin goes home
                boolean back = refund(entry);
                entry.crashRefunded = back;
                if (back) {
                    refunds++;
                    REFUND_NOTICES.computeIfAbsent(entry.author, key -> new ArrayList<>()).add(entry.grant);
                }
            }
        }
        if (ghostsMade > 0) {
            RECOVERY_NOTES.add(ghostsMade + " scroll reading(s) after the last world save may have come back with"
                + " the world; their scrolls only say they were read");
        }
        if (unmerged > 0) {
            RECOVERY_NOTES.add(unmerged + " merge(s) of scroll stacks after the last world save were undone in the"
                + " ledger; the stacks the world has now read as they are");
        }
        if (refunds > 0) {
            RECOVERY_NOTES.add(refunds + " player-written scroll(s) made after the last world save: the skin went"
                + " back to its author; the scroll, if it survived, takes it from them again when read");
        }
        long at = ++seq;
        append(event("recover").seq(at).put("upto", confirmedSeq).put("ghosts", ghostsMade).put("refunds", refunds)
            .put("unmerged", unmerged));
        confirmedSeq = at;
        append(event("confirm").put("upto", at));
    }

    /** Gives an author back the tokens their scroll took. Server just started: they are offline. */
    private static boolean refund(Entry entry) {
        boolean any = false;
        for (String token : entry.tokens) {
            String skin = org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.baseSkinId(token);
            var slot = org.origins_yggdrasil.yggdrasil_origins.visual.SkinUnlocks.pieceSlot(token);
            if (SkinStorage.grantOffline(entry.author, entry.authorName, skin, slot)) any = true;
        }
        append(event("refund").put("serial", entry.serial).put("author", entry.author.toString())
            .putList("tokens", entry.tokens));
        // nothing given back means they still had it all: the scroll may still take it from them
        return any || !entry.tokens.isEmpty();
    }

    // ---------------------------------------------------------------- journal

    private static void remember(Entry entry, Use use) {
        entry.uses.add(use);
        while (entry.uses.size() > USES_KEPT) entry.uses.remove(0);
    }

    private static JsonObjectBuilder event(String type) {
        return new JsonObjectBuilder().put("e", type);
    }

    /** A small helper so events read the same everywhere. */
    static final class JsonObjectBuilder {
        final JsonObject object = new JsonObject();

        JsonObjectBuilder put(String key, String value) {
            object.addProperty(key, value);
            return this;
        }

        JsonObjectBuilder put(String key, long value) {
            object.addProperty(key, value);
            return this;
        }

        JsonObjectBuilder putList(String key, List<String> values) {
            JsonArray array = new JsonArray();
            for (String value : values) array.add(value);
            object.add(key, array);
            return this;
        }

        JsonObjectBuilder seq(long at) {
            object.addProperty("q", at);
            return this;
        }
    }

    private static void append(JsonObjectBuilder builder) {
        if (!loaded && dir == null) return;
        if (!builder.object.has("q")) builder.object.addProperty("q", ++seq);
        try {
            if (journal == null) {
                journal = Files.newBufferedWriter(dir.resolve("journal.log"), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            journal.write(GSON.toJson(builder.object));
            journal.write('\n');
            journal.flush();
        } catch (IOException e) {
            YggdrasilOrigins.LOGGER.error("Scroll ledger could not write its journal: {}", e.toString());
        }
    }

    private static void closeJournal() {
        if (journal == null) return;
        try {
            journal.close();
        } catch (IOException ignored) {
            // nothing left to do with it
        }
        journal = null;
    }

    private static List<JsonObject> readJournal(Path file) throws IOException {
        List<JsonObject> out = new ArrayList<>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank()) continue;
            try {
                JsonElement parsed = JsonParser.parseString(line);
                if (parsed.isJsonObject()) out.add(parsed.getAsJsonObject());
            } catch (RuntimeException torn) {
                // a line cut off by a crash: everything before it is still good
            }
        }
        return out;
    }

    private static long seqOf(JsonObject event) {
        return event.has("q") ? event.get("q").getAsLong() : 0L;
    }

    private static long confirmedOf(List<JsonObject> events) {
        long out = confirmedSeq;
        for (JsonObject event : events) {
            if ("confirm".equals(str(event, "e"))) out = Math.max(out, event.get("upto").getAsLong());
        }
        return out;
    }

    private static void replay(JsonObject event) {
        long at = seqOf(event);
        seq = Math.max(seq, at);
        String type = str(event, "e");
        switch (type) {
            case "mint" -> {
                String serial = str(event, "serial");
                if (ENTRIES.containsKey(serial)) return;
                List<String> tokens = list(event, "tokens");
                ENTRIES.put(serial, new Entry(serial, false, event.get("size").getAsInt(), str(event, "source"),
                    str(event, "grant"), uuid(event, "author"), strOrNull(event, "author_name"), tokens,
                    event.get("made").getAsLong(), str(event, "by"), strOrNull(event, "parent"), at, null));
            }
            case "bundle" -> {
                String serial = str(event, "serial");
                if (ENTRIES.containsKey(serial)) return;
                List<Part> parts = new ArrayList<>();
                for (JsonElement element : event.getAsJsonArray("parts")) {
                    JsonArray one = element.getAsJsonArray();
                    parts.add(new Part(one.get(0).getAsString(), one.get(1).getAsInt(), 0));
                }
                Entry made = new Entry(serial, true, event.get("size").getAsInt(), "merged", str(event, "grant"),
                    null, null, null, event.get("made").getAsLong(), str(event, "by"), null, at, parts);
                made.moves = event.has("moves") ? event.getAsJsonArray("moves") : null;
                ENTRIES.put(serial, made);
                applyMoves(made.moves, 1);
            }
            case "use" -> {
                Entry original = ENTRIES.get(str(event, "serial"));
                if (original == null) return;
                original.used++;
                String via = strOrNull(event, "via");
                if (via != null) {
                    Entry bundle = ENTRIES.get(via);
                    if (bundle != null) {
                        for (Part part : bundle.parts) {
                            if (part.serial.equals(original.serial) && part.taken < part.units) {
                                part.taken++;
                                break;
                            }
                        }
                    }
                    original.held = Math.max(0, original.held - 1);
                }
                remember(original, new Use(event.get("index").getAsInt(), event.get("time").getAsLong(),
                    uuid(event, "player"), str(event, "name"), str(event, "how"), via, list(event, "children"), at));
            }
            case "children" -> {
                Entry original = ENTRIES.get(str(event, "serial"));
                if (original == null) return;
                int index = event.get("index").getAsInt();
                List<String> children = list(event, "children");
                for (int i = 0; i < original.uses.size(); i++) {
                    Use use = original.uses.get(i);
                    if (use.index() == index) {
                        original.uses.set(i, new Use(use.index(), use.time(), use.player(), use.name(), use.how(),
                            use.via(), children, use.seq()));
                    }
                }
            }
            case "ghost" -> {
                Entry original = ENTRIES.get(str(event, "serial"));
                if (original == null) return;
                original.ghosts = Math.max(0, original.ghosts - 1);
                original.ghostIndices.remove(Integer.valueOf(event.get("index").getAsInt()));
            }
            case "recover" -> {
                // re-derive the ghosts of the crash this event recorded from the uses before it
                long upto = event.get("upto").getAsLong();
                for (Entry entry : ENTRIES.values()) {
                    if (entry.bundle && entry.seq > upto && entry.seq < at && entry.moves != null) {
                        applyMoves(entry.moves, -1);
                        entry.moves = null;
                    }
                    for (Use use : entry.uses) {
                        if (use.seq() > upto && use.seq() < at && !"retired".equals(use.how())) {
                            entry.ghosts++;
                            entry.ghostIndices.add(use.index());
                        }
                    }
                }
            }
            case "refund" -> {
                Entry entry = ENTRIES.get(str(event, "serial"));
                if (entry != null) entry.crashRefunded = true;
            }
            case "reclaim" -> {
                Entry entry = ENTRIES.get(str(event, "serial"));
                if (entry != null) entry.crashRefunded = false;
            }
            case "void" -> {
                Entry entry = ENTRIES.get(str(event, "serial"));
                if (entry != null) entry.voided = str(event, "reason");
            }
            case "freeze", "unfreeze" -> {
                Entry entry = ENTRIES.get(str(event, "serial"));
                if (entry != null) entry.frozen = "freeze".equals(type);
            }
            case "confirm" -> confirmedSeq = Math.max(confirmedSeq, event.get("upto").getAsLong());
            default -> {
                // an event a newer version wrote: skipped
            }
        }
    }

    private static String str(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    private static String strOrNull(JsonObject object, String key) {
        String value = str(object, key);
        return value.isEmpty() ? null : value;
    }

    private static UUID uuid(JsonObject object, String key) {
        String raw = str(object, key);
        if (raw.isEmpty()) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    private static List<String> list(JsonObject object, String key) {
        List<String> out = new ArrayList<>();
        if (!object.has(key) || !object.get(key).isJsonArray()) return out;
        for (JsonElement element : object.getAsJsonArray(key)) out.add(element.getAsString());
        return out;
    }

    // ---------------------------------------------------------------- snapshot

    private static void readSnapshot(Path file) throws IOException {
        if (!Files.exists(file)) return;
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        seq = root.has("seq") ? root.get("seq").getAsLong() : 0L;
        confirmedSeq = root.has("confirmed") ? root.get("confirmed").getAsLong() : 0L;
        for (JsonElement element : root.getAsJsonArray("entries")) {
            JsonObject e = element.getAsJsonObject();
            String serial = str(e, "serial");
            boolean bundle = e.has("bundle") && e.get("bundle").getAsBoolean();
            List<Part> parts = null;
            if (bundle) {
                parts = new ArrayList<>();
                for (JsonElement p : e.getAsJsonArray("parts")) {
                    JsonArray one = p.getAsJsonArray();
                    parts.add(new Part(one.get(0).getAsString(), one.get(1).getAsInt(), one.get(2).getAsInt()));
                }
            }
            Entry entry = new Entry(serial, bundle, e.get("size").getAsInt(), str(e, "source"), str(e, "grant"),
                uuid(e, "author"), strOrNull(e, "author_name"), list(e, "tokens"), e.get("made").getAsLong(),
                str(e, "by"), strOrNull(e, "parent"), e.has("q") ? e.get("q").getAsLong() : 0L, parts);
            entry.used = e.has("used") ? e.get("used").getAsInt() : 0;
            entry.held = e.has("held") ? e.get("held").getAsInt() : 0;
            entry.ghosts = e.has("ghosts") ? e.get("ghosts").getAsInt() : 0;
            if (e.has("ghost_indices")) {
                for (JsonElement g : e.getAsJsonArray("ghost_indices")) entry.ghostIndices.add(g.getAsInt());
            }
            entry.voided = strOrNull(e, "voided");
            entry.frozen = e.has("frozen") && e.get("frozen").getAsBoolean();
            entry.crashRefunded = e.has("crash_refunded") && e.get("crash_refunded").getAsBoolean();
            if (e.has("uses")) {
                for (JsonElement u : e.getAsJsonArray("uses")) {
                    JsonObject use = u.getAsJsonObject();
                    entry.uses.add(new Use(use.get("index").getAsInt(), use.get("time").getAsLong(), uuid(use, "player"),
                        str(use, "name"), str(use, "how"), strOrNull(use, "via"), list(use, "children"),
                        use.has("q") ? use.get("q").getAsLong() : 0L));
                }
            }
            ENTRIES.put(serial, entry);
        }
    }

    /** Writes every entry to {@code ledger.json} and starts an empty journal. */
    private static void compact() {
        if (dir == null) return;
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("seq", seq);
        root.addProperty("confirmed", confirmedSeq);
        root.addProperty("written", Instant.now().toString());
        JsonArray array = new JsonArray();
        for (Entry entry : ENTRIES.values()) {
            JsonObject e = new JsonObject();
            e.addProperty("serial", entry.serial);
            if (entry.bundle) e.addProperty("bundle", true);
            e.addProperty("size", entry.size);
            e.addProperty("source", entry.source);
            e.addProperty("grant", entry.grant);
            if (entry.author != null) e.addProperty("author", entry.author.toString());
            if (entry.authorName != null) e.addProperty("author_name", entry.authorName);
            if (!entry.tokens.isEmpty()) {
                JsonArray tokens = new JsonArray();
                entry.tokens.forEach(tokens::add);
                e.add("tokens", tokens);
            }
            e.addProperty("made", entry.made);
            e.addProperty("by", entry.madeBy);
            if (entry.parent != null) e.addProperty("parent", entry.parent);
            e.addProperty("q", entry.seq);
            if (entry.used > 0) e.addProperty("used", entry.used);
            if (entry.held > 0) e.addProperty("held", entry.held);
            if (entry.ghosts > 0) {
                e.addProperty("ghosts", entry.ghosts);
                JsonArray indices = new JsonArray();
                entry.ghostIndices.forEach(indices::add);
                e.add("ghost_indices", indices);
            }
            if (entry.voided != null) e.addProperty("voided", entry.voided);
            if (entry.frozen) e.addProperty("frozen", true);
            if (entry.crashRefunded) e.addProperty("crash_refunded", true);
            if (entry.bundle) {
                JsonArray parts = new JsonArray();
                for (Part part : entry.parts) {
                    JsonArray one = new JsonArray();
                    one.add(part.serial);
                    one.add(part.units);
                    one.add(part.taken);
                    parts.add(one);
                }
                e.add("parts", parts);
            }
            if (!entry.uses.isEmpty()) {
                JsonArray uses = new JsonArray();
                for (Use use : entry.uses) {
                    JsonObject u = new JsonObject();
                    u.addProperty("index", use.index());
                    u.addProperty("time", use.time());
                    if (use.player() != null) u.addProperty("player", use.player().toString());
                    u.addProperty("name", use.name());
                    u.addProperty("how", use.how());
                    if (use.via() != null) u.addProperty("via", use.via());
                    if (!use.children().isEmpty()) {
                        JsonArray children = new JsonArray();
                        use.children().forEach(children::add);
                        u.add("children", children);
                    }
                    u.addProperty("q", use.seq());
                    uses.add(u);
                }
                e.add("uses", uses);
            }
            array.add(e);
        }
        root.add("entries", array);
        try {
            closeJournal();
            Path target = dir.resolve("ledger.json");
            Path tmp = dir.resolve("ledger.json.tmp");
            Files.writeString(tmp, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            // the snapshot holds everything the journal said; the journal starts over from here
            Files.writeString(dir.resolve("journal.log"), "", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            YggdrasilOrigins.LOGGER.error("Scroll ledger could not write its snapshot: {}", e.toString());
        }
    }
}
