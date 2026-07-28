package ru.liko.pjmbasemod.common.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.common.squad.Squad;
import ru.liko.pjmbasemod.common.squad.SquadManager;
import ru.liko.pjmbasemod.common.squad.SquadSavedData;
import ru.liko.pjmbasemod.common.teams.Teams;

/** Дерево команд {@code /pjm squad ...} — то же, что радиальное меню, плюс админская чистка. */
public final class SquadCommands {

    private SquadCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("squad")
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("create").executes(ctx -> {
                    SquadManager.create(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("join")
                        .then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                            SquadManager.join(ctx.getSource().getPlayerOrException(),
                                    IntegerArgumentType.getInteger(ctx, "id"));
                            return 1;
                        })))
                .then(Commands.literal("accept")
                        .then(Commands.argument("id", IntegerArgumentType.integer(1)).executes(ctx -> {
                            SquadManager.join(ctx.getSource().getPlayerOrException(),
                                    IntegerArgumentType.getInteger(ctx, "id"));
                            return 1;
                        })))
                .then(Commands.literal("leave").executes(ctx -> {
                    SquadManager.leave(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("disband").executes(ctx -> {
                    SquadManager.disband(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("invite")
                        .then(Commands.argument("target", EntityArgument.player()).executes(ctx -> {
                            SquadManager.invite(ctx.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(ctx, "target").getUUID());
                            return 1;
                        })))
                .then(Commands.literal("kick")
                        .then(Commands.argument("target", EntityArgument.player()).executes(ctx -> {
                            SquadManager.kick(ctx.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(ctx, "target").getUUID());
                            return 1;
                        })))
                .then(Commands.literal("transfer")
                        .then(Commands.argument("target", EntityArgument.player()).executes(ctx -> {
                            SquadManager.transferLeader(ctx.getSource().getPlayerOrException(),
                                    EntityArgument.getPlayer(ctx, "target").getUUID());
                            return 1;
                        })))
                .then(Commands.literal("rename")
                        .then(Commands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                            SquadManager.rename(ctx.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(ctx, "name"));
                            return 1;
                        }))
                        .executes(ctx -> { // без аргумента — сброс на позывной
                            SquadManager.rename(ctx.getSource().getPlayerOrException(), "");
                            return 1;
                        }))
                .then(Commands.literal("open").executes(ctx -> {
                    SquadManager.setOpen(ctx.getSource().getPlayerOrException(), true);
                    return 1;
                }))
                .then(Commands.literal("close").executes(ctx -> {
                    SquadManager.setOpen(ctx.getSource().getPlayerOrException(), false);
                    return 1;
                }))
                .then(Commands.literal("clear")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            SquadManager.clearAll(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("command.pjmbasemod.squad.cleared"), true);
                            return 1;
                        })
                        .then(Commands.argument("team", StringArgumentType.word()).executes(ctx -> {
                            String team = StringArgumentType.getString(ctx, "team");
                            SquadManager.clearTeam(ctx.getSource().getServer(), team);
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("command.pjmbasemod.squad.cleared_team", team), true);
                            return 1;
                        })));
    }

    private static int list(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null) {
            source.sendFailure(Component.translatable("message.pjmbasemod.squad.error.no_team"));
            return 0;
        }
        var squads = SquadSavedData.get(source.getServer()).squadsOf(team);
        if (squads.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.pjmbasemod.squad.list_empty"), false);
            return 1;
        }
        source.sendSuccess(() -> Component.translatable("command.pjmbasemod.squad.list_header")
                .withStyle(ChatFormatting.GOLD), false);
        for (Squad squad : squads) {
            source.sendSuccess(() -> Component.literal("#" + squad.id() + " ")
                    .append(squad.displayName())
                    .append(Component.literal(" — " + squad.size()
                            + (squad.isOpen() ? " [open]" : " [closed]"))), false);
        }
        return 1;
    }
}
