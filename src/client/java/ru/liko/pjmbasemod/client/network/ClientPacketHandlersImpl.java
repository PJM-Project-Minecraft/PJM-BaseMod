package ru.liko.pjmbasemod.client.network;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import ru.liko.pjmbasemod.client.chat.ClientChatModeState;
import ru.liko.pjmbasemod.client.faction.ClientFactionCommanderState;
import ru.liko.pjmbasemod.client.faction.ClientFactionOrderState;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.gui.overlay.RankHudOverlay;
import ru.liko.pjmbasemod.client.gui.screen.FactionInviteScreen;
import ru.liko.pjmbasemod.client.gui.screen.FactionSelectionScreen;
import ru.liko.pjmbasemod.client.gui.screen.GarageScreen;
import ru.liko.pjmbasemod.client.gui.screen.DeploymentMapScreen;
import ru.liko.pjmbasemod.client.gui.screen.ModerationScreen;
import ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen;
import ru.liko.pjmbasemod.client.gui.screen.ReportAdminScreen;
import ru.liko.pjmbasemod.client.gui.screen.ReportScreen;
import ru.liko.pjmbasemod.common.network.packet.OpenReportsPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenWelcomeGuidePacket;
import ru.liko.pjmbasemod.common.network.packet.PlayerReportThreadPacket;
import ru.liko.pjmbasemod.common.network.packet.ReportSyncPacket;
import ru.liko.pjmbasemod.client.gui.screen.WelcomeGuideScreen;
import ru.liko.pjmbasemod.client.config.ClientHudConfig;
import ru.liko.pjmbasemod.client.customization.ClientSkinState;
import ru.liko.pjmbasemod.client.inventory.LockedSlotsClientState;
import ru.liko.pjmbasemod.client.moderation.ClientModerationState;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.client.customization.PlayerSkinClientCache;
import ru.liko.pjmbasemod.common.network.packet.HudConfigPacket;
import ru.liko.pjmbasemod.common.network.packet.PlayerSkinSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.SkinSelectionSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.FactionOrderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.LockedSlotsPacket;
import ru.liko.pjmbasemod.common.network.packet.GarageSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionInvitePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenFactionSelectionPacket;
import ru.liko.pjmbasemod.common.network.packet.OpenGaragePacket;
import ru.liko.pjmbasemod.common.network.packet.OpenModerationPacket;
import ru.liko.pjmbasemod.common.network.packet.ModerationSyncPacket;
import ru.liko.pjmbasemod.client.gui.overlay.NotificationOverlay;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.client.rank.ClientRankState;
import ru.liko.pjmbasemod.client.radio.RadioManager;
import ru.liko.pjmbasemod.client.role.ClientRoleState;
import ru.liko.pjmbasemod.client.visual.ClientWarVisualState;
import ru.liko.pjmbasemod.common.network.ClientPacketProxy;
import ru.liko.pjmbasemod.common.network.packet.FactionCommanderSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.NotificationPacket;
import ru.liko.pjmbasemod.common.network.packet.DeathScreenPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;
import ru.liko.pjmbasemod.client.gui.screen.PjmDeathScreen;
import ru.liko.pjmbasemod.common.network.packet.CapturePointMapSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.CapturePointHudPacket;
import ru.liko.pjmbasemod.common.network.packet.RadioEventPacket;
import ru.liko.pjmbasemod.common.network.packet.RankSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.RankXpPacket;
import ru.liko.pjmbasemod.common.network.packet.RoleSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.SyncPjmDataPacket;
import ru.liko.pjmbasemod.common.network.packet.WarVisualSyncPacket;
import ru.liko.pjmbasemod.common.match.MatchLifecycleRules;

public final class ClientPacketHandlersImpl implements ClientPacketProxy {

    @Override
    public void knockdownSelf(ru.liko.pjmbasemod.common.network.packet.KnockdownSelfPacket payload) {
        ru.liko.pjmbasemod.client.knockdown.ClientKnockdownState.replaceSelf(payload);
    }

    @Override
    public void knockdownMarkers(ru.liko.pjmbasemod.common.network.packet.KnockdownMarkerPacket payload) {
        ru.liko.pjmbasemod.client.knockdown.ClientKnockdownState.replaceMarkers(payload);
    }

    @Override
    public void knockdownReviver(ru.liko.pjmbasemod.common.network.packet.KnockdownReviverPacket payload) {
        ru.liko.pjmbasemod.client.knockdown.ClientKnockdownState.replaceReviver(payload);
    }

    @Override
    public void syncPlayerData(SyncPjmDataPacket payload) {
        var localPlayer = Minecraft.getInstance().player;
        if (localPlayer != null && payload.playerId().equals(localPlayer.getUUID())) {
            ClientChatModeState.setMode(payload.chatModeEnum());
        }
    }

    @Override
    public void notification(NotificationPacket payload) {
        NotificationOverlay.show(payload.title(), payload.subtitle(), null, payload.color(), payload.durationMs());
    }

    @Override
    public void radioEvent(RadioEventPacket payload) {
        if (payload.isStart()) {
            RadioManager.get().onTeammateStartRadio(payload.senderId(), payload.channel());
        } else {
            RadioManager.get().onTeammateStopRadio(payload.senderId());
        }
    }

    @Override
    public void adminRadioSync(ru.liko.pjmbasemod.common.network.packet.AdminRadioSyncPacket payload) {
        ru.liko.pjmbasemod.client.radio.ClientAdminRadioState.update(payload);
    }

    @Override
    public void squadSync(ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket payload) {
        ru.liko.pjmbasemod.client.squad.ClientSquadState.update(payload);
    }

    @Override
    public void openGarage(OpenGaragePacket payload) {
        GarageScreen.open(payload.snapshot());
    }

    @Override
    public void garageSync(GarageSyncPacket payload) {
        // Только обновление уже открытого экрана. Открывает гараж исключительно OpenGaragePacket:
        // sync прилетает и по завершении сборки техники, а он игрока в бою не спрашивает.
        if (Minecraft.getInstance().screen instanceof GarageScreen screen) {
            screen.updateSnapshot(payload.snapshot());
        }
    }

    @Override
    public void openStoreOptions(ru.liko.pjmbasemod.common.network.packet.StoreOptionsPacket payload) {
        if (Minecraft.getInstance().screen instanceof GarageScreen screen) {
            screen.showStoreOptions(payload.options());
        }
    }

    @Override
    public void openSpawnPointOptions(ru.liko.pjmbasemod.common.network.packet.SpawnPointOptionsPacket payload) {
        if (Minecraft.getInstance().screen instanceof GarageScreen screen) {
            screen.showSpawnOptions(payload.instanceId(), payload.points());
        }
    }

    @Override
    public void rankSync(RankSyncPacket payload) {
        ClientRankState.update(payload);
    }

    @Override
    public void rankXp(RankXpPacket payload) {
        ClientRankState.update(payload);
        if (!payload.enabled()) return;

        if (payload.showXpPopups()) {
            RankHudOverlay.showDelta(payload.delta(), payload.reason(), payload.accentColor(), payload.score());
        }

        if (payload.rankChanged()) {
            String title = payload.promoted() ? "Повышение" : "Понижение";
            String subtitle = "Новое звание: " + payload.displayName();
            NotificationOverlay.show(Component.literal(title), Component.literal(subtitle),
                    RankHudOverlay.icon(payload.icon()), payload.accentColor(), 3500L);
            if (payload.promoted()) {
                PjmUiSounds.playPromoted();
            }
        }
    }

    @Override
    public void roleSync(RoleSyncPacket payload) {
        var localPlayer = Minecraft.getInstance().player;
        if (localPlayer != null && payload.playerId().equals(localPlayer.getUUID())) {
            ClientRoleState.update(payload);
        }
    }

    @Override
    public String currentRoleId() {
        return ClientRoleState.currentRole();
    }

    @Override
    public void factionCommanderSync(FactionCommanderSyncPacket payload) {
        var localPlayer = Minecraft.getInstance().player;
        if (localPlayer != null && payload.playerId().equals(localPlayer.getUUID())) {
            ClientFactionCommanderState.update(payload);
        }
    }

    @Override
    public void openFactionSelection(OpenFactionSelectionPacket payload) {
        FactionSelectionScreen.open(payload.snapshot());
    }

    @Override
    public void openFactionInvite(OpenFactionInvitePacket payload) {
        FactionInviteScreen.open(payload);
    }

    @Override
    public void factionOrderSync(FactionOrderSyncPacket payload) {
        ClientFactionOrderState.update(payload);
    }

    @Override
    public void openModeration(OpenModerationPacket payload) {
        ModerationScreen.open(payload.snapshot());
    }

    @Override
    public void moderationSync(ModerationSyncPacket payload) {
        ClientModerationState.update(payload.snapshot());
        if (Minecraft.getInstance().screen instanceof ModerationScreen screen) {
            screen.updateSnapshot(payload.snapshot());
        }
    }

    @Override
    public void openReports(OpenReportsPacket payload) {
        ReportAdminScreen.open(payload.snapshot());
    }

    @Override
    public void reportSync(ReportSyncPacket payload) {
        if (Minecraft.getInstance().screen instanceof ReportAdminScreen screen) {
            screen.updateSnapshot(payload.snapshot());
        }
    }

    @Override
    public void playerReportThread(PlayerReportThreadPacket payload) {
        if (Minecraft.getInstance().screen instanceof ReportScreen screen) {
            screen.updateThread(payload.thread());
        } else {
            ReportScreen.open(payload.thread());
        }
    }

    @Override
    public void capturePointMapSync(CapturePointMapSyncPacket payload) {
        ClientCapturePointState.updateMap(payload);
    }

    @Override
    public void capturePointHud(CapturePointHudPacket payload) {
        ClientCapturePointState.updateHud(payload);
    }

    @Override
    public void baseZoneMapSync(ru.liko.pjmbasemod.common.network.packet.BaseZoneMapSyncPacket payload) {
        ru.liko.pjmbasemod.client.basezone.ClientBaseZoneState.update(payload);
    }

    @Override
    public void deploymentMarkerSync(ru.liko.pjmbasemod.common.network.packet.DeploymentMarkerSyncPacket payload) {
        ru.liko.pjmbasemod.client.deploy.ClientDeploymentState.update(payload);
    }

    @Override
    public void constructionPlacementResult(ru.liko.pjmbasemod.common.network.packet.ConstructionPlacementResultPacket payload) {
        ru.liko.pjmbasemod.client.construction.PlacementController.acceptResult(payload);
    }

    @Override
    public void constructionZoneSync(ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket payload) {
        ru.liko.pjmbasemod.client.construction.ClientConstructionZoneState.update(payload);
    }

    @Override
    public void rallyMenuStatus(ru.liko.pjmbasemod.common.network.packet.RallyMenuStatusPacket payload) {
        ru.liko.pjmbasemod.client.rally.ClientRallyMenuState.update(
                payload.placementCooldownSeconds(), payload.buildZoneRadius());
    }

    @Override
    public void mapTrackSync(ru.liko.pjmbasemod.common.network.packet.MapTrackSyncPacket payload) {
        ru.liko.pjmbasemod.client.maptrack.ClientMapTrackState.update(payload);
    }

    @Override
    public void mapMarkerSync(ru.liko.pjmbasemod.common.network.packet.MapMarkerSyncPacket payload) {
        ru.liko.pjmbasemod.client.mapmarker.ClientMapMarkerState.update(payload);
    }

    @Override
    public void missileCatalogSync(ru.liko.pjmbasemod.common.network.packet.MissileCatalogSyncPacket payload) {
        ru.liko.pjmbasemod.client.missile.ClientMissileState.update(payload);
    }

    @Override
    public void missileAudioSync(ru.liko.pjmbasemod.common.network.packet.MissileAudioSyncPacket payload) {
        ru.liko.pjmbasemod.client.missile.MissileSoundController.handleSync(payload);
        ru.liko.pjmbasemod.client.missile.DistantMissileRenderer.handleSync(payload);
    }

    @Override
    public void missileImpact(ru.liko.pjmbasemod.common.network.packet.MissileImpactPacket payload) {
        ru.liko.pjmbasemod.client.missile.ClientMissileState.addImpact(payload);
    }

    @Override
    public void missileAlert(ru.liko.pjmbasemod.common.network.packet.MissileAlertPacket payload) {
        ru.liko.pjmbasemod.client.missile.ClientMissileState.addAlert(payload);
    }

    @Override
    public void missileTrack(ru.liko.pjmbasemod.common.network.packet.MissileTrackPacket payload) {
        ru.liko.pjmbasemod.client.missile.ClientMissileState.updateTrack(payload);
    }

    @Override
    public void staminaSync(ru.liko.pjmbasemod.common.network.packet.StaminaSyncPacket payload) {
        ru.liko.pjmbasemod.client.stamina.ClientStaminaState.update(payload);
    }

    @Override
    public void vaultAnimation(ru.liko.pjmbasemod.common.network.packet.VaultAnimationPacket payload) {
        ru.liko.pjmbasemod.client.parkour.VaultClient.startAnimation(payload);
    }

    @Override
    public void kitMenuAvailability(
            ru.liko.pjmbasemod.common.network.packet.KitMenuAvailabilityPacket payload) {
        ru.liko.pjmbasemod.client.kit.ClientKitState.setMenuAvailable(payload.available());
    }

    @Override
    public void lockedSlots(LockedSlotsPacket payload) {
        LockedSlotsClientState.apply(payload);
    }

    @Override
    public void playerSkinSync(PlayerSkinSyncPacket payload) {
        PlayerSkinClientCache.put(payload.playerId(), payload.skinId());
    }

    @Override
    public void skinSelectionSync(SkinSelectionSyncPacket payload) {
        ClientSkinState.update(payload);
    }

    @Override
    public void hudConfig(HudConfigPacket payload) {
        ClientHudConfig.update(payload);
    }

    @Override
    public void warVisualSync(WarVisualSyncPacket payload) {
        ClientWarVisualState.update(payload);
    }

    @Override
    public void openWelcomeGuide(OpenWelcomeGuidePacket payload) {
        // Не открываем поверх экрана выбора фракции — ждём, пока игрок войдёт в мир
        // (см. ClientEvents.onClientTick: открытие, когда mc.screen == null).
        WelcomeGuideScreen.requestOpen();
    }

    @Override
    public void deathScreen(DeathScreenPacket payload) {
        Minecraft mc = Minecraft.getInstance();
        if (MatchLifecycleRules.suppressDeathScreen(ClientMatchState.phase(),
                mc.screen instanceof MatchResultsScreen)) return;

        PjmDeathScreen.trigger(payload.message(), payload.icon(), payload.vehicleId(), payload.distance(),
                payload.baseDelaySeconds(), payload.radioDelaySeconds());
        // Резкий кат в чёрное сразу в момент смерти: не ждём ванильный
        // ClientboundPlayerCombatKillPacket (он приходит позже и мир успевает мелькнуть).
        mc.execute(() -> {
            if (mc.player != null && mc.level != null && !mc.level.getLevelData().isHardcore()
                    && !(mc.screen instanceof PjmDeathScreen)
                    && !MatchLifecycleRules.suppressDeathScreen(ClientMatchState.phase(),
                            mc.screen instanceof MatchResultsScreen)) {
                mc.setScreen(new PjmDeathScreen());
            }
        });
    }

    @Override
    public void deploymentOptions(DeploymentOptionsPacket payload) {
        PjmDeathScreen.setDeploymentOptions(payload.entries());
    }

    @Override
    public void deploymentRejected(
            ru.liko.pjmbasemod.common.network.packet.DeploymentRejectedPacket payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof DeploymentMapScreen screen) {
            screen.showRejected(payload.message());
        }
    }

    @Override
    public void openKit(ru.liko.pjmbasemod.common.network.packet.OpenKitPacket payload) {
        ru.liko.pjmbasemod.client.kit.ClientKitState.update(payload.snapshot());
        Minecraft.getInstance().setScreen(new ru.liko.pjmbasemod.client.gui.screen.KitScreen());
    }

    @Override
    public void kitSync(ru.liko.pjmbasemod.common.network.packet.KitSyncPacket payload) {
        ru.liko.pjmbasemod.client.kit.ClientKitState.update(payload.snapshot());
    }

    @Override
    public void kitAdminSync(ru.liko.pjmbasemod.common.network.packet.KitAdminSyncPacket payload) {
        ru.liko.pjmbasemod.client.gui.screen.KitAdminScreen.openOrUpdate(payload.snapshot());
    }

    @Override
    public void matchSync(ru.liko.pjmbasemod.common.network.packet.MatchSyncPacket payload) {
        ru.liko.pjmbasemod.client.match.ClientMatchState.update(payload);
    }

    @Override
    public void matchResults(ru.liko.pjmbasemod.common.network.packet.MatchResultsPacket payload) {
        Minecraft.getInstance().setScreen(new MatchResultsScreen(payload));
    }

    @Override
    public void matchVoteSync(ru.liko.pjmbasemod.common.network.packet.MatchVoteSyncPacket payload) {
        // Голоса нужны единственному экрану, отдельного state-класса заводить не за чем.
        if (net.minecraft.client.Minecraft.getInstance().screen
                instanceof ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen screen) {
            screen.onVoteSync(payload);
        }
    }
}
