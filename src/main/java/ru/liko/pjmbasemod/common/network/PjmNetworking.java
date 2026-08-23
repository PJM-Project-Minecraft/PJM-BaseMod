package ru.liko.pjmbasemod.common.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.faction.FactionMenuService;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.garage.GarageManager;
import ru.liko.pjmbasemod.common.network.handler.ServerPacketHandlers;
import ru.liko.pjmbasemod.common.network.packet.*;
import ru.liko.pjmbasemod.common.report.ReportManager;

public final class PjmNetworking {

    // 125 — WarVisualSyncPacket: сервер управляет глобальной военной цветокоррекцией клиентов.
    // 124 — объединены общий placement/строительные зоны и server-authoritative knockdown.
    // 123 — ветки строительства и нокдауна независимо изменили состав пакетов.
    // 117 — MedkitUsePacket: серверно проверяемое удержание ЛКМ при лечении союзника.
    // 116 — RallyMenuStatusPacket: КД постановки в радиальном меню.
    // 115 — RallyPlacementHintPacket несёт точную координату, а не центр блока.
    // 114 — RallyPlacementHintPacket: клиентский наземный круг подходящего места для ралли.
    // 122 — контекстный interaction-пейлоад перенесён в PJM-API вместе с общим движком.
    // 112 — направление перелаза зависит от движения, поворот камеры остаётся клиентским.
    // 111 — точка хвата за ближайшую верхнюю грань и камера на визуальной голове.

    // 121 — объединены PlaceAmmoPalletPacket из Forgejo и локальные изменения протокола 118-120.
    // 120 — MapTrackSyncPacket помечает командира фракции и лидеров отрядов для карты.
    // 119 — VaultAnimationPacket несёт startGameTime для коррекции dedicated-server latency.
    // 118 — выбор фракции без роли: SubmitFactionSelectionPacket сокращён, а TeamEntry теперь
    //       несёт онлайн и блокировку Reforger-балансом вместо списка ролей.
    // 110 — залаз на уступ 1.5-2 блока + точная траектория плавной камеры от первого лица.
    // 109 — опорная рука удерживает точку ограды при переносе корпуса вперёд.
    // 108 — перелаз: дальность опорной руки синхронизируется по геометрии ограды.
    // 107 — перелаз: синхронизированы длительность и сторона переноса ног.
    // 106 — серверный перелаз через забор: VaultRequestPacket / VaultAnimationPacket.
    // 105 — Loadout несёт список одновременно выбранных предметов специалиста.
    // 104 — DeploymentRejectedPacket оставляет игрока на карте, если точка уже недоступна.
    // 103 — удалён VaultRequestPacket вместе с механикой перелаза.
    // 102 — MatchSyncPacket несёт счёт всех игроков онлайн для таблицы TAB.
    // 101 — админский выбор радиосети и серверно проверяемый перелаз.
    // 100 — удалены подсистема serverevent и встроенная web-панель.
    // 99 — CapturePointHudPacket несёт секундомер текущей стадии захвата точки.
    // 98 — RemoveRallyPacket: лидер снимает точку сбора из radial-меню.
    // 97 — KitSnapshot.GearView несёт NBT снаряжения для точного предпросмотра (цвет Warborn).
    // 93 — голосование за сценарий следующего раунда: MatchResultsPacket.candidates,
    //      MatchVotePacket (C→S), MatchVoteSyncPacket (S→C).
    // 91 — слиты спавн-сеть и раундовые сценарии: обе ветки независимо дошли до своих
    //      87-90, состав пакетов объединён, поэтому версия поднята выше обеих.
    // 90 — MatchSyncPacket несёт сценарий, режим, роль в Invasion и личный счёт получателя.
    // 89 — гараж на тикетах: GarageSnapshot.DefEntry.ticketCost вместо списка CostView.
    // 88 — плашка «+N ОЧКОВ»: RankXpPacket.score (дельта ушла в счёт раунда, а не в XP).
    // 87 — шаг «Отряд» в мастере выбора: FactionSelectionSnapshot.TeamEntry несёт отряды
    //      фракции, SubmitFactionSelectionPacket — выбранный отряд, FactionCommanderSyncPacket —
    //      остаток кулдауна переизбрания (кнопка «Заявиться» в экране отрядов).
    // 86 — итоги раунда: MatchResultsPacket (личный счёт, статистика, лестница званий).
    //      Со стороны спавн-сети в 91 вошли: PlaceRallyPacket (C→S, точки сбора отрядов)
    //      и замена RadioSpawnList/RadioCarrierSync/RadioSpawnSelect на
    //      DeploymentOptions/DeploymentMarkerSync/DeploymentSelect с тегом источника.
    // 84 — выборы командира: FactionCommanderSyncPacket несёт состояние выборов своей
    //      фракции (ник командира, кандидаты в порядке заявок, остаток окна голосования).
    // 83 — вырезаны заместители, заявки на снабжение и экран управления фракцией:
    //      удалены Open/Sync/RequestFactionManagement и ManageFaction Role/Deputy/Invite/Kick/Supply,
    //      FactionCommanderSyncPacket несёт canCommand вместо canManage.
    // 82 — вырезана гауптвахта: удалён ManageFactionBrigPacket,
    //      FactionManagementSnapshot больше не несёт список сидящих.
    // 81 — слиты киты и раундовые матчи: обе ветки независимо дошли до своих 77-80,
    //      состав пакетов объединён, поэтому версия поднята выше обеих.
    // 80 — обязательные предметы класса в KitAdminSnapshot (ветка китов).
    // 79 — раундовые матчи: MatchSyncPacket, удалён CampaignSyncPacket,
    //      флаг выбывания фракции в FactionSelectionSnapshot.TeamEntry.eliminated.
    // 77 — серверный флаг доступности HUD-подсказки меню кита.
    // 75 — пулы снаряжения в снимке редактора (KitAdminSnapshot.gearSlots/gear).
    // 74 — снаряжение в снимке кита (KitSnapshot.gear) и роль в KitApplyPacket.
    // 73 — самовыбор роли на экране кита (KitSelectRolePacket).
    // 72 — система китов (RequestKit/OpenKit/KitApply/KitSync/KitAdmin*).
    // 71 — вырезаны склад и обучение (Warehouse*/Tutorial*/Quartermaster*/Withdraw/Deposit).
    public static final String VERSION = "125";

    private static ClientPacketProxy CLIENT = ClientPacketProxy.NOOP;

    private PjmNetworking() {}

    public static void setClientProxy(ClientPacketProxy proxy) {
        CLIENT = proxy == null ? ClientPacketProxy.NOOP : proxy;
    }

    public static ClientPacketProxy client() { return CLIENT; }

    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar(Pjmbasemod.MODID).versioned(VERSION).optional();

        // ===== Client → Server =====
        r.playToServer(ChangeChatModePacket.TYPE,      ChangeChatModePacket.STREAM_CODEC,      (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleChangeChatMode(p, (ServerPlayer) ctx.player())));
        r.playToServer(SelectCustomizationPacket.TYPE, SelectCustomizationPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleSelectCustomization(p, (ServerPlayer) ctx.player())));
        r.playToServer(RadioSwitchPacket.TYPE,         RadioSwitchPacket.STREAM_CODEC,         (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleRadioSwitch(p, (ServerPlayer) ctx.player())));
        r.playToServer(AdminRadioSelectPacket.TYPE,    AdminRadioSelectPacket.STREAM_CODEC,    (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleAdminRadioSelect(p, (ServerPlayer) ctx.player())));
        r.playToServer(SquadActionPacket.TYPE,         SquadActionPacket.STREAM_CODEC,         (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleSquadAction(p, (ServerPlayer) ctx.player())));
        r.playToServer(CraftVehiclePacket.TYPE,        CraftVehiclePacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleCraft((ServerPlayer) ctx.player(), p.defId())));
        r.playToServer(SpawnVehiclePacket.TYPE,        SpawnVehiclePacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleSpawn((ServerPlayer) ctx.player(), p.instanceId())));
        r.playToServer(StoreVehiclePacket.TYPE,        StoreVehiclePacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleStore((ServerPlayer) ctx.player())));
        r.playToServer(StoreSelectedPacket.TYPE,       StoreSelectedPacket.STREAM_CODEC,       (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleStoreSelected((ServerPlayer) ctx.player(), p.entityId())));
        r.playToServer(SpawnAtPointPacket.TYPE,        SpawnAtPointPacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleSpawnAtPoint((ServerPlayer) ctx.player(), p.instanceId(), p.index())));
        r.playToServer(RecycleVehiclePacket.TYPE,      RecycleVehiclePacket.STREAM_CODEC,      (p, ctx) -> ctx.enqueueWork(() -> GarageManager.handleRecycle((ServerPlayer) ctx.player(), p.instanceId())));
        r.playToServer(SelectRolePacket.TYPE,          SelectRolePacket.STREAM_CODEC,          (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleSelectRole(p, (ServerPlayer) ctx.player())));
        r.playToServer(EnterVehicleSeatPacket.TYPE,    EnterVehicleSeatPacket.STREAM_CODEC,    (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.compat.SbwVehicleSeats.handleEnterSeat((ServerPlayer) ctx.player(), p.vehicleId(), p.seat())));
        r.playToServer(SubmitFactionSelectionPacket.TYPE, SubmitFactionSelectionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleSubmitFactionSelection(p, (ServerPlayer) ctx.player())));
        r.playToServer(FactionInviteResponsePacket.TYPE, FactionInviteResponsePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> FactionMenuService.handleInviteResponse((ServerPlayer) ctx.player(), p.teamId(), p.accept())));
        r.playToServer(SetFactionOrderPacket.TYPE,     SetFactionOrderPacket.STREAM_CODEC,     (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleSetFactionOrder(p, (ServerPlayer) ctx.player())));
        r.playToServer(RequestModerationPacket.TYPE,   RequestModerationPacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleRequestModeration(p, (ServerPlayer) ctx.player())));
        r.playToServer(ModerationActionPacket.TYPE,    ModerationActionPacket.STREAM_CODEC,    (p, ctx) -> ctx.enqueueWork(() -> ServerPacketHandlers.handleModerationAction(p, (ServerPlayer) ctx.player())));
        r.playToServer(CapturePointEditorActionPacket.TYPE, CapturePointEditorActionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.capturepoint.CapturePointManager.handleEditorAction(p, (ServerPlayer) ctx.player())));
        r.playToServer(DeployToRadioPacket.TYPE,       DeployToRadioPacket.STREAM_CODEC,       (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.radiospawn.RadioSpawnManager.handleDeploy((ServerPlayer) ctx.player(), p.carrierId())));
        r.playToServer(DeploymentSelectPacket.TYPE, DeploymentSelectPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.deploy.DeploymentService.select((ServerPlayer) ctx.player(), ru.liko.pjmbasemod.common.deploy.DeploymentKind.byId(p.kind()), p.id())));
        r.playToServer(SubmitReportPacket.TYPE,        SubmitReportPacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> ReportManager.submit((ServerPlayer) ctx.player(), p.category(), p.text())));
        r.playToServer(RequestReportsPacket.TYPE,      RequestReportsPacket.STREAM_CODEC,      (p, ctx) -> ctx.enqueueWork(() -> ReportManager.openAdmin((ServerPlayer) ctx.player())));
        r.playToServer(ReportActionPacket.TYPE,        ReportActionPacket.STREAM_CODEC,        (p, ctx) -> ctx.enqueueWork(() -> ReportManager.handleAction((ServerPlayer) ctx.player(), p.id(), p.action(), p.text())));
        r.playToServer(RequestMyReportPacket.TYPE,     RequestMyReportPacket.STREAM_CODEC,     (p, ctx) -> ctx.enqueueWork(() -> ReportManager.openMyReport((ServerPlayer) ctx.player())));
        r.playToServer(MapMarkerActionPacket.TYPE,     MapMarkerActionPacket.STREAM_CODEC,     (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.mapmarker.MapMarkerManager.handleAction((ServerPlayer) ctx.player(), p)));
        r.playToServer(MissileStrikeActionPacket.TYPE, MissileStrikeActionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.missile.MissileStrikeManager.handleAction((ServerPlayer) ctx.player(), p)));
        r.playToServer(RequestKitPacket.TYPE, RequestKitPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitManager.handleOpenRequest((ServerPlayer) ctx.player())));
        r.playToServer(KitApplyPacket.TYPE,   KitApplyPacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitManager.handleApply((ServerPlayer) ctx.player(), p.roleId(), p.loadout())));
        r.playToServer(KitAdminActionPacket.TYPE, KitAdminActionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitAdminService.handle((ServerPlayer) ctx.player(), p)));
        r.playToServer(KitSelectRolePacket.TYPE, KitSelectRolePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.kit.KitManager.handlePreviewRole((ServerPlayer) ctx.player(), p.roleId())));
        r.playToServer(ConstructionPlacePacket.TYPE, ConstructionPlacePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> {
            ServerPlayer player = (ServerPlayer) ctx.player();
            ru.liko.pjmbasemod.common.construction.PlacementKind kind =
                    ru.liko.pjmbasemod.common.construction.PlacementKind.byId(p.kind());
            ru.liko.pjmbasemod.common.construction.PlacementFailure failure = kind == null
                    ? ru.liko.pjmbasemod.common.construction.PlacementFailure.SERVER_REJECTED
                    : ru.liko.pjmbasemod.common.rally.RallyManager.handleConstructionPlace(
                            player, new ru.liko.pjmbasemod.common.construction.ConstructionCandidate(
                                    kind, new net.minecraft.world.phys.Vec3(p.x(), p.y(), p.z()), p.yaw()));
            PjmNetworking.sendToPlayer(player, new ConstructionPlacementResultPacket(
                    kind == null ? 255 : kind.id(),
                    failure == ru.liko.pjmbasemod.common.construction.PlacementFailure.NONE,
                    failure.id()));
        }));
        r.playToServer(RequestRallyMenuStatusPacket.TYPE, RequestRallyMenuStatusPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.rally.RallyManager.handleMenuStatus((ServerPlayer) ctx.player())));
        r.playToServer(RemoveRallyPacket.TYPE, RemoveRallyPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.rally.RallyManager.handleRemove((ServerPlayer) ctx.player())));
        r.playToServer(MedkitUsePacket.TYPE, MedkitUsePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.medkit.MedkitManager.handleAllyUse((ServerPlayer) ctx.player(), p.entityId(), p.active())));
        r.playToServer(MatchVotePacket.TYPE, MatchVotePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.match.MatchManager.vote((ServerPlayer) ctx.player(), p.scenarioId())));
        r.playToServer(VaultRequestPacket.TYPE, VaultRequestPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.parkour.VaultService.tryStart((ServerPlayer) ctx.player(), p.direction2d())));
        r.playToServer(KnockdownCallPacket.TYPE, KnockdownCallPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.knockdown.KnockdownManager.handleMedicCall((ServerPlayer) ctx.player())));
        r.playToServer(KnockdownRevivePacket.TYPE, KnockdownRevivePacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.knockdown.KnockdownManager.handleRevive(
                        (ServerPlayer) ctx.player(), p.bodyEntityId(), p.active())));
        r.playToServer(KnockdownSurrenderPacket.TYPE, KnockdownSurrenderPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ru.liko.pjmbasemod.common.knockdown.KnockdownManager.handleSurrender(
                        (ServerPlayer) ctx.player(), p.active())));

        // ===== Server → Client =====
        r.playToClient(SyncPjmDataPacket.TYPE,  SyncPjmDataPacket.STREAM_CODEC,  (p, ctx) -> ctx.enqueueWork(() -> CLIENT.syncPlayerData(p)));
        r.playToClient(NotificationPacket.TYPE, NotificationPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.notification(p)));
        r.playToClient(RadioEventPacket.TYPE,   RadioEventPacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> CLIENT.radioEvent(p)));
        r.playToClient(AdminRadioSyncPacket.TYPE, AdminRadioSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.adminRadioSync(p)));
        r.playToClient(SquadSyncPacket.TYPE,    SquadSyncPacket.STREAM_CODEC,    (p, ctx) -> ctx.enqueueWork(() -> CLIENT.squadSync(p)));
        r.playToClient(OpenGaragePacket.TYPE,   OpenGaragePacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openGarage(p)));
        r.playToClient(GarageSyncPacket.TYPE,   GarageSyncPacket.STREAM_CODEC,   (p, ctx) -> ctx.enqueueWork(() -> CLIENT.garageSync(p)));
        r.playToClient(StoreOptionsPacket.TYPE, StoreOptionsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openStoreOptions(p)));
        r.playToClient(SpawnPointOptionsPacket.TYPE, SpawnPointOptionsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openSpawnPointOptions(p)));
        r.playToClient(RankSyncPacket.TYPE,     RankSyncPacket.STREAM_CODEC,     (p, ctx) -> ctx.enqueueWork(() -> CLIENT.rankSync(p)));
        r.playToClient(RankXpPacket.TYPE,       RankXpPacket.STREAM_CODEC,       (p, ctx) -> ctx.enqueueWork(() -> CLIENT.rankXp(p)));
        r.playToClient(RoleSyncPacket.TYPE,     RoleSyncPacket.STREAM_CODEC,     (p, ctx) -> ctx.enqueueWork(() -> CLIENT.roleSync(p)));
        r.playToClient(FactionCommanderSyncPacket.TYPE, FactionCommanderSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.factionCommanderSync(p)));
        r.playToClient(OpenFactionSelectionPacket.TYPE, OpenFactionSelectionPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openFactionSelection(p)));
        r.playToClient(OpenFactionInvitePacket.TYPE, OpenFactionInvitePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openFactionInvite(p)));
        r.playToClient(FactionOrderSyncPacket.TYPE, FactionOrderSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.factionOrderSync(p)));
        r.playToClient(LockedSlotsPacket.TYPE, LockedSlotsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.lockedSlots(p)));
        r.playToClient(PlayerSkinSyncPacket.TYPE, PlayerSkinSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.playerSkinSync(p)));
        r.playToClient(SkinSelectionSyncPacket.TYPE, SkinSelectionSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.skinSelectionSync(p)));
        r.playToClient(HudConfigPacket.TYPE, HudConfigPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.hudConfig(p)));
        r.playToClient(WarVisualSyncPacket.TYPE, WarVisualSyncPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.warVisualSync(p)));
        r.playToClient(OpenModerationPacket.TYPE, OpenModerationPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openModeration(p)));
        r.playToClient(ModerationSyncPacket.TYPE, ModerationSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.moderationSync(p)));
        r.playToClient(CapturePointMapSyncPacket.TYPE, CapturePointMapSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.capturePointMapSync(p)));
        r.playToClient(BaseZoneMapSyncPacket.TYPE, BaseZoneMapSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.baseZoneMapSync(p)));
        r.playToClient(MapTrackSyncPacket.TYPE, MapTrackSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.mapTrackSync(p)));
        r.playToClient(CapturePointHudPacket.TYPE, CapturePointHudPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.capturePointHud(p)));
        r.playToClient(OpenReportsPacket.TYPE, OpenReportsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openReports(p)));
        r.playToClient(ReportSyncPacket.TYPE, ReportSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.reportSync(p)));
        r.playToClient(PlayerReportThreadPacket.TYPE, PlayerReportThreadPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.playerReportThread(p)));
        r.playToClient(OpenWelcomeGuidePacket.TYPE, OpenWelcomeGuidePacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openWelcomeGuide(p)));
        r.playToClient(DeathScreenPacket.TYPE, DeathScreenPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deathScreen(p)));
        r.playToClient(MapMarkerSyncPacket.TYPE, MapMarkerSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.mapMarkerSync(p)));
        r.playToClient(MissileCatalogSyncPacket.TYPE, MissileCatalogSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.missileCatalogSync(p)));
        r.playToClient(MissileAudioSyncPacket.TYPE, MissileAudioSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.missileAudioSync(p)));
        r.playToClient(MissileImpactPacket.TYPE, MissileImpactPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.missileImpact(p)));
        r.playToClient(MissileAlertPacket.TYPE, MissileAlertPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.missileAlert(p)));
        r.playToClient(MissileTrackPacket.TYPE, MissileTrackPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.missileTrack(p)));
        r.playToClient(StaminaSyncPacket.TYPE, StaminaSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.staminaSync(p)));
        r.playToClient(VaultAnimationPacket.TYPE, VaultAnimationPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.vaultAnimation(p)));
        r.playToClient(OpenKitPacket.TYPE, OpenKitPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.openKit(p)));
        r.playToClient(KitSyncPacket.TYPE, KitSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.kitSync(p)));
        r.playToClient(KitAdminSyncPacket.TYPE, KitAdminSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.kitAdminSync(p)));
        r.playToClient(KitMenuAvailabilityPacket.TYPE, KitMenuAvailabilityPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.kitMenuAvailability(p)));
        r.playToClient(MatchSyncPacket.TYPE, MatchSyncPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.matchSync(p)));
        r.playToClient(MatchResultsPacket.TYPE, MatchResultsPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.matchResults(p)));
        r.playToClient(MatchVoteSyncPacket.TYPE, MatchVoteSyncPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.matchVoteSync(p)));
        r.playToClient(DeploymentOptionsPacket.TYPE, DeploymentOptionsPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deploymentOptions(p)));
        r.playToClient(DeploymentRejectedPacket.TYPE, DeploymentRejectedPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deploymentRejected(p)));
        r.playToClient(DeploymentMarkerSyncPacket.TYPE, DeploymentMarkerSyncPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.deploymentMarkerSync(p)));
        r.playToClient(ConstructionPlacementResultPacket.TYPE, ConstructionPlacementResultPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.constructionPlacementResult(p)));
        r.playToClient(ConstructionZoneSyncPacket.TYPE, ConstructionZoneSyncPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.constructionZoneSync(p)));
        r.playToClient(RallyMenuStatusPacket.TYPE, RallyMenuStatusPacket.STREAM_CODEC, (p, ctx) -> ctx.enqueueWork(() -> CLIENT.rallyMenuStatus(p)));
        r.playToClient(KnockdownSelfPacket.TYPE, KnockdownSelfPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.knockdownSelf(p)));
        r.playToClient(KnockdownMarkerPacket.TYPE, KnockdownMarkerPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.knockdownMarkers(p)));
        r.playToClient(KnockdownReviverPacket.TYPE, KnockdownReviverPacket.STREAM_CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CLIENT.knockdownReviver(p)));

        Pjmbasemod.LOGGER.info("PJM-BaseMod: registered {} network payloads.", 96);
    }

    public static void sendToServer(CustomPacketPayload payload) {
        PacketDistributor.sendToServer(payload);
    }

    public static void sendToPlayer(ServerPlayer player, CustomPacketPayload payload) {
        PacketDistributor.sendToPlayer(player, payload);
    }

    /** Только клиентам, которые трекают сущность, и самому игроку-владельцу. */
    public static void sendToTrackingAndSelf(Entity entity, CustomPacketPayload payload) {
        if (entity == null) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity, payload);
    }

    public static void sendToAll(net.minecraft.server.MinecraftServer server, CustomPacketPayload payload) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(p, payload);
        }
    }

    public static void sendToTeam(net.minecraft.server.MinecraftServer server, String teamId, CustomPacketPayload payload) {
        if (server == null || teamId == null || teamId.isBlank()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (teamId.equals(Teams.resolvePlayerTeamId(p))) {
                PacketDistributor.sendToPlayer(p, payload);
            }
        }
    }
}
