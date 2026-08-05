package ru.liko.pjmbasemod.common.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.common.faction.CommanderElection;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.teams.Teams;

/**
 * Дерево {@code /pjm commander ...} — то же, что пункт «Командование» радиального меню.
 * Прав команда не добавляет: всё, что можно лидеру отряда, решает
 * {@link FactionCommanderService}; OP проходит теми же путями, что и игрок.
 */
public final class CommanderCommands {

    private CommanderCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("commander")
                .then(Commands.literal("apply").executes(ctx -> {
                    FactionCommanderService.apply(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("vote")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestCandidates(ctx.getSource(), builder))
                                .executes(ctx -> {
                                    FactionCommanderService.vote(ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "player"));
                                    return 1;
                                })))
                .then(Commands.literal("resign").executes(ctx -> {
                    FactionCommanderService.resign(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("votekick").executes(ctx -> {
                    FactionCommanderService.voteOut(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    FactionCommanderService.status(ctx.getSource().getPlayerOrException());
                    return 1;
                }));
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions>
            suggestCandidates(CommandSourceStack source, com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        ServerPlayer player = source.getPlayer();
        String team = player == null ? null : Teams.resolvePlayerTeamId(player);
        CommanderElection election = team == null ? null : CommanderElection.active(team);
        return SharedSuggestionProvider.suggest(
                election == null ? java.util.List.of() : election.candidateNames(), builder);
    }
}
