package org.origins_yggdrasil.yggdrasil_origins.scroll;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;
import org.origins_yggdrasil.yggdrasil_origins.item.YggItems;
import org.origins_yggdrasil.yggdrasil_origins.visual.SkinGrantData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Watches Wardrobe Scrolls for dupes. Nothing here can let a dupe pay: the {@link ScrollLedger}
 * already lets every batch be read only as often as it was made. The guard is there to <i>see</i>
 * dupes and say who had them:
 * <ul>
 *   <li><b>Too many copies.</b> Scrolls are never made out of nothing - they are minted, read, or
 *   merged. So at any moment the copies of a serial that exist can be at most the units still
 *   unread. Every few seconds the guard counts every scroll it can see at once (inventories, ender
 *   chests, open containers, the cursor, shulker boxes and bundles inside them, items on the
 *   ground) and any serial with more copies than unread units is a dupe, with the holders named.
 *   One player's inventory is also counted the moment a scroll lands in it.</li>
 *   <li><b>Reading a used-up scroll.</b> A copy that outlived its batch is refused, and whoever
 *   read the batch before is named.</li>
 *   <li><b>Forged seals.</b> A seal the server never signed, or one moved onto another scroll
 *   (creative mode, NBT editors), is refused.</li>
 *   <li><b>Crashes.</b> Copies a crash brought back are told apart from dupes (see the ledger).</li>
 * </ul>
 * Alerts go to {@code yggdrasil_skins/scrolls/alerts.log}, the server log and every online admin;
 * each player in one gets suspicion points that fade with a half-life of a day
 * ({@code /ygg scrolls suspects}). Players in creative mode are not counted: copying is what
 * creative mode is for, and their copies are caught as soon as they reach anyone else.
 * <p>
 * The guard also keeps scrolls stacking: two stacks of the same scroll from different batches are
 * merged into one bundle stack (see {@link ScrollLedger#bundle}), and a scroll without a seal
 * (made before seals existed, by {@code /give} or taken from the creative tab) is sealed as soon as
 * a player in survival holds it.
 */
public final class ScrollGuard {

    public enum Severity { INFO, WARN, ALERT }

    /** What the guard says about one scroll stack a player wants to read. */
    public enum Status {
        /** The ledger is not loaded or the guard is off: read as before. */
        UNCHECKED,
        OK,
        /** A copy a crash brought back: already read. */
        GHOST,
        /** Every unit of its batch has been read: a copy, or the same scroll twice. */
        SPENT,
        VOID,
        FROZEN,
        FORGED,
        /** Written by a player; after a crash the skin went back to them. Reading it takes it again. */
        REFUNDED
    }

    public record Verdict(Status status, ScrollLedger.Entry entry, ScrollSeal seal) {
    }

    public record Alert(long time, String code, Severity severity, String serial, String text, List<String> players) {
    }

    private static final int ALERTS_KEPT = 200;
    private static final long CHAT_REPEAT_MS = 5L * 60L * 1000L;
    private static final double HALF_LIFE_MS = 24.0 * 3600.0 * 1000.0;

    private static final Deque<Alert> ALERTS = new ArrayDeque<>();
    private static final Map<String, Long> LAST_CHAT = new HashMap<>();
    private static final Map<UUID, double[]> SUSPICION = new HashMap<>();
    private static final Map<UUID, String> NAMES = new HashMap<>();
    private static final Set<UUID> DIRTY = new LinkedHashSet<>();
    private static final Map<UUID, Integer> NEXT_PROCESS = new HashMap<>();
    private static final Map<AbstractContainerMenu, Boolean> WATCHED = new WeakHashMap<>();
    private static int ticks;
    private static int adopted;
    private static long lastScanMs;
    private static int lastScanStacks;

    private ScrollGuard() {
    }

    public static boolean active() {
        return YggdrasilOrigins.config().scrollGuard && ScrollLedger.loaded();
    }

    // ---------------------------------------------------------------- sealing

    /** Seals a scroll that was just made: loot, a command, the wardrobe. Unsealed when the guard is off. */
    public static ItemStack sealNew(ItemStack stack, String source, String madeBy) {
        if (!YggdrasilOrigins.config().scrollGuard || !stack.is(YggItems.SKIN_SCROLL)) return stack;
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null || stack.has(YggItems.SCROLL_SEAL)) return stack;
        stack.set(YggItems.SCROLL_SEAL, ScrollLedger.mint(null, stack.getCount(), source, data.canonical(),
            null, null, null, madeBy, null));
        return stack;
    }

    /**
     * Takes an unsealed scroll a survival player holds into the ledger: made before seals, by
     * {@code /give}, a shop or quest mod, or taken from the creative tab.
     */
    private static void adopt(ItemStack stack, ServerPlayer holder) {
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null) return;
        String who = holder.getGameProfile().getName();
        stack.set(YggItems.SCROLL_SEAL, ScrollLedger.mint(null, stack.getCount(), "adopted", data.canonical(),
            null, null, null, who, null));
        adopted++;
        logAlertLine("ADOPT", who + " holds " + stack.getCount() + " unsealed scroll(s) " + data.summary()
            + " - sealed as " + stack.get(YggItems.SCROLL_SEAL).serial());
    }

    // ---------------------------------------------------------------- checking one stack

    /**
     * Whether the scroll in a player's hand may be read. Seals it first when it has no seal yet; a
     * seal the ledger lost but the server signed is taken back in.
     */
    public static Verdict check(ServerPlayer player, ItemStack stack) {
        if (!active()) return new Verdict(Status.UNCHECKED, null, stack.get(YggItems.SCROLL_SEAL));
        SkinGrantData data = stack.get(YggItems.SKIN_GRANT);
        if (data == null) return new Verdict(Status.UNCHECKED, null, null);
        if (!stack.has(YggItems.SCROLL_SEAL)) adopt(stack, player);
        ScrollSeal seal = stack.get(YggItems.SCROLL_SEAL);
        String grant = data.canonical();
        Optional<ScrollLedger.Entry> found = ScrollLedger.get(seal.serial());
        ScrollLedger.Entry entry;
        if (found.isEmpty()) {
            boolean signed = ScrollLedger.signedHere(seal, grant);
            // a seal older than the key in use was signed by a key that was lost or replaced: an
            // honest scroll from before, which nobody can tell from a fake, so it is let in
            if (!signed && seal.made() >= ScrollLedger.keySince()) {
                alert("FORGED", Severity.ALERT, seal.serial(), player.getGameProfile().getName()
                    + " tried to read a scroll whose seal this server never made (" + data.summary() + ")",
                    List.of(player), 4.0);
                return new Verdict(Status.FORGED, null, seal);
            }
            entry = ScrollLedger.takeBack(seal, grant, player.getGameProfile().getName());
            alert("RECOVERED", Severity.WARN, seal.serial(), "seal " + seal.shortCode() + " held by "
                + player.getGameProfile().getName() + " was missing from the ledger; " + (signed
                ? "signed here, so it was taken back in"
                : "it is older than this server's key (secret.key was lost or replaced), so it could not be checked and was taken back in"),
                List.of(player), 0.0);
        } else {
            entry = found.get();
            if (!entry.grantHash.equals(ScrollLedger.hash(grant)) || entry.size != seal.size()
                || !java.util.Objects.equals(entry.author, seal.author().orElse(null))) {
                alert("FORGED", Severity.ALERT, seal.serial(), player.getGameProfile().getName()
                    + " tried to read a scroll whose seal belongs to another scroll (" + data.summary() + ")",
                    List.of(player), 4.0);
                return new Verdict(Status.FORGED, entry, seal);
            }
        }
        if (entry.voided() != null) return new Verdict(Status.VOID, entry, seal);
        if (entry.frozen()) return new Verdict(Status.FROZEN, entry, seal);
        if (ScrollLedger.available(entry) > 0) {
            return new Verdict(entry.crashRefunded() ? Status.REFUNDED : Status.OK, entry, seal);
        }
        if (ScrollLedger.ghosts(entry) > 0) return new Verdict(Status.GHOST, entry, seal);
        return new Verdict(Status.SPENT, entry, seal);
    }

    /** A used-up scroll was read: a copy, or a dupe. Says so, with who read the batch before. */
    public static void reportSpent(ServerPlayer player, ScrollLedger.Entry entry) {
        List<String> readers = new ArrayList<>();
        for (String serial : ScrollLedger.originals(entry)) {
            ScrollLedger.get(serial).ifPresent(original -> {
                for (ScrollLedger.Use use : original.uses()) {
                    if (!use.name().isEmpty()) readers.add(use.name());
                }
            });
        }
        alert("OVERREAD", Severity.ALERT, entry.serial, player.getGameProfile().getName()
            + " tried to read scroll " + ScrollSeal.shortCode(entry.serial) + " (" + entry.grant + "): all "
            + entry.size + " of its batch were read already" + (readers.isEmpty() ? "" : " by " + String.join(", ",
            new LinkedHashSet<>(readers))), List.of(player), 2.0);
    }

    // ---------------------------------------------------------------- watching inventories

    /** Starts watching a player's inventory: called on join and for the new body after a respawn. */
    public static void watch(ServerPlayer player) {
        NAMES.put(player.getUUID(), player.getGameProfile().getName());
        AbstractContainerMenu menu = player.inventoryMenu;
        if (WATCHED.containsKey(menu)) return;
        WATCHED.put(menu, Boolean.TRUE);
        UUID id = player.getUUID();
        menu.addSlotListener(new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu changed, int slot, ItemStack stack) {
                if (stack.is(YggItems.SKIN_SCROLL)) {
                    synchronized (DIRTY) {
                        DIRTY.add(id);
                    }
                }
            }

            @Override
            public void dataChanged(AbstractContainerMenu changed, int slot, int value) {
                // no data slots matter here
            }
        });
        synchronized (DIRTY) {
            DIRTY.add(id);
        }
    }

    public static void forget(UUID player) {
        synchronized (DIRTY) {
            DIRTY.remove(player);
        }
        NEXT_PROCESS.remove(player);
    }

    /** Every server tick: players whose inventory got a scroll, then now and then everything at once. */
    public static void tick(MinecraftServer server) {
        if (!active()) return;
        ticks++;
        List<UUID> due;
        synchronized (DIRTY) {
            due = new ArrayList<>(DIRTY);
        }
        for (UUID id : due) {
            Integer next = NEXT_PROCESS.get(id);
            if (next != null && next > ticks) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                forget(id);
                continue;
            }
            if (!idle(player)) continue;
            synchronized (DIRTY) {
                DIRTY.remove(id);
            }
            NEXT_PROCESS.put(id, ticks + 5);
            tidy(player);
        }
        int every = YggdrasilOrigins.config().scrollGuardScanSeconds;
        if (every > 0 && ticks % (every * 20) == 0) scan(server, false);
    }

    /** Not in creative or spectator, no container but its own inventory open, nothing on the cursor. */
    private static boolean idle(ServerPlayer player) {
        if (player.isCreative() || player.isSpectator() || player.isRemoved()) return false;
        return player.containerMenu == player.inventoryMenu && player.inventoryMenu.getCarried().isEmpty();
    }

    private static boolean counted(ServerPlayer player) {
        return !player.isCreative() && !player.isSpectator();
    }

    /**
     * One player's inventory: seals what has no seal, merges stacks of the same scroll from
     * different batches, and checks that no serial has more copies here than units left.
     */
    private static void tidy(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.is(YggItems.SKIN_SCROLL) || !stack.has(YggItems.SKIN_GRANT)) continue;
            if (!stack.has(YggItems.SCROLL_SEAL)) adopt(stack, player);
            slots.add(i);
        }
        if (slots.isEmpty()) return;

        // more copies of a serial in this one inventory than it has units left: a dupe, right here
        Map<String, Integer> here = new LinkedHashMap<>();
        for (int slot : slots) {
            ItemStack stack = inventory.getItem(slot);
            here.merge(stack.get(YggItems.SCROLL_SEAL).serial(), stack.getCount(), Integer::sum);
        }
        Set<String> overfull = new HashSet<>();
        for (Map.Entry<String, Integer> one : here.entrySet()) {
            Optional<ScrollLedger.Entry> entry = ScrollLedger.get(one.getKey());
            if (entry.isEmpty()) continue;
            int room = ScrollLedger.available(entry.get()) + ScrollLedger.ghosts(entry.get());
            if (one.getValue() > room) {
                overfull.add(one.getKey());
                duplicate(entry.get(), one.getValue(), room, List.of(new Holder(player, player.getGameProfile().getName()
                    + " (inventory)", one.getValue())), true);
            }
        }
        merge(player, inventory, slots, overfull);
    }

    /** Stacks of one scroll (same grant, name, everything but the seal) in different batches become one bundle. */
    private static void merge(ServerPlayer player, Inventory inventory, List<Integer> slots, Set<String> skip) {
        List<List<Integer>> groups = new ArrayList<>();
        for (int slot : slots) {
            ItemStack stack = inventory.getItem(slot);
            ScrollSeal seal = stack.get(YggItems.SCROLL_SEAL);
            if (seal.byPlayer() || skip.contains(seal.serial())) continue;
            Optional<ScrollLedger.Entry> entry = ScrollLedger.get(seal.serial());
            if (entry.isEmpty() || entry.get().voided() != null || entry.get().frozen() || entry.get().crashRefunded()) continue;
            if (stack.getCount() > ScrollLedger.available(entry.get())) continue;
            boolean placed = false;
            for (List<Integer> group : groups) {
                if (sameButSeal(inventory.getItem(group.get(0)), stack)) {
                    group.add(slot);
                    placed = true;
                    break;
                }
            }
            if (!placed) groups.add(new ArrayList<>(List.of(slot)));
        }
        for (List<Integer> group : groups) {
            if (group.size() < 2) continue;
            int total = 0;
            Set<String> serials = new HashSet<>();
            for (int slot : group) {
                total += inventory.getItem(slot).getCount();
                serials.add(inventory.getItem(slot).get(YggItems.SCROLL_SEAL).serial());
            }
            int max = inventory.getItem(group.get(0)).getMaxStackSize();
            int needed = (total + max - 1) / max;
            if (serials.size() < 2 || needed >= group.size()) continue;

            List<ScrollLedger.Source> sources = new ArrayList<>();
            for (int slot : group) {
                ItemStack stack = inventory.getItem(slot);
                sources.add(new ScrollLedger.Source(stack.get(YggItems.SCROLL_SEAL).serial(), stack.getCount()));
            }
            ItemStack template = inventory.getItem(group.get(0)).copyWithCount(1);
            SkinGrantData data = template.get(YggItems.SKIN_GRANT);
            ScrollSeal bundle = ScrollLedger.bundle(sources, data.canonical(), player.getGameProfile().getName());
            if (bundle == null) continue;
            template.set(YggItems.SCROLL_SEAL, bundle);
            int left = total;
            for (int slot : group) {
                if (left > 0) {
                    int count = Math.min(max, left);
                    inventory.setItem(slot, template.copyWithCount(count));
                    left -= count;
                } else {
                    inventory.setItem(slot, ItemStack.EMPTY);
                }
            }
            logAlertLine("MERGE", player.getGameProfile().getName() + ": " + group.size() + " stacks of "
                + data.summary() + " (" + String.join(", ", serials) + ") -> " + bundle.serial() + " x" + total);
        }
        inventory.setChanged();
    }

    private static boolean sameButSeal(ItemStack a, ItemStack b) {
        ItemStack left = a.copyWithCount(1);
        ItemStack right = b.copyWithCount(1);
        left.remove(YggItems.SCROLL_SEAL);
        right.remove(YggItems.SCROLL_SEAL);
        return ItemStack.isSameItemSameComponents(left, right);
    }

    // ---------------------------------------------------------------- counting everything at once

    private record Holder(ServerPlayer player, String where, int count) {
    }

    /** The result of a scan, for {@code /ygg scrolls scan}. */
    public record ScanResult(int stacks, int serials, int duplicates) {
    }

    /**
     * Counts every scroll that can be seen at this instant and checks every serial (and every group
     * of serials bound together by bundles) against the units it has left.
     */
    public static ScanResult scan(MinecraftServer server, boolean forced) {
        if (!active()) return new ScanResult(0, 0, 0);
        Map<String, List<Holder>> seen = new LinkedHashMap<>();
        Set<ItemStack> counted = Collections.newSetFromMap(new IdentityHashMap<>());
        int[] stacks = {0};
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!counted(player)) continue;
            String name = player.getGameProfile().getName();
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                note(seen, counted, stacks, inventory.getItem(i), player, name);
            }
            for (int i = 0; i < player.getEnderChestInventory().getContainerSize(); i++) {
                note(seen, counted, stacks, player.getEnderChestInventory().getItem(i), player, name + " (ender chest)");
            }
            AbstractContainerMenu open = player.containerMenu;
            if (open != player.inventoryMenu) {
                for (Slot slot : open.slots) {
                    if (!realStorage(slot.container)) continue;
                    note(seen, counted, stacks, slot.getItem(), player, name + " (open " + slot.container.getClass().getSimpleName() + ")");
                }
            }
            note(seen, counted, stacks, open.getCarried(), player, name + " (cursor)");
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (!(entity instanceof ItemEntity item)) continue;
                // an item that never despawns is a shop's or a display's show piece, not a scroll anyone holds
                if (item.getAge() < 0) continue;
                String where = "ground " + level.dimension().location().getPath() + " " + item.blockPosition().toShortString();
                Entity owner = item.getOwner();
                ServerPlayer thrower = owner instanceof ServerPlayer p ? p : null;
                if (thrower != null) where += " thrown by " + thrower.getGameProfile().getName();
                note(seen, counted, stacks, item.getItem(), thrower, where);
            }
        }

        int duplicates = 0;
        // serial by serial
        Map<String, Integer> live = new HashMap<>();
        for (Map.Entry<String, List<Holder>> one : seen.entrySet()) {
            int total = one.getValue().stream().mapToInt(Holder::count).sum();
            live.put(one.getKey(), total);
            Optional<ScrollLedger.Entry> entry = ScrollLedger.get(one.getKey());
            if (entry.isEmpty()) continue;
            int room = ScrollLedger.available(entry.get()) + ScrollLedger.ghosts(entry.get());
            if (total > room) {
                duplicates++;
                duplicate(entry.get(), total, room, one.getValue(), false);
            }
        }
        // groups: stacks that read from the same originals (a bundle and the stacks it was made of)
        Map<String, String> parent = new HashMap<>();
        for (String serial : live.keySet()) {
            ScrollLedger.get(serial).ifPresent(entry -> {
                List<String> originals = ScrollLedger.originals(entry);
                for (String original : originals) union(parent, originals.get(0), original);
                union(parent, serial, originals.get(0));
            });
        }
        Map<String, List<String>> groups = new HashMap<>();
        for (String serial : live.keySet()) {
            if (!parent.containsKey(serial)) continue;
            groups.computeIfAbsent(find(parent, serial), key -> new ArrayList<>()).add(serial);
        }
        for (List<String> group : groups.values()) {
            if (group.size() < 2) continue;
            Set<String> originals = new LinkedHashSet<>();
            int units = 0;
            for (String serial : group) {
                units += live.get(serial);
                ScrollLedger.get(serial).ifPresent(entry -> originals.addAll(ScrollLedger.originals(entry)));
            }
            int room = 0;
            for (String original : originals) {
                room += ScrollLedger.unread(original) + ScrollLedger.get(original).map(ScrollLedger.Entry::ghosts).orElse(0);
            }
            if (units > room) {
                duplicates++;
                List<Holder> holders = new ArrayList<>();
                for (String serial : group) holders.addAll(seen.get(serial));
                int copies = units;
                int left = room;
                ScrollLedger.get(group.get(0)).ifPresent(entry -> duplicate(entry, copies, left, holders, false));
            }
        }
        lastScanMs = System.currentTimeMillis();
        lastScanStacks = stacks[0];
        return new ScanResult(stacks[0], seen.size(), duplicates);
    }

    /**
     * Whether a container of an open menu holds real items: a block's (chest, barrel, shulker box,
     * a double chest), an entity's (a chest minecart or boat), a player's own. Shop, auction and
     * other menus of mods show copies of items that lie elsewhere; counting those, two players
     * looking at the same offer would look like a dupe. Missing a real copy only means it is
     * counted at the next scan or when it is read, which is checked anyway.
     */
    private static boolean realStorage(net.minecraft.world.Container container) {
        return container instanceof Inventory
            || container instanceof net.minecraft.world.level.block.entity.BlockEntity
            || container instanceof net.minecraft.world.CompoundContainer
            || container instanceof net.minecraft.world.inventory.PlayerEnderChestContainer
            || container instanceof Entity;
    }

    private static void note(Map<String, List<Holder>> seen, Set<ItemStack> counted, int[] stacks, ItemStack stack,
                             ServerPlayer player, String where) {
        if (stack.isEmpty() || !counted.add(stack)) return;
        ItemContainerContents box = stack.get(DataComponents.CONTAINER);
        if (box != null) {
            for (ItemStack inner : box.nonEmptyItems()) note(seen, counted, stacks, inner, player, where + " in " + stack.getHoverName().getString());
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            for (ItemStack inner : bundle.items()) note(seen, counted, stacks, inner, player, where + " in a bundle");
        }
        if (!stack.is(YggItems.SKIN_SCROLL)) return;
        ScrollSeal seal = stack.get(YggItems.SCROLL_SEAL);
        if (seal == null) return;
        stacks[0]++;
        seen.computeIfAbsent(seal.serial(), key -> new ArrayList<>()).add(new Holder(player, where, stack.getCount()));
    }

    private static void union(Map<String, String> parent, String a, String b) {
        String ra = find(parent, a);
        String rb = find(parent, b);
        if (!ra.equals(rb)) parent.put(ra, rb);
    }

    private static String find(Map<String, String> parent, String x) {
        parent.putIfAbsent(x, x);
        String root = x;
        while (!parent.get(root).equals(root)) root = parent.get(root);
        return root;
    }

    /** More copies of a batch exist than it has units left. */
    private static void duplicate(ScrollLedger.Entry entry, int copies, int room, List<Holder> holders, boolean oneInventory) {
        StringBuilder who = new StringBuilder();
        List<ServerPlayer> players = new ArrayList<>();
        for (Holder holder : holders) {
            if (who.length() > 0) who.append(", ");
            who.append(holder.where()).append(" x").append(holder.count());
            if (holder.player() != null && !players.contains(holder.player())) players.add(holder.player());
        }
        String text = copies + " copies of scroll " + ScrollSeal.shortCode(entry.serial) + " (" + entry.grant + ") "
            + (oneInventory ? "sit in one inventory" : "exist") + ", but only " + room
            + " can still be read. Seen: " + who;
        boolean fresh = alert("DUPLICATE", Severity.ALERT, entry.serial, text, players, oneInventory ? 3.0 : 1.0);
        if (fresh && YggdrasilOrigins.config().scrollGuardFreezeDuplicates && !entry.frozen()) {
            ScrollLedger.setFrozen(entry, true);
            logAlertLine("FREEZE", entry.serial + " frozen until an admin looks at it (/ygg scrolls unfreeze)");
        }
    }

    // ---------------------------------------------------------------- alerts

    /**
     * Records an alert: the alerts log, the server log, in-game admins (once per five minutes for
     * the same thing), and suspicion points for the players in it. True when it was not a repeat.
     */
    public static boolean alert(String code, Severity severity, String serial, String text, List<ServerPlayer> players,
                                double points) {
        String key = code + ":" + serial;
        long now = System.currentTimeMillis();
        Long last = LAST_CHAT.get(key);
        boolean repeat = last != null && now - last < CHAT_REPEAT_MS;
        List<String> names = new ArrayList<>();
        for (ServerPlayer player : players) {
            names.add(player.getGameProfile().getName());
            NAMES.put(player.getUUID(), player.getGameProfile().getName());
            if (!repeat && points > 0) addSuspicion(player.getUUID(), points);
        }
        if (repeat) return false;
        LAST_CHAT.put(key, now);
        Alert alert = new Alert(now, code, severity, serial, text, names);
        synchronized (ALERTS) {
            ALERTS.addFirst(alert);
            while (ALERTS.size() > ALERTS_KEPT) ALERTS.removeLast();
        }
        logAlertLine(code, text);
        if (severity == Severity.ALERT) YggdrasilOrigins.LOGGER.warn("Scroll guard [{}] {}", code, text);
        else YggdrasilOrigins.LOGGER.info("Scroll guard [{}] {}", code, text);
        if (severity != Severity.INFO && YggdrasilOrigins.config().scrollGuardNotifyAdmins) tellAdmins(alert, players);
        return true;
    }

    private static void tellAdmins(Alert alert, List<ServerPlayer> players) {
        MinecraftServer server = players.isEmpty() ? null : players.get(0).getServer();
        if (server == null) server = CURRENT_SERVER;
        if (server == null) return;
        MutableComponent line = Component.translatable("message.yggdrasil_origins.scroll_guard.prefix")
            .withStyle(alert.severity() == Severity.ALERT ? ChatFormatting.RED : ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal(" "))
            .append(Component.translatable("message.yggdrasil_origins.scroll_guard." + alert.code().toLowerCase(java.util.Locale.ROOT),
                ScrollSeal.shortCode(alert.serial()), String.join(", ", alert.players())).withStyle(ChatFormatting.YELLOW))
            .append(Component.literal(" "))
            .append(Component.translatable("message.yggdrasil_origins.scroll_guard.details")
                .withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ygg scrolls info " + alert.serial()))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(alert.text())))));
        int level = YggdrasilOrigins.config().adminPermissionLevel;
        for (ServerPlayer admin : server.getPlayerList().getPlayers()) {
            if (admin.hasPermissions(level)) admin.sendSystemMessage(line);
        }
    }

    private static MinecraftServer CURRENT_SERVER;

    public static void bind(MinecraftServer server) {
        CURRENT_SERVER = server;
    }

    public static void clear() {
        CURRENT_SERVER = null;
        synchronized (DIRTY) {
            DIRTY.clear();
        }
        NEXT_PROCESS.clear();
        LAST_CHAT.clear();
        SUSPICION.clear();
        synchronized (ALERTS) {
            ALERTS.clear();
        }
        adopted = 0;
        ticks = 0;
    }

    private static void addSuspicion(UUID player, double points) {
        long now = System.currentTimeMillis();
        double[] state = SUSPICION.computeIfAbsent(player, key -> new double[]{0.0, now});
        state[0] = decayed(state, now) + points;
        state[1] = now;
    }

    private static double decayed(double[] state, long now) {
        return state[0] * Math.pow(0.5, (now - state[1]) / HALF_LIFE_MS);
    }

    /** Players by suspicion now, highest first. */
    public static List<Map.Entry<String, Double>> suspects() {
        long now = System.currentTimeMillis();
        List<Map.Entry<String, Double>> out = new ArrayList<>();
        for (Map.Entry<UUID, double[]> one : SUSPICION.entrySet()) {
            double score = decayed(one.getValue(), now);
            if (score >= 0.05) out.add(Map.entry(NAMES.getOrDefault(one.getKey(), one.getKey().toString()), score));
        }
        out.sort(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()));
        return out;
    }

    public static List<Alert> alerts() {
        synchronized (ALERTS) {
            return List.copyOf(ALERTS);
        }
    }

    public static int adoptedCount() {
        return adopted;
    }

    public static long lastScanMs() {
        return lastScanMs;
    }

    public static int lastScanStacks() {
        return lastScanStacks;
    }

    /** One line in {@code alerts.log} next to the ledger (rotated at 2 MiB). */
    public static void logAlertLine(String code, String text) {
        Path dir = ScrollLedger.dir();
        if (dir == null) return;
        try {
            Path log = dir.resolve("alerts.log");
            if (Files.exists(log) && Files.size(log) > 2L * 1024L * 1024L) {
                Files.move(log, dir.resolve("alerts.log.old"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(log, ScrollLedger.TIME.format(Instant.now()) + " [" + code + "] " + text + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // never fail gameplay over a log line
        }
    }
}
