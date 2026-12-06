package org.origins_yggdrasil.yggdrasil_origins.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.phys.Vec3;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrant;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantService;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Loot function {@code yggdrasil_origins:set_skin_grant} (also read under its old name
 * {@code yggdrasil_origins:skin_grant}): turns the rolled item into a Wardrobe Scroll, or gives
 * the skin straight away. Every field of {@link SkinGrantData} can be used inline:
 * <pre>
 * { "function": "yggdrasil_origins:set_skin_grant", "grant": "current random_piece" }
 * { "function": "yggdrasil_origins:set_skin_grant",
 *   "pool": [ { "grant": "random_set", "weight": 3 }, "legendary random_piece" ],
 *   "min_rarity": "rare", "exclude": ["elf"], "fallback": "random_piece",
 *   "resolve": "on_drop", "bind_to_player": true,
 *   "name": { "text": "Dragon Hoard Scroll", "color": "gold" }, "lore": [ "Found in the lair" ] }
 * { "function": "yggdrasil_origins:set_skin_grant", "grant": "legendary random_set",
 *   "direct_grant": true, "all_nearby_players": 64 }
 * </pre>
 * {@code resolve}: {@code on_use} (default) picks when the scroll is read, {@code on_drop} when the
 * loot is rolled (the tooltip then names the skin). {@code bind_to_player}: only the player the
 * loot is for may read it. {@code direct_grant}: nothing drops - the player the loot is for (or,
 * with {@code all_nearby_players}, everyone within that many blocks) gets the skin at once; a
 * scroll still drops when there is nobody to give it to or it cannot work for them, so the reward
 * is never lost. Vanilla {@code conditions} work as on any function.
 */
public final class SkinGrantFunction extends LootItemConditionalFunction {

    private static final Codec<Boolean> RESOLVE = Codec.STRING.comapFlatMap(raw -> switch (raw) {
        case "on_use" -> DataResult.success(false);
        case "on_drop" -> DataResult.success(true);
        default -> DataResult.error(() -> "resolve must be \"on_use\" or \"on_drop\", not \"" + raw + "\"");
    }, onDrop -> onDrop ? "on_drop" : "on_use");

    // commonFields() takes at most seven more fields; the vanilla "conditions" field is spelled out here
    public static final MapCodec<SkinGrantFunction> CODEC = RecordCodecBuilder.mapCodec(instance ->
        instance.group(
                LootItemCondition.DIRECT_CODEC.listOf().optionalFieldOf("conditions", List.of())
                    .forGetter(function -> function.predicates),
                SkinGrantData.MAP_CODEC.forGetter(function -> function.data),
                RESOLVE.optionalFieldOf("resolve", false).forGetter(function -> function.resolveOnDrop),
                Codec.BOOL.optionalFieldOf("bind_to_player", false).forGetter(function -> function.bindToPlayer),
                ComponentSerialization.CODEC.optionalFieldOf("name").forGetter(function -> function.name),
                ComponentSerialization.CODEC.listOf().optionalFieldOf("lore", List.of())
                    .forGetter(function -> function.lore),
                Codec.BOOL.optionalFieldOf("direct_grant", false).forGetter(function -> function.direct),
                // the old spelling of direct_grant
                Codec.BOOL.optionalFieldOf("direct", false).forGetter(function -> false),
                Codec.doubleRange(0.0, 512.0).optionalFieldOf("all_nearby_players", 0.0)
                    .forGetter(function -> function.nearbyRadius))
            .apply(instance, SkinGrantFunction::new));

    public static final LootItemFunctionType<SkinGrantFunction> TYPE = new LootItemFunctionType<>(CODEC);
    /** {@code yggdrasil_origins:skin_grant}, the name the function had before. */
    public static final LootItemFunctionType<SkinGrantFunction> LEGACY_TYPE = new LootItemFunctionType<>(CODEC);

    /** Every grant read from a loot table, so {@code /ygg doctor} can check the names against the catalog. */
    private static final Set<String> SEEN = Collections.synchronizedSet(new LinkedHashSet<>());

    private final SkinGrantData data;
    private final boolean resolveOnDrop;
    private final boolean bindToPlayer;
    private final Optional<Component> name;
    private final List<Component> lore;
    private final boolean direct;
    private final double nearbyRadius;

    private SkinGrantFunction(List<LootItemCondition> conditions, SkinGrantData data, boolean resolveOnDrop,
                              boolean bindToPlayer, Optional<Component> name, List<Component> lore,
                              boolean directGrant, boolean legacyDirect, double nearbyRadius) {
        super(conditions);
        this.data = data;
        this.resolveOnDrop = resolveOnDrop;
        this.bindToPlayer = bindToPlayer;
        this.name = name;
        this.lore = List.copyOf(lore);
        this.direct = directGrant || legacyDirect;
        this.nearbyRadius = nearbyRadius;
        data.grant().ifPresent(SEEN::add);
        data.fallback().ifPresent(SEEN::add);
        data.pool().forEach(choice -> SEEN.add(choice.grant()));
    }

    /**
     * For loot tables edited in Java ({@code LootTableEvents.MODIFY}): the rolled item becomes a
     * scroll with this grant, picked when it is read.
     * <pre>LootItem.lootTableItem(YggItems.SKIN_SCROLL).apply(SkinGrantFunction.scroll("legendary random_set"))</pre>
     */
    public static LootItemConditionalFunction.Builder<?> scroll(String grant) {
        return scroll(SkinGrantData.of(grant), false, false);
    }

    /** A scroll with any {@link SkinGrantData}; picked when the loot is rolled, and bound to the looter, if asked. */
    public static LootItemConditionalFunction.Builder<?> scroll(SkinGrantData data, boolean resolveOnDrop,
                                                                boolean bindToPlayer) {
        return simpleBuilder(conditions -> new SkinGrantFunction(conditions, data, resolveOnDrop, bindToPlayer,
            Optional.empty(), List.of(), false, false, 0.0));
    }

    /**
     * Nothing drops: the skin goes straight to the looter or, with {@code nearbyRadius > 0}, to
     * every player that close (a scroll still drops when nobody can take it).
     */
    public static LootItemConditionalFunction.Builder<?> direct(String grant, double nearbyRadius) {
        return simpleBuilder(conditions -> new SkinGrantFunction(conditions, SkinGrantData.of(grant), false, false,
            Optional.empty(), List.of(), true, false, nearbyRadius));
    }

    @Override
    public LootItemFunctionType<SkinGrantFunction> getType() {
        return TYPE;
    }

    @Override
    protected ItemStack run(ItemStack stack, LootContext context) {
        ServerPlayer player = lootPlayer(context);
        if (direct) {
            List<ServerPlayer> targets = targets(context, player);
            boolean lost = targets.isEmpty();
            for (ServerPlayer target : targets) {
                SkinGrant.Result result = SkinGrantService.use(target, data, "loot_direct");
                // given (or nothing new): fine; a grant that cannot work for them yet drops a scroll
                if (result.problem() != null) lost = true;
            }
            if (!lost) return ItemStack.EMPTY;
        }
        SkinGrantData written = data;
        if (resolveOnDrop) written = SkinGrantService.resolveNow(written, player, context.getRandom());
        if (bindToPlayer && player != null) written = written.boundTo(player.getUUID(), player.getGameProfile().getName());

        ItemStack scroll = stack.is(YggItems.SKIN_SCROLL)
            ? stack
            : new ItemStack(YggItems.SKIN_SCROLL, Math.max(1, stack.getCount()));
        scroll.set(YggItems.SKIN_GRANT, written);
        name.ifPresent(custom -> scroll.set(DataComponents.ITEM_NAME, custom));
        if (!lore.isEmpty()) scroll.set(DataComponents.LORE, new ItemLore(lore));
        // sealed as it drops: a copy of it from now on is a copy, not another scroll
        org.origins_yggdrasil.yggdrasil_origins.scroll.ScrollGuard.sealNew(scroll, "loot",
            player == null ? "loot" : "loot for " + player.getGameProfile().getName());
        SkinStorage.logEvent("GRANT_LOOT_DROP", "scroll x" + scroll.getCount() + " "
            + written.summary() + " for " + (player == null ? "nobody yet" : player.getGameProfile().getName())
            + (resolveOnDrop ? " (resolved on drop)" : ""), false);
        return scroll;
    }

    /** Who a direct grant goes to: everyone close enough, or the player the loot is for. */
    private List<ServerPlayer> targets(LootContext context, ServerPlayer player) {
        List<ServerPlayer> out = new ArrayList<>();
        if (nearbyRadius > 0.0) {
            Vec3 origin = context.getParamOrNull(LootContextParams.ORIGIN);
            ServerLevel level = context.getLevel();
            if (origin == null && player != null) origin = player.position();
            if (origin != null) {
                double reach = nearbyRadius * nearbyRadius;
                for (ServerPlayer nearby : level.players()) {
                    if (!nearby.isSpectator() && nearby.distanceToSqr(origin) <= reach) out.add(nearby);
                }
            }
        } else if (player != null) {
            out.add(player);
        }
        return out;
    }

    /** The player a roll of loot is for: the killer, the one opening or fishing, or whoever broke the block. */
    private static ServerPlayer lootPlayer(LootContext context) {
        if (context.getParamOrNull(LootContextParams.LAST_DAMAGE_PLAYER) instanceof ServerPlayer killer) return killer;
        Entity self = context.getParamOrNull(LootContextParams.THIS_ENTITY);
        if (self instanceof ServerPlayer player) return player;
        if (context.getParamOrNull(LootContextParams.ATTACKING_ENTITY) instanceof ServerPlayer attacker) return attacker;
        return null;
    }

    /** Called when data packs reload: the loot tables read next say what is in use now. */
    public static void forgetSeen() {
        SEEN.clear();
    }

    /** Grants named in loot tables whose skins or origins the catalog does not know, with why. */
    public static List<String> unknownNames() {
        List<String> out = new ArrayList<>();
        List<String> seen;
        synchronized (SEEN) {
            seen = List.copyOf(SEEN);
        }
        for (String grant : seen) {
            Component problem = SkinGrant.check(grant);
            if (problem != null) out.add("\"" + grant + "\": " + problem.getString());
        }
        return out;
    }
}
