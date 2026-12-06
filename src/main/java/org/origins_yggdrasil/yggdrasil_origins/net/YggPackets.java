package org.origins_yggdrasil.yggdrasil_origins.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

/** Packets of our own class selection system (Origins is no longer needed for it). */
public final class YggPackets {

    private YggPackets() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(YggdrasilOrigins.MOD_ID, path);
    }

    public static final int MAX_SYNC_CHARS = 2_000_000;
    public static final int MAX_SKINS_CHARS = 2_000_000;
    /**
     * Longest layer / class id (or picker token) a packet may carry. Real ids are a few dozen
     * characters; the vanilla default of 32767 let a client send kilobytes per click to parse.
     */
    public static final int MAX_ID_CHARS = 512;
    /**
     * Bytes a server-to-client payload may take: vanilla drops the connection on anything over
     * 1 MiB, so a bigger snapshot or skin catalog would kick the player it was meant for. A
     * little room is left for the packet's own header.
     */
    public static final int MAX_PAYLOAD_BYTES = 1_040_000;
    /** Longest visuals packet; a longer string would throw while encoding and drop the connection. */
    public static final int MAX_VISUALS_CHARS = 256_000;
    /** Longest status (HUD) packet, for the same reason. */
    public static final int MAX_HUD_CHARS = 64_000;

    /** Whether {@code json} fits in one server-to-client payload. */
    public static boolean fits(String json) {
        if (json == null) return true;
        // a char is at most 3 bytes in UTF-8: the exact count is only needed near the limit
        if ((long) json.length() * 3L <= MAX_PAYLOAD_BYTES) return true;
        return json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= MAX_PAYLOAD_BYTES;
    }

    /** Server -> client: registry snapshot (classes, layers) plus the player choice, as JSON. */
    public record Sync(String json) implements CustomPacketPayload {

        public static final Type<Sync> TYPE = new Type<>(id("sync"));
        public static final StreamCodec<FriendlyByteBuf, Sync> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_SYNC_CHARS), Sync::json, Sync::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: full live datapack skin catalog (skins, rarities, slots, whole-only defaults, particles). */
    public record Skins(String json) implements CustomPacketPayload {

        public static final Type<Skins> TYPE = new Type<>(id("skins"));
        public static final StreamCodec<FriendlyByteBuf, Skins> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_SKINS_CHARS), Skins::json, Skins::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: player looks (proportions and parts), as JSON. */
    public record Visuals(String json) implements CustomPacketPayload {

        public static final Type<Visuals> TYPE = new Type<>(id("visuals"));
        public static final StreamCodec<FriendlyByteBuf, Visuals> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_VISUALS_CHARS), Visuals::json, Visuals::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: bar state (cooldowns and resources) for the HUD, as JSON. */
    public record Hud(String json) implements CustomPacketPayload {

        public static final Type<Hud> TYPE = new Type<>(id("hud"));
        public static final StreamCodec<FriendlyByteBuf, Hud> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_HUD_CHARS), Hud::json, Hud::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: open the picker screen for a layer. */
    public record Open(String layer) implements CustomPacketPayload {

        public static final Type<Open> TYPE = new Type<>(id("open"));
        public static final StreamCodec<FriendlyByteBuf, Open> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), Open::layer, Open::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: "back" - re-pick the previous layer. */
    public record Back(String layer) implements CustomPacketPayload {

        public static final Type<Back> TYPE = new Type<>(id("back"));
        public static final StreamCodec<FriendlyByteBuf, Back> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), Back::layer, Back::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: the look a player settled on, as compact JSON. */
    public record Style(String json) implements CustomPacketPayload {

        public static final Type<Style> TYPE = new Type<>(id("style"));
        public static final StreamCodec<FriendlyByteBuf, Style> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(32_000), Style::json, Style::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: open the customisation step. */
    /**
     * Server -> client hint sent right before the wardrobe opens. {@code style} is the look to start
     * from when the wardrobe is the last step of a selection (the origin being picked is not the
     * player's yet, so their worn look may not fit it); empty means "what the player wears".
     */
    public record Customise(boolean forced, String style) implements CustomPacketPayload {

        public static final Type<Customise> TYPE = new Type<>(id("customise"));
        public static final StreamCodec<FriendlyByteBuf, Customise> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, Customise::forced,
            ByteBufCodecs.stringUtf8(MAX_VISUALS_CHARS), Customise::style,
            Customise::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: the active-ability key went down. The server decides what, if anything, fires. */
    public record Activate() implements CustomPacketPayload {

        public static final Activate INSTANCE = new Activate();
        public static final Type<Activate> TYPE = new Type<>(id("activate"));
        public static final StreamCodec<FriendlyByteBuf, Activate> CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: request opening a player-accessible server-backed menu ("my_origin" or "customise"). */
    public record RequestMenu(String kind) implements CustomPacketPayload {

        public static final Type<RequestMenu> TYPE = new Type<>(id("request_menu"));
        public static final StreamCodec<FriendlyByteBuf, RequestMenu> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), RequestMenu::kind, RequestMenu::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client -> server: an admin takes a Wardrobe Scroll in the wardrobe; {@code grant} is what it
     * gives, written as for {@code /ygg skin give}. The server checks the rights and the grant.
     */
    public record TakeScroll(String grant) implements CustomPacketPayload {

        public static final Type<TakeScroll> TYPE = new Type<>(id("take_scroll"));
        public static final StreamCodec<FriendlyByteBuf, TakeScroll> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), TakeScroll::grant,
            TakeScroll::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Longest list of skins sent to the scroll writer: every token a player can own, with room to spare. */
    public static final int MAX_WRITER_TOKENS = 8192;

    /**
     * Server -> client: the player right-clicked a blank Wardrobe Scroll held in {@code hand}
     * (0 main, 1 off hand); {@code tokens} are the skins and pieces they own themselves and may
     * write down ({@code id} or {@code id@slot}).
     */
    public record OpenScrollWriter(int hand, java.util.List<String> tokens) implements CustomPacketPayload {

        public static final Type<OpenScrollWriter> TYPE = new Type<>(id("open_scroll_writer"));
        public static final StreamCodec<FriendlyByteBuf, OpenScrollWriter> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OpenScrollWriter::hand,
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS).apply(ByteBufCodecs.list(MAX_WRITER_TOKENS)), OpenScrollWriter::tokens,
            OpenScrollWriter::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client -> server: write {@code skin} onto the blank scroll in {@code hand}; {@code piece} is
     * {@code full} for the whole set or a slot key. The server checks everything again.
     */
    public record WriteScroll(int hand, String skin, String piece) implements CustomPacketPayload {

        public static final Type<WriteScroll> TYPE = new Type<>(id("write_scroll"));
        public static final StreamCodec<FriendlyByteBuf, WriteScroll> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WriteScroll::hand,
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), WriteScroll::skin,
            ByteBufCodecs.stringUtf8(32), WriteScroll::piece,
            WriteScroll::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Choose(String layer, String clazz) implements CustomPacketPayload {

        public static final Type<Choose> TYPE = new Type<>(id("choose"));
        public static final StreamCodec<FriendlyByteBuf, Choose> CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), Choose::layer,
            ByteBufCodecs.stringUtf8(MAX_ID_CHARS), Choose::clazz,
            Choose::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
