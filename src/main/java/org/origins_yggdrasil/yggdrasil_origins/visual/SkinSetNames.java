package org.origins_yggdrasil.yggdrasil_origins.visual;

import net.minecraft.locale.Language;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Finds skin sets by what a player calls them: the id ({@code elf_11_starleaf_sovereign}) or the
 * name shown in the game ({@code "Starleaf Sovereign"}, in the server's language - the host's own
 * in singleplayer and on LAN, English on a dedicated server). Used by
 * {@code /ygg skin scroll <players> set <set> [part] [count]}.
 */
public final class SkinSetNames {

    private SkinSetNames() {
    }

    /** The set's name as the server reads it, or its id when the server has no translation. */
    public static String displayName(SkinCatalog.Entry entry) {
        return Language.getInstance().getOrDefault(entry.translationKey(), entry.id());
    }

    /** {@link #find(String, Function)} with the names the server knows. */
    public static List<SkinCatalog.Entry> find(String typed) {
        return find(typed, SkinSetNames::displayName);
    }

    /**
     * The sets {@code typed} names. An exact id or name wins (case, quotes, spaces and underscores
     * do not matter); otherwise every set whose id or name contains the text. Empty when nothing fits,
     * several when the text is not specific enough.
     */
    public static List<SkinCatalog.Entry> find(String typed, Function<SkinCatalog.Entry, String> name) {
        String wanted = fold(typed);
        List<SkinCatalog.Entry> exact = new ArrayList<>();
        List<SkinCatalog.Entry> partial = new ArrayList<>();
        if (wanted.isEmpty()) return exact;
        for (SkinCatalog.Entry entry : SkinCatalog.all()) {
            String id = fold(entry.id());
            String shown = fold(name.apply(entry));
            if (id.equals(wanted) || shown.equals(wanted)) {
                exact.add(entry);
            } else if (id.contains(wanted) || shown.contains(wanted)) {
                partial.add(entry);
            }
        }
        return exact.isEmpty() ? partial : exact;
    }

    /** Whether the set's id or name contains the text, for suggestions. */
    public static boolean matches(SkinCatalog.Entry entry, String typed, Function<SkinCatalog.Entry, String> name) {
        String wanted = fold(typed);
        return wanted.isEmpty() || fold(entry.id()).contains(wanted) || fold(name.apply(entry)).contains(wanted);
    }

    /** A name ready to type into a command: in quotes, with quotes and backslashes escaped. */
    public static String quoted(String name) {
        return "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Lower case, no quotes, "_" and "-" as spaces, one space between words, one kind of apostrophe. */
    static String fold(String raw) {
        if (raw == null) return "";
        String out = raw.toLowerCase(Locale.ROOT)
            .replace('"', ' ')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('’', '\'')
            .replace('ʼ', '\'');
        return out.trim().replaceAll("\\s+", " ");
    }
}
