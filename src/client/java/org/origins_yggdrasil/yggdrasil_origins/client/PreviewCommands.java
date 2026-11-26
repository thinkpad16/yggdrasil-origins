package org.origins_yggdrasil.yggdrasil_origins.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import org.origins_yggdrasil.yggdrasil_origins.client.render.CustomVisualModels;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualPart;
import org.origins_yggdrasil.yggdrasil_origins.visual.VisualProfile;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Client-side creator & player preview commands ({@code /yggpreview}).
 * <p>
 * Lets texture/Blockbench artists preview any built-in or custom Blockbench part (or any
 * origin's complete looks) on their own character immediately after {@code F3 + T}, without
 * changing server state or hitboxes.
 */
public final class PreviewCommands {

    private PreviewCommands() { }

    public static void register() {
        SuggestionProvider<FabricClientCommandSource> partIds = (ctx, builder) -> {
            Set<String> all = new LinkedHashSet<>();
            for (String key : CustomVisualModels.INSTANCE.keys()) {
                if (!key.contains(":")) all.add(key);
            }
            for (VisualPart part : VisualPart.values()) {
                all.add(part.key());
            }
            return SharedSuggestionProvider.suggest(all, builder);
        };

        SuggestionProvider<FabricClientCommandSource> originIds = (ctx, builder) -> {
            List<String> ids = new ArrayList<>();
            for (ClientClasses.LayerInfo layer : ClientClasses.layers()) {
                for (ClientClasses.ClassInfo info : layer.classes()) {
                    ids.add(info.id().getPath());
                }
            }
            return SharedSuggestionProvider.suggest(ids, builder);
        };

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommandManager.literal("yggpreview")
                .then(ClientCommandManager.literal("part")
                    .then(ClientCommandManager.argument("id", StringArgumentType.word())
                        .suggests(partIds)
                        .executes(ctx -> previewPart(StringArgumentType.getString(ctx, "id")))))
                .then(ClientCommandManager.literal("variant")
                    .then(ClientCommandManager.argument("origin", StringArgumentType.word())
                        .suggests(originIds)
                        .then(ClientCommandManager.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 5))
                            .executes(ctx -> previewVariant(
                                StringArgumentType.getString(ctx, "origin"),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "number"))))))
                .then(ClientCommandManager.literal("origin")
                    .then(ClientCommandManager.argument("id", StringArgumentType.word())
                        .suggests(originIds)
                        .executes(ctx -> previewOrigin(StringArgumentType.getString(ctx, "id")))))
                .then(ClientCommandManager.literal("list")
                    .executes(ctx -> listCustom()))
                .then(ClientCommandManager.literal("clear")
                    .executes(ctx -> clearPreview()))));
    }

    private static int previewPart(String raw) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return 0;
        String id = raw.trim().toLowerCase(Locale.ROOT);
        VisualPart builtin = VisualPart.of(id);
        CustomVisualModels.CustomPart custom = CustomVisualModels.INSTANCE.get(id);
        if (builtin == null && custom == null) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.preview_unknown", id)
                    .withStyle(ChatFormatting.RED), false);
            return 0;
        }
        VisualProfile base = ClientVisuals.raw(client.player.getUUID());
        VisualProfile profile = builtin != null
            ? new VisualProfile(base.height(), base.width(), List.of(builtin), 0xFFFFFF,
                List.of(), List.of(), List.of(), List.of())
            : new VisualProfile(base.height(), base.width(), List.of(), 0xFFFFFF,
                List.of(), List.of(), List.of(), List.of(custom.id()));
        ClientVisuals.localPreview(profile);
        client.player.displayClientMessage(
            Component.translatable("message.yggdrasil_origins.preview_set", id)
                .withStyle(ChatFormatting.AQUA), true);
        return 1;
    }

    private static int previewVariant(String origin, int number) {
        String prefix = origin.trim().toLowerCase(Locale.ROOT) + "_0" + number + "_";
        for (String key : CustomVisualModels.INSTANCE.keys()) {
            if (!key.contains(":") && key.startsWith(prefix)) {
                return previewPart(key);
            }
        }
        return previewPart(origin.trim().toLowerCase(Locale.ROOT) + "_0" + number);
    }

    private static int previewOrigin(String raw) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return 0;
        String wanted = raw.trim().toLowerCase(Locale.ROOT);
        for (ClientClasses.LayerInfo layer : ClientClasses.layers()) {
            for (ClientClasses.ClassInfo info : layer.classes()) {
                if (info.id().getPath().equalsIgnoreCase(wanted) || info.id().toString().equalsIgnoreCase(wanted)) {
                    ClientVisuals.localPreview(info.visual());
                    client.player.displayClientMessage(
                        Component.translatable("message.yggdrasil_origins.preview_set", info.name())
                            .withStyle(ChatFormatting.AQUA), true);
                    return 1;
                }
            }
        }
        client.player.displayClientMessage(
            Component.translatable("message.yggdrasil_origins.preview_unknown", wanted)
                .withStyle(ChatFormatting.RED), false);
        return 0;
    }

    private static int listCustom() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return 0;
        List<String> names = CustomVisualModels.INSTANCE.keys().stream()
            .filter(k -> !k.contains(":")).sorted().toList();
        if (names.isEmpty()) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.preview_none")
                    .withStyle(ChatFormatting.GRAY), false);
            return 1;
        }
        client.player.displayClientMessage(
            Component.translatable("message.yggdrasil_origins.preview_list",
                names.size(), String.join(", ", names)).withStyle(ChatFormatting.GOLD), false);
        return names.size();
    }

    private static int clearPreview() {
        Minecraft client = Minecraft.getInstance();
        ClientVisuals.localPreview(null);
        if (client.player != null) {
            client.player.displayClientMessage(
                Component.translatable("message.yggdrasil_origins.preview_cleared")
                    .withStyle(ChatFormatting.GRAY), true);
        }
        return 1;
    }
}
