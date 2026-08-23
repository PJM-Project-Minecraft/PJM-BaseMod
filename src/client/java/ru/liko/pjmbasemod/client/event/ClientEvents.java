package ru.liko.pjmbasemod.client.event;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.chat.ClientChatModeState;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.client.faction.ClientFactionCommanderState;
import ru.liko.pjmbasemod.client.gui.RadialMenuScreen;
import ru.liko.pjmbasemod.client.gui.screen.DeploymentMapScreen;
import ru.liko.pjmbasemod.client.gui.screen.FieldGuideScreen;
import ru.liko.pjmbasemod.client.gui.screen.MatchResultsScreen;
import ru.liko.pjmbasemod.client.gui.screen.PjmDeathScreen;
import ru.liko.pjmbasemod.client.gui.screen.TacticalMainMenuScreen;
import ru.liko.pjmbasemod.client.gui.screen.TacticalPauseMenuScreen;
import ru.liko.pjmbasemod.client.input.ModKeyBindings;
import ru.liko.pjmbasemod.client.inventory.LockedSlotsClientState;
import ru.liko.pjmbasemod.client.match.ClientMatchState;
import ru.liko.pjmbasemod.client.medkit.MedkitClientController;
import ru.liko.pjmbasemod.client.radio.RadioManager;
import ru.liko.pjmbasemod.client.radio.VoiceChatActionBarHud;
import ru.liko.pjmbasemod.client.radio.VoiceChatBridge;
import ru.liko.pjmbasemod.client.role.ClientRoleState;
import ru.liko.pjmbasemod.common.chat.ChatMode;
import ru.liko.pjmbasemod.common.match.MatchLifecycleRules;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ChangeChatModePacket;
import ru.liko.pjmbasemod.common.network.packet.RequestModerationPacket;

@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class ClientEvents {

    private ClientEvents() {}

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide()
                || !(event.getEntity() instanceof ru.liko.pjmbasemod.common.entity.RallyEntity rally)) return;
        if (!ru.liko.pjmbasemod.common.rally.RallyAudioRules.hasAmbientSound(
                rally.isStandaloneAmmoPallet())) return;
        Minecraft.getInstance().getSoundManager().play(
                new ru.liko.pjmbasemod.client.rally.RallyAmbientSoundInstance(rally));
    }

    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        // Ни один путь возврата из дочерних экранов или после отключения
        // не должен показывать ванильное меню и его панораму.
        if (event.getNewScreen() instanceof TitleScreen) {
            event.setNewScreen(new TacticalMainMenuScreen());
        }
        // Замена ванильного ESC-меню паузы на tactical-стиль (с blur-фоном по миру).
        // Только когда showPauseMenu=true (само меню, не оверлей-«пауза» в singleplayer).
        if (event.getNewScreen() instanceof PauseScreen pause && pause.showsPauseMenu()) {
            event.setNewScreen(new TacticalPauseMenuScreen());
        }
        // Кинематографичный экран смерти вместо ванильного. В хардкоре не трогаем:
        // там кнопка «наблюдать» и своя логика выхода, ради которых не стоит городить ветку.
        if (event.getNewScreen() instanceof DeathScreen) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof PjmDeathScreen
                    || mc.screen instanceof DeploymentMapScreen
                    || MatchLifecycleRules.suppressDeathScreen(ClientMatchState.phase(),
                            mc.screen instanceof MatchResultsScreen)) {
                // Наш экран смерти/карта развёртывания уже открыты по DeathScreenPacket —
                // не пересоздаём, иначе сбросился бы прогресс кинематики/выбора. Итоги
                // также не перекрываем: vanilla death-пакет приходит позже пакета итогов.
                event.setCanceled(true);
            } else if (mc.level != null && !mc.level.getLevelData().isHardcore()) {
                event.setNewScreen(new PjmDeathScreen());
            }
        }
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        // Пиксельный курсор — глобально во всех GUI игры (как ресурс-пак), не только на экранах мода.
        ru.liko.pjmbasemod.client.gui.PjmCursor.applyDefault();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        MedkitClientController.reset(false);
        ru.liko.pjmbasemod.client.gui.overlay.HudOverlay.reset();
        ClientCapturePointState.reset();
        ClientFactionCommanderState.reset();
        ClientRoleState.reset();
        ru.liko.pjmbasemod.client.knockdown.ClientKnockdownState.reset();
        ru.liko.pjmbasemod.client.knockdown.KnockdownInputController.reset();
        ru.liko.pjmbasemod.client.squad.ClientSquadState.reset();
        RadioManager.get().reset();
        ru.liko.pjmbasemod.client.radio.ClientAdminRadioState.reset();
        LockedSlotsClientState.reset();
        ru.liko.pjmbasemod.client.gui.screen.WelcomeGuideScreen.reset();
        ru.liko.pjmbasemod.client.worldmap.WorldMapEngine.get().reset();
        ru.liko.pjmbasemod.client.basezone.ClientBaseZoneState.reset();
        ru.liko.pjmbasemod.client.worldmap.edit.CapturePointEditor.get().onLogout();
        ru.liko.pjmbasemod.client.deploy.ClientDeploymentState.reset();
        ru.liko.pjmbasemod.client.mapmarker.ClientMapMarkerState.reset();
        ru.liko.pjmbasemod.client.maptrack.ClientMapTrackState.reset();
        ru.liko.pjmbasemod.client.missile.ClientMissileState.reset();
        ru.liko.pjmbasemod.client.missile.MissileSoundController.reset();
        ru.liko.pjmbasemod.client.missile.DistantMissileRenderer.reset();
        ru.liko.pjmbasemod.client.construction.PlacementController.reset();
        ru.liko.pjmbasemod.client.construction.ClientConstructionZoneState.reset();
        ru.liko.pjmbasemod.client.rally.ClientRallyMenuState.reset();
        ru.liko.pjmbasemod.client.stamina.ClientStaminaState.reset();
        ru.liko.pjmbasemod.client.gui.overlay.StaminaHudOverlay.reset();
        ru.liko.pjmbasemod.client.kit.ClientKitState.reset();
        ru.liko.pjmbasemod.client.match.ClientMatchState.reset();
        ru.liko.pjmbasemod.client.visual.ClientWarVisualState.reset();
        ru.liko.pjmbasemod.trauma.client.overlay.ImmersiveHealthOverlay.resetPresentation();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        MedkitClientController.tick(mc);
        ru.liko.pjmbasemod.client.construction.PlacementController.tick(mc);
        ru.liko.pjmbasemod.client.knockdown.KnockdownInputController.tick(mc);
        if (mc.player == null) {
            VoiceChatActionBarHud.tick(mc);
            return;
        }

        RadioManager.get().tick();
        ru.liko.pjmbasemod.client.missile.MissileSoundController.tick(mc);
        ru.liko.pjmbasemod.client.missile.DistantMissileRenderer.tick(mc);
        VoiceChatActionBarHud.tick(mc);
        ru.liko.pjmbasemod.client.stamina.ClientStaminaState.enforce(mc);
        ru.liko.pjmbasemod.client.parkour.VaultClient.onClientTick(mc);

        // Скан мировой карты идёт всегда (и с открытым экраном карты) — до guard'а на mc.screen ниже.
        ru.liko.pjmbasemod.client.worldmap.WorldMapEngine.get().onClientTick(mc);

        // F1 (скрытие HUD) — только для OP. У обычных игроков сразу возвращаем HUD,
        // чтобы нельзя было спрятать интерфейс (уровень прав синкается с сервера).
        if (mc.options.hideGui && !mc.player.hasPermissions(2)) {
            mc.options.hideGui = false;
        }
        // Состояние диспетчера переживает смену мира/сервера: если OP включил F3+B раньше,
        // на сервере без прав хитбоксы должны погаснуть сразу, а не после следующего нажатия.
        if (!mc.player.hasPermissions(2)
                && mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            mc.getEntityRenderDispatcher().setRenderHitBoxes(false);
        }

        // Руководство по серверу открываем только когда игрок реально в мире (не поверх
        // экрана выбора фракции, который FactionMenuService держит открытым до выбора).
        if (mc.screen == null && ru.liko.pjmbasemod.client.gui.screen.WelcomeGuideScreen.consumePending()) {
            mc.setScreen(new ru.liko.pjmbasemod.client.gui.screen.WelcomeGuideScreen());
            return;
        }

        if (mc.screen != null) return;

        while (ModKeyBindings.OPEN_RADIAL_MENU.consumeClick()) {
            mc.setScreen(new RadialMenuScreen(mc.player));
        }
        while (ModKeyBindings.CYCLE_CHAT_MODE.consumeClick()) {
            ChatMode m = ClientChatModeState.cycle();
            PjmNetworking.sendToServer(ChangeChatModePacket.setMode(m));
        }
        while (ModKeyBindings.OPEN_MODERATION.consumeClick()) {
            PjmNetworking.sendToServer(RequestModerationPacket.INSTANCE);
        }
        while (ModKeyBindings.OPEN_WORLD_MAP.consumeClick()) {
            mc.setScreen(new ru.liko.pjmbasemod.client.worldmap.gui.MapScreen());
        }
        while (ModKeyBindings.OPEN_KIT.consumeClick()) {
            // Экран открывает сервер после проверки зоны базы — клиент только просит.
            PjmNetworking.sendToServer(ru.liko.pjmbasemod.common.network.packet.RequestKitPacket.INSTANCE);
        }
        while (ModKeyBindings.OPEN_FIELD_GUIDE.consumeClick()) {
            mc.setScreen(new FieldGuideScreen());
        }
    }

    @SubscribeEvent
    public static void onKeyInput(InputEvent.Key event) {
        VoiceChatBridge.enforceIfActive();
        Minecraft mc = Minecraft.getInstance();
        ru.liko.pjmbasemod.client.parkour.VaultClient.onKeyInput(
                mc, event.getKey(), event.getScanCode(), event.getAction());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteractionKeyMapping(InputEvent.InteractionKeyMappingTriggered event) {
        if (ru.liko.pjmbasemod.client.construction.PlacementController.active()) {
            boolean handled = event.isAttack()
                    ? ru.liko.pjmbasemod.client.construction.PlacementController.confirm()
                    : event.isUseItem()
                    && ru.liko.pjmbasemod.client.construction.PlacementController.cancel();
            if (handled) {
                event.setSwingHand(false);
                event.setCanceled(true);
                return;
            }
        }
        MedkitClientController.interceptAttack(event);
    }

    /** Забирает физический клик ещё до изменения vanilla key mapping и обработчиков TaCZ. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onConstructionMouseButton(InputEvent.MouseButton.Pre event) {
        if (!ru.liko.pjmbasemod.client.construction.PlacementController.active()
                || event.getAction() != GLFW.GLFW_PRESS) return;
        boolean handled = event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT
                ? ru.liko.pjmbasemod.client.construction.PlacementController.confirm()
                : event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                && ru.liko.pjmbasemod.client.construction.PlacementController.cancel();
        if (handled) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (ru.liko.pjmbasemod.client.construction.PlacementController.rotate(event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    /** Ванильная текстура барьера — маркер заблокированного слота. */
    private static final ResourceLocation BARRIER_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/item/barrier.png");

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!LockedSlotsClientState.isActive()) return;
        if (pjm_isCreative()) return;
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> acs)) return;

        GuiGraphics graphics = event.getGuiGraphics();
        int left = acs.getGuiLeft();
        int top = acs.getGuiTop();
        for (Slot slot : acs.getMenu().slots) {
            if (!(slot.container instanceof Inventory)) continue;
            if (!LockedSlotsClientState.isLocked(slot.getContainerSlot())) continue;
            int x = left + slot.x;
            int y = top + slot.y;
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 300.0F);
            graphics.blit(BARRIER_TEXTURE, x, y, 0, 0, 16, 16, 16, 16);
            graphics.pose().popPose();
        }
    }

    @SubscribeEvent
    public static void onMouseButtonPressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!LockedSlotsClientState.isActive() || !LockedSlotsClientState.cancelClicks()) return;
        if (pjm_isCreative()) return;
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> acs)) return;
        Slot slot = acs.getSlotUnderMouse();
        if (slot != null && slot.container instanceof Inventory
                && LockedSlotsClientState.isLocked(slot.getContainerSlot())) {
            event.setCanceled(true);
        }
    }

    private static boolean pjm_isCreative() {
        return Minecraft.getInstance().player != null && Minecraft.getInstance().player.isCreative();
    }
}
