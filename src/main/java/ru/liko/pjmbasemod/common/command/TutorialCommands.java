package ru.liko.pjmbasemod.common.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.network.packet.TutorialActionPacket;
import ru.liko.pjmbasemod.common.tutorial.TutorialManager;
import ru.liko.pjmbasemod.common.tutorial.TutorialSavedData;
import ru.liko.pjmbasemod.common.tutorial.TutorialStep;

/** Ветка {@code /pjm tutorial}: статус, перезапуск, пропуск шага, отметка «пройдено». */
public final class TutorialCommands {

    private TutorialCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("tutorial")
                .then(Commands.literal("status")
                        .executes(ctx -> status(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("target", EntityArgument.player())
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> status(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "target")))))
                .then(Commands.literal("restart")
                        .executes(ctx -> restart(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                        .then(Commands.argument("target", EntityArgument.player())
                                .requires(src -> src.hasPermission(2))
                                .executes(ctx -> restart(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "target")))))
                .then(Commands.literal("skip")
                        .executes(ctx -> skip(ctx.getSource(), ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("finish")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> finish(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "target")))));
    }

    private static int status(CommandSourceStack source, ServerPlayer target) {
        int index = TutorialSavedData.get(target.getServer()).stepIndex(target.getUUID());
        TutorialStep step = TutorialStep.byIndex(index);
        Component message = step == null
                ? Component.translatable("command.pjmbasemod.tutorial.status.done", target.getScoreboardName())
                : Component.translatable("command.pjmbasemod.tutorial.status.progress",
                        target.getScoreboardName(), index + 1, TutorialStep.DONE_INDEX,
                        Component.translatable(step.titleKey()));
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static int restart(CommandSourceStack source, ServerPlayer target) {
        TutorialManager.restart(target.getServer(), target.getUUID());
        source.sendSuccess(() -> Component.translatable("command.pjmbasemod.tutorial.restarted",
                target.getScoreboardName()), true);
        return 1;
    }

    private static int skip(CommandSourceStack source, ServerPlayer player) {
        // Обучение выключено — handleAction молча ничего не сделает, врать про успех нельзя.
        TutorialStep step = Config.isTutorialEnabled() ? TutorialManager.currentStep(player) : null;
        if (step == null) {
            source.sendFailure(Component.translatable("command.pjmbasemod.tutorial.nothing_to_skip"));
            return 0;
        }
        TutorialManager.handleAction(player, new TutorialActionPacket(step.ordinal(), true));
        source.sendSuccess(() -> Component.translatable("command.pjmbasemod.tutorial.skipped",
                Component.translatable(step.titleKey())), false);
        return 1;
    }

    private static int finish(CommandSourceStack source, ServerPlayer target) {
        TutorialManager.finish(target.getServer(), target.getUUID());
        source.sendSuccess(() -> Component.translatable("command.pjmbasemod.tutorial.finished",
                target.getScoreboardName()), true);
        return 1;
    }
}
