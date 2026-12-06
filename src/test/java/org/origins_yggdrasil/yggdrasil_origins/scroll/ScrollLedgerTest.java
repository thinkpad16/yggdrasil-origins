package org.origins_yggdrasil.yggdrasil_origins.scroll;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The scroll ledger, which keeps Wardrobe Scrolls from being duplicated: a batch is read at most as
 * often as it has copies, merged stacks take their units with them, and a crash never lets the
 * same copy be read twice nor eats a skin.
 */
class ScrollLedgerTest {

    private static final UUID READER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void stop() {
        ScrollLedger.stop();
    }

    private static String grant(String raw) {
        return SkinGrantData.of(raw).canonical();
    }

    private static ScrollLedger.Entry entry(ScrollSeal seal) {
        return ScrollLedger.get(seal.serial()).orElseThrow();
    }

    /** Pretends the world was saved now: everything recorded so far is safe. */
    private static void worldSaved() {
        ScrollLedger.beforeSave();
        ScrollLedger.afterSave();
    }

    @Test
    void aBatchIsReadAtMostAsOftenAsItHasCopies(@TempDir Path dir) {
        SkinStorage.init(dir);
        ScrollLedger.start(dir.resolve("scrolls"), true);
        ScrollSeal seal = ScrollLedger.mint(null, 2, "test", grant("random_set"), null, null, null, "test", null);
        assertTrue(ScrollSeal.validSerial(seal.serial()));
        ScrollLedger.Entry batch = entry(seal);
        assertNotNull(ScrollLedger.take(batch, READER, "Reader", "read", null));
        assertNotNull(ScrollLedger.take(batch, READER, "Reader", "read", null));
        assertNull(ScrollLedger.take(batch, READER, "Reader", "read", null), "a third copy of a batch of two is a dupe");
        assertEquals(0, ScrollLedger.available(batch));
        assertEquals(2, batch.used());
    }

    @Test
    void aMergedStackTakesItsUnitsAlong(@TempDir Path dir) {
        SkinStorage.init(dir);
        ScrollLedger.start(dir.resolve("scrolls"), true);
        String g = grant("random_piece");
        ScrollSeal original = ScrollLedger.mint(null, 3, "test", g, null, null, null, "test", null);
        ScrollSeal merged = ScrollLedger.bundle(List.of(new ScrollLedger.Source(original.serial(), 2)), g, "test");
        assertNotNull(merged);
        assertEquals(1, ScrollLedger.available(entry(original)), "two of three went into the merged stack");
        assertEquals(2, ScrollLedger.available(entry(merged)));
        assertNull(ScrollLedger.bundle(List.of(new ScrollLedger.Source(original.serial(), 2)), g, "test"),
            "a stack cannot bring more copies than its batch has left");

        assertNotNull(ScrollLedger.take(entry(merged), READER, "Reader", "read", null));
        assertNotNull(ScrollLedger.take(entry(merged), READER, "Reader", "read", null));
        assertNull(ScrollLedger.take(entry(merged), READER, "Reader", "read", null));
        assertNotNull(ScrollLedger.take(entry(original), READER, "Reader", "read", null));
        assertNull(ScrollLedger.take(entry(original), READER, "Reader", "read", null),
            "the old serial cannot read what the merged stack took");
        assertEquals(3, entry(original).used());
    }

    @Test
    void aCleanRestartKeepsEveryReading(@TempDir Path dir) {
        SkinStorage.init(dir);
        Path where = dir.resolve("scrolls");
        ScrollLedger.start(where, true);
        ScrollSeal seal = ScrollLedger.mint(null, 1, "test", grant("random_set"), null, null, null, "test", null);
        ScrollLedger.take(entry(seal), READER, "Reader", "read", null);
        ScrollLedger.stop();
        assertFalse(Files.exists(where.resolve("running.lock")));

        ScrollLedger.start(where, true);
        ScrollLedger.Entry back = entry(seal);
        assertEquals(1, back.used());
        assertEquals(0, ScrollLedger.ghosts(back));
        assertTrue(ScrollLedger.recoveryNotes().isEmpty());
    }

    @Test
    void aCrashMakesAnUnsavedReadingAGhostWhenSkinsLiveOutsideTheWorld(@TempDir Path dir) {
        SkinStorage.init(dir);
        Path where = dir.resolve("scrolls");
        ScrollLedger.start(where, true);
        ScrollSeal seal = ScrollLedger.mint(null, 1, "test", grant("random_set"), null, null, null, "test", null);
        worldSaved();
        ScrollLedger.take(entry(seal), READER, "Reader", "read", null);
        // the server dies here: no stop(), the world goes back to its last save with the scroll in it

        ScrollLedger.start(where, true);
        ScrollLedger.Entry back = entry(seal);
        assertEquals(1, back.used(), "the skin stayed unlocked: the reading stays");
        assertEquals(1, ScrollLedger.ghosts(back), "the copy the world brought back is known as such");
        assertEquals(0, ScrollLedger.available(back));
        assertNotNull(ScrollLedger.takeGhost(back, READER, "Reader"));
        assertEquals(0, ScrollLedger.ghosts(back), "a ghost is used up once");
        assertFalse(ScrollLedger.recoveryNotes().isEmpty());
    }

    @Test
    void aCrashForgetsAnUnsavedReadingWhenSkinsLiveInTheWorld(@TempDir Path dir) {
        SkinStorage.init(dir);
        Path where = dir.resolve("world_scrolls");
        ScrollLedger.start(where, false);
        ScrollSeal seal = ScrollLedger.mint(null, 1, "test", grant("random_set"), null, null, null, "test", null);
        worldSaved();
        ScrollLedger.take(entry(seal), READER, "Reader", "read", null);

        ScrollLedger.start(where, false);
        ScrollLedger.Entry back = entry(seal);
        assertEquals(0, back.used(), "the world forgot the unlock, so the ledger forgets the reading");
        assertEquals(1, ScrollLedger.available(back));
    }

    @Test
    void aCrashUndoesAnUnsavedMerge(@TempDir Path dir) {
        SkinStorage.init(dir);
        Path where = dir.resolve("scrolls");
        ScrollLedger.start(where, true);
        String g = grant("random_piece");
        ScrollSeal original = ScrollLedger.mint(null, 2, "test", g, null, null, null, "test", null);
        worldSaved();
        ScrollSeal merged = ScrollLedger.bundle(List.of(new ScrollLedger.Source(original.serial(), 2)), g, "test");
        assertEquals(0, ScrollLedger.available(entry(original)));

        ScrollLedger.start(where, true);
        assertEquals(2, ScrollLedger.available(entry(original)), "the world has the unmerged stacks again");
        // whichever of the two exists reads them, never more than the batch
        ScrollLedger.take(entry(original), READER, "Reader", "read", null);
        ScrollLedger.take(entry(merged), READER, "Reader", "read", null);
        assertNull(ScrollLedger.take(entry(merged), READER, "Reader", "read", null));
        assertNull(ScrollLedger.take(entry(original), READER, "Reader", "read", null));
    }

    @Test
    void sealsAreSignedForTheirGrant(@TempDir Path dir) {
        SkinStorage.init(dir);
        ScrollLedger.start(dir.resolve("scrolls"), true);
        String g = grant("random_set");
        ScrollSeal seal = ScrollLedger.mint(null, 4, "test", g, null, null, null, "test", null);
        assertTrue(ScrollLedger.signedHere(seal, g));
        assertFalse(ScrollLedger.signedHere(seal, grant("legendary random_set")), "the seal of one grant on another");
        ScrollSeal bigger = new ScrollSeal(seal.serial(), 64, seal.source(), seal.author(), seal.authorName(),
            seal.made(), seal.sig());
        assertFalse(ScrollLedger.signedHere(bigger, g), "a seal whose size was changed");
    }

    @Test
    void aSealFromALostKeyIsOlderThanTheNewKey(@TempDir Path dir) throws Exception {
        SkinStorage.init(dir);
        ScrollLedger.start(dir.resolve("first"), true);
        String g = grant("random_set");
        ScrollSeal old = ScrollLedger.mint(null, 1, "test", g, null, null, null, "test", null);
        ScrollLedger.stop();
        Thread.sleep(5L);

        // the scrolls folder (key and all) was lost: a new key, which cannot check the old seal
        ScrollLedger.start(dir.resolve("second"), true);
        assertFalse(ScrollLedger.signedHere(old, g));
        assertTrue(old.made() < ScrollLedger.keySince(), "the guard takes such a seal back in instead of calling it forged");
        ScrollSeal fresh = ScrollLedger.mint(null, 1, "test", g, null, null, null, "test", null);
        assertTrue(fresh.made() >= ScrollLedger.keySince(), "a seal made under the key in use is checked as before");

        // the key keeps its age over restarts
        long since = ScrollLedger.keySince();
        ScrollLedger.stop();
        ScrollLedger.start(dir.resolve("second"), true);
        assertEquals(since, ScrollLedger.keySince());
    }

    @Test
    void aBigLedgerStaysQuick(@TempDir Path dir) {
        // a busy server over months: tens of thousands of batches, most of them read
        SkinStorage.init(dir);
        Path where = dir.resolve("scrolls");
        ScrollLedger.start(where, true);
        String g = grant("random_piece");
        int batches = 30_000;
        long t0 = System.nanoTime();
        for (int i = 0; i < batches; i++) {
            ScrollSeal seal = ScrollLedger.mint(null, 1, "loot", g, null, null, null, "loot", null);
            if (i % 4 != 0) ScrollLedger.take(entry(seal), READER, "Reader", "read", null);
        }
        long minted = System.nanoTime();
        worldSaved();
        ScrollLedger.stop();
        long stopped = System.nanoTime();
        ScrollLedger.start(where, true);
        long started = System.nanoTime();
        assertEquals(batches, ScrollLedger.entries().size());
        System.out.printf("ledger: %d batches minted+read in %d ms, snapshot in %d ms, loaded in %d ms%n",
            batches, (minted - t0) / 1_000_000, (stopped - minted) / 1_000_000, (started - stopped) / 1_000_000);
        assertTrue((started - stopped) / 1_000_000 < 15_000, "loading must not hold up a server start");
    }

    @Test
    void aRevealAlwaysGivesTheSameSerial(@TempDir Path dir) {
        SkinStorage.init(dir);
        ScrollLedger.start(dir.resolve("scrolls"), true);
        String parent = "0123456789abcdef";
        String child = ScrollLedger.childSerial(parent, 0, 0);
        assertTrue(ScrollSeal.validSerial(child));
        assertEquals(child, ScrollLedger.childSerial(parent, 0, 0));
        assertNotEquals(child, ScrollLedger.childSerial(parent, 1, 0));
        assertNotEquals(child, ScrollLedger.childSerial(parent, 0, 1));
    }

    @Test
    void sealCodecKeepsEverythingAndRefusesJunk() {
        ScrollSeal seal = new ScrollSeal("00ff00ff00ff00ff", 3, "player", Optional.of(READER), Optional.of("Reader"),
            1_700_000_000_000L, "0123456789abcdef0123456789abcdef");
        JsonElement json = ScrollSeal.CODEC.encodeStart(JsonOps.INSTANCE, seal).getOrThrow();
        assertEquals(seal, ScrollSeal.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        assertTrue(seal.byPlayer());
        assertEquals("00FF-00FF", seal.shortCode());

        json.getAsJsonObject().addProperty("serial", "not-a-serial");
        assertTrue(ScrollSeal.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent());
        json.getAsJsonObject().addProperty("serial", "00ff00ff00ff00ff");
        json.getAsJsonObject().addProperty("size", 0);
        assertTrue(ScrollSeal.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent());
    }

    @Test
    void canonicalSpellingNeverChanges() {
        // the ledger hashes and signs this text: changing its format voids every scroll ever sealed
        assertEquals("g=random_set|p=|r=-|lo=-|hi=-|o=|x=|s=|w=-|m=1|f=-|b=-", grant("random_set"));
        assertEquals("g=lisovyk_06_shoulder_roots torso|p=|r=-|lo=-|hi=-|o=|x=|s=|w=-|m=1|f=-|b=-",
            grant("lisovyk_06_shoulder_roots torso"));
    }
}
