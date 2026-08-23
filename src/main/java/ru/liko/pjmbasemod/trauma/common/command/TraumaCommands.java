package ru.liko.pjmbasemod.trauma.common.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import ru.liko.pjmbasemod.trauma.Config;
import ru.liko.pjmbasemod.trauma.Trauma;
import ru.liko.pjmbasemod.common.knockdown.KnockdownManager;
import ru.liko.pjmragdoll.api.PjmRagdollApi;

@EventBusSubscriber(modid = Trauma.MODID)
public class TraumaCommands {

        public static boolean HITBOX_DEBUG_MODE = false;

        @SubscribeEvent
        public static void onRegisterCommands(RegisterCommandsEvent event) {
                CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

                // Use EntityArgument.players() so selectors like @a / @e[type=player] / @r work.
                // It still accepts single player names and UUIDs, so /trauma heal Steve keeps working.
                var healCmd = Commands.literal("heal")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> healPlayers(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"))))
                        .executes(ctx -> healPlayers(ctx.getSource(),
                                java.util.List.of(ctx.getSource().getPlayerOrException())));

                var damageCmd = Commands.literal("damage")
                        .then(Commands.argument("amount", FloatArgumentType.floatArg(1f, 5000f))
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(ctx -> damagePlayers(ctx.getSource(),
                                                EntityArgument.getPlayers(ctx, "targets"),
                                                FloatArgumentType.getFloat(ctx, "amount"))))
                                .executes(ctx -> damagePlayers(ctx.getSource(),
                                        java.util.List.of(ctx.getSource().getPlayerOrException()),
                                        FloatArgumentType.getFloat(ctx, "amount"))));

                var debugCmd = Commands.literal("debug")
                        .then(Commands.literal("hitboxes")
                                .executes(ctx -> toggleDebug(ctx.getSource())))
                        .then(Commands.literal("ragdoll")
                                .executes(ctx -> spawnDebugRagdoll(ctx.getSource())))
                        .then(Commands.literal("knockdown")
                                .then(Commands.argument("targets", EntityArgument.players())
                                        .executes(ctx -> debugKnockDown(ctx.getSource(),
                                                EntityArgument.getPlayers(ctx, "targets"))))
                                .executes(ctx -> debugKnockDown(ctx.getSource(),
                                        java.util.List.of(ctx.getSource().getPlayerOrException()))));

                var hudInfo = Commands.literal("hud-info")
                        .executes(ctx -> printHudInfo(ctx.getSource()));

                var hudSet = Commands.literal("hud-set")
                        .then(Commands.argument("preset", StringArgumentType.word())
                                .executes(ctx -> setHudPreset(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "preset"))));

                // Обычный surrender работает удержанием X; команда остаётся только OP-диагностикой.
                var giveUp = Commands.literal("giveup")
                        .executes(ctx -> giveUp(ctx.getSource()));

                dispatcher.register(
                        Commands.literal("trauma")
                                .then(healCmd.requires(source -> source.hasPermission(2)))
                                .then(damageCmd.requires(source -> source.hasPermission(2)))
                                .then(debugCmd.requires(source -> source.hasPermission(2)))
                                .then(hudInfo.requires(source -> source.hasPermission(2)))
                                .then(hudSet.requires(source -> source.hasPermission(2)))
                                .then(giveUp.requires(source -> source.hasPermission(2)))
                );
        }

        private static int giveUp(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
                ServerPlayer player = source.getPlayerOrException();
                if (!KnockdownManager.isDowned(player)) {
                        source.sendFailure(Component.translatable("message.pjmbasemod.knockdown.not_downed"));
                        return 0;
                }
                KnockdownManager.forceDeath(player, KnockdownManager.EndReason.GAVE_UP);
                source.sendSuccess(() -> Component.translatable("message.pjmbasemod.knockdown.gave_up"), false);
                return 1;
        }

        /** OP-only visual physics test; it must not alter the caller's state. */
        private static int spawnDebugRagdoll(CommandSourceStack source)
                        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
                ServerPlayer player = source.getPlayerOrException();
                PjmRagdollApi.spawnCorpse(player);
                source.sendSuccess(() -> Component.literal("§a[Trauma] Тестовый труп создан."), false);
                return 1;
        }

        private static int debugKnockDown(CommandSourceStack source,
                                          java.util.Collection<ServerPlayer> targets) {
                int started = 0;
                for (ServerPlayer target : targets) {
                        if (KnockdownManager.debugKnockDown(target)) started++;
                }
                if (started == 0) {
                        source.sendFailure(Component.literal(
                                "§c[Trauma] Не удалось запустить нокдаун: цель мертва, spectator или уже ранена."));
                        return 0;
                }
                int result = started;
                source.sendSuccess(() -> Component.literal(
                        "§a[Trauma] Нокдаун запущен для игроков: §f" + result), true);
                return result;
        }

        private static int printHudInfo(CommandSourceStack source) {
                Config.HudPresentation fromConfig = Config.HUD_PRESENTATION.get();
                Config.HudPresentation override = Config.getRuntimeHudOverride();
                Config.HudPresentation effective = Config.effectiveHudPresentation();
                Config.MedicalDifficulty diff = Config.MEDICAL_DIFFICULTY.get();
                Config.GuiPosition hudPos = Config.HUD_GUI_POSITION.get();

                source.sendSystemMessage(Component.literal("§6[Trauma HUD diagnostics]"));
                source.sendSystemMessage(Component.literal("§7  HUD_PRESENTATION (TOML): §f" + fromConfig));
                source.sendSystemMessage(Component.literal("§7  Runtime override:       §f"
                                + (override == null ? "<none>" : override.toString())));
                source.sendSystemMessage(Component.literal("§7  Effective:              §a" + effective));
                source.sendSystemMessage(Component.literal("§7  MEDICAL_DIFFICULTY:     §f" + diff));
                source.sendSystemMessage(Component.literal("§7  HUD_GUI_POSITION:       §f" + hudPos));
                source.sendSystemMessage(Component.literal(
                                "§8 Use §f/trauma hud-set <auto|minimal|full>§8 to override at runtime."));
                return 1;
        }

        private static int setHudPreset(CommandSourceStack source, String preset) {
                Config.HudPresentation chosen;
                try {
                        chosen = Config.HudPresentation.valueOf(preset.toUpperCase(java.util.Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                        source.sendFailure(Component.literal(
                                        "§cUnknown preset '" + preset + "'. Valid: auto | minimal | full"));
                        return 0;
                }
                Config.setRuntimeHudOverride(chosen);
                source.sendSuccess(() -> Component.literal(
                                "§aHUD preset set to §f" + chosen + "§a (runtime override, not saved to config)."), true);
                return 1;
        }

        private static int healPlayers(CommandSourceStack source, java.util.Collection<ServerPlayer> targets) {
                int count = 0;
                for (ServerPlayer target : targets) {
                        healSingle(target);
                        count++;
                }

                final int healed = count;
                if (healed == 1) {
                        ServerPlayer only = targets.iterator().next();
                        source.sendSuccess(
                                        () -> Component.translatable("commands.pjmbasemod.trauma.heal.success", only.getDisplayName()),
                                        true);
                } else {
                        source.sendSuccess(() -> Component.literal(
                                        "§a[Trauma] healed §f" + healed + "§a player(s)"), true);
                }
                return healed;
        }

        private static void healSingle(ServerPlayer target) {
                net.minecraft.world.entity.ai.attributes.AttributeInstance maxHealthAttr = target
                                .getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
                if (maxHealthAttr != null) {
                        maxHealthAttr.removeModifier(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                                        Trauma.MODID, "blood_loss_health_penalty"));
                }

                target.setHealth(target.getMaxHealth());
                target.getFoodData().setFoodLevel(20);
        }

        private static int damagePlayers(CommandSourceStack source, java.util.Collection<ServerPlayer> targets,
                        float amount) {
                int count = 0;
                float dmg = Math.min(amount, 500f);
                for (ServerPlayer target : targets) {
                        target.hurt(target.damageSources().magic(), dmg);
                        count++;
                }

                final int hit = count;
                if (hit == 1) {
                        ServerPlayer only = targets.iterator().next();
                        source.sendSuccess(
                                        () -> Component.translatable("commands.pjmbasemod.trauma.damage.success", dmg,
                                                        only.getDisplayName()),
                                        true);
                } else {
                        source.sendSuccess(() -> Component.literal(
                                        "§e[Trauma] applied §f" + dmg + "§e magic damage to §f" + hit + "§e player(s)"),
                                        true);
                }
                return hit;
        }

        private static int toggleDebug(CommandSourceStack source) {
                HITBOX_DEBUG_MODE = !HITBOX_DEBUG_MODE;
                source.sendSuccess(() -> Component.literal("Trauma Hitbox Debug Mode: " + HITBOX_DEBUG_MODE), true);
                return 1;
        }

}
