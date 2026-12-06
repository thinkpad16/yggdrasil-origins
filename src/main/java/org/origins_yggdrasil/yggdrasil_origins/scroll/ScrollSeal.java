package org.origins_yggdrasil.yggdrasil_origins.scroll;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The seal of a Wardrobe Scroll, item component {@code yggdrasil_origins:scroll_seal}: which batch
 * of scrolls it belongs to. Every scroll the server makes is sealed, and the {@link ScrollLedger}
 * knows every serial - how many scrolls were made under it ({@code size}) and how many of them have
 * been read. A copy of a sealed scroll is the same serial once more: however many copies exist,
 * only {@code size} of them can ever be read, and the {@link ScrollGuard} sees the surplus.
 * <p>
 * {@code serial}: 16 hex digits, unique; {@code size}: scrolls made under it; {@code source}: what
 * made them (loot, command, wardrobe, reveal, player, adopted, merged); {@code author}: the player
 * who wrote their own skin onto it; {@code made}: when (epoch millis); {@code sig}: the server's
 * signature over all of that and the scroll's grant, so a seal moved onto another scroll or edited
 * in creative mode is caught.
 */
public record ScrollSeal(String serial, int size, String source, Optional<UUID> author,
                         Optional<String> authorName, long made, String sig) {

    private static final Pattern SERIAL = Pattern.compile("[0-9a-f]{16}");
    private static final int MAX_SIZE = 1 << 20;

    public static final Codec<ScrollSeal> CODEC = RecordCodecBuilder.<ScrollSeal>create(instance -> instance.group(
        Codec.STRING.fieldOf("serial").forGetter(ScrollSeal::serial),
        Codec.INT.fieldOf("size").forGetter(ScrollSeal::size),
        Codec.STRING.optionalFieldOf("source", "unknown").forGetter(ScrollSeal::source),
        UUIDUtil.CODEC.optionalFieldOf("author").forGetter(ScrollSeal::author),
        Codec.STRING.optionalFieldOf("author_name").forGetter(ScrollSeal::authorName),
        Codec.LONG.optionalFieldOf("made", 0L).forGetter(ScrollSeal::made),
        Codec.STRING.optionalFieldOf("sig", "").forGetter(ScrollSeal::sig)
    ).apply(instance, ScrollSeal::new)).validate(ScrollSeal::check);

    public ScrollSeal {
        serial = serial == null ? "" : serial.toLowerCase(Locale.ROOT);
        source = source == null ? "unknown" : source;
        sig = sig == null ? "" : sig;
    }

    /** Refuses seals no server of ours could have made, so a hand-made one never even loads. */
    private static DataResult<ScrollSeal> check(ScrollSeal seal) {
        if (!SERIAL.matcher(seal.serial()).matches()) return DataResult.error(() -> "bad scroll serial");
        if (seal.size() < 1 || seal.size() > MAX_SIZE) return DataResult.error(() -> "bad scroll seal size");
        if (seal.source().length() > 24 || seal.sig().length() > 64) return DataResult.error(() -> "bad scroll seal");
        if (seal.authorName().map(String::length).orElse(0) > 48) return DataResult.error(() -> "bad scroll author");
        return DataResult.success(seal);
    }

    public static boolean validSerial(String raw) {
        return raw != null && SERIAL.matcher(raw.toLowerCase(Locale.ROOT)).matches();
    }

    /** Written by a player from their own wardrobe. */
    public boolean byPlayer() {
        return author.isPresent();
    }

    /** "A1B2-C3D4": the serial as players see it on the scroll (the first half of it). */
    public String shortCode() {
        return shortCode(serial);
    }

    public static String shortCode(String serial) {
        if (serial == null || serial.length() < 8) return "????-????";
        String up = serial.toUpperCase(Locale.ROOT);
        return up.substring(0, 4) + "-" + up.substring(4, 8);
    }

    public ScrollSeal withSig(String signature) {
        return new ScrollSeal(serial, size, source, author, authorName, made, signature);
    }
}
