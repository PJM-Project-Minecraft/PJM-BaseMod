package ru.liko.pjmbasemod.common.network;

import ru.liko.pjmbasemod.common.network.packet.MapMarkerSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.network.packet.FactionOrderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.HudConfigPacket;
import ru.liko.pjmbasemod.common.network.packet.GarageSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.LockedSlotsPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionInvitePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionSelectionPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenGaragePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenModerationPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenReportsPacket;
import ru.liko.pjmbasemod.common.network.packet.PlayerReportThreadPacket;
import ru.liko.pjmbasemod.common.network.packet.ReportSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.CapturePointMapSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.CapturePointHudPacket;
import ru.liko.pjmbasemod.common.network.packet.BaseZoneMapSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.DeathScreenPacket;
import ru.liko.pjmbasemod.common.network.packet.ModerationSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenWelcomeGuidePacket;
import ru.liko.pjmbasemod.common.network.packet.PlayerSkinSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.SkinSelectionSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.FactionCommanderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.RadioEventPacket;
import ru.liko.pjmbasemod.common.network.packet.RankSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.RankXpPacket;
import ru.liko.pjmbasemod.common.network.packet.RoleSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.SpawnPointOptionsPacket;
import ru.liko.pjmbasemod.common.network.packet.StoreOptionsPacket;
import ru.liko.pjmbasemod.common.network.packet.SyncPjmDataPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileAlertPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileAudioSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileCatalogSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileImpactPacket;
import ru.liko.pjmbasemod.common.network.packet.MissileTrackPacket;
import ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.RallyMenuStatusPacket;
import ru.liko.pjmbasemod.common.network.packet.WarVisualSyncPacket;

public interface ClientPacketProxy {

    ClientPacketProxy NOOP = new ClientPacketProxy() {};

    default void syncPlayerData(SyncPjmDataPacket payload) {}
    default void notification(NotificationPacket payload) {}
    default void radioEvent(RadioEventPacket payload) {}
    default void adminRadioSync(ru.liko.pjmbasemod.common.network.packet.AdminRadioSyncPacket payload) {}
    default void squadSync(ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket payload) {}
    default void openGarage(OpenGaragePacket payload) {}
    default void garageSync(GarageSyncPacket payload) {}
    default void openStoreOptions(StoreOptionsPacket payload) {}
    default void openSpawnPointOptions(SpawnPointOptionsPacket payload) {}
    default void rankSync(RankSyncPacket payload) {}
    default void rankXp(RankXpPacket payload) {}
    default void roleSync(RoleSyncPacket payload) {}
    default String currentRoleId() { return ""; }
    default void factionCommanderSync(FactionCommanderSyncPacket payload) {}

    default void openFactionSelection(OpenFactionSelectionPacket payload) {}
    default void openFactionInvite(OpenFactionInvitePacket payload) {}
    default void factionOrderSync(FactionOrderSyncPacket payload) {}
    default void lockedSlots(LockedSlotsPacket payload) {}
    default void playerSkinSync(PlayerSkinSyncPacket payload) {}
    default void skinSelectionSync(SkinSelectionSyncPacket payload) {}
    default void hudConfig(HudConfigPacket payload) {}
    default void warVisualSync(WarVisualSyncPacket payload) {}
    default void openModeration(OpenModerationPacket payload) {}
    default void moderationSync(ModerationSyncPacket payload) {}
    default void capturePointMapSync(CapturePointMapSyncPacket payload) {}
    default void capturePointHud(CapturePointHudPacket payload) {}
    default void baseZoneMapSync(BaseZoneMapSyncPacket payload) {}
    default void mapTrackSync(ru.liko.pjmbasemod.common.network.packet.MapTrackSyncPacket payload) {}
    default void openReports(OpenReportsPacket payload) {}
    default void reportSync(ReportSyncPacket payload) {}
    default void playerReportThread(PlayerReportThreadPacket payload) {}
    default void openWelcomeGuide(OpenWelcomeGuidePacket payload) {}
    default void deathScreen(DeathScreenPacket payload) {}
    default void mapMarkerSync(MapMarkerSyncPacket payload) {}
    default void missileCatalogSync(MissileCatalogSyncPacket payload) {}

    default void missileAudioSync(MissileAudioSyncPacket payload) {}

    default void missileImpact(MissileImpactPacket payload) {}

    default void missileAlert(MissileAlertPacket payload) {}

    /** Живой трек ракеты для карты (только своей команде). */
    default void missileTrack(MissileTrackPacket payload) {}

    /** Выносливость игрока для HUD и клиентского гейта бега/прыжка. */
    default void staminaSync(ru.liko.pjmbasemod.common.network.packet.StaminaSyncPacket payload) {}

    /** Запускает у клиентов короткую анимацию перелаза игрока. */
    default void vaultAnimation(ru.liko.pjmbasemod.common.network.packet.VaultAnimationPacket payload) {}

    /** Открыть экран снаряжения с присланным снимком. */
    default void openKit(ru.liko.pjmbasemod.common.network.packet.OpenKitPacket payload) {}

    /** Обновить уже открытый экран снаряжения. */
    default void kitSync(ru.liko.pjmbasemod.common.network.packet.KitSyncPacket payload) {}

    /** Показывать ли HUD-подсказку открытия меню кита. */
    default void kitMenuAvailability(
            ru.liko.pjmbasemod.common.network.packet.KitMenuAvailabilityPacket payload) {}

    /** Состояние редактора китов: открыть экран либо обновить уже открытый. */
    default void kitAdminSync(ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket payload) {}

    /** Снимок раундового матча (фаза, таймер, счёт фракций) для HUD. */
    default void matchSync(MatchSyncPacket payload) {}
    /** Итоги раунда: личный счёт, статистика и лестница званий. */
    default void matchResults(ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket payload) {}

    default void matchVoteSync(ru.liko.pjmbasemod.common.network.packet.MatchVoteSyncPacket payload) {}

    /** Варианты развёртывания на экран смерти. */
    default void deploymentOptions(ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket payload) {}

    /** Выбранная точка развёртывания успела стать недоступной. */
    default void deploymentRejected(
            ru.liko.pjmbasemod.common.network.packet.DeploymentRejectedPacket payload) {}

    /** Точки развёртывания своей команды для карты мира. */
    default void deploymentMarkerSync(ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket payload) {}

    /** Результат серверной проверки и создания placement-кандидата. */
    default void constructionPlacementResult(
            ru.liko.pjmbasemod.common.network.packet.ConstructionPlacementResultPacket payload) {}

    /** Зоны строительства ралли своей фракции. */
    default void constructionZoneSync(
            ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket payload) {}

    /** Остаток КД постановки для подписи в радиальном меню. */
    default void rallyMenuStatus(RallyMenuStatusPacket payload) {}

    default void knockdownSelf(ru.liko.pjmbasemod.common.network.packet.KnockdownSelfPacket payload) {}
    default void knockdownMarkers(ru.liko.pjmbasemod.common.network.packet.KnockdownMarkerPacket payload) {}
    default void knockdownReviver(ru.liko.pjmbasemod.common.network.packet.KnockdownReviverPacket payload) {}
}
