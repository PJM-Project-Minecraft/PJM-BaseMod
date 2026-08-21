package ru.liko.pjmbasemod.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import org.joml.Matrix4f;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.chat.ClientChatModeState;
import ru.liko.pjmbasemod.client.customization.ClientSkinState;
import ru.liko.pjmbasemod.client.input.ModKeyBindings;
import ru.liko.pjmbasemod.client.faction.ClientFactionCommanderState;
import ru.liko.pjmbasemod.client.faction.FactionRankIcons;
import ru.liko.pjmbasemod.client.radio.RadioVolume;
import ru.liko.pjmbasemod.client.radio.ClientAdminRadioState;
import ru.liko.pjmbasemod.client.gui.screen.FieldGuideScreen;
import ru.liko.pjmbasemod.client.role.ClientRoleState;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.client.rally.ClientRallyMenuState;
import ru.liko.pjmbasemod.common.chat.ChatMode;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.compat.SbwVehicleSeats;
import ru.liko.pjmbasemod.common.customization.CustomizationType;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ChangeChatModePacket;
import ru.liko.pjmbasemod.common.network.packet.AdminRadioSelectPacket;
import ru.liko.pjmbasemod.common.network.packet.EnterVehicleSeatPacket;
import ru.liko.pjmbasemod.common.network.packet.SelectCustomizationPacket;
import ru.liko.pjmbasemod.common.network.packet.SelectRolePacket;
import ru.liko.pjmbasemod.common.role.CombatRole;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public class RadialMenuScreen extends Screen {

    private static final int INNER_RADIUS = 30;
    private static final int OUTER_RADIUS = 90;
    private static final ResourceLocation CLASS_ICON = ResourceLocation.fromNamespaceAndPath(
            Pjmbasemod.MODID, "textures/icon/class.png");

    private List<RadialAction> actions = new ArrayList<>();
    private int hoveredIndex = -1;
    private int lastHoveredIndex = -1;

    private float openProgress = 0f;
    private float hoveredProgress = 0f;
    private boolean closing = false;

    // Для FPS-независимых анимаций: время предыдущего кадра.
    private long lastFrameNanos;

    private final Player targetPlayer;
    private Page page = Page.MAIN;
    @Nullable
    private UUID roleTargetId;
    @Nullable
    private String roleTargetName;
    @Nullable
    private Entity vehicleTarget;
    private String vehicleTargetName = "";

    public RadialMenuScreen(Player targetPlayer) {
        super(Component.empty());
        this.targetPlayer = targetPlayer;
    }

    @Override
    protected void init() {
        super.init();
        resolveRoleTarget();
        resolveVehicleTarget();
        if (page == Page.MAIN) {
            buildMainActions();
        }
    }

    private void buildMainActions() {
        page = Page.MAIN;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        if (vehicleTarget != null) {
            actions.add(new RadialAction(
                    Component.literal(vehicleTargetName),
                    0xFFE0A030,
                    new ItemStack(Items.MINECART),
                    null,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openVehicleSubmenu()));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.toggle_chat"),
                0xFF66FF66,
                new ItemStack(Items.WRITABLE_BOOK),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openChatSubmenu()));

        // Роли назначает только командир/зам/админ. Рядовому пункт не показываем вовсе —
        // погашенная кнопка раньше только путала.
        if (ClientRoleState.canAssignRoles()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.role"),
                    0xFF70B7D8,
                    ItemStack.EMPTY,
                    CLASS_ICON,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openRoleSubmenu()));
        }

        // Командование — выборы командира фракции. Заявляться, голосовать и снимать вправе
        // только лидеры отрядов, поэтому рядовому пункт не показываем вовсе.
        if (ClientSquadState.enabled() && ClientSquadState.amLeader()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.commander"),
                    0xFFF0B43A,
                    new ItemStack(Items.GOLDEN_HELMET),
                    null,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openCommanderSubmenu()));
        }

        if (ClientSquadState.enabled()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.squad"),
                    0xFF7FD8A0,
                    new ItemStack(Items.SHIELD),
                    null,
                    null,
                    null,
                    true,
                    p -> ru.liko.pjmbasemod.client.gui.screen.SquadScreen.open()));
        }

        // Полевые объекты ставит только действующий командир отделения. Владелец
        // отряда в другой роли не получает даже пункта меню; сервер повторяет
        // проверку, поэтому её нельзя обойти поддельным клиентским пакетом.
        if (ClientSquadState.enabled() && ClientSquadState.amLeader()
                && ClientRoleState.currentRoleEnum() == CombatRole.SQUAD_LEADER) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.rally"),
                    0xFF7FC8D8,
                    new ItemStack(Items.BEACON),
                    null,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openRallySubmenu()));
        }

        if (RadioVolume.available()) {
            actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.radio"),
                0xFFD8C070,
                new ItemStack(Items.NOTE_BLOCK),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openRadioSubmenu()));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.character"),
                0xFFB59CD8,
                new ItemStack(Items.ARMOR_STAND),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openCharacterSubmenu()));

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.field_guide"),
                0xFFE0A030,
                new ItemStack(Items.BOOK),
                null,
                null,
                null,
                true,
                p -> Minecraft.getInstance().setScreen(new FieldGuideScreen())));

        if (actions.isEmpty()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.no_actions"),
                    0xFF888888,
                    ItemStack.EMPTY,
                    null,
                    null,
                    null,
                    false,
                    p -> {}));
        }
    }

    private void openVehicleSubmenu() {
        page = Page.VEHICLE;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        Entity vehicle = vehicleTarget;
        int seats = vehicle == null ? 0 : SbwVehicleSeats.seatCount(vehicle);
        int vehicleId = vehicle == null ? -1 : vehicle.getId();
        for (int i = 0; i < seats; i++) {
            final int seat = i;
            boolean occupied = SbwVehicleSeats.seatOccupied(vehicle, i);
            Component label = SbwVehicleSeats.seatLabel(vehicle, i);
            if (occupied) {
                label = Component.translatable("gui.pjmbasemod.radial.seat.occupied", label);
            }
            actions.add(new RadialAction(
                    label,
                    occupied ? 0xFF884040 : 0xFF40A0C0,
                    seatIcon(vehicle, i),
                    null,
                    null,
                    null,
                    !occupied,
                    p -> PjmNetworking.sendToServer(new EnterVehicleSeatPacket(vehicleId, seat))));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private ItemStack seatIcon(Entity vehicle, int index) {
        if (index == 0) return new ItemStack(Items.SADDLE);
        return new ItemStack(Items.ARMOR_STAND);
    }

    private void openChatSubmenu() {
        page = Page.CHAT;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        for (ChatMode mode : ChatMode.values()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.chat." + mode.getId()),
                    chatModeColor(mode),
                    new ItemStack(Items.WRITABLE_BOOK),
                    null,
                    mode,
                    null,
                    true,
                    p -> {
                        ClientChatModeState.setMode(mode);
                        PjmNetworking.sendToServer(ChangeChatModePacket.setMode(mode));
                    }));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private void openRallySubmenu() {
        page = Page.RALLY;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        // The server owns placement cooldowns.  One small reply is enough: the client counts it
        // down locally while this menu stays open.
        PjmNetworking.sendToServer(ru.liko.pjmbasemod.common.network.packet.RequestRallyMenuStatusPacket.INSTANCE);

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.rally.place"),
                0xFF7FC8D8,
                new ItemStack(Items.BEACON),
                null,
                null,
                null,
                true,
                p -> PjmNetworking.sendToServer(
                        ru.liko.pjmbasemod.common.network.packet.PlaceRallyPacket.INSTANCE)));
        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.rally.place_ammo_pallet"),
                0xFFC99A45,
                new ItemStack(Items.BARREL),
                null,
                null,
                null,
                true,
                p -> PjmNetworking.sendToServer(
                        ru.liko.pjmbasemod.common.network.packet.PlaceAmmoPalletPacket.INSTANCE)));
        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private void openRoleSubmenu() {
        page = Page.ROLE;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        // Роли назначает только командир/зам/админ (по цели наведения). Само-выдача удалена вместе
        // с донат-ролями — вне commander-режима роли показываются погашенными.
        boolean commanderMode = ClientRoleState.canAssignRoles() && roleTargetId != null;

        for (CombatRole role : CombatRole.values()) {
            final UUID target = roleTargetId;
            actions.add(new RadialAction(
                    Component.translatable(role.translationKey()),
                    0xFF000000 | role.color(),
                    iconFor(role),
                    null,
                    null,
                    role.id(),
                    commanderMode,
                    p -> {
                        if (target != null) {
                            PjmNetworking.sendToServer(new SelectRolePacket(target, role.id()));
                        }
                    }));
        }

        if (commanderMode) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.role_clear"),
                    0xFFB05050,
                    new ItemStack(Items.BARRIER),
                    null,
                    null,
                    "",
                    true,
                    p -> PjmNetworking.sendToServer(new SelectRolePacket(roleTargetId, ""))));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    /**
     * Страница «Командование». Действия отправляются командами {@code /pjm commander ...} —
     * своего C→S-пакета подсистема не заводит, права всё равно перепроверяет сервер.
     */
    private void openCommanderSubmenu() {
        page = Page.COMMANDER;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        ClientFactionCommanderState.State state = ClientFactionCommanderState.state();

        if (!state.active()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.commander.apply"),
                    0xFF7FD8A0,
                    new ItemStack(Items.GOLDEN_HELMET),
                    null,
                    null,
                    null,
                    true,
                    p -> runCommand("pjm commander apply")));
        }

        if (state.electionRunning()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.commander.vote"),
                    0xFF70B7D8,
                    new ItemStack(Items.PAPER),
                    null,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openCommanderVoteSubmenu()));
        }

        if (state.active()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.commander.resign"),
                    0xFFB05050,
                    new ItemStack(Items.BARRIER),
                    null,
                    null,
                    null,
                    true,
                    p -> runCommand("pjm commander resign")));
        } else if (state.hasCommander()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.commander.votekick", state.commanderName()),
                    0xFFB05050,
                    new ItemStack(Items.IRON_AXE),
                    null,
                    null,
                    null,
                    true,
                    p -> runCommand("pjm commander votekick")));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.commander.status"),
                0xFFAAAAAA,
                new ItemStack(Items.WRITABLE_BOOK),
                null,
                null,
                null,
                true,
                p -> runCommand("pjm commander status")));

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private void openCommanderVoteSubmenu() {
        page = Page.COMMANDER_VOTE;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        for (String candidate : ClientFactionCommanderState.state().candidates()) {
            actions.add(new RadialAction(
                    Component.literal(candidate),
                    0xFF70B7D8,
                    new ItemStack(Items.PAPER),
                    null,
                    null,
                    null,
                    true,
                    p -> runCommand("pjm commander vote " + candidate)));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openCommanderSubmenu()));
    }

    private void runCommand(String command) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) connection.sendCommand(command);
    }

    private void openRadioSubmenu() {
        page = Page.RADIO;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        for (int i = 0; i < RadioVolume.STEPS.length; i++) {
            final double volume = RadioVolume.STEPS[i];
            int percent = (int) Math.round(volume * 100);
            actions.add(new RadialAction(
                    Component.literal(percent + "%"),
                    0xFFD8C070,
                    new ItemStack(Items.NOTE_BLOCK),
                    null,
                    null,
                    "vol:" + i,
                    true,
                    (SubmenuAction) p -> {
                        RadioVolume.set(volume);
                        openRadioSubmenu();
                    }));
        }

        boolean muted = RadioVolume.isMuted();
        actions.add(new RadialAction(
                Component.translatable(muted
                        ? "gui.pjmbasemod.radial.radio.turn_on"
                        : "gui.pjmbasemod.radial.radio.turn_off"),
                muted ? 0xFF7FD8A0 : 0xFFB05050,
                new ItemStack(muted ? Items.REDSTONE_TORCH : Items.BARRIER),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> {
                    RadioVolume.set(muted ? 1.0D : 0.0D);
                    openRadioSubmenu();
                }));

        if (ClientAdminRadioState.admin()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.radio.admin"),
                    0xFFE0A030,
                    new ItemStack(Items.SPYGLASS),
                    null,
                    null,
                    null,
                    true,
                    (SubmenuAction) p -> openAdminRadioSubmenu()));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private void openAdminRadioSubmenu() {
        page = Page.ADMIN_RADIO;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.radio.admin.normal"),
                0xFFAAAAAA,
                new ItemStack(Items.COMPASS),
                null,
                null,
                "admin-team:",
                true,
                p -> PjmNetworking.sendToServer(new AdminRadioSelectPacket(""))));

        for (var team : ClientAdminRadioState.teams()) {
            actions.add(new RadialAction(
                    Component.literal(team.displayName()),
                    0xFF000000 | team.color(),
                    new ItemStack(Items.NOTE_BLOCK),
                    null,
                    null,
                    "admin-team:" + team.id(),
                    true,
                    p -> PjmNetworking.sendToServer(new AdminRadioSelectPacket(team.id()))));
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openRadioSubmenu()));
    }

    private void openCharacterSubmenu() {
        page = Page.CHARACTER;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.customization"),
                0xFF8FB3C8,
                new ItemStack(Items.LEATHER_CHESTPLATE),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openSkinSubmenu()));

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> buildMainActions()));
    }

    private void openSkinSubmenu() {
        page = Page.SKIN;
        hoveredIndex = -1;
        lastHoveredIndex = -1;
        hoveredProgress = 0f;
        actions = new ArrayList<>();

        List<String> skins = ClientSkinState.allowed();
        if (skins.isEmpty()) {
            actions.add(new RadialAction(
                    Component.translatable("gui.pjmbasemod.radial.skin_none"),
                    0xFF888888,
                    ItemStack.EMPTY,
                    null,
                    null,
                    null,
                    false,
                    p -> {}));
        } else {
            for (String skin : skins) {
                actions.add(new RadialAction(
                        skinLabel(skin),
                        0xFF8FB3C8,
                        new ItemStack(Items.LEATHER_CHESTPLATE),
                        null,
                        null,
                        skin,
                        true,
                        p -> PjmNetworking.sendToServer(
                                new SelectCustomizationPacket(CustomizationType.PLAYER_SKIN, skin))));
            }
        }

        actions.add(new RadialAction(
                Component.translatable("gui.pjmbasemod.radial.back"),
                0xFFAAAAAA,
                new ItemStack(Items.ARROW),
                null,
                null,
                null,
                true,
                (SubmenuAction) p -> openCharacterSubmenu()));
    }

    /** Подпись скина: ключ локализации {@code skin.pjmbasemod.<id>} с фолбэком на «красивый» id. */
    private Component skinLabel(String skinId) {
        return Component.translatableWithFallback("skin.pjmbasemod." + skinId, prettifySkin(skinId));
    }

    private String prettifySkin(String skinId) {
        String base = skinId.startsWith("skin_") ? skinId.substring("skin_".length()) : skinId;
        base = base.replace('_', ' ').trim();
        if (base.isEmpty()) return skinId;
        StringBuilder sb = new StringBuilder(base.length());
        boolean capitalize = true;
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c == ' ') {
                capitalize = true;
                sb.append(c);
            } else if (capitalize) {
                sb.append(Character.toUpperCase(c));
                capitalize = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private int chatModeColor(ChatMode mode) {
        return switch (mode) {
            case LOCAL -> 0xFF55FFFF;
            case GLOBAL -> 0xFFFFAA00;
            case TEAM -> 0xFFFFFF55;
        };
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closing) return true;
        if (button == 0 && hoveredIndex >= 0 && hoveredIndex < actions.size()) {
            executeAction(hoveredIndex);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        InputConstants.Key key = InputConstants.getKey(keyCode, scanCode);
        if (isMovementKey(key)) {
            KeyMapping.set(key, true);
            return false;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        InputConstants.Key key = InputConstants.getKey(keyCode, scanCode);
        if (isMovementKey(key)) {
            KeyMapping.set(key, false);
            return false;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    private boolean isMovementKey(InputConstants.Key key) {
        var opts = Minecraft.getInstance().options;
        return opts.keyUp.isActiveAndMatches(key)
                || opts.keyDown.isActiveAndMatches(key)
                || opts.keyLeft.isActiveAndMatches(key)
                || opts.keyRight.isActiveAndMatches(key)
                || opts.keyJump.isActiveAndMatches(key)
                || opts.keySprint.isActiveAndMatches(key)
                || opts.keyShift.isActiveAndMatches(key);
    }

    @Override
    public void tick() {
        super.tick();
        if (closing) return;
        boolean isKeyDown = InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(),
                ModKeyBindings.RADIAL_MENU.getKey().getValue());
        if (!isKeyDown) {
            closing = true;
        }
    }

    private void executeAction(int index) {
        RadialAction action = actions.get(index);
        if (!action.enabled() || action.onSelect() == null) return;

        PjmUiSounds.playPress();

        boolean isSubmenuNavigation = action.onSelect() instanceof SubmenuAction;
        if (isSubmenuNavigation) {
            action.onSelect().accept(Minecraft.getInstance().player);
        } else {
            this.onClose();
            action.onSelect().accept(Minecraft.getInstance().player);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        // FPS-независимые коэффициенты сглаживания: зависят от реального времени кадра.
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 1f / 60f : (now - lastFrameNanos) / 1_000_000_000f;
        lastFrameNanos = now;
        dt = Mth.clamp(dt, 0f, 0.1f);
        float closeStep = 1f - (float) Math.exp(-dt * 9.7f);   // ≈ 0.15 при 60 FPS
        float openStep  = 1f - (float) Math.exp(-dt * 30.6f);  // ≈ 0.4  при 60 FPS (partialTick≈0.5..1)
        float hoverStep = 1f - (float) Math.exp(-dt * 40.5f);  // ≈ 0.5  при 60 FPS

        if (closing) {
            openProgress = lerp(openProgress, 0f, closeStep);
            if (openProgress < 0.03f) {
                this.onClose();
                return;
            }
        } else {
            openProgress = lerp(openProgress, 1.0f, openStep);
        }

        float scale = 0.8f + (openProgress * 0.2f);
        float alpha = openProgress;

        int centerX = width / 2;
        int centerY = height / 2;
        int count = actions.size();

        if (closing) {
            hoveredIndex = -1;
        } else {
            double dx = mouseX - centerX;
            double dy = mouseY - centerY;
            double dist = Math.sqrt(dx * dx + dy * dy);
            hoveredIndex = -1;

            if (dist >= INNER_RADIUS && dist <= OUTER_RADIUS + 40 && count > 0) {
                double angle = Math.atan2(dy, dx);
                if (angle < 0) angle += Math.PI * 2;

                double segmentAngle = (Math.PI * 2) / count;
                double offsetAngle = angle + Math.PI / 2;
                if (offsetAngle >= Math.PI * 2) offsetAngle -= Math.PI * 2;

                hoveredIndex = (int) (offsetAngle / segmentAngle) % count;
            }
        }

        if (hoveredIndex != lastHoveredIndex) {
            hoveredProgress = 0f;
            if (!closing && hoveredIndex >= 0) {
                PjmUiSounds.playShared();
            }
            lastHoveredIndex = hoveredIndex;
        }
        hoveredProgress = lerp(hoveredProgress, 1.0f, hoverStep);

        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 0);
        graphics.pose().scale(scale, scale, 1f);
        graphics.pose().translate(-centerX, -centerY, 0);

        int alphaI = (int) (alpha * 255);

        for (int i = 0; i < count; i++) {
            boolean isHovered = i == hoveredIndex;
            float hoverFactor = isHovered ? hoveredProgress : 0f;

            RadialAction action = actions.get(i);

            double segmentAngle = (Math.PI * 2) / count;
            double startAngle = -Math.PI / 2 + i * segmentAngle;
            double endAngle = startAngle + segmentAngle;

            int currentInnerR = INNER_RADIUS + (int) (hoverFactor * 5);
            int currentOuterR = OUTER_RADIUS + (int) (hoverFactor * 10);

            int bgAlpha = isHovered ? (int) (alpha * 240) : (int) (alpha * 180);
            if (!action.enabled()) bgAlpha = (int) (alpha * 120);

            int bgColor = (isHovered ? 0x222222 : 0x111111) | (bgAlpha << 24);
            int borderRgb = action.enabled()
                    ? (isHovered ? action.color() & 0x00FFFFFF : activeColor(action))
                    : 0x555555;
            int borderColor = borderRgb | (alphaI << 24);

            double gap = count > 1 ? 0.02 : 0.0;
            drawSmoothArc(graphics, centerX, centerY, currentInnerR, currentOuterR,
                    startAngle, endAngle, bgColor, borderColor, gap);

            double midAngle = (startAngle + endAngle) / 2.0;
            int contentRadius = (currentInnerR + currentOuterR) / 2;
            int itemX = centerX + (int) (Math.cos(midAngle) * contentRadius);
            int itemY = centerY + (int) (Math.sin(midAngle) * contentRadius);

            graphics.pose().pushPose();
            graphics.pose().translate(itemX - 8, itemY - 18, 100);
            if (isHovered) {
                float itemScale = 1.0f + hoverFactor * 0.2f;
                graphics.pose().scale(itemScale, itemScale, 1f);
            }
            if (action.textureIcon() != null) {
                graphics.blit(action.textureIcon(), 0, 0, 0, 0, 16, 16, 16, 16);
            } else if (!action.icon().isEmpty()) {
                graphics.renderItem(action.icon(), 0, 0);
            }
            graphics.pose().popPose();

            Component label = action.label();
            int baseTextColor = action.enabled() ? (isHovered ? 0xFFFFFF : 0xAAAAAA) : 0x666666;
            if (isActive(action) && action.enabled()) {
                baseTextColor = action.color() & 0x00FFFFFF;
            }
            int textColor = baseTextColor | (alphaI << 24);
            int textYOffset = action.icon().isEmpty() && action.textureIcon() == null ? -4 : 4;
            drawActionLabel(graphics, label, itemX, itemY + textYOffset, textColor,
                    page == Page.RALLY && i <= 1, page == Page.RALLY && i == 0);
        }

        drawCircle(graphics, centerX, centerY, INNER_RADIUS - 5, 0x111111 | ((int) (alpha * 220) << 24));
        drawCircleOutline(graphics, centerX, centerY, INNER_RADIUS - 5, 0x444444 | (alphaI << 24), 2.0f);

        Component centerText = centerText();
        int ctW = font.width(centerText);
        graphics.drawString(font, centerText, centerX - ctW / 2, centerY - 4,
                0xCCCCCC | (alphaI << 24), false);

        graphics.pose().popPose();
    }

    /** Two short lines keep the rally action within its radial wedge; a third line is its live cooldown. */
    private void drawActionLabel(GuiGraphics graphics, Component label, int centerX, int y, int color,
                                 boolean placementAction, boolean rallyPlacementAction) {
        String[] lines = placementAction ? label.getString().split("\\s+", 2) : new String[]{label.getString()};
        int firstY = y - (lines.length - 1) * 4;
        for (int line = 0; line < lines.length; line++) {
            String text = lines[line];
            graphics.drawString(font, text, centerX - font.width(text) / 2, firstY + line * 9, color, true);
        }
        if (rallyPlacementAction) {
            String timer = ClientRallyMenuState.timerText();
            if (!timer.isEmpty()) {
                int timerColor = (color & 0x00FFFFFF) | 0xD0000000;
                graphics.drawString(font, timer, centerX - font.width(timer) / 2, firstY + lines.length * 9 + 2,
                        timerColor, true);
            }
        }
    }

    private int activeColor(RadialAction action) {
        return isActive(action) ? action.color() & 0x00FFFFFF : 0x444444;
    }

    private boolean isActive(RadialAction action) {
        if (page == Page.ADMIN_RADIO && action.roleId() != null
                && action.roleId().startsWith("admin-team:")) {
            return action.roleId().substring("admin-team:".length())
                    .equals(ClientAdminRadioState.selectedTeam());
        }
        if (page == Page.RADIO && action.roleId() != null) {
            return action.roleId().equals("vol:" + RadioVolume.currentStep());
        }
        if (page == Page.SKIN && action.roleId() != null) {
            return action.roleId().equals(ClientSkinState.current());
        }
        if (action.chatMode() != null) {
            return action.chatMode() == ClientChatModeState.getMode();
        }
        if (action.roleId() != null) {
            return action.roleId().equals(ClientRoleState.currentRole());
        }
        return false;
    }

    private Component centerText() {
        if (page == Page.VEHICLE) {
            return Component.literal(vehicleTargetName);
        }
        if (page == Page.CHAT) {
            return Component.translatable("gui.pjmbasemod.radial.chat_mode");
        }
        if (page == Page.RALLY) {
            return Component.translatable("gui.pjmbasemod.radial.rally");
        }
        if (page == Page.CHARACTER) {
            return Component.translatable("gui.pjmbasemod.radial.character");
        }
        if (page == Page.SKIN) {
            return Component.translatable("gui.pjmbasemod.radial.customization");
        }
        if (page == Page.RADIO) {
            int percent = (int) Math.round(RadioVolume.get() * 100);
            return Component.translatable("gui.pjmbasemod.radial.radio.center", percent);
        }
        if (page == Page.ADMIN_RADIO) {
            String selected = ClientAdminRadioState.selectedTeam();
            if (selected.isBlank()) {
                return Component.translatable("gui.pjmbasemod.radial.radio.admin.normal");
            }
            return ClientAdminRadioState.teams().stream()
                    .filter(team -> team.id().equals(selected))
                    .findFirst()
                    .<Component>map(team -> Component.literal(team.displayName()))
                    .orElseGet(() -> Component.literal(selected));
        }
        if (page == Page.COMMANDER || page == Page.COMMANDER_VOTE) {
            ClientFactionCommanderState.State state = ClientFactionCommanderState.state();
            if (state.electionRunning()) {
                return Component.translatable("gui.pjmbasemod.radial.commander.center_election",
                        state.voteSecondsLeft());
            }
            return state.hasCommander()
                    ? Component.translatable("gui.pjmbasemod.radial.commander.center", state.commanderName())
                    : Component.translatable("gui.pjmbasemod.radial.commander.center_vacant");
        }
        if (page == Page.ROLE) {
            if (ClientRoleState.canAssignRoles()) {
                return roleTargetName == null
                        ? Component.translatable("gui.pjmbasemod.radial.role_no_target")
                        : Component.translatable("gui.pjmbasemod.radial.role_target", roleTargetName);
            }
            CombatRole role = ClientRoleState.currentRoleEnum();
            return role == null
                    ? Component.translatable("gui.pjmbasemod.radial.role_none")
                    : Component.translatable("gui.pjmbasemod.radial.current_role", Component.translatable(role.translationKey()));
        }
        return Component.translatable("gui.pjmbasemod.radial.title");
    }

    private void resolveRoleTarget() {
        roleTargetId = null;
        roleTargetName = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.hitResult instanceof EntityHitResult hit) {
            Entity entity = hit.getEntity();
            if (entity instanceof Player player && player != targetPlayer) {
                roleTargetId = player.getUUID();
                roleTargetName = player.getName().getString();
            }
        }
    }

    private void resolveVehicleTarget() {
        vehicleTarget = null;
        vehicleTargetName = "";
        Minecraft mc = Minecraft.getInstance();
        Entity looked = null;
        if (mc.hitResult instanceof EntityHitResult hit) {
            looked = hit.getEntity();
        } else if (mc.player != null && mc.player.getVehicle() != null) {
            // Уже сидим в технике — позволяем пересесть, не наводясь.
            looked = mc.player.getVehicle();
        }
        if (SbwVehicleClassifier.isVehicleEntity(looked)) {
            vehicleTarget = looked;
            vehicleTargetName = looked.getDisplayName().getString();
        }
    }

    private ItemStack iconFor(CombatRole role) {
        return switch (role) {
            case SQUAD_LEADER -> new ItemStack(Items.BELL);
            case ASSAULT -> new ItemStack(Items.IRON_SWORD);
            case RECON -> new ItemStack(Items.SPYGLASS);
            case SUPPORT -> new ItemStack(Items.CROSSBOW);
            case MEDIC -> new ItemStack(Items.GOLDEN_APPLE);
            case PILOT -> new ItemStack(Items.ELYTRA);
            case CREW -> new ItemStack(Items.MINECART);
            case ENGINEER -> new ItemStack(Items.IRON_PICKAXE);
        };
    }

    private float lerp(float a, float b, float f) {
        return a + f * (b - a);
    }

    private void drawSmoothArc(GuiGraphics graphics, int cx, int cy, int innerR, int outerR,
            double startAngle, double endAngle, int fillColor, int borderColor, double gap) {
        float fA = (float) (fillColor >> 24 & 0xFF) / 255.0f;
        float fR = (float) (fillColor >> 16 & 0xFF) / 255.0f;
        float fG = (float) (fillColor >> 8 & 0xFF) / 255.0f;
        float fB = (float) (fillColor & 0xFF) / 255.0f;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);

        Matrix4f matrix = graphics.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP,
                DefaultVertexFormat.POSITION_COLOR);

        int steps = Math.max((int) (Math.toDegrees(Math.abs(endAngle - startAngle))), 64);

        double effectiveStart = startAngle + gap;
        double effectiveEnd = endAngle - gap;

        if (effectiveEnd <= effectiveStart) {
            effectiveStart = startAngle;
            effectiveEnd = endAngle;
        }

        double angleStep = (effectiveEnd - effectiveStart) / steps;

        for (int i = 0; i <= steps; i++) {
            double angle = effectiveStart + i * angleStep;
            float cosA = (float) Math.cos(angle);
            float sinA = (float) Math.sin(angle);

            buffer.addVertex(matrix, cx + cosA * outerR, cy + sinA * outerR, 0).setColor(fR, fG, fB, fA);
            buffer.addVertex(matrix, cx + cosA * innerR, cy + sinA * innerR, 0).setColor(fR, fG, fB, fA);
        }

        BufferUploader.drawWithShader(buffer.buildOrThrow());

        float bA = (float) (borderColor >> 24 & 0xFF) / 255.0f;
        float bR = (float) (borderColor >> 16 & 0xFF) / 255.0f;
        float bG = (float) (borderColor >> 8 & 0xFF) / 255.0f;
        float bB = (float) (borderColor & 0xFF) / 255.0f;
        float borderThickness = 1.5f;

        BufferBuilder border = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP,
                DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double angle = effectiveStart + i * angleStep;
            float cosA = (float) Math.cos(angle);
            float sinA = (float) Math.sin(angle);
            border.addVertex(matrix, cx + cosA * (outerR + borderThickness),
                    cy + sinA * (outerR + borderThickness), 0).setColor(bR, bG, bB, bA);
            border.addVertex(matrix, cx + cosA * outerR, cy + sinA * outerR, 0).setColor(bR, bG, bB, bA);
        }
        BufferUploader.drawWithShader(border.buildOrThrow());

        border = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP,
                DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= steps; i++) {
            double angle = effectiveStart + i * angleStep;
            float cosA = (float) Math.cos(angle);
            float sinA = (float) Math.sin(angle);
            border.addVertex(matrix, cx + cosA * innerR, cy + sinA * innerR, 0).setColor(bR, bG, bB, bA);
            border.addVertex(matrix, cx + cosA * (innerR - borderThickness),
                    cy + sinA * (innerR - borderThickness), 0).setColor(bR, bG, bB, bA);
        }

        BufferUploader.drawWithShader(border.buildOrThrow());
        RenderSystem.disableBlend();
    }

    private void drawCircle(GuiGraphics graphics, int cx, int cy, int radius, int color) {
        drawSmoothArc(graphics, cx, cy, 0, radius, 0, Math.PI * 2, color, 0, 0.0);
    }

    private void drawCircleOutline(GuiGraphics graphics, int cx, int cy, int radius, int color, float width) {
        float a = (float) (color >> 24 & 0xFF) / 255.0f;
        float r = (float) (color >> 16 & 0xFF) / 255.0f;
        float g = (float) (color >> 8 & 0xFF) / 255.0f;
        float b = (float) (color & 0xFF) / 255.0f;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(net.minecraft.client.renderer.GameRenderer::getPositionColorShader);

        Matrix4f matrix = graphics.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP,
                DefaultVertexFormat.POSITION_COLOR);

        int steps = 180;
        for (int i = 0; i <= steps; i++) {
            double angle = (Math.PI * 2) * i / (double) steps;
            float cosA = (float) Math.cos(angle);
            float sinA = (float) Math.sin(angle);
            buffer.addVertex(matrix, cx + cosA * (radius + width / 2), cy + sinA * (radius + width / 2), 0)
                    .setColor(r, g, b, a);
            buffer.addVertex(matrix, cx + cosA * (radius - width / 2), cy + sinA * (radius - width / 2), 0)
                    .setColor(r, g, b, a);
        }

        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.disableBlend();
    }

    private enum Page {
        MAIN,
        CHAT,
        ROLE,
        CHARACTER,
        SKIN,
        VEHICLE,
        RADIO,
        ADMIN_RADIO,
        RALLY,
        COMMANDER,
        COMMANDER_VOTE
    }

    @FunctionalInterface
    private interface SubmenuAction extends Consumer<Player> {
    }

    private record RadialAction(Component label, int color, ItemStack icon,
                                @Nullable ResourceLocation textureIcon,
                                @Nullable ChatMode chatMode,
                                @Nullable String roleId,
                                boolean enabled,
                                Consumer<Player> onSelect) {
    }
}
