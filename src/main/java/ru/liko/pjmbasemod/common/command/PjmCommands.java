package ru.liko.pjmbasemod.common.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointManager;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointSavedData;
import ru.liko.pjmbasemod.common.chat.ChatMode;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.faction.FactionCommanderSavedData;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.faction.FactionMenuService;
import ru.liko.pjmbasemod.common.faction.FactionOrderManager;
import ru.liko.pjmbasemod.common.faction.FactionPermissions;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.report.ReportManager;
import ru.liko.pjmbasemod.common.garage.GarageManager;
import ru.liko.pjmbasemod.common.garage.GarageTerminalSavedData;
import ru.liko.pjmbasemod.common.garage.VehicleDefinition;
import ru.liko.pjmbasemod.common.garage.VehicleRegistry;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.handler.ServerPacketHandlers;
import ru.liko.pjmbasemod.common.network.packet.ChangeChatModePacket;
import ru.liko.pjmbasemod.common.rank.RankRegistry;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.rank.RankSnapshot;
import ru.liko.pjmbasemod.common.basezone.BaseZone;
import ru.liko.pjmbasemod.common.basezone.BaseZoneSavedData;
import net.minecraft.core.BlockPos;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RolePermissions;
import ru.liko.pjmbasemod.common.role.RoleSavedData;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.rally.RallySavedData;
import ru.liko.pjmbasemod.common.visual.WarVisualManager;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class PjmCommands {

    private PjmCommands() {}

    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("pjm")
                // --- игроковые подсистемы ---
                .then(chatCommand())
                .then(factionCommand())
                .then(roleCommand())
                .then(rankCommand())
                .then(garageCommand())
                .then(kitCommand())
                .then(rallyCommand())
                .then(SquadCommands.build())
                .then(CommanderCommands.build())
                // --- админ / управление миром ---
                .then(teleportDimensionCommand())
                .then(baseZoneCommand())
                .then(vanishCommand())
                .then(invseeCommand())
                .then(skinCommand())
                .then(capturePointCommand())
                .then(matchCommand())
                .then(shaderCommand())
                .then(mapRestoreCommand())
                .then(inventoryCommand())
                .then(entityCommand())
                .then(ModerationCommands.build())
                .then(PlayerAllowlistCommands.build())
                .then(reportsCommand())
                .then(WipeCommands.build())
                .then(configCommand())
                .then(debugCommand()));

        // Короткий алиас /vanish — команда используется часто, отдельное дерево дешевле, чем /pjm vanish.
        d.register(vanishCommand());
    }

    // ---------------------------------------------------------------- rally (админ: обслуживание КД постановки)

    /**
     * {@code /pjm rally resetcooldown <игроки>} — снимает все КД постановки ралли.
     * Команда намеренно доступна только операторам: иначе игрок может обойти КД после
     * разрушения или пропущенного окна перестановки.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> rallyCommand() {
        return Commands.literal("rally")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("resetcooldown")
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(ctx -> resetRallyCooldowns(ctx.getSource(),
                                        EntityArgument.getPlayers(ctx, "players")))));
    }

    // ---------------------------------------------------------------- военная цветокоррекция (глобально, только OP)

    private static LiteralArgumentBuilder<CommandSourceStack> shaderCommand() {
        return Commands.literal("shader")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("on")
                        .executes(ctx -> setWarShader(ctx.getSource(), true)))
                .then(Commands.literal("off")
                        .executes(ctx -> setWarShader(ctx.getSource(), false)))
                .then(Commands.literal("status")
                        .executes(ctx -> warShaderStatus(ctx.getSource())));
    }

    private static int setWarShader(CommandSourceStack source, boolean enabled) {
        boolean changed = WarVisualManager.setEnabled(source.getServer(), enabled);
        String stateKey = enabled
                ? "command.pjmbasemod.shader.state.enabled"
                : "command.pjmbasemod.shader.state.disabled";
        source.sendSuccess(() -> Component.translatable(
                changed ? "command.pjmbasemod.shader.changed" : "command.pjmbasemod.shader.unchanged",
                Component.translatable(stateKey)), changed);
        return 1;
    }

    private static int warShaderStatus(CommandSourceStack source) {
        boolean enabled = WarVisualManager.enabled(source.getServer());
        String stateKey = enabled
                ? "command.pjmbasemod.shader.state.enabled"
                : "command.pjmbasemod.shader.state.disabled";
        source.sendSuccess(() -> Component.translatable(
                "command.pjmbasemod.shader.status", Component.translatable(stateKey)), false);
        return 1;
    }

    private static int resetRallyCooldowns(CommandSourceStack source, Collection<ServerPlayer> players) {
        RallySavedData data = RallySavedData.get(source.getServer());
        int reset = 0;
        for (ServerPlayer player : players) {
            if (data.clearPlacementCooldown(player.getUUID())) reset++;
            player.sendSystemMessage(Component.literal("Ваш КД на установку ралли сброшен оператором.")
                    .withStyle(ChatFormatting.GREEN));
        }
        int count = players.size();
        int cleared = reset;
        source.sendSuccess(() -> Component.literal("КД ралли сброшен игрокам: " + count
                + " (активных КД снято: " + cleared + ")."), true);
        return count;
    }

    // ---------------------------------------------------------------- tpdim (админ: телепорт между измерениями)

    private static LiteralArgumentBuilder<CommandSourceStack> teleportDimensionCommand() {
        return Commands.literal("tpdim")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("dimension", DimensionArgument.dimension())
                        .executes(ctx -> teleportAcrossDimensions(
                                ctx.getSource(), List.of(ctx.getSource().getPlayerOrException()),
                                DimensionArgument.getDimension(ctx, "dimension"), null))
                        .then(Commands.argument("position", Vec3Argument.vec3())
                                .executes(ctx -> teleportAcrossDimensions(
                                        ctx.getSource(), List.of(ctx.getSource().getPlayerOrException()),
                                        DimensionArgument.getDimension(ctx, "dimension"),
                                        Vec3Argument.getVec3(ctx, "position")))))
                .then(Commands.literal("player")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.argument("dimension", DimensionArgument.dimension())
                                        .executes(ctx -> teleportAcrossDimensions(
                                                ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                                DimensionArgument.getDimension(ctx, "dimension"), null))
                                        .then(Commands.argument("position", Vec3Argument.vec3())
                                                .executes(ctx -> teleportAcrossDimensions(
                                                        ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                                        DimensionArgument.getDimension(ctx, "dimension"),
                                                        Vec3Argument.getVec3(ctx, "position")))))));
    }

    private static int teleportAcrossDimensions(CommandSourceStack source, Collection<ServerPlayer> targets,
                                                 ServerLevel destinationLevel, @Nullable Vec3 destination) {
        for (ServerPlayer target : targets) {
            Vec3 position = destination == null ? target.position() : destination;
            target.teleportTo(destinationLevel, position.x, position.y, position.z,
                    target.getYRot(), target.getXRot());
        }
        int count = targets.size();
        String dimension = destinationLevel.dimension().location().toString();
        source.sendSuccess(() -> Component.literal("Телепортировано игроков: " + count
                + "; измерение: " + dimension + "."), true);
        return count;
    }

    // ---------------------------------------------------------------- skin (админ: назначить скин)

    /**
     * {@code /pjm skin set <цель> <скин>} — принудительно назначить скин (любой из известных, минуя
     * пул команды); {@code /pjm skin clear <цель>} — снять назначение (вернётся выбор/дефолт команды).
     */
    private static LiteralArgumentBuilder<CommandSourceStack> skinCommand() {
        return Commands.literal("skin")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("set")
                        .then(Commands.argument("target", EntityArgument.players())
                                .then(Commands.argument("skin", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                ru.liko.pjmbasemod.common.customization.SkinRegistry.KNOWN_SKINS, builder))
                                        .executes(ctx -> assignSkin(ctx.getSource(),
                                                EntityArgument.getPlayers(ctx, "target"),
                                                StringArgumentType.getString(ctx, "skin"))))))
                .then(Commands.literal("clear")
                        .then(Commands.argument("target", EntityArgument.players())
                                .executes(ctx -> clearSkin(ctx.getSource(),
                                        EntityArgument.getPlayers(ctx, "target")))));
    }

    private static int assignSkin(CommandSourceStack source, Collection<ServerPlayer> targets, String skinId) {
        int count = 0;
        for (ServerPlayer target : targets) {
            if (ru.liko.pjmbasemod.common.customization.SkinService.adminAssign(target, skinId)) count++;
        }
        if (count == 0) {
            source.sendFailure(Component.literal("Неизвестный скин '" + skinId + "'. Доступные: "
                    + String.join(", ", ru.liko.pjmbasemod.common.customization.SkinRegistry.KNOWN_SKINS)));
            return 0;
        }
        int applied = count;
        source.sendSuccess(() -> Component.literal("Скин '" + skinId + "' назначен: " + applied + " игрок(ов)"), true);
        return applied;
    }

    private static int clearSkin(CommandSourceStack source, Collection<ServerPlayer> targets) {
        for (ServerPlayer target : targets) {
            ru.liko.pjmbasemod.common.customization.SkinService.adminClear(target);
        }
        source.sendSuccess(() -> Component.literal("Назначение скина снято: " + targets.size() + " игрок(ов)"), true);
        return targets.size();
    }

    // ---------------------------------------------------------------- reports (админский GUI жалоб)

    /** {@code /pjm reports} — открыть админский GUI обращений игроков. */
    private static LiteralArgumentBuilder<CommandSourceStack> reportsCommand() {
        return Commands.literal("reports")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player != null) ReportManager.openAdmin(player);
                    return 1;
                });
    }

    // ---------------------------------------------------------------- entity (удаление сущностей мода)

    /** Радиус рейкаста для «/pjm entity remove». */
    private static final double ENTITY_REMOVE_REACH = 6.0D;

    /**
     * Сущности мода (терминал гаража) иммунны к ванильному /kill.
     * Снести их можно только этой командой — рейкастом по сущности, на которую смотрит игрок.
     */
    private static LiteralArgumentBuilder<CommandSourceStack> entityCommand() {
        return Commands.literal("entity")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("remove")
                        .executes(ctx -> removeLookedAtEntity(ctx.getSource(), requirePlayer(ctx.getSource()))));
    }

    private static int removeLookedAtEntity(CommandSourceStack source, @Nullable ServerPlayer player) {
        if (player == null) return 0;
        Vec3 eye = player.getEyePosition();
        Vec3 view = player.getViewVector(1.0F);
        Vec3 end = eye.add(view.scale(ENTITY_REMOVE_REACH));
        AABB searchBox = player.getBoundingBox().expandTowards(view.scale(ENTITY_REMOVE_REACH)).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(
                player, eye, end, searchBox,
                e -> e instanceof NotebookEntity,
                ENTITY_REMOVE_REACH * ENTITY_REMOVE_REACH);
        if (hit == null) {
            source.sendFailure(Component.literal("Наведись на терминал гаража (не дальше "
                    + (int) ENTITY_REMOVE_REACH + " блоков)"));
            return 0;
        }
        Entity target = hit.getEntity();
        // Чистим осиротевшие настройки терминала, привязанные к UUID сущности.
        GarageTerminalSavedData.get(source.getServer()).forget(target.getUUID());
        target.discard();
        source.sendSuccess(() -> Component.literal("Удалён терминал гаража"), true);
        return 1;
    }

    // ---------------------------------------------------------------- debug (принудительное открытие меню)

    private static LiteralArgumentBuilder<CommandSourceStack> debugCommand() {
        return Commands.literal("debug")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("open")
                        .then(Commands.literal("faction_selection")
                                .executes(ctx -> debugOpenSelection(ctx.getSource(), requirePlayer(ctx.getSource())))
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> debugOpenSelection(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "target")))))
                        .then(Commands.literal("kit")
                                .executes(ctx -> debugOpenKit(ctx.getSource(), requirePlayer(ctx.getSource())))
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> debugOpenKit(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "target")))))
                        .then(Commands.literal("garage")
                                .executes(ctx -> debugOpenGarage(ctx.getSource(), requirePlayer(ctx.getSource()), null))
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> debugOpenGarage(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "target"), null)))
                                .then(Commands.literal("ground")
                                        .executes(ctx -> debugOpenGarage(ctx.getSource(), requirePlayer(ctx.getSource()), "ground"))
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(ctx -> debugOpenGarage(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "target"), "ground"))))
                                .then(Commands.literal("aviation")
                                        .executes(ctx -> debugOpenGarage(ctx.getSource(), requirePlayer(ctx.getSource()), "aviation"))
                                        .then(Commands.argument("target", EntityArgument.player())
                                                .executes(ctx -> debugOpenGarage(ctx.getSource(),
                                                        EntityArgument.getPlayer(ctx, "target"), "aviation")))))
                        .then(Commands.literal("match_results")
                                .executes(ctx -> debugOpenMatchResults(ctx.getSource(), requirePlayer(ctx.getSource())))
                                .then(Commands.argument("target", EntityArgument.player())
                                        .executes(ctx -> debugOpenMatchResults(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "target"))))));
    }

    /**
     * Предпросмотр экрана итогов раунда. Фаза матча не трогается — экран открывается
     * присланным пакетом, как в настоящем финале, и сам закроется через `match.resultsSeconds`.
     */
    private static int debugOpenMatchResults(CommandSourceStack source, @Nullable ServerPlayer target) {
        if (target == null) return 0;
        ru.liko.pjmbasemod.common.network.PjmNetworking.sendToPlayer(target,
                ru.liko.pjmbasemod.common.match.MatchManager.previewResults(target));
        source.sendSuccess(() -> Component.literal(
                "Открыт предпросмотр итогов раунда у игрока " + target.getName().getString()), false);
        return 1;
    }

    private static int debugOpenSelection(CommandSourceStack source, @Nullable ServerPlayer target) {
        if (target == null) return 0;
        FactionMenuService.debugOpenSelection(target);
        source.sendSuccess(() -> Component.literal(
                "Открыт экран выбора фракции у игрока " + target.getName().getString()), false);
        return 1;
    }

    private static int debugOpenKit(CommandSourceStack source, @Nullable ServerPlayer target) {
        if (target == null) return 0;
        Component denial = ru.liko.pjmbasemod.common.kit.KitManager.debugOpenMenu(target);
        if (denial != null) {
            source.sendFailure(denial);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "Открыт экран снаряжения у игрока " + target.getName().getString()), false);
        return 1;
    }

    private static int debugOpenGarage(CommandSourceStack source, @Nullable ServerPlayer target, @Nullable String type) {
        if (target == null) return 0;
        if (type == null) {
            GarageManager.openGarageAtPlayer(target);
        } else {
            GarageManager.openGarageAtPlayer(target,
                    ru.liko.pjmbasemod.common.garage.GarageType.fromString(type));
        }
        String typeSuffix = type == null ? "" : " (" + type + ")";
        source.sendSuccess(() -> Component.literal(
                "Открыт гараж" + typeSuffix + " у игрока " + target.getName().getString()), false);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> inventoryCommand() {
        return Commands.literal("inventory")
                .then(Commands.literal("info")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> inventoryLimitInfo(ctx.getSource())));
    }

    // ---------------------------------------------------------------- config (централизованная перезагрузка)

    /** Секции, которые умеет перезагружать {@code /pjm config reload <section>}. */
    private static final String[] CONFIG_SECTIONS = {"all", "general", "vehicles", "kits", "ranks", "roles", "inventory", "skins", "missiles"};

    private static LiteralArgumentBuilder<CommandSourceStack> configCommand() {
        return Commands.literal("config")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("reload")
                        .executes(ctx -> reloadConfig(ctx.getSource(), "all"))
                        .then(Commands.argument("section", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestConfigSections(builder))
                                .executes(ctx -> reloadConfig(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "section")))));
    }

    /**
     * Централизованная перезагрузка JSON-реестров мода. {@code section} = all или конкретная
     * подсистема (vehicles/kits/ranks/roles/inventory). Зеркалит логику {@code onServerStarted}.
     */
    private static int reloadConfig(CommandSourceStack source, String section) {
        boolean all = section.equalsIgnoreCase("all");
        var server = source.getServer();
        StringBuilder report = new StringBuilder();
        int sections = 0;

        if (all || section.equalsIgnoreCase("general")) {
            boolean ok = Config.reload();
            ru.liko.pjmbasemod.common.network.handler.ServerPacketHandlers.sendHudConfigAll(server);
            ru.liko.pjmbasemod.common.construction.ConstructionZoneService.broadcast(server);
            report.append("общий конфиг ").append(ok ? "ок" : "ошибка (дефолты)").append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("vehicles")) {
            ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.reload(server);
            int count = VehicleRegistry.get().reload();
            report.append("техника ").append(count).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("kits")) {
            int count = ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
            report.append("киты: настроенных классов ").append(count).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("ranks")) {
            RankRegistry.get().reload();
            RankService.syncAll(server);
            report.append("ранги ").append(RankRegistry.get().config().ranks().size()).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("roles")) {
            int count = ru.liko.pjmbasemod.common.role.RoleLimitRegistry.get().reload();
            RoleService.syncAll(server);
            report.append("лимиты ролей ").append(count).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("inventory")) {
            ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry.get().reload();
            ru.liko.pjmbasemod.common.inventory.InventoryLimitService.syncAll(server);
            int locked = ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry.get().config().lockedSlots().size();
            report.append("инвентарь: заблок. слотов ").append(locked).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("skins")) {
            ru.liko.pjmbasemod.common.customization.SkinRegistry.get().reload();
            ru.liko.pjmbasemod.common.customization.SkinService.syncAll(server);
            int teams = ru.liko.pjmbasemod.common.customization.SkinRegistry.get().teamCount();
            report.append("скины: пулов ").append(teams).append("; ");
            sections++;
        }
        if (all || section.equalsIgnoreCase("missiles")) {
            int count = ru.liko.pjmbasemod.common.missile.MissileRegistry.get().reload();
            report.append("ракеты: профилей ").append(count).append("; ");
            sections++;
        }

        if (sections == 0) {
            source.sendFailure(Component.literal("Неизвестная секция '" + section
                    + "'. Используй all, general, vehicles, kits, ranks, roles, inventory, skins или missiles."));
            return 0;
        }

        String summary = report.toString().trim();
        source.sendSuccess(() -> Component.literal("Конфиги перезагружены [" + section + "]: " + summary), true);
        return sections;
    }

    private static CompletableFuture<Suggestions> suggestConfigSections(
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (String s : CONFIG_SECTIONS) {
            builder.suggest(s);
        }
        return builder.buildFuture();
    }

    // ---------------------------------------------------------------- invsee (просмотр инвентаря)

    /** {@code /pjm invsee <цель>} — открыть админу живой инвентарь игрока ванильным меню сундука. */
    private static LiteralArgumentBuilder<CommandSourceStack> invseeCommand() {
        return Commands.literal("invsee")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("target", EntityArgument.player())
                        .executes(ctx -> openInvsee(ctx.getSource(), EntityArgument.getPlayer(ctx, "target"))));
    }

    private static int openInvsee(CommandSourceStack source, ServerPlayer target)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer admin = source.getPlayerOrException();
        Component title = Component.literal(target.getGameProfile().getName() + " — инвентарь");
        admin.openMenu(new SimpleMenuProvider(
                (id, playerInv, p) -> new ChestMenu(MenuType.GENERIC_9x6, id, playerInv,
                        new ru.liko.pjmbasemod.common.moderation.InventoryPeekContainer(target), 6),
                title));
        return 1;
    }

    // ---------------------------------------------------------------- vanish (невидимость админа)

    /** {@code /pjm vanish [цель]} — переключить ваниш: игрок пропадает из TAB и из мира для остальных. */
    private static LiteralArgumentBuilder<CommandSourceStack> vanishCommand() {
        return Commands.literal("vanish")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> toggleVanish(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                .then(Commands.argument("target", EntityArgument.player())
                        .executes(ctx -> toggleVanish(ctx.getSource(), EntityArgument.getPlayer(ctx, "target"))));
    }

    private static int toggleVanish(CommandSourceStack source, ServerPlayer target) {
        boolean vanished = ru.liko.pjmbasemod.common.vanish.VanishService.toggle(target);
        Component state = Component.literal(vanished ? "включён" : "выключен")
                .withStyle(vanished ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        target.sendSystemMessage(Component.literal("Ваниш ").append(state).append(Component.literal(".")));
        if (source.getEntity() != target) {
            source.sendSuccess(() -> Component.literal("Ваниш для " + target.getGameProfile().getName() + " ")
                    .append(state).append(Component.literal(".")), true);
        }
        return 1;
    }

    private static int inventoryLimitInfo(CommandSourceStack source) {
        var cfg = ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry.get().config();
        String slots = cfg.lockedSlots().isEmpty()
                ? "-"
                : cfg.lockedSlots().stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", "));
        source.sendSuccess(() -> Component.translatable("pjmbasemod.command.inventory.info",
                cfg.enabled() ? "on" : "off", cfg.lockedSlots().size(), slots), false);
        return cfg.lockedSlots().size();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> garageCommand() {
        return Commands.literal("garage")
                .then(Commands.literal("open")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> openGarage(ctx.getSource()))
                        .then(Commands.argument("type", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestGarageTypes(builder))
                                .executes(ctx -> openGarage(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "type")))))
                .then(Commands.literal("info")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> garagePointInfo(ctx.getSource())))
                .then(Commands.literal("set")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("storage")
                                .executes(ctx -> setGarageStorage(ctx.getSource())))
                        .then(Commands.literal("radius")
                                .then(Commands.argument("blocks", IntegerArgumentType.integer(1, 128))
                                        .executes(ctx -> setGarageRadius(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "blocks"))))))
                .then(Commands.literal("spawn")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("add")
                                .executes(ctx -> addSpawnPoint(ctx.getSource()))
                                .then(Commands.argument("direction", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestGarageDirections(builder))
                                        .executes(ctx -> addSpawnPoint(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "direction")))))
                        .then(Commands.literal("list")
                                .executes(ctx -> listSpawnPoints(ctx.getSource())))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("index", IntegerArgumentType.integer(1))
                                        .executes(ctx -> removeSpawnPoint(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "index")))))
                        .then(Commands.literal("clear")
                                .executes(ctx -> clearSpawnPoints(ctx.getSource()))))
                .then(Commands.literal("list")
                        .executes(ctx -> listVehicles(ctx.getSource())))
                .then(Commands.literal("add")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("entityType", StringArgumentType.word())
                                        .executes(ctx -> addVehicle(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "entityType"),
                                                null))
                                        .then(Commands.argument("displayName", StringArgumentType.greedyString())
                                                .executes(ctx -> addVehicle(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "id"),
                                                        StringArgumentType.getString(ctx, "entityType"),
                                                        StringArgumentType.getString(ctx, "displayName")))))))
                .then(Commands.literal("give")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("defId", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestVehicleIds(builder))
                                        .executes(ctx -> giveVehicle(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                StringArgumentType.getString(ctx, "defId"))))))
                .then(Commands.literal("create")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> createNamedGarage(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id"), null))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestTeams(builder))
                                        .executes(ctx -> createNamedGarage(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "team"))))))
                .then(Commands.literal("delete")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestNamedGarages(ctx.getSource(), builder))
                                .executes(ctx -> deleteNamedGarage(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("garages")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> listNamedGarages(ctx.getSource())))
                .then(Commands.literal("team")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestNamedGarages(ctx.getSource(), builder))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestTeams(builder))
                                        .executes(ctx -> setNamedGarageTeam(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "team"))))))
                .then(Commands.literal("bind")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestNamedGarages(ctx.getSource(), builder))
                                .executes(ctx -> {
                                    ServerPlayer player = requirePlayer(ctx.getSource());
                                    return player != null && GarageManager.bindTerminal(player,
                                            StringArgumentType.getString(ctx, "id")) ? 1 : 0;
                                })))
                .then(Commands.literal("unbind")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> {
                            ServerPlayer player = requirePlayer(ctx.getSource());
                            return player != null && GarageManager.unbindTerminal(player) ? 1 : 0;
                        }))
                .then(Commands.literal("pending")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("list")
                                .executes(ctx -> listPendingCrafts(ctx.getSource())))
                        .then(Commands.literal("clear")
                                .executes(ctx -> clearPendingCrafts(ctx.getSource(), null))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestTeams(builder))
                                        .executes(ctx -> clearPendingCrafts(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "team"))))));
    }

    /** Создаёт именованный гараж; team == null — доступен всем фракциям. */
    private static int createNamedGarage(CommandSourceStack source, String id, @Nullable String team) {
        String garageId = id.trim().toLowerCase(java.util.Locale.ROOT);
        if (!garageId.matches("[a-z0-9_-]{1,32}")) {
            source.sendFailure(Component.literal("Некорректный id гаража (латиница, цифры, _ и -, до 32 символов)."));
            return 0;
        }
        if (team != null && !Teams.exists(Teams.normalize(team))) {
            source.sendFailure(Component.literal("Неизвестная фракция: " + team));
            return 0;
        }
        String normalizedTeam = team == null ? "" : Teams.normalize(team);
        if (!ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer())
                .createNamed(garageId, normalizedTeam)) {
            source.sendFailure(Component.literal("Гараж '" + garageId + "' уже существует."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Гараж '" + garageId + "' создан"
                + (normalizedTeam.isEmpty() ? " (доступен всем)." : " для фракции " + normalizedTeam + ".")
                + " Привяжи терминалы: /pjm garage bind " + garageId), true);
        return 1;
    }

    private static int deleteNamedGarage(CommandSourceStack source, String id) {
        if (!ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer()).deleteNamed(id)) {
            source.sendFailure(Component.literal("Гараж '" + id + "' не найден."));
            return 0;
        }
        // Привязку снимаем явно: иначе терминал остаётся с призрачным garageId в /pjm garage info.
        int unbound = GarageTerminalSavedData.get(source.getServer()).unbindGarage(id);
        source.sendSuccess(() -> Component.literal("Гараж '" + id
                + "' удалён вместе с техникой и очередью. Терминалов отвязано: " + unbound
                + " (вернулись к пулу команды)."), true);
        return 1;
    }

    private static int listNamedGarages(CommandSourceStack source) {
        var named = ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer()).namedAll();
        if (named.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "Именованных гаражей нет. Создай: /pjm garage create <id> [фракция]"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Именованные гаражи (" + named.size() + "):"), false);
        for (var entry : named.entrySet()) {
            String line = " " + entry.getKey() + " — "
                    + (entry.getValue().isEmpty() ? "доступен всем" : "фракция " + entry.getValue());
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return named.size();
    }

    /** Меняет фракцию-владельца гаража; "none"/"all" — открыть всем. */
    private static int setNamedGarageTeam(CommandSourceStack source, String id, String team) {
        var data = ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer());
        String normalized = team.equalsIgnoreCase("none") || team.equalsIgnoreCase("all")
                ? "" : Teams.normalize(team);
        if (!normalized.isEmpty() && !Teams.exists(normalized)) {
            source.sendFailure(Component.literal("Неизвестная фракция: " + team));
            return 0;
        }
        if (!data.setNamedTeam(id, normalized)) {
            source.sendFailure(Component.literal("Гараж '" + id + "' не найден."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Гараж '" + id + "' теперь "
                + (normalized.isEmpty() ? "доступен всем." : "принадлежит фракции " + normalized + ".")), true);
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestNamedGarages(
            CommandSourceStack source, com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (String id : ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer())
                .namedAll().keySet()) {
            builder.suggest(id);
        }
        return builder.buildFuture();
    }

    /** Все незавершённые сборки по всем гаражам: техника, кто запустил, сколько осталось. */
    private static int listPendingCrafts(CommandSourceStack source) {
        var server = source.getServer();
        var data = ru.liko.pjmbasemod.common.garage.GarageSavedData.get(server);
        long now = server.overworld().getGameTime();
        int total = 0;
        for (var entry : data.pendingAll().entrySet()) {
            for (var craft : entry.getValue()) {
                VehicleDefinition def = VehicleRegistry.get().get(craft.defId());
                String vehicle = craft.isRepair() ? craft.storedName()
                        : def == null ? craft.defId() : def.displayName();
                String requester = server.getProfileCache() == null ? "?"
                        : server.getProfileCache().get(craft.requester())
                                .map(p -> p.getName()).orElse(craft.requester().toString());
                long remainingSec = Math.max(0L, craft.finishTick() - now + 19L) / 20L;
                String line = " " + entry.getKey() + ": " + (craft.isRepair() ? "[ремонт] " : "[сборка] ") + vehicle
                        + " (запустил " + requester + ", осталось " + remainingSec + " с)";
                source.sendSuccess(() -> Component.literal(line), false);
                total++;
            }
        }
        if (total == 0) {
            source.sendSuccess(() -> Component.literal("Очередь сборки пуста."), false);
        }
        return total;
    }

    /** Аварийная очистка очереди сборки: всей или одной фракции. Ресурсы не возвращаются. */
    private static int clearPendingCrafts(CommandSourceStack source, @Nullable String team) {
        String key = team == null ? null : ru.liko.pjmbasemod.common.garage.GarageSavedData.teamKey(team);
        int removed = ru.liko.pjmbasemod.common.garage.GarageSavedData.get(source.getServer()).clearPending(key);
        source.sendSuccess(() -> Component.literal(removed == 0
                ? "Очередь сборки и так пуста."
                : "Удалено сборок: " + removed + ". Списанные ресурсы не возвращаются."), true);
        return removed;
    }

    private static int openGarage(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        if (player == null) return 0;
        GarageManager.openGarageAtPlayer(player);
        return 1;
    }

    private static int openGarage(CommandSourceStack source, String type) {
        ServerPlayer player = requirePlayer(source);
        if (player == null) return 0;
        GarageManager.openGarageAtPlayer(player,
                ru.liko.pjmbasemod.common.garage.GarageType.fromString(type));
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestGarageTypes(
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (ru.liko.pjmbasemod.common.garage.GarageType type
                : ru.liko.pjmbasemod.common.garage.GarageType.values()) {
            builder.suggest(type.id());
        }
        return builder.buildFuture();
    }

    private static int setGarageStorage(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.setStoragePoint(player) ? 1 : 0;
    }

    private static int setGarageRadius(CommandSourceStack source, int radius) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.setStorageRadius(player, radius) ? 1 : 0;
    }

    private static int garagePointInfo(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.showPointInfo(player) ? 1 : 0;
    }

    private static int addSpawnPoint(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.addSpawnPoint(player) ? 1 : 0;
    }

    private static int addSpawnPoint(CommandSourceStack source, String direction) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.addSpawnPoint(player, direction) ? 1 : 0;
    }

    private static int listSpawnPoints(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.listSpawnPoints(player) ? 1 : 0;
    }

    private static int removeSpawnPoint(CommandSourceStack source, int index) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.removeSpawnPoint(player, index) ? 1 : 0;
    }

    private static int clearSpawnPoints(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player != null && GarageManager.clearSpawnPoints(player) ? 1 : 0;
    }

    private static int listVehicles(CommandSourceStack source) {
        var defs = VehicleRegistry.get().all();
        if (defs.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Каталог техники пуст"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Техника в каталоге:"), false);
        for (VehicleDefinition def : defs) {
            source.sendSuccess(() -> Component.literal(" - " + def.id() + " (" + def.displayName() + ") -> " + def.entityTypeString()), false);
        }
        return defs.size();
    }

    private static int addVehicle(CommandSourceStack source, String id, String entityType, String displayName) {
        String cleanId = VehicleRegistry.sanitizeId(id);
        VehicleDefinition def = new VehicleDefinition(cleanId,
                displayName == null || displayName.isBlank() ? cleanId : displayName,
                entityType, "minecraft:iron_block", "", 0, 0);
        if (def.entityTypeId() == null) {
            source.sendFailure(Component.literal("Некорректный entityType: " + entityType));
            return 0;
        }
        if (!VehicleRegistry.get().addDefinition(def)) {
            source.sendFailure(Component.literal("Не удалось добавить '" + cleanId + "' (возможно, id уже занят)"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Техника '" + cleanId + "' добавлена. Отредактируй стоимость в config/pjmbasemod/vehicles/" + cleanId + ".json"), true);
        return 1;
    }

    private static int giveVehicle(CommandSourceStack source, ServerPlayer target, String defId) {
        if (!GarageManager.giveDefault(target, defId)) {
            source.sendFailure(Component.literal("Не удалось выдать технику '" + defId + "' (нет в каталоге или тип не найден)"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Выдана техника '" + defId + "' игроку " + target.getName().getString()), true);
        return 1;
    }

    private static CompletableFuture<Suggestions> suggestVehicleIds(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (VehicleDefinition def : VehicleRegistry.get().all()) {
            builder.suggest(def.id());
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestGarageDirections(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        builder.suggest("north");
        builder.suggest("east");
        builder.suggest("south");
        builder.suggest("west");
        return builder.buildFuture();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> chatCommand() {
        return Commands.literal("chat")
                .then(Commands.argument("mode", StringArgumentType.word())
                        .executes(ctx -> {
                            if (!(ctx.getSource().getEntity() instanceof ServerPlayer sp)) return 0;
                            ChatMode m = ChatMode.byId(StringArgumentType.getString(ctx, "mode"));
                            ServerPacketHandlers.handleChangeChatMode(ChangeChatModePacket.setMode(m), sp);
                            ctx.getSource().sendSuccess(() -> Component.translatable(
                                    "gui.pjmbasemod.chat.mode_set", m.getDisplayName()), false);
                            return 1;
                        }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> factionCommand() {
        return Commands.literal("faction")
                .then(Commands.literal("invite")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        ctx.getSource().getOnlinePlayerNames(), builder))
                                .executes(ctx -> factionInvite(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"), null, true))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .requires(src -> src.hasPermission(2))
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> factionInvite(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "team"), true)))))
                .then(Commands.literal("uninvite")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> factionInvite(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"), null, false))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .requires(src -> src.hasPermission(2))
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> factionInvite(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "team"), false)))))
                .then(Commands.literal("invites")
                        .executes(ctx -> factionInvites(ctx.getSource(), null))
                        .then(Commands.argument("team", StringArgumentType.word())
                                .requires(src -> src.hasPermission(2))
                                .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                .executes(ctx -> factionInvites(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "team")))))
                .then(Commands.literal("kick")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        ctx.getSource().getOnlinePlayerNames(), builder))
                                .executes(ctx -> factionKick(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"), null))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .requires(src -> src.hasPermission(2))
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> factionKick(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "team"))))))
                .then(Commands.literal("order")
                        .then(Commands.literal("clear")
                                .executes(ctx -> factionOrderClear(ctx.getSource())))
                        // greedyString: свободный текст приказа может содержать пробелы и кириллицу.
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> factionOrderSet(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "text")))))
                .then(Commands.literal("commander")
                        .then(Commands.literal("set")
                                .requires(PjmCommands::canManageFactionCommanders)
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(ctx -> factionCommanderSet(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "team"),
                                                        EntityArgument.getPlayer(ctx, "player"))))))
                        .then(Commands.literal("clear")
                                .requires(PjmCommands::canManageFactionCommanders)
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> factionCommanderClear(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "team")))))
                        .then(Commands.literal("info")
                                .executes(ctx -> factionCommanderInfo(ctx.getSource(), null))
                                .then(Commands.argument("team", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> factionCommanderInfo(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "team")))))
                .then(Commands.literal("list")
                        .executes(ctx -> factionCommanderList(ctx.getSource()))));
    }

    /**
     * Резолв фракции для команд приглашений: явный аргумент (только OP) или фракция игрока,
     * если он ею командует (командир или админ).
     */
    @Nullable
    private static String resolveInviteTeam(CommandSourceStack source, ServerPlayer actor, @Nullable String teamArg) {
        if (teamArg != null) {
            String team = Teams.resolveAlias(teamArg);
            if (team == null || !Teams.isCombatTeam(team)) {
                source.sendFailure(Component.translatable("gui.pjmbasemod.faction.selection.invalid_team"));
                return null;
            }
            return team;
        }
        String team = FactionMenuService.managedTeam(actor);
        if (team == null) {
            source.sendFailure(Component.translatable("gui.pjmbasemod.faction.manage.no_access"));
            return null;
        }
        return team;
    }

    /**
     * Резолв фракции для кика: явный аргумент (только OP) или своя фракция, если игрок ею
     * командует (командир или админ).
     */
    @Nullable
    private static String resolveKickTeam(CommandSourceStack source, ServerPlayer actor, @Nullable String teamArg) {
        if (teamArg != null) {
            String team = Teams.resolveAlias(teamArg);
            if (team == null || !Teams.isCombatTeam(team)) {
                source.sendFailure(Component.translatable("gui.pjmbasemod.faction.selection.invalid_team"));
                return null;
            }
            return team;
        }
        String team = FactionMenuService.managedTeam(actor);
        if (team == null) {
            source.sendFailure(Component.translatable("gui.pjmbasemod.faction.manage.no_access"));
            return null;
        }
        return team;
    }

    private static int factionKick(CommandSourceStack source, String playerName, @Nullable String teamArg) {
        ServerPlayer actor = requirePlayer(source);
        if (actor == null) return 0;
        String team = resolveKickTeam(source, actor, teamArg);
        if (team == null) return 0;
        return FactionMenuService.kickByName(actor, team, playerName) ? 1 : 0;
    }

    /**
     * Свободнотекстовый приказ фракции из командной строки — второй вход рядом с боевым
     * приказом по ПКМ на карте. Права и TTL те же, что у карты: {@link FactionMenuService#managedTeam}
     * и {@code faction.orderDefaultTtlMinutes}. В отличие от {@link FactionOrderManager#setOrder},
     * слишком длинный текст не обрезается молча, а отклоняется явно.
     */
    private static int factionOrderSet(CommandSourceStack source, String text) {
        ServerPlayer actor = requirePlayer(source);
        if (actor == null) return 0;
        if (FactionMenuService.managedTeam(actor) == null) {
            source.sendFailure(Component.translatable("gui.pjmbasemod.faction.manage.no_access"));
            return 0;
        }
        int maxLen = Config.getFactionOrderMaxLength();
        if (text.length() > maxLen) {
            source.sendFailure(Component.translatable("gui.pjmbasemod.faction.order.too_long", maxLen));
            return 0;
        }
        FactionOrderManager.setOrder(actor, text, Config.getFactionOrderDefaultTtlMinutes());
        return 1;
    }

    /** Снятие действующего приказа фракции — права те же, что у выдачи. */
    private static int factionOrderClear(CommandSourceStack source) {
        ServerPlayer actor = requirePlayer(source);
        if (actor == null) return 0;
        if (FactionMenuService.managedTeam(actor) == null) {
            source.sendFailure(Component.translatable("gui.pjmbasemod.faction.manage.no_access"));
            return 0;
        }
        FactionOrderManager.clearOrder(actor);
        return 1;
    }

    private static int factionInvite(CommandSourceStack source, String playerName, @Nullable String teamArg, boolean invite) {
        ServerPlayer actor = requirePlayer(source);
        if (actor == null) return 0;
        String team = resolveInviteTeam(source, actor, teamArg);
        if (team == null) return 0;
        FactionMenuService.applyInvite(actor, team, playerName, invite);
        return 1;
    }

    private static int factionInvites(CommandSourceStack source, @Nullable String teamArg) {
        ServerPlayer actor = requirePlayer(source);
        if (actor == null) return 0;
        String team = resolveInviteTeam(source, actor, teamArg);
        if (team == null) return 0;
        var invites = ru.liko.pjmbasemod.common.faction.FactionInviteSavedData.get(source.getServer()).invites(team);
        if (invites.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("gui.pjmbasemod.faction.invite.list_empty"), false);
            return 1;
        }
        long now = System.currentTimeMillis();
        source.sendSuccess(() -> Component.translatable("gui.pjmbasemod.faction.invite.list_header",
                Teams.displayName(source.getServer(), team), invites.size()), false);
        for (var entry : invites.entrySet()) {
            long expiresAt = entry.getValue().expiresAt();
            String suffix = expiresAt == 0L
                    ? Component.translatable("gui.pjmbasemod.faction.invite.no_expiry").getString()
                    : Component.translatable("gui.pjmbasemod.faction.invite.expires_minutes",
                            Math.max(1, (expiresAt - now) / 60_000L)).getString();
            String from = entry.getValue().inviter().isBlank() ? "" : ", от " + entry.getValue().inviter();
            source.sendSuccess(() -> Component.literal(" - " + entry.getKey() + " (" + suffix + from + ")"), false);
        }
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> roleCommand() {
        return Commands.literal("role")
                .then(Commands.literal("info")
                        .executes(ctx -> roleInfo(ctx.getSource()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .requires(PjmCommands::canManageRoles)
                                .executes(ctx -> roleInfo(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("set")
                        .requires(PjmCommands::canManageRoles)
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("role", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestRoleIds(builder))
                                        .executes(ctx -> roleSet(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                StringArgumentType.getString(ctx, "role"))))))
                .then(Commands.literal("clear")
                        .requires(PjmCommands::canManageRoles)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> roleClear(ctx.getSource(),
                                        EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("list")
                        .requires(PjmCommands::canManageRoles)
                        .executes(ctx -> roleList(ctx.getSource(), null))
                        .then(Commands.argument("team", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                .executes(ctx -> roleList(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "team")))));
    }

    private static int roleInfo(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player == null ? 0 : roleInfo(source, player);
    }

    private static int roleInfo(CommandSourceStack source, ServerPlayer target) {
        CombatRole role = RoleService.currentRole(target);
        String team = Teams.resolvePlayerTeamId(target);
        String teamLabel = team == null ? "нет фракции" : Teams.displayName(source.getServer(), team);
        if (role == null) {
            source.sendSuccess(() -> Component.literal(target.getName().getString()
                    + ": роль не назначена | фракция: " + teamLabel), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(target.getName().getString()
                + ": " + role.displayName()
                + " [" + role.id() + "] | фракция: " + teamLabel), false);
        return 1;
    }

    private static int roleSet(CommandSourceStack source, ServerPlayer target, String roleArg) {
        CombatRole role = parseRole(source, roleArg);
        if (role == null) return 0;
        ServerPlayer actor = source.getEntity() instanceof ServerPlayer player ? player : null;
        RoleService.AssignmentResult result = RoleService.assignRole(actor, target, role, false);
        if (!result.success()) {
            source.sendFailure(result.message());
            return 0;
        }
        source.sendSuccess(result::message, true);
        return 1;
    }

    private static int roleClear(CommandSourceStack source, ServerPlayer target) {
        ServerPlayer actor = source.getEntity() instanceof ServerPlayer player ? player : null;
        RoleService.AssignmentResult result = RoleService.assignRole(actor, target, null, false);
        if (!result.success()) {
            source.sendFailure(result.message());
            return 0;
        }
        source.sendSuccess(result::message, true);
        return 1;
    }

    private static int roleList(CommandSourceStack source, @Nullable String teamArg) {
        String teamFilter = null;
        if (teamArg != null) {
            teamFilter = parseCombatTeam(source, teamArg);
            if (teamFilter == null) return 0;
        }

        RoleSavedData data = RoleSavedData.get(source.getServer());
        if (data.entries().isEmpty()) {
            source.sendSuccess(() -> Component.literal("Назначенных ролей нет."), false);
            return 0;
        }

        final String filter = teamFilter;
        source.sendSuccess(() -> Component.literal(filter == null
                ? "Назначенные роли:"
                : "Назначенные роли фракции " + Teams.displayName(source.getServer(), filter) + ":"), false);
        int count = 0;
        for (Map.Entry<UUID, RoleSavedData.RoleEntry> entry : data.entries().entrySet()) {
            RoleSavedData.RoleEntry roleEntry = entry.getValue();
            if (filter != null && !filter.equals(roleEntry.teamId())) continue;
            CombatRole role = CombatRole.byIdOrAlias(roleEntry.roleId());
            String roleName = role == null ? roleEntry.roleId() : role.displayName();
            String teamName = Teams.displayName(source.getServer(), roleEntry.teamId());
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(entry.getKey());
            String status = online == null ? "offline" : "online";
            source.sendSuccess(() -> Component.literal(" - " + roleEntry.lastKnownName()
                    + " (" + entry.getKey() + ", " + status + "): "
                    + roleName + " | " + teamName), false);
            count++;
        }
        if (count == 0) {
            source.sendSuccess(() -> Component.literal(" - нет назначений"), false);
        }
        return count;
    }

    private static int factionCommanderSet(CommandSourceStack source, String teamArg, ServerPlayer target) {
        String team = parseCombatTeam(source, teamArg);
        if (team == null) return 0;

        String targetTeam = Teams.resolvePlayerTeamId(target);
        if (!team.equals(targetTeam)) {
            source.sendFailure(Component.literal("Игрок " + target.getName().getString()
                    + " не состоит во фракции " + Teams.displayName(source.getServer(), team) + "."));
            return 0;
        }

        // Пост держится только на лидерстве в отряде: тик выборов снимет назначение через
        // секунду, поэтому отказываем сразу, а не оставляем админа гадать.
        if (ru.liko.pjmbasemod.Config.isSquadEnabled()
                && !ru.liko.pjmbasemod.common.squad.SquadManager.isSquadLeader(target)) {
            source.sendFailure(Component.literal(target.getName().getString()
                    + " не лидер отряда — пост командира на нём не удержится."));
            return 0;
        }

        FactionCommanderService.AssignmentResult result = FactionCommanderService.setCommander(source.getServer(), team, target);
        String teamName = Teams.displayName(source.getServer(), team);
        source.sendSuccess(() -> Component.literal(target.getName().getString()
                + " назначен КМД фракции " + teamName + "."), true);
        if (result.previous() != null && !result.previous().playerId().equals(target.getUUID())) {
            source.sendSuccess(() -> Component.literal("Предыдущий КМД снят: "
                    + result.previous().lastKnownName() + "."), false);
        }
        return 1;
    }

    private static int factionCommanderClear(CommandSourceStack source, String teamArg) {
        String team = parseCombatTeam(source, teamArg);
        if (team == null) return 0;

        FactionCommanderSavedData.CommanderEntry removed = FactionCommanderService.clearCommander(source.getServer(), team);
        String teamName = Teams.displayName(source.getServer(), team);
        if (removed == null) {
            source.sendFailure(Component.literal("КМД фракции " + teamName + " не назначен."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("КМД фракции " + teamName + " снят: "
                + removed.lastKnownName() + "."), true);
        return 1;
    }

    private static int factionCommanderInfo(CommandSourceStack source, @Nullable String teamArg) {
        FactionCommanderService.validateOnlineAssignments(source.getServer());
        String team;
        if (teamArg == null) {
            if (source.getEntity() instanceof ServerPlayer player) {
                team = Teams.resolvePlayerTeamId(player);
                if (team == null) {
                    source.sendFailure(Component.literal("Вы не состоите в настроенной фракции."));
                    return 0;
                }
            } else {
                return factionCommanderList(source);
            }
        } else {
            team = parseCombatTeam(source, teamArg);
            if (team == null) return 0;
        }

        FactionCommanderSavedData.CommanderEntry entry = FactionCommanderSavedData.get(source.getServer()).commander(team);
        String teamName = Teams.displayName(source.getServer(), team);
        if (entry == null) {
            source.sendSuccess(() -> Component.literal("КМД фракции " + teamName + ": не назначен."), false);
            return 0;
        }

        ServerPlayer online = source.getServer().getPlayerList().getPlayer(entry.playerId());
        String status = online == null ? "offline" : "online";
        source.sendSuccess(() -> Component.literal("КМД фракции " + teamName + ": "
                + entry.lastKnownName() + " (" + entry.playerId() + ", " + status + ")."), false);
        return 1;
    }

    private static int factionCommanderList(CommandSourceStack source) {
        FactionCommanderService.validateOnlineAssignments(source.getServer());
        FactionCommanderSavedData data = FactionCommanderSavedData.get(source.getServer());
        int assigned = 0;
        source.sendSuccess(() -> Component.literal("КМД фракций:"), false);
        for (var team : Teams.all()) {
            FactionCommanderSavedData.CommanderEntry entry = data.commander(team.id());
            String teamName = Teams.displayName(source.getServer(), team.id());
            if (entry == null) {
                source.sendSuccess(() -> Component.literal(" - " + teamName + " [" + team.id() + "]: не назначен"), false);
                continue;
            }
            assigned++;
            ServerPlayer online = source.getServer().getPlayerList().getPlayer(entry.playerId());
            String status = online == null ? "offline" : "online";
            source.sendSuccess(() -> Component.literal(" - " + teamName + " [" + team.id() + "]: "
                    + entry.lastKnownName() + " (" + status + ")"), false);
        }
        return assigned;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> rankCommand() {
        return Commands.literal("rank")
                .then(Commands.literal("info")
                        .executes(ctx -> rankInfo(ctx.getSource()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .requires(source -> source.hasPermission(2))
                                .executes(ctx -> rankInfo(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("addxp")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", IntegerArgumentType.integer())
                                        .executes(ctx -> rankAddXp(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))))
                .then(Commands.literal("setxp")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(ctx -> rankSetXp(ctx.getSource(),
                                                EntityArgument.getPlayer(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))))
                .then(Commands.literal("reset")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> rankReset(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))));
    }

    private static int rankInfo(CommandSourceStack source) {
        ServerPlayer player = requirePlayer(source);
        return player == null ? 0 : rankInfo(source, player);
    }

    private static int rankInfo(CommandSourceStack source, ServerPlayer target) {
        RankSnapshot snapshot = RankService.snapshot(target);
        String next = snapshot.nextMinXp() < 0
                ? "максимальное звание"
                : snapshot.nextDisplayName() + " через " + Math.max(0, snapshot.nextMinXp() - snapshot.xp()) + " XP";
        source.sendSuccess(() -> Component.literal(target.getName().getString()
                + ": " + snapshot.displayName()
                + " [" + snapshot.shortName() + "]"
                + " | XP " + snapshot.xp()
                + " | следующее: " + next), false);
        return 1;
    }

    private static int rankAddXp(CommandSourceStack source, ServerPlayer target, int amount) {
        // Прямой путь: выдача админом не должна превращаться в счёт раунда и ждать его конца.
        RankService.addXpDirect(target, amount, "admin");
        RankSnapshot snapshot = RankService.snapshot(target);
        source.sendSuccess(() -> Component.literal("XP игрока " + target.getName().getString()
                + ": " + snapshot.xp()
                + " (" + snapshot.displayName() + ")"), true);
        return 1;
    }

    private static int rankSetXp(CommandSourceStack source, ServerPlayer target, int amount) {
        RankService.setXp(target, amount, "admin");
        RankSnapshot snapshot = RankService.snapshot(target);
        source.sendSuccess(() -> Component.literal("XP игрока " + target.getName().getString()
                + " установлен: " + snapshot.xp()
                + " (" + snapshot.displayName() + ")"), true);
        return 1;
    }

    private static int rankReset(CommandSourceStack source, ServerPlayer target) {
        RankService.reset(target);
        source.sendSuccess(() -> Component.literal("XP рангов игрока " + target.getName().getString() + " сброшен"), true);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> baseZoneCommand() {
        return Commands.literal("basezone")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("create")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> createBaseZone(ctx.getSource(), StringArgumentType.getString(ctx, "name"), null))
                                .then(Commands.argument("displayName", StringArgumentType.greedyString())
                                        .executes(ctx -> createBaseZone(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name"),
                                                StringArgumentType.getString(ctx, "displayName"))))))
                .then(Commands.literal("delete")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> deleteBaseZone(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                .then(Commands.literal("list")
                        .executes(ctx -> listBaseZones(ctx.getSource())))
                .then(Commands.literal("info")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> baseZoneInfo(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
                .then(Commands.literal("displayname")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("displayName", StringArgumentType.greedyString())
                                        .executes(ctx -> setBaseZoneDisplayName(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name"),
                                                StringArgumentType.getString(ctx, "displayName"))))))
                .then(Commands.literal("owner")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .then(Commands.argument("owner", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestCombatTeams(builder))
                                        .executes(ctx -> setBaseZoneOwner(
                                                ctx.getSource(),
                                                StringArgumentType.getString(ctx, "name"),
                                                StringArgumentType.getString(ctx, "owner"))))))
                .then(Commands.literal("pos1")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> setBaseZonePos(ctx.getSource(), StringArgumentType.getString(ctx, "name"), true))))
                .then(Commands.literal("pos2")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(ctx -> setBaseZonePos(ctx.getSource(), StringArgumentType.getString(ctx, "name"), false))));
    }


    private static int createBaseZone(CommandSourceStack source, String name, @Nullable String displayName) {
        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        boolean existed = data.zone(name) != null;
        BaseZone zone = data.getOrCreateZone(name);
        if (displayName != null && !displayName.isBlank()) {
            zone.setDisplayName(displayName);
            data.setDirty();
        }
        source.sendSuccess(() -> Component.literal(existed
                ? "Зона базы '" + name + "' уже существует"
                : "Зона базы '" + name + "' создана. Задай границы pos1/pos2 и владельца: /pjm basezone owner " + name + " <team>"), true);
        return existed ? 0 : 1;
    }

    private static int deleteBaseZone(CommandSourceStack source, String name) {
        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        if (!data.deleteZone(name)) {
            source.sendFailure(Component.literal("Зона базы '" + name + "' не найдена"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Зона базы '" + name + "' удалена"), true);
        return 1;
    }

    private static int listBaseZones(CommandSourceStack source) {
        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        if (data.zones().isEmpty()) {
            source.sendSuccess(() -> Component.literal("Зоны базы не созданы"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Зоны базы:"), false);
        for (BaseZone zone : data.zones()) {
            source.sendSuccess(() -> Component.literal(" - " + describeBaseZone(source, zone)), false);
        }
        return data.zones().size();
    }

    private static int baseZoneInfo(CommandSourceStack source, String name) {
        BaseZone zone = BaseZoneSavedData.get(source.getServer()).zone(name);
        if (zone == null) {
            source.sendFailure(Component.literal("Зона базы '" + name + "' не найдена"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(describeBaseZone(source, zone)), false);
        return 1;
    }

    private static int setBaseZoneDisplayName(CommandSourceStack source, String name, String displayName) {
        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        BaseZone zone = data.zone(name);
        if (zone == null) {
            source.sendFailure(Component.literal("Зона базы '" + name + "' не найдена"));
            return 0;
        }
        zone.setDisplayName(displayName);
        data.setDirty();
        source.sendSuccess(() -> Component.literal("DisplayName зоны '" + zone.name() + "' = " + zone.displayName()), true);
        return 1;
    }

    private static int setBaseZoneOwner(CommandSourceStack source, String name, String ownerArg) {
        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        BaseZone zone = data.zone(name);
        if (zone == null) {
            source.sendFailure(Component.literal("Зона базы '" + name + "' не найдена"));
            return 0;
        }
        String owner = parseCombatTeam(source, ownerArg);
        if (owner == null) return 0;
        zone.setOwner(owner);
        data.setDirty();
        source.sendSuccess(() -> Component.literal("Владелец зоны '" + zone.name() + "' = " + Teams.displayName(source.getServer(), owner)), true);
        return 1;
    }

    private static int setBaseZonePos(CommandSourceStack source, String name, boolean first) {
        ServerPlayer player = requirePlayer(source);
        if (player == null) return 0;

        BaseZoneSavedData data = BaseZoneSavedData.get(source.getServer());
        BaseZone zone = data.getOrCreateZone(name);
        String dimension = dimensionId(player);
        if (!zone.dimension().isBlank() && !zone.dimension().equals(dimension)) {
            source.sendFailure(Component.literal("Зона базы уже привязана к измерению " + zone.dimension()));
            return 0;
        }

        BlockPos pos = player.blockPosition();
        if (first) zone.setPos1(dimension, pos);
        else zone.setPos2(dimension, pos);
        data.setDirty();

        source.sendSuccess(() -> Component.literal((first ? "pos1" : "pos2") + " зоны '" + name + "' = "
                + pos.getX() + " " + pos.getY() + " " + pos.getZ()), true);
        if (zone.isComplete()) {
            source.sendSuccess(() -> Component.literal("Границы заданы: " + describeBaseZone(source, zone)), false);
        }
        return 1;
    }

    private static String describeBaseZone(CommandSourceStack source, BaseZone zone) {
        String ownerLabel = zone.owner().isBlank() ? "не задан" : Teams.displayName(source.getServer(), zone.owner());
        if (!zone.isComplete()) {
            return zone.name() + " (" + zone.displayName() + ") | границы не заданы | владелец: " + ownerLabel
                    + " | dimension: " + (zone.dimension().isBlank() ? "не задано" : zone.dimension());
        }
        return zone.name() + " (" + zone.displayName() + ") | " + zone.dimension()
                + " | X " + zone.minX() + ".." + zone.maxX()
                + ", Y " + zone.minY() + ".." + zone.maxY()
                + ", Z " + zone.minZ() + ".." + zone.maxZ()
                + " | владелец: " + ownerLabel;
    }

    private static CompletableFuture<Suggestions> suggestTeams(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        builder.suggest("neutral");
        builder.suggest("none");
        for (var team : Teams.all()) {
            builder.suggest(team.id());
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestCombatTeams(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (var team : Teams.all()) {
            builder.suggest(team.id());
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestRoleIds(com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        for (CombatRole role : CombatRole.values()) {
            builder.suggest(role.id());
        }
        return builder.buildFuture();
    }

    @Nullable
    private static String parseCombatTeam(CommandSourceStack source, String raw) {
        String team = Teams.resolveAlias(raw);
        if (team == null || !Teams.isCombatTeam(team)) {
            source.sendFailure(Component.literal("Неизвестная боевая фракция '" + raw + "'. Используй id из teams.definitions."));
            return null;
        }
        return team;
    }

    @Nullable
    private static CombatRole parseRole(CommandSourceStack source, String raw) {
        CombatRole role = CombatRole.byIdOrAlias(raw);
        if (role == null) {
            StringJoiner ids = new StringJoiner(", ");
            for (CombatRole known : CombatRole.values()) ids.add(known.id());
            source.sendFailure(Component.literal("Неизвестная роль '" + raw + "'. Используй: " + ids + "."));
            return null;
        }
        return role;
    }

    private static boolean canManageFactionCommanders(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return FactionPermissions.can(player, FactionPermissions.COMMANDER_ADMIN);
        }
        return source.hasPermission(2);
    }

    private static boolean canManageRoles(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            return RolePermissions.can(player, RolePermissions.ADMIN)
                    || FactionCommanderService.isActiveCommander(player);
        }
        return source.hasPermission(2);
    }

    @Nullable
    private static String parseTeam(CommandSourceStack source, String raw) {
        if (raw == null || raw.isBlank() || raw.equalsIgnoreCase("neutral") || raw.equalsIgnoreCase("none")) {
            return Teams.NEUTRAL_ID;
        }
        String team = Teams.resolveAlias(raw);
        if (team == null) {
            source.sendFailure(Component.literal("Неизвестная фракция '" + raw + "'. Используй id из teams.definitions или neutral."));
            return null;
        }
        return team;
    }

    @Nullable
    private static ServerPlayer requirePlayer(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) return player;
        source.sendFailure(Component.literal("Команда доступна только игроку"));
        return null;
    }

    private static String dimensionId(ServerPlayer player) {
        return player.serverLevel().dimension().location().toString();
    }

    // --------------------------------------------------------------- kit (снаряжение ролей)

    /** Команды системы снаряжения. Всё дерево — только для OP 2 (редактор и отладочная выдача). */
    private static LiteralArgumentBuilder<CommandSourceStack> kitCommand() {
        return Commands.literal("kit")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("edit")
                        .executes(ctx -> {
                            ServerPlayer player = requirePlayer(ctx.getSource());
                            if (player == null) return 0;
                            ru.liko.pjmbasemod.common.kit.KitAdminService.handle(player,
                                    ru.liko.pjmbasemod.common.network.packet.KitAdminActionPacket.open());
                            return 1;
                        }))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            int count = ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "Киты перезагружены: настроенных классов " + count), true);
                            return count;
                        }))
                .then(Commands.literal("give")
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                    ru.liko.pjmbasemod.common.kit.KitManager.issue(target,
                                            ru.liko.pjmbasemod.common.kit.KitManager.Reason.MENU);
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            "Снаряжение выдано игроку " + target.getName().getString()), true);
                                    return 1;
                                })));
    }

    // --------------------------------------------------------------- capturepoint (точки захвата на полигонах)

    private static LiteralArgumentBuilder<CommandSourceStack> capturePointCommand() {
        return Commands.literal("capturepoint")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("add")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> capturePointAdd(ctx.getSource(), StringArgumentType.getString(ctx, "id"), null))
                                .then(Commands.argument("display_name", StringArgumentType.string())
                                        .executes(ctx -> capturePointAdd(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "display_name"))))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> capturePointRemove(ctx.getSource(), StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("list")
                        .executes(ctx -> capturePointList(ctx.getSource())))
                .then(Commands.literal("setowner")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("owner", StringArgumentType.word())
                                        .executes(ctx -> capturePointSetOwner(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                StringArgumentType.getString(ctx, "owner"))))))
                .then(Commands.literal("order")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("order", IntegerArgumentType.integer())
                                        .executes(ctx -> capturePointSetOrder(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "id"),
                                                IntegerArgumentType.getInteger(ctx, "order"))))))
                .then(Commands.literal("sync")
                        .executes(ctx -> capturePointSync(ctx.getSource())))
                .then(Commands.literal("enable")
                        .executes(ctx -> capturePointSetEnabled(ctx.getSource(), true)))
                .then(Commands.literal("disable")
                        .executes(ctx -> capturePointSetEnabled(ctx.getSource(), false)))
                .then(Commands.literal("status")
                        .executes(ctx -> capturePointStatus(ctx.getSource())));
    }

    private static int capturePointSetEnabled(CommandSourceStack source, boolean enabled) {
        CapturePointManager.setEnabled(source.getServer(), enabled);
        source.sendSuccess(() -> Component.literal("Захват точек " + (enabled ? "включён" : "выключен")), true);
        return 1;
    }

    private static int capturePointStatus(CommandSourceStack source) {
        boolean enabled = Config.isCapturePointsEnabled();
        source.sendSuccess(() -> Component.literal("Захват точек: " + (enabled ? "включён" : "выключен")), false);
        return 1;
    }

    private static int capturePointAdd(CommandSourceStack source, String id, @Nullable String displayName) {
        ServerPlayer player = requirePlayer(source);
        String dimension = player == null ? "minecraft:overworld" : dimensionId(player);
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        if (!data.addPoint(id, displayName, dimension)) {
            source.sendFailure(Component.literal("Точка захвата '" + id + "' уже существует"));
            return 0;
        }
        CapturePointManager.broadcastMapSync(source.getServer(), data, "capturepoint_added");
        source.sendSuccess(() -> Component.literal("Создана точка захвата '" + id + "'"
                + (displayName != null ? " (" + displayName + ")" : "")
                + ". Открой карту (N), включи «Правка точек» и обведи зону."), true);
        return 1;
    }

    private static int capturePointRemove(CommandSourceStack source, String id) {
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        if (!data.removePoint(id)) {
            source.sendFailure(Component.literal("Точка захвата '" + id + "' не найдена"));
            return 0;
        }
        CapturePointManager.broadcastMapSync(source.getServer(), data, "capturepoint_removed");
        source.sendSuccess(() -> Component.literal("Удалена точка захвата '" + id + "'"), true);
        return 1;
    }

    private static int capturePointList(CommandSourceStack source) {
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        if (data.entries().isEmpty()) {
            source.sendSuccess(() -> Component.literal("Точки захвата не настроены"), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Точки захвата (" + data.entries().size() + "):"), false);
        int count = 0;
        for (CapturePointSavedData.Entry entry : data.entries()) {
            String owner = entry.ownerTeamId.isEmpty() ? "нейтрально" : entry.ownerTeamId;
            String status = entry.captureTeamId.isEmpty() ? "" : " [захват: " + entry.captureTeamId + "]";
            source.sendSuccess(() -> Component.literal(" - " + entry.id + " (" + entry.displayName + ")"
                    + " | order: " + entry.order + " | " + entry.dimension + " | вершин: " + entry.vertices.size()
                    + " | владелец: " + owner + status), false);
            count++;
        }
        return count;
    }

    private static int capturePointSetOwner(CommandSourceStack source, String id, String ownerArg) {
        String owner = parseTeam(source, ownerArg);
        if (owner == null) return 0;
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        if (!data.setOwner(id, owner)) {
            source.sendFailure(Component.literal("Точка захвата '" + id + "' не найдена"));
            return 0;
        }
        CapturePointManager.broadcastMapSync(source.getServer(), data, "capturepoint_owner_set");
        String ownerLabel = owner.isEmpty() ? "нейтрально" : owner;
        source.sendSuccess(() -> Component.literal("Владелец точки '" + id + "' = " + ownerLabel), true);
        return 1;
    }

    private static int capturePointSetOrder(CommandSourceStack source, String id, int order) {
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        if (!data.setOrder(id, order)) {
            source.sendFailure(Component.literal("Точка захвата '" + id + "' не найдена"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Порядок точки '" + id + "' = " + order
                + " (последовательный захват: базы концов задай через setowner)"), true);
        return 1;
    }

    private static int capturePointSync(CommandSourceStack source) {
        CapturePointSavedData data = CapturePointSavedData.get(source.getServer());
        CapturePointManager.broadcastMapSync(source.getServer(), data, "command_capturepoint_sync");
        source.sendSuccess(() -> Component.literal("Синхронизация точек захвата отправлена игрокам"), false);
        return 1;
    }

    // --------------------------------------------------------------- match (раундовые матчи)

    private static LiteralArgumentBuilder<CommandSourceStack> mapRestoreCommand() {
        return Commands.literal("maprestore")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> mapRestoreStatus(ctx.getSource()))
                .then(Commands.literal("status")
                        .executes(ctx -> mapRestoreStatus(ctx.getSource())))
                .then(Commands.literal("restore")
                        .then(Commands.literal("confirm")
                                .executes(ctx -> mapRestoreStart(ctx.getSource()))))
                .then(Commands.literal("pause")
                        .executes(ctx -> mapRestorePause(ctx.getSource(), true)))
                .then(Commands.literal("resume")
                        .executes(ctx -> mapRestorePause(ctx.getSource(), false)))
                .then(Commands.literal("cancel")
                        .executes(ctx -> mapRestoreCancel(ctx.getSource())))
                .then(Commands.literal("clear")
                        .then(Commands.literal("confirm")
                                .executes(ctx -> mapRestoreClear(ctx.getSource()))));
    }

    private static int mapRestoreStatus(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        int pending = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.pendingCount(server);
        String pendingDimension = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.pendingDimension(server);
        final String dimension = pendingDimension.isBlank() ? Config.getMapRestoreDimension() : pendingDimension;
        String activity = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.isRestoring()
                ? "идёт восстановление" : "ожидание";
        String recording = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.isRecordingPaused()
                ? "запись на паузе" : "запись активна";
        source.sendSuccess(() -> Component.literal("Восстановление карты: "
                + (Config.isMapRestoreEnabled() ? "включено" : "выключено")
                + "; измерение " + dimension + "; записано блоков: " + pending
                + "; " + recording + "; " + activity + "."), false);
        return 1;
    }

    private static int mapRestorePause(CommandSourceStack source, boolean paused) {
        if (!ru.liko.pjmbasemod.common.maprestore.MapRestoreService.setRecordingPaused(paused)) {
            source.sendFailure(Component.literal(paused ? "Запись карты уже на паузе." : "Запись карты уже активна."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(paused
                ? "Запись изменений карты поставлена на паузу. Журнал сохранён."
                : "Запись изменений карты возобновлена."), true);
        return 1;
    }

    private static int mapRestoreCancel(CommandSourceStack source) {
        if (!ru.liko.pjmbasemod.common.maprestore.MapRestoreService.cancelRestore()) {
            source.sendFailure(Component.literal("Восстановление карты сейчас не выполняется."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Восстановление остановлено. Оставшийся журнал сохранён."), true);
        return 1;
    }

    private static int mapRestoreClear(CommandSourceStack source) {
        int removed = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.clearJournal(source.getServer());
        source.sendSuccess(() -> Component.literal("Журнал восстановления очищен; удалено снимков: " + removed + "."), true);
        return 1;
    }

    private static int mapRestoreStart(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        if (!ru.liko.pjmbasemod.common.maprestore.MapRestoreService.startManualRestore(server)) {
            source.sendFailure(Component.literal("Восстановление не запущено: журнал пуст либо задача уже выполняется."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Запущено восстановление карты; прогресс: /pjm maprestore status."), true);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> matchCommand() {
        return Commands.literal("match")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> matchStatus(ctx.getSource()))
                .then(Commands.literal("status")
                        .executes(ctx -> matchStatus(ctx.getSource())))
                .then(Commands.literal("on")
                        .executes(ctx -> matchToggle(ctx.getSource(), true)))
                .then(Commands.literal("off")
                        .executes(ctx -> matchToggle(ctx.getSource(), false)))
                .then(Commands.literal("start")
                        .executes(ctx -> matchStart(ctx.getSource())))
                .then(Commands.literal("end")
                        .executes(ctx -> matchEnd(ctx.getSource())))
                .then(Commands.literal("snapshot")
                        .executes(ctx -> matchSnapshot(ctx.getSource())))
                .then(Commands.literal("scenario")
                        .executes(ctx -> matchScenarioList(ctx.getSource()))
                        .then(Commands.literal("check")
                                .executes(ctx -> matchScenarioCheck(ctx.getSource())))
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> matchScenario(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("skip")
                        .executes(ctx -> matchSkip(ctx.getSource())))
                .then(Commands.literal("reload")
                        .executes(ctx -> matchReload(ctx.getSource())))
                .then(Commands.literal("tickets")
                        .then(Commands.argument("team", StringArgumentType.word())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(0))
                                        .executes(ctx -> matchTickets(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "team"),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))));
    }

    /** Список сценариев с пометкой текущего — без него `scenario <id>` пришлось бы угадывать. */
    private static int matchScenarioList(CommandSourceStack source) {
        var registry = ru.liko.pjmbasemod.common.match.ScenarioRegistry.get();
        if (registry.isEmpty()) {
            source.sendSuccess(() -> Component.literal(
                    "Сценариев нет: config/pjmbasemod/scenarios/ пуст, раунд играет по снятой расстановке."), false);
            return 1;
        }
        String current = ru.liko.pjmbasemod.common.match.MatchSavedData
                .get(source.getServer()).scenarioId();
        source.sendSuccess(() -> Component.literal("Сценарии (порядок ротации: "
                + String.join(", ", registry.rotation()) + "):"), false);
        for (var scenario : registry.all()) {
            String mark = scenario.id().equals(current) ? " ← текущий" : "";
            source.sendSuccess(() -> Component.literal("  " + scenario.id() + " — "
                    + scenario.displayName() + " [" + scenario.mode().name().toLowerCase(java.util.Locale.ROOT)
                    + ", сторон " + scenario.sides().size() + "]" + mark), false);
        }
        return 1;
    }

    /** Перезагрузка каталога сценариев с диска — без неё правку JSON видел бы только рестарт. */
    private static int matchReload(CommandSourceStack source) {
        int count = ru.liko.pjmbasemod.common.match.ScenarioRegistry.get().reload();
        source.sendSuccess(() -> Component.literal("Сценарии перезагружены: " + count + " шт."), true);
        return matchScenarioCheck(source);
    }

    /** Проверка текущего сценария против живой карты, каталога техники и разметки баз. */
    private static int matchScenarioCheck(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        var scenario = ru.liko.pjmbasemod.common.match.MatchManager.scenario(server);
        if (scenario == null) {
            source.sendSuccess(() -> Component.literal(
                    "Сценарий не выбран — раунд играет по снятой расстановке точек."), false);
            return 1;
        }
        var problems = ru.liko.pjmbasemod.common.match.MatchManager.validateScenario(server, scenario);
        if (problems.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Сценарий «" + scenario.id()
                    + "» проверен: проблем нет."), false);
            return 1;
        }
        source.sendSuccess(() -> Component.literal("Сценарий «" + scenario.id() + "» — проблемы:"), false);
        for (String problem : problems) {
            source.sendSuccess(() -> Component.literal("  • " + problem), false);
        }
        return problems.size();
    }

    private static int matchSkip(CommandSourceStack source) {
        var next = ru.liko.pjmbasemod.common.match.MatchManager.skipScenario(source.getServer());
        if (next == null) {
            source.sendFailure(Component.literal("Пропускать нечего: каталог сценариев пуст."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Следующий сценарий: " + next.displayName()
                + " (" + next.id() + ")"), true);
        return 1;
    }

    private static int matchScenario(CommandSourceStack source, String scenarioId) {
        if (!ru.liko.pjmbasemod.common.match.MatchManager.selectScenario(source.getServer(), scenarioId)) {
            source.sendFailure(Component.literal("Сценарий «" + scenarioId + "» не найден."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Сценарий «" + scenarioId
                + "» выбран: применится со стартом раунда, расстановка точек уже обновлена."), true);
        return 1;
    }

    private static int matchTickets(CommandSourceStack source, String teamId, int amount) {
        String team = Teams.normalize(teamId);
        if (!Teams.isCombatTeam(team)) {
            source.sendFailure(Component.literal("Неизвестная фракция: " + teamId));
            return 0;
        }
        MinecraftServer server = source.getServer();
        ru.liko.pjmbasemod.common.match.MatchSavedData.get(server).setTickets(team, amount);
        ru.liko.pjmbasemod.common.match.MatchManager.syncAll(server);
        source.sendSuccess(() -> Component.literal("Тикеты " + Teams.displayName(server, team)
                + " → " + amount), true);
        return 1;
    }

    private static int matchStatus(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendSuccess(() -> Component.literal("Матчи выключены (match.enabled = false)."), false);
            return 1;
        }
        MinecraftServer server = source.getServer();
        var data = ru.liko.pjmbasemod.common.match.MatchSavedData.get(server);
        long secondsLeft = data.phaseEndsAtMs() <= 0 ? 0
                : Math.max(0L, (data.phaseEndsAtMs() - System.currentTimeMillis()) / 1000L);
        // Лобби без дедлайна — не «осталось 0 сек», а ожидание набора: показываем чего ждём.
        if (data.phase() == ru.liko.pjmbasemod.common.match.MatchPhase.LOBBY
                && data.phaseEndsAtMs() == 0L) {
            int ready = ru.liko.pjmbasemod.common.match.MatchManager.readyPlayers(server);
            source.sendSuccess(() -> Component.literal("Фаза: LOBBY, ожидание игроков "
                    + ready + "/" + Config.getMatchMinPlayers()), false);
        } else {
            source.sendSuccess(() -> Component.literal(
                    "Фаза: " + data.phase().name() + ", осталось " + secondsLeft + " сек"), false);
        }
        for (Config.ConfiguredTeam team : Teams.all()) {
            String suffix = data.isEliminated(team.id()) ? " (выбыла)" : "";
            source.sendSuccess(() -> Component.literal("  " + Teams.displayName(server, team.id())
                    + ": " + data.tickets(team.id()) + " тикетов" + suffix), false);
        }
        var scenario = ru.liko.pjmbasemod.common.match.MatchManager.scenario(server);
        source.sendSuccess(() -> Component.literal("Сценарий: " + (scenario == null
                ? "нет (расстановка по снимку)"
                : scenario.displayName() + " [" + scenario.id() + ", "
                        + scenario.mode().name().toLowerCase(java.util.Locale.ROOT) + "]")), false);
        var windows = Config.getMatchScheduleWindows();
        if (!windows.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Расписание: " + String.join(", ", windows)
                    + (ru.liko.pjmbasemod.common.match.MatchManager.withinSchedule()
                            ? " — окно открыто" : " — окно закрыто")), false);
        }
        return 1;
    }

    private static int matchToggle(CommandSourceStack source, boolean enabled) {
        Config.setMatchEnabled(enabled);
        if (enabled) {
            // Фаза и дедлайн переживают выключение в MatchSavedData. Без сброса включение
            // через час после `/pjm match off` попадает в tickBattle с просроченным дедлайном:
            // мгновенный finishRound и следом resetRound снесли бы поле боя — ровно то, ради
            // чего матчи и выключали. Цикл начинается с чистого лобби.
            //
            // Выбывание и тикеты — прогресс раунда, а не фазы: setPhase их не трогает, и без
            // явной чистки весь новый LOBBY фракция, выбывшая час назад, остаётся «выбыла»
            // (заперта на экране выбора, выкинута из балансера), а HUD/`/pjm match status`
            // показывают тикеты прошлого раунда до ближайшего startRound.
            ru.liko.pjmbasemod.common.match.MatchSavedData data =
                    ru.liko.pjmbasemod.common.match.MatchSavedData.get(source.getServer());
            data.setPhase(ru.liko.pjmbasemod.common.match.MatchPhase.LOBBY, 0L);
            data.clearEliminated();
            data.clearTickets();
        }
        ru.liko.pjmbasemod.common.match.MatchManager.syncAll(source.getServer());
        source.sendSuccess(() -> Component.literal(
                enabled ? "Матчи включены." : "Матчи выключены."), true);
        return 1;
    }

    private static int matchStart(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendFailure(Component.literal("Матчи выключены — сначала /pjm match on."));
            return 0;
        }
        ru.liko.pjmbasemod.common.match.MatchManager.startRound(source.getServer(), "команда админа");
        source.sendSuccess(() -> Component.literal("Раунд запущен принудительно."), true);
        return 1;
    }

    /** Пересъём стартовой расстановки точек: пресет каждого сброса раунда. */
    private static int matchSnapshot(CommandSourceStack source) {
        int points = ru.liko.pjmbasemod.common.match.MatchManager
                .resnapshotStartingOwners(source.getServer());
        source.sendSuccess(() -> Component.literal(
                "Стартовая расстановка переснята: точек " + points
                        + ". Применится при следующем сбросе раунда."), true);
        return 1;
    }

    private static int matchEnd(CommandSourceStack source) {
        if (!Config.isMatchEnabled()) {
            source.sendFailure(Component.literal("Матчи выключены — сначала /pjm match on."));
            return 0;
        }
        ru.liko.pjmbasemod.common.match.MatchManager.endRoundByCommand(source.getServer());
        source.sendSuccess(() -> Component.literal("Раунд завершён принудительно."), true);
        return 1;
    }

}
