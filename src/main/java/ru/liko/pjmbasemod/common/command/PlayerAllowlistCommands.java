package ru.liko.pjmbasemod.common.command;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistCommandActions;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistEntries;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistSavedData;
import ru.liko.pjmbasemod.common.allowlist.PlayerAllowlistService;

import java.util.Collection;

/** {@code /pjm whitelist add|remove|list|on|off|status} — управление сессионным доступом. */
public final class PlayerAllowlistCommands {

    private static final SimpleCommandExceptionType ALREADY_LISTED = new SimpleCommandExceptionType(
            Component.translatable("command.pjmbasemod.allowlist.add.failed"));
    private static final SimpleCommandExceptionType NOT_LISTED = new SimpleCommandExceptionType(
            Component.translatable("command.pjmbasemod.allowlist.remove.failed"));

    private PlayerAllowlistCommands() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal(PlayerAllowlistCommandActions.ROOT_LITERAL)
                .requires(source -> source.hasPermission(3))
                .then(Commands.literal("list").executes(context -> list(context.getSource())))
                .then(Commands.literal("on").executes(context -> setEnabled(
                        context.getSource(), PlayerAllowlistCommandActions.Action.ON)))
                .then(Commands.literal("off").executes(context -> setEnabled(
                        context.getSource(), PlayerAllowlistCommandActions.Action.OFF)))
                .then(Commands.literal("status").executes(context -> status(context.getSource())))
                .then(Commands.literal("add")
                        .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        context.getSource().getServer().getPlayerList().getPlayers().stream()
                                                .map(player -> player.getGameProfile())
                                                .filter(profile -> !PlayerAllowlistSavedData.get(
                                                        context.getSource().getServer()).contains(profile.getId()))
                                                .map(GameProfile::getName),
                                        builder))
                                .executes(context -> add(
                                        context.getSource(),
                                        GameProfileArgument.getGameProfiles(context, "players")))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("players", GameProfileArgument.gameProfile())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        PlayerAllowlistSavedData.get(context.getSource().getServer()).entries().stream()
                                                .map(PlayerAllowlistEntries.Entry::lastKnownName),
                                        builder))
                                .executes(context -> remove(
                                        context.getSource(),
                                        GameProfileArgument.getGameProfiles(context, "players")))));
    }

    private static int add(CommandSourceStack source, Collection<GameProfile> profiles)
            throws CommandSyntaxException {
        PlayerAllowlistSavedData data = PlayerAllowlistSavedData.get(source.getServer());
        int added = 0;
        for (GameProfile profile : profiles) {
            if (!data.add(profile.getId(), profile.getName())) continue;
            source.sendSuccess(() -> Component.translatable(
                    "command.pjmbasemod.allowlist.add.success", profile.getName()), true);
            added++;
        }
        if (added == 0) throw ALREADY_LISTED.create();
        return added;
    }

    private static int remove(CommandSourceStack source, Collection<GameProfile> profiles)
            throws CommandSyntaxException {
        int removed = 0;
        for (GameProfile profile : profiles) {
            if (!PlayerAllowlistService.remove(source.getServer(), profile.getId())) continue;
            source.sendSuccess(() -> Component.translatable(
                    "command.pjmbasemod.allowlist.remove.success", profile.getName()), true);
            removed++;
        }
        if (removed == 0) throw NOT_LISTED.create();
        return removed;
    }

    private static int list(CommandSourceStack source) {
        var entries = PlayerAllowlistSavedData.get(source.getServer()).entries();
        if (entries.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.pjmbasemod.allowlist.list.empty"), false);
            return 0;
        }
        String names = String.join(", ", entries.stream()
                .map(PlayerAllowlistEntries.Entry::lastKnownName)
                .toList());
        source.sendSuccess(() -> Component.translatable(
                "command.pjmbasemod.allowlist.list", entries.size(), names), false);
        return entries.size();
    }

    private static int setEnabled(CommandSourceStack source, PlayerAllowlistCommandActions.Action action) {
        PlayerAllowlistCommandActions.Result result = PlayerAllowlistSavedData.get(source.getServer()).apply(action);
        String stateKey = result.enabled()
                ? "command.pjmbasemod.allowlist.state.enabled"
                : "command.pjmbasemod.allowlist.state.disabled";
        String messageKey = result.changed()
                ? "command.pjmbasemod.allowlist.state.changed"
                : "command.pjmbasemod.allowlist.state.unchanged";
        source.sendSuccess(() -> Component.translatable(
                messageKey, Component.translatable(stateKey)), true);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        PlayerAllowlistCommandActions.Result result = PlayerAllowlistSavedData.get(source.getServer())
                .apply(PlayerAllowlistCommandActions.Action.STATUS);
        String stateKey = result.enabled()
                ? "command.pjmbasemod.allowlist.state.enabled"
                : "command.pjmbasemod.allowlist.state.disabled";
        source.sendSuccess(() -> Component.translatable(
                "command.pjmbasemod.allowlist.status", Component.translatable(stateKey)), false);
        return result.enabled() ? 1 : 0;
    }
}
