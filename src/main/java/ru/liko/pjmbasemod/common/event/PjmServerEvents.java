package ru.liko.pjmbasemod.common.event;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import javax.annotation.Nullable;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.network.packet.DeathScreenPacket;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.antigrief.AntiGriefService;
import ru.liko.pjmbasemod.common.antigrief.ItemDropPolicy;
import ru.liko.pjmbasemod.common.antigrief.ItemPickupPolicy;
import ru.liko.pjmbasemod.common.basezone.BaseZoneManager;
import ru.liko.pjmbasemod.common.capturepoint.CapturePointManager;
import ru.liko.pjmbasemod.common.chat.ChatMode;
import ru.liko.pjmbasemod.common.chat.ChatService;
import ru.liko.pjmbasemod.common.customization.SkinRegistry;
import ru.liko.pjmbasemod.common.customization.SkinService;
import ru.liko.pjmbasemod.common.dimension.LobbyService;
import ru.liko.pjmbasemod.common.faction.FactionMenuService;
import ru.liko.pjmbasemod.common.faction.FactionOrderManager;
import ru.liko.pjmbasemod.common.faction.FactionCommanderService;
import ru.liko.pjmbasemod.common.garage.VehicleDefinition;
import ru.liko.pjmbasemod.common.garage.VehicleRegistry;
import ru.liko.pjmbasemod.common.health.HealingRules;
import ru.liko.pjmbasemod.common.inventory.InventoryLimitRegistry;
import ru.liko.pjmbasemod.common.inventory.InventoryLimitService;
import ru.liko.pjmbasemod.common.inventory.WeaponLimitService;
import ru.liko.pjmbasemod.common.logging.PjmActionLogger;
import ru.liko.pjmbasemod.common.moderation.ModerationService;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.handler.ServerPacketHandlers;
import ru.liko.pjmbasemod.common.network.packet.SyncPjmDataPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenWelcomeGuidePacket;
import ru.liko.pjmbasemod.common.rank.RankService;
import ru.liko.pjmbasemod.common.role.RoleLimitRegistry;
import ru.liko.pjmbasemod.common.role.RoleService;
import ru.liko.pjmbasemod.common.voice.VoicechatBridge;

import java.util.List;

@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class PjmServerEvents {

    private PjmServerEvents() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        if (ModerationService.enforceOnLogin(sp)) return; // забанен — кикнут, синхронизировать нечего
        ru.liko.pjmbasemod.common.session.PlayerReconnectService.onLogin(sp);
        PjmActionLogger.instance().logSession(sp, true);
        ChatMode mode = ServerPacketHandlers.getChatMode(sp);
        PjmNetworking.sendToPlayer(sp, new SyncPjmDataPacket(sp.getUUID(), mode.getKey()));
        ServerPacketHandlers.sendHudConfig(sp);
        ru.liko.pjmbasemod.common.visual.WarVisualManager.sync(sp);
        RankService.sync(sp);
        CapturePointManager.sendInitialSync(sp);
        ru.liko.pjmbasemod.common.match.MatchManager.sendInitialSync(sp);
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerLogin(sp);
        ru.liko.pjmbasemod.common.basezone.BaseZoneManager.sendTo(sp);
        ru.liko.pjmbasemod.common.construction.ConstructionZoneService.sendTo(sp);
        FactionCommanderService.onPlayerLogin(sp);
        RoleService.onPlayerLogin(sp);
        ru.liko.pjmbasemod.common.squad.SquadManager.onPlayerLogin(sp);
        FactionOrderManager.syncTo(sp);
        InventoryLimitService.sync(sp);
        SkinService.onPlayerLogin(sp);
        ru.liko.pjmbasemod.common.vanish.VanishService.onPlayerLogin(sp);
        // Ленивое восстановление зеркала: изменения XP, не успевшие выгрузиться до
        // остановки сервера, уходят при следующем входе игрока.
        ru.liko.pjmbasemod.common.backend.BackendClient.onPlayerLogin(sp.getUUID());
        if (Config.isWelcomeGuideEnabled()) {
            // Показываем гайд один раз на игрока: флаг в персистентных данных (переживает смерть и рестарт).
            CompoundTag persisted = sp.getPersistentData().getCompound(ServerPlayer.PERSISTED_NBT_TAG);
            if (!persisted.getBoolean("pjm_welcome_seen")) {
                persisted.putBoolean("pjm_welcome_seen", true);
                sp.getPersistentData().put(ServerPlayer.PERSISTED_NBT_TAG, persisted);
                PjmNetworking.sendToPlayer(sp, OpenWelcomeGuidePacket.INSTANCE);
            }
        }
    }

    /**
     * Экран первого выбора содержит донатные блокировки ролей. Открываем его после
     * {@code PermissionReady} (LOW), иначе LuckPerms ещё не готов и купленная роль в первом
     * снимке ошибочно выглядит закрытой.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLoginAfterPermissions(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            FactionMenuService.onPlayerLogin(sp);
            ru.liko.pjmbasemod.common.voice.AdminRadioService.sync(sp);
        }
    }

    /**
     * Автовыдача кита на респавне. Приоритет {@code LOWEST}: {@code DeploymentService.onRespawn}
     * подписан на это же событие самостоятельно (в своём классе) с обычным приоритетом и
     * телепортирует игрока в выбранную точку развёртывания — кит должен выдаваться уже после
     * телепорта, а не до него.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        ru.liko.pjmbasemod.common.kit.KitManager.onRespawn(event);
        if (event.getEntity() instanceof ServerPlayer player) {
            ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onRespawn(player);
            ru.liko.pjmbasemod.common.stamina.StaminaService.onPlayerRespawn(player);
            // После DeploymentService и выдачи кита повторяем handshake TACZ уже для
            // окончательного ServerPlayer/измерения, иначе проверка времени гасит выстрелы.
            ru.liko.pjmbasemod.common.compat.TaczCompat.resyncShootClockAfterRespawn(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        if (victim.level().isClientSide()) return;
        ru.liko.pjmbasemod.common.knockdown.FinalDeathContext finalContext =
                ru.liko.pjmbasemod.common.knockdown.KnockdownManager.finalDeathContext(victim);
        DamageSource effectiveSource = finalContext == null ? event.getSource() : finalContext.source();
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onDeath(victim);
        // Итоги уже подведены: bypass-урон (/kill, void, сторонний мод) не должен
        // начислять награды, запускать экран смерти или новый цикл развёртывания.
        // MatchManager возродит такого игрока на ближайшем server tick.
        if (ru.liko.pjmbasemod.common.match.MatchManager.isResults(victim.getServer())) return;

        ServerPlayer killer = finalContext != null && finalContext.killerId() != null
                ? victim.getServer().getPlayerList().getPlayer(finalContext.killerId())
                : resolveKiller(victim, effectiveSource);
        RankService.handlePlayerKill(killer, victim);
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerKill(killer, victim);
        if (killer != null) {
            PjmActionLogger.instance().logKill(killer, victim, killCause(killer, effectiveSource));
        }
        sendDeathScreen(victim, effectiveSource);
        // markDeath — до рассылки вариантов: от записанного момента смерти отсчитывается
        // задержка возрождения, и sendOptions уже опирается на неё.
        ru.liko.pjmbasemod.common.deploy.DeploymentService.markDeath(victim);
        ru.liko.pjmbasemod.common.deploy.DeploymentService.sendOptions(victim);
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerDeath(victim, effectiveSource);
    }

    /**
     * Кто записывается убийцей. Прямой стрелок и владелец снаряда приезжают в
     * {@code source.getEntity()} сами, но за рулём техники SBW ответственной сущностью
     * оказывается сама машина — фраг с танка иначе не засчитывался бы никому.
     */
    @Nullable
    private static ServerPlayer resolveKiller(ServerPlayer victim, DamageSource source) {
        Entity responsible = source.getEntity();
        if (responsible instanceof ServerPlayer direct) return direct;

        // Машина в качестве источника: за фраг отвечает тот, кто ей управляет. Пассажиры
        // перебираются следом — у SBW стрелок турели водителем не считается.
        Entity vehicle = findKillingVehicle(source);
        if (vehicle != null) {
            if (vehicle.getControllingPassenger() instanceof ServerPlayer driver) return driver;
            for (Entity passenger : vehicle.getPassengers()) {
                if (passenger instanceof ServerPlayer gunner) return gunner;
            }
        }
        return victim.getKillCredit() instanceof ServerPlayer credited ? credited : null;
    }

    /** Кинематографичный экран смерти: ванильное сообщение + иконка оружия или 3D-модель техники SBW. */
    private static void sendDeathScreen(ServerPlayer victim, DamageSource source) {
        Component message = victim.getCombatTracker().getDeathMessage();
        String vehicleId = "";
        ItemStack icon = ItemStack.EMPTY;
        Entity vehicle = findKillingVehicle(source);
        if (vehicle != null) {
            vehicleId = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).toString();
        } else {
            icon = killWeaponIcon(victim, source);
        }
        // Дистанция до убийцы на момент смерти; своя смерть/стихия — 0, тогда клиент строку не рисует.
        Entity attacker = source.getEntity();
        float distance = attacker != null && attacker != victim ? victim.distanceTo(attacker) : 0f;
        int baseDelay = Config.isMatchEnabled() ? Config.getMatchRespawnDelaySecondsBase() : 0;
        int radioDelay = Config.isMatchEnabled() ? Config.getMatchRespawnDelaySecondsRadio() : 0;
        PjmNetworking.sendToPlayer(victim,
                new DeathScreenPacket(message, icon, vehicleId, distance, baseDelay, radioDelay));
    }

    /**
     * Стек оружия для иконки. У TACZ конкретный ствол задаётся компонентами стека, поэтому сначала
     * пробуем собрать его по id из пули (рука убийцы к моменту смерти может быть уже другой),
     * и только потом падаем на оружие из источника урона / главную руку.
     */
    private static ItemStack killWeaponIcon(ServerPlayer victim, DamageSource source) {
        String gunId = ru.liko.pjmbasemod.common.compat.TaczKillWeaponCompat.resolveGunId(source);
        if (gunId != null) {
            ItemStack gun = ru.liko.pjmbasemod.common.compat.TaczCompat.createGun(
                    victim.registryAccess(), gunId, 0, null, null, java.util.Map.of(), 1);
            if (!gun.isEmpty()) return gun;
        }
        ItemStack weapon = source.getWeaponItem();
        if ((weapon == null || weapon.isEmpty()) && source.getEntity() instanceof LivingEntity le) {
            weapon = le.getMainHandItem();
        }
        return weapon == null || weapon.isEmpty() ? ItemStack.EMPTY : weapon.copy();
    }

    /** Техника SBW, убившая игрока: ответственная сущность, прямая, либо та, на которой ехал стрелок. */
    private static Entity findKillingVehicle(DamageSource source) {
        Entity responsible = source.getEntity();
        if (SbwVehicleClassifier.isVehicleEntity(responsible)) return responsible;
        Entity direct = source.getDirectEntity();
        if (SbwVehicleClassifier.isVehicleEntity(direct)) return direct;
        if (responsible != null && SbwVehicleClassifier.isVehicleEntity(responsible.getVehicle())) {
            return responsible.getVehicle();
        }
        return null;
    }

    /** Читаемая причина убийства: имя оружия в руке киллера, иначе id типа урона. */
    private static String killCause(ServerPlayer killer, DamageSource source) {
        // Сначала точный резолв по источнику урона (пуля TACZ / снаряд и техника SBW):
        // предмет в руке к моменту смерти может быть уже другим.
        String resolved = ru.liko.pjmbasemod.common.logging.KillWeaponResolver.resolve(source);
        if (resolved != null) return resolved;
        ItemStack weapon = killer.getMainHandItem();
        if (!weapon.isEmpty()) return weapon.getHoverName().getString();
        return source.type().msgId();
    }

    /** Лог всех команд, выполненных игроками (консоль и командные блоки не пишем). */
    @SubscribeEvent
    public static void onCommand(net.neoforged.neoforge.event.CommandEvent event) {
        var source = event.getParseResults().getContext().getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) return;
        String raw = event.getParseResults().getReader().getString();
        PjmActionLogger.instance().logSubsystem(ru.liko.pjmbasemod.common.logging.LogCategory.COMMAND,
                player.getGameProfile().getName() + ": /" + raw);
    }

    @SubscribeEvent
    public static void onTabListName(PlayerEvent.TabListNameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Component displayName = FactionCommanderService.tabListName(player);
        // Бейдж администрации — общий для всех мест, где ник показывается с рангом (чат, TAB).
        Component adminBadge = RankService.adminBadge(player);
        boolean vanished = ru.liko.pjmbasemod.common.vanish.VanishService.isVanished(player);
        if (adminBadge == null && !vanished && displayName == null) return;

        net.minecraft.network.chat.MutableComponent name = Component.empty();
        if (adminBadge != null) {
            name.append(adminBadge);
        }
        // [V] видят только те, у кого строка ванишнутого вообще осталась, т.е. другие админы.
        if (vanished) {
            name.append(Component.literal("[V] ").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        event.setDisplayName(name.append(displayName != null ? displayName : player.getName()));
    }

    @SubscribeEvent
    public static void onChat(ServerChatEvent event) {
        ServerPlayer sender = event.getPlayer();
        if (sender == null) return;
        if (ModerationService.isTextMuted(sender.server, sender.getUUID())) {
            event.setCanceled(true);
            sender.sendSystemMessage(Component.literal("§cВы не можете писать в чат: текстовый чат заглушён"));
            return;
        }
        ChatMode mode = ServerPacketHandlers.getChatMode(sender);
        // Все режимы (включая GLOBAL) идут через кастомную доставку, чтобы добавить
        // иконку+ранг к нику. Компромисс: GLOBAL теряет ванильную криптоподпись/репорт.
        event.setCanceled(true);
        ChatService.deliver(sender, mode, event.getMessage());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onLogout(sp);
            ru.liko.pjmbasemod.common.session.PlayerReconnectService.onLogout(sp);
            PjmActionLogger.instance().logSession(sp, false);
            ServerPacketHandlers.onPlayerLogout(sp);
            WeaponLimitService.onPlayerLogout(sp.getUUID());
            BaseZoneManager.onPlayerLogout(sp);
            ru.liko.pjmbasemod.common.garage.GarageManager.onPlayerLogout(sp.getUUID());
            ru.liko.pjmbasemod.common.vanish.VanishService.onPlayerLogout(sp);
            ru.liko.pjmbasemod.common.stamina.StaminaService.onPlayerLogout(sp.getUUID());
            ru.liko.pjmbasemod.common.medkit.MedkitManager.onPlayerLogout(sp);
            ru.liko.pjmbasemod.common.kit.KitManager.onPlayerLogout(sp.getUUID());
            // Комбат-логаут стоит фракции тикетов, а голос за следующий сценарий уходит с игроком.
            ru.liko.pjmbasemod.common.match.MatchManager.onPlayerLogout(sp);
            // Метки вышедшего игрока убираем: команда не должна ориентироваться на
            // разметку того, кого уже нет в игре.
            ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.removeByOwner(sp.server, sp.getScoreboardName());
            // Игрок ушёл — не ждём следующего тика планировщика, выгружаем сразу.
            ru.liko.pjmbasemod.common.backend.BackendClient.flushNow(sp.server);
        }
    }

    /**
     * Прыжок стоит выносливости. Для игрока событие прилетает и на сервере:
     * {@code ServerGamePacketListenerImpl.handleMovePlayer} сам зовёт {@code jumpFromGround()},
     * когда игрок оторвался от земли (на этом же держится ванильное истощение голода).
     */
    @SubscribeEvent
    public static void onLivingJump(net.neoforged.neoforge.event.entity.living.LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ru.liko.pjmbasemod.common.stamina.StaminaService.onJump(player);
        }
    }

    /** При отключённом голоде игрок не должен восстанавливаться ни естественно, ни предметами. */
    @SubscribeEvent
    public static void onLivingHeal(LivingHealEvent event) {
        if (event.getEntity() instanceof ServerPlayer
                && !HealingRules.isHealingAllowed(Config.isDisableHunger())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onPlayerTick(player);
        // До lobby/match-гейтов: иначе они успеют заменить ванильную позицию вошедшего игрока.
        ru.liko.pjmbasemod.common.session.PlayerReconnectService.onPlayerTick(player);
        FactionCommanderService.onPlayerTick(player);
        RoleService.onPlayerTick(player);
        SkinService.onPlayerTick(player);
        LobbyService.onPlayerTick(player);
        // Сразу после LobbyService: тот держит в лобби только невыбравших фракцию, а матч
        // переводит выбывшую сторону в spectator (scoreboard-фракция намеренно остаётся).
        ru.liko.pjmbasemod.common.match.MatchManager.onPlayerTick(player);
        FactionMenuService.onPlayerTick(player);
        BaseZoneManager.onPlayerTick(player);
        ru.liko.pjmbasemod.common.parkour.VaultService.onPlayerTick(player);
        ru.liko.pjmbasemod.common.stamina.StaminaService.onPlayerTick(player);
        ru.liko.pjmbasemod.common.stamina.RagdollDragStamina.onPlayerTick(player);
        ru.liko.pjmbasemod.common.medkit.MedkitManager.onPlayerTick(player);
        ru.liko.pjmbasemod.common.voice.AdminRadioService.onPlayerTick(player);
        ru.liko.pjmbasemod.common.kit.KitManager.syncMenuAvailability(player);
        WeaponLimitService.enforce(player);
        if (player.tickCount % Math.max(1, InventoryLimitRegistry.get().config().enforceEveryTicks()) == 0) {
            InventoryLimitService.enforce(player);
        }
        if (!Config.isDisableHunger()) return;
        disableHunger(player);
    }

    /** Запрещает любые подборы в survival и контролирует лимит оружия в остальных режимах. */
    @SubscribeEvent
    public static void onItemPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (ItemPickupPolicy.shouldCancel(
                player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL)) {
            event.setCanPickup(TriState.FALSE);
            return;
        }
        ItemStack stack = event.getItemEntity().getItem();
        WeaponLimitService.WeaponType type = WeaponLimitService.weaponType(stack);
        if (type != null && !WeaponLimitService.canCarry(player, stack)) {
            event.setCanPickup(TriState.FALSE);
            WeaponLimitService.notifyLimit(player, type);
            return;
        }
    }

    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) return;
        if (ru.liko.pjmbasemod.common.match.MatchManager.isResults(victim.getServer())) {
            event.setCanceled(true);
            return;
        }
        if (BaseZoneManager.shouldCancelPlayerDamage(event.getSource().getEntity(), victim)) {
            event.setCanceled(true);
            return;
        }
        if (BaseZoneManager.shouldCancelExplosion(event.getSource(), victim)) {
            event.setCanceled(true);
        }
    }

    /** Не позволяет игроку без нужной роли занять место водителя в ограниченной технике. */
    @SubscribeEvent
    public static void onEntityMount(EntityMountEvent event) {
        if (!event.isMounting() || event.getLevel().isClientSide()) return;
        if (!(event.getEntityMounting() instanceof ServerPlayer player)) return;
        // OP/ADMIN садится в любую технику независимо от ролевого ограничения.
        if (ru.liko.pjmbasemod.common.garage.GaragePermissions.can(
                player, ru.liko.pjmbasemod.common.garage.GaragePermissions.ADMIN)) return;

        RegisteredVehicle vehicle = findRegisteredVehicle(event.getEntityBeingMounted());
        if (vehicle == null || vehicle.entity().getFirstPassenger() != null
                || RoleService.hasAllowedRole(player, vehicle.definition().allowedRoles())) return;

        event.setCanceled(true);
        player.sendSystemMessage(RoleService.requiredRoleMessage(vehicle.definition().allowedRoles()));
    }

    /** Ищет определение техники также для сущностей-сидений, вложенных в транспорт. */
    private static RegisteredVehicle findRegisteredVehicle(Entity entity) {
        for (Entity current = entity; current != null; current = current.getVehicle()) {
            ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(current.getType());
            VehicleDefinition def = VehicleRegistry.get().findByEntityType(typeId);
            if (def != null) return new RegisteredVehicle(current, def);
        }
        return null;
    }

    private record RegisteredVehicle(Entity entity, VehicleDefinition definition) {}

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (blockDownedAction(player)) {
            event.setCanceled(true);
            return;
        }
        // Зона базы проверяется до отсечения по руке: гранату можно метнуть и из off-hand.
        if (BaseZoneManager.shouldCancelUse(player, event.getItemStack(), null)) {
            event.setCanceled(true);
            return;
        }
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (blockDownedAction(player)) {
            event.setCanceled(true);
            return;
        }
        // Анти-гриф: запрещаем только взаимодействие с блоком (useBlock), не отменяя
        // событие целиком — использование предмета в руке (еда, дрон, оружие) остаётся доступным,
        // поэтому и уведомляем о запрете только при клике пустой рукой.
        if (!AntiGriefService.checkInteract(player, event.getLevel().getBlockState(event.getPos()),
                event.getItemStack().isEmpty())) {
            event.setUseBlock(TriState.FALSE);
        }
        if (BaseZoneManager.shouldCancelUse(player, event.getItemStack(), event.getPos())) {
            event.setCanceled(true);
            return;
        }
    }

    /** Запрещает игрокам в выживании выбрасывать предметы клавишей Q или из окна инвентаря. */
    @SubscribeEvent
    public static void onItemToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        ItemStack stack = event.getEntity().getItem();
        ItemDropPolicy.ItemKind itemKind = stack.getItem() instanceof BlockItem
                ? ItemDropPolicy.ItemKind.BLOCK
                : ItemDropPolicy.ItemKind.OTHER;
        if (!ItemDropPolicy.shouldCancel(
                player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, itemKind)) return;

        // ItemTossEvent вызывается уже после извлечения стака из инвентаря. При простой
        // отмене NeoForge не создаст ItemEntity, но и не вернёт предмет игроку.
        event.setCanceled(true);
        player.getInventory().add(stack);
        // При выбросе с курсора инвентарь может быть полон: остаток возвращаем
        // в переносимый стак, чтобы отмена никогда не удаляла предметы.
        if (!stack.isEmpty()) player.containerMenu.setCarried(stack);
        player.containerMenu.broadcastChanges();
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (blockDownedAction(player)) {
            event.setCanceled(true);
            return;
        }
        boolean recording = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.recordsPlayerWorld(player);
        if (ru.liko.pjmbasemod.common.antigrief.BlockChangePolicy.shouldCancel(
                recording, AntiGriefService.checkBreak(player, event.getState()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (blockDownedAction(player)) {
            event.setCanceled(true);
            return;
        }
        boolean recording = ru.liko.pjmbasemod.common.maprestore.MapRestoreService.recordsPlayerWorld(player);
        if (ru.liko.pjmbasemod.common.antigrief.BlockChangePolicy.shouldCancel(
                recording, AntiGriefService.checkPlace(player, event.getPlacedBlock()))) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.level().isClientSide()) return;
        if (blockDownedAction(player)) {
            event.setCanceled(true);
            return;
        }
        if (player.getMainHandItem().is(ru.liko.pjmbasemod.common.init.PjmItems.MEDKIT.get())) {
            // ЛКМ у аптечки зарезервирован под лечение союзника и никогда не наносит удар.
            event.setCanceled(true);
            return;
        }
        ru.liko.pjmbasemod.common.stamina.StaminaService.onMeleeAttack(player);
    }

    /** A downed player is represented by their ragdoll; their standing entity may not act. */
    private static boolean blockDownedAction(ServerPlayer player) {
        if (!ru.liko.pjmbasemod.common.knockdown.KnockdownManager.isDowned(player)) return false;
        player.stopUsingItem();
        player.setSprinting(false);
        return true;
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onServerStopping(event.getServer());
        ru.liko.pjmbasemod.common.session.PlayerReconnectService.clear();
        ru.liko.pjmbasemod.common.maprestore.MapRestoreService.resetRuntimeState();
        VoicechatBridge.onServerStop();
        ru.liko.pjmbasemod.common.voice.AdminRadioService.clear();
        ru.liko.pjmbasemod.common.squad.SquadManager.clearLeaderKitTimers();
        ru.liko.pjmbasemod.common.medkit.MedkitManager.clear();
        // Последний шанс дописать лоадауты: запись идёт по флагу «грязно», и если предыдущая
        // попытка упала на вводе-выводе, повторить её больше некому.
        ru.liko.pjmbasemod.common.kit.KitRegistry.get().loadouts().saveIfDirty();
        PjmActionLogger.instance().stop();
        ru.liko.pjmbasemod.common.backend.BackendClient.onServerStopping();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        FactionOrderManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.faction.FactionCommanderService.onServerTick(event.getServer());
        ModerationService.tick(event.getServer());
        ru.liko.pjmbasemod.common.fleet.VehicleFleetManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.maptrack.MapTrackService.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.maprestore.MapRestoreService.onServerTick(event.getServer());
        CapturePointManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.match.MatchManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.knockdown.KnockdownManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.basezone.BaseZoneManager.broadcastIfChanged(event.getServer());
        ru.liko.pjmbasemod.common.garage.GarageManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.missile.MissileStrikeManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.deploy.DeploymentService.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.rally.RallyManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.ammobag.AmmoBagManager.onServerTick(event.getServer());
        ru.liko.pjmbasemod.common.squad.SquadManager.onServerTick(event.getServer());
        tickDayCycle(event.getServer());
    }

    /** Ванильный тик времени выключен — время двигаем сами, растягивая сутки на настроенное число реальных часов. */
    private static double dayCycleCarry;

    private static void tickDayCycle(net.minecraft.server.MinecraftServer server) {
        double hours = Config.getDayCycleRealHours();
        if (hours <= 0.0D) return;

        // Сутки = 24000 игровых тиков; реальных тиков на сутки = часы * 3600 * 20.
        dayCycleCarry += 24000.0D / (hours * 72000.0D);
        long step = (long) dayCycleCarry;
        if (step <= 0) return;

        dayCycleCarry -= step;
        for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
            if (!level.dimensionType().hasFixedTime()) level.setDayTime(level.getDayTime() + step);
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        // В integrated server новый мир может стартовать в той же JVM: logout-снимки
        // предыдущего сервера к нему не относятся.
        ru.liko.pjmbasemod.common.session.PlayerReconnectService.clear();
        ru.liko.pjmbasemod.common.maprestore.MapRestoreService.resetRuntimeState();
        ru.liko.pjmbasemod.common.squad.SquadManager.clearLeaderKitTimers();
        PjmActionLogger.instance().start();
        if (Config.getDayCycleRealHours() > 0.0D) {
            // Иначе ваниль крутила бы время параллельно с нашим шагом.
            event.getServer().getGameRules()
                    .getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)
                    .set(false, event.getServer());
        }
        ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier.reload(event.getServer());
        VehicleRegistry.get().reload();
        ru.liko.pjmbasemod.common.kit.KitRegistry.get().reload();
        RoleLimitRegistry.get().reload();
        InventoryLimitRegistry.get().reload();
        SkinRegistry.get().reload();
        RankService.onServerStarted(event.getServer());
        ru.liko.pjmbasemod.common.missile.MissileRegistry.get().reload();
        ru.liko.pjmbasemod.common.match.ScenarioRegistry.get().reload();
        ru.liko.pjmbasemod.common.backend.BackendClient.onServerStarted(event.getServer());

        List<? extends String> commands = Config.getStartupCommands();
        if (commands.isEmpty()) return;

        var server = event.getServer();
        var source = server.createCommandSourceStack().withSuppressedOutput();
        var dispatcher = server.getCommands().getDispatcher();
        int executed = 0;

        for (String raw : commands) {
            String command = raw.trim();
            if (command.startsWith("/")) command = command.substring(1);
            if (command.isBlank()) continue;

            try {
                dispatcher.execute(command, source);
                executed++;
            } catch (Exception e) {
                Pjmbasemod.LOGGER.error("Failed to execute startup command from config: {}", raw, e);
            }
        }

        Pjmbasemod.LOGGER.info("PJM-BaseMod: executed {} startup command(s) from config.", executed);
    }

    private static void disableHunger(ServerPlayer player) {
        FoodData food = player.getFoodData();
        food.setFoodLevel(20);
        food.setSaturation(0.0F);
        food.setExhaustion(0.0F);
    }
}
