package org.origins_yggdrasil.yggdrasil_origins.power;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.origins_yggdrasil.yggdrasil_origins.YggdrasilOrigins;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps one damaged attribute from taking the server down with it.
 * <p>
 * Minecraft keeps an attribute's modifiers in plain hash maps that only the thread owning the
 * entity may touch. A mod that adds or removes a player's modifier from another thread can leave
 * an empty ({@code null}) entry behind, and every later read of that attribute throws: the next
 * {@code getMaxHealth()} stops the server tick. {@link #maxHealth} reads max health without letting
 * that escape. When the maps are damaged it rebuilds them from the modifiers that are still whole,
 * says once in the log whose attribute it was and what it held, and reads again.
 * <p>
 * {@link #checkThread} is the other half: a change to a player's attribute from a thread that is
 * not the server's is logged with a stack trace, once per place in the code, which names the mod
 * doing it. Both hooks live in the attribute mixins.
 */
public final class AttributeGuard {

    private AttributeGuard() {
    }

    /** The attribute's own maps, opened up by the attribute mixin. */
    public interface Maps {
        Map<AttributeModifier.Operation, Map<ResourceLocation, AttributeModifier>> yggdrasil$byOperation();

        Map<ResourceLocation, AttributeModifier> yggdrasil$byId();

        Map<ResourceLocation, AttributeModifier> yggdrasil$permanent();
    }

    /** An attribute map that knows which player it belongs to, so it can check who changes it. */
    public interface Watched {
        void yggdrasil$watch(ServerPlayer owner);
    }

    /** Reports said already: one per player and attribute, one per place that changed it off-thread. */
    private static final Set<String> said = ConcurrentHashMap.newKeySet();

    /** Enough to find the culprit, never enough to flood the log. */
    private static final int MOST_REPORTS = 32;

    /**
     * Max health, or NaN when it cannot be read even after the attribute was rebuilt. Then the
     * caller skips its check this tick rather than throwing.
     */
    public static float maxHealth(LivingEntity entity) {
        try {
            return entity.getMaxHealth();
        } catch (RuntimeException broken) {
            AttributeInstance instance = entity.getAttribute(Attributes.MAX_HEALTH);
            if (instance == null || !repair(entity, instance, broken)) return Float.NaN;
            try {
                return entity.getMaxHealth();
            } catch (RuntimeException still) {
                return Float.NaN;
            }
        }
    }

    /**
     * The attribute's modifiers, rebuilding the attribute first when reading them throws. Empty when
     * even that fails.
     */
    public static List<AttributeModifier> modifiers(LivingEntity entity, AttributeInstance instance) {
        try {
            return List.copyOf(instance.getModifiers());
        } catch (RuntimeException broken) {
            if (!repair(entity, instance, broken)) return List.of();
            try {
                return List.copyOf(instance.getModifiers());
            } catch (RuntimeException still) {
                return List.of();
            }
        }
    }

    /**
     * Rebuilds a damaged attribute from the modifiers that are still whole, and says so once.
     * False when it could not (the attribute mixin is missing, or the maps are past reading).
     */
    public static boolean repair(LivingEntity entity, AttributeInstance instance, RuntimeException cause) {
        String attribute = attributeName(instance);
        String who = entity == null ? "?" : entity.getName().getString();
        if (!(instance instanceof Maps maps)) {
            sayOnce("unrepairable:" + who + ":" + attribute, () -> YggdrasilOrigins.LOGGER.error(
                "{} of {} cannot be read and cannot be rebuilt here", attribute, who, cause));
            return false;
        }
        try {
            Rebuilt rebuilt = rebuild(instance, maps.yggdrasil$byId(), maps.yggdrasil$byOperation(), maps.yggdrasil$permanent());
            sayOnce("repaired:" + who + ":" + attribute, () -> YggdrasilOrigins.LOGGER.warn(
                "{} of {} was damaged ({}): its modifier maps held empty entries. That happens when a mod "
                    + "changes a player's attributes from a thread other than the server's. Rebuilt it from "
                    + "{} whole modifiers {}, {} empty entries dropped; the server keeps running. A warning "
                    + "'changed ... from thread' with a stack trace names the mod, if it does it again.",
                attribute, who, cause, rebuilt.kept().size(), rebuilt.kept(), rebuilt.dropped()));
            return true;
        } catch (RuntimeException failed) {
            failed.addSuppressed(cause);
            sayOnce("unrepairable:" + who + ":" + attribute, () -> YggdrasilOrigins.LOGGER.error(
                "{} of {} is damaged and could not be rebuilt", attribute, who, failed));
            return false;
        }
    }

    /** What a rebuild kept (modifier ids) and how many empty or broken entries it dropped. */
    public record Rebuilt(List<ResourceLocation> kept, int dropped) {
    }

    /**
     * Collects every whole modifier from the attribute's three maps (whatever each one still lets
     * through), empties them and adds the modifiers back the normal way, permanent ones as permanent.
     * Public for the tests, which reach the maps by reflection.
     */
    public static Rebuilt rebuild(AttributeInstance instance,
                                  Map<ResourceLocation, AttributeModifier> byId,
                                  Map<AttributeModifier.Operation, Map<ResourceLocation, AttributeModifier>> byOperation,
                                  Map<ResourceLocation, AttributeModifier> permanent) {
        Map<ResourceLocation, AttributeModifier> whole = new LinkedHashMap<>();
        int dropped = collect(byId, whole);
        List<Map<ResourceLocation, AttributeModifier>> perOperation = new ArrayList<>();
        try {
            perOperation.addAll(byOperation.values());
        } catch (RuntimeException unreadable) {
            dropped++;
        }
        for (Map<ResourceLocation, AttributeModifier> map : perOperation) {
            if (map == null) {
                dropped++;
                continue;
            }
            dropped += collect(map, whole);
        }
        Map<ResourceLocation, AttributeModifier> lasting = new LinkedHashMap<>();
        dropped += collect(permanent, lasting);

        byId.clear();
        byOperation.clear();
        permanent.clear();
        for (AttributeModifier modifier : whole.values()) {
            if (lasting.containsKey(modifier.id())) {
                instance.addPermanentModifier(modifier);
            } else {
                instance.addTransientModifier(modifier);
            }
        }
        return new Rebuilt(List.copyOf(whole.keySet()), dropped);
    }

    /**
     * Copies the whole entries of {@code from} into {@code into} (first one per id wins) and counts
     * the rest. A map damaged badly enough to throw halfway keeps what was read before that.
     */
    private static int collect(Map<ResourceLocation, AttributeModifier> from, Map<ResourceLocation, AttributeModifier> into) {
        int dropped = 0;
        try {
            for (Map.Entry<ResourceLocation, AttributeModifier> entry : from.entrySet()) {
                AttributeModifier modifier = entry.getValue();
                if (entry.getKey() == null || modifier == null || modifier.id() == null || modifier.operation() == null) {
                    dropped++;
                    continue;
                }
                into.putIfAbsent(modifier.id(), modifier);
            }
        } catch (RuntimeException unreadable) {
            dropped++;
        }
        return dropped;
    }

    /**
     * Called for every change to a watched player's attribute. Off the server thread it is logged
     * with a stack trace, once per place in the code that did it.
     */
    public static void checkThread(ServerPlayer owner, AttributeInstance instance) {
        MinecraftServer server = owner.server;
        if (server == null || server.isSameThread() || said.size() >= MOST_REPORTS) return;
        Throwable where = new Throwable("changed from thread '" + Thread.currentThread().getName() + "'");
        String place = culprit(where.getStackTrace());
        String attribute = attributeName(instance);
        sayOnce("thread:" + place, () -> YggdrasilOrigins.LOGGER.warn(
            "{} of player {} was changed from thread '{}', not the server thread. Minecraft's attribute "
                + "maps are not thread-safe: this is what leaves empty entries in them and crashes the "
                + "server tick on the next max health check. The change came from {} - see the stack "
                + "trace below for the mod.",
            attribute, owner.getGameProfile().getName(), Thread.currentThread().getName(), place, where));
    }

    /** The first frame outside Minecraft, the JDK and this guard: usually the mod that did it. */
    static String culprit(StackTraceElement[] stack) {
        for (StackTraceElement frame : stack) {
            String type = frame.getClassName();
            if (type.startsWith("java.") || type.startsWith("jdk.") || type.startsWith("sun.")
                || type.startsWith("net.minecraft.") || type.startsWith("com.mojang.")
                || type.startsWith("it.unimi.") || type.startsWith("com.google.")
                || type.equals(AttributeGuard.class.getName())
                || type.startsWith("org.origins_yggdrasil.yggdrasil_origins.mixin.")) {
                continue;
            }
            return type + "." + frame.getMethodName();
        }
        return stack.length == 0 ? "?" : stack[0].getClassName() + "." + stack[0].getMethodName();
    }

    private static String attributeName(AttributeInstance instance) {
        try {
            return instance.getAttribute().unwrapKey().map(key -> key.location().toString()).orElse("an attribute");
        } catch (RuntimeException unknown) {
            return "an attribute";
        }
    }

    private static void sayOnce(String key, Runnable say) {
        if (said.size() < MOST_REPORTS && said.add(key)) say.run();
    }

    /** A new server, a new chance to report. */
    public static void forgetReports() {
        said.clear();
    }
}
