package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.client.faction.ClientFactionCommanderState;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.SquadActionPacket;
import ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket;
import ru.liko.pjmbasemod.common.squad.Squad;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Экран отрядов: слева — отряды фракции (вступить/создать), справа — свой отряд
 * (переименование, замок, состав, приглашения).
 *
 * <p>Состояние не хранится: всё рисуется из {@link ClientSquadState}, который обновляет
 * {@code SquadSyncPacket}. Поэтому экран не надо «перезагружать» после действия — сервер
 * пришлёт синк, и следующий кадр отрисует новое состояние.</p>
 */
public final class SquadScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 520;
    /** Высоты хватает на полный список отрядов (8 позывных) и три кнопки сайдбара под ним. */
    private static final int GUI_HEIGHT = 326;
    private static final int HEADER_HEIGHT = 24;
    private static final int SIDEBAR_WIDTH = 190;

    private static final int SQUAD_ROW_H = 24;
    private static final int MEMBER_ROW_H = 16;
    private static final int RECRUIT_ROW_H = 14;
    private static final int BTN_H = 20;

    private EditBox nameBox;
    /** id отряда, под который сейчас заполнено поле имени: смена → перезаливаем поле. */
    private int boundSquadId = Integer.MIN_VALUE;

    @Nullable
    private UUID selectedMember;
    private int memberScroll;
    private int recruitScroll;

    public SquadScreen() {
        super(Component.translatable("gui.pjmbasemod.squad.title"), GUI_WIDTH, GUI_HEIGHT);
    }

    public static void open() {
        Minecraft.getInstance().setScreen(new SquadScreen());
    }

    @Override
    protected void init() {
        super.init();
        nameBox = new EditBox(this.font, 0, 0, 100, 16, Component.empty());
        nameBox.setMaxLength(Squad.MAX_NAME_LENGTH);
        nameBox.setBordered(false);
        nameBox.setTextColor(0xFFE8E8E8);
        this.addWidget(nameBox);
        boundSquadId = Integer.MIN_VALUE;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ рендер

    @Override
    protected void renderScaled(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int left = guiLeft();
        int top = guiTop();

        PjmGuiUtils.drawScreenPanel(g, left, top, GUI_WIDTH, GUI_HEIGHT, SIDEBAR_WIDTH, HEADER_HEIGHT);
        g.drawString(font, getTitle(), left + 8, top + 8, PjmGuiUtils.TEXT_PRIMARY, false);
        boolean closeHovered = mouseX >= left + GUI_WIDTH - 28 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_HEIGHT;
        g.drawString(font, "X", left + GUI_WIDTH - 18, top + 8,
                closeHovered ? 0xFFD06060 : 0xFFB05050, false);

        drawSquadList(g, left, top, mouseX, mouseY);
        drawSidebarButtons(g, left, top, mouseX, mouseY);
        drawDetails(g, left, top, mouseX, mouseY);
    }

    private void drawSquadList(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + 8;
        int w = SIDEBAR_WIDTH - 16;
        g.drawString(font, Component.translatable("gui.pjmbasemod.squad.list"),
                x, top + HEADER_HEIGHT + 8, PjmGuiUtils.TEXT_LABEL, false);

        List<SquadSyncPacket.Entry> squads = ClientSquadState.squads();
        if (squads.isEmpty()) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.squad.list_empty"),
                    x, top + HEADER_HEIGHT + 26, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        int y = squadListTop(top);
        for (SquadSyncPacket.Entry entry : squads) {
            boolean mine = entry.id() == ClientSquadState.mySquadId();
            boolean joinable = joinable(entry);
            boolean hovered = inside(mouseX, mouseY, x, y, w, SQUAD_ROW_H - 3);
            int bg = mine ? PjmGuiUtils.SCREEN_SELECT
                    : hovered && joinable ? PjmGuiUtils.SCREEN_ROW_HOVER
                    : joinable ? PjmGuiUtils.SCREEN_ROW : PjmGuiUtils.SCREEN_ROW_LOCKED;
            g.fill(x, y, x + w, y + SQUAD_ROW_H - 3, bg);

            String title = Squad.displayName(entry.callsign(), entry.name()).getString();
            if (!entry.open()) title = "🔒 " + title;
            g.drawString(font, PjmGuiUtils.ellipsize(font, title, w - 40),
                    x + 6, y + 3, mine ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM, false);
            String count = entry.size() + "/" + ClientSquadState.maxSize();
            g.drawString(font, count, x + w - 6 - font.width(count), y + 3, PjmGuiUtils.TEXT_GOLD, false);
            g.drawString(font, PjmGuiUtils.ellipsize(font, entry.leaderName(), w - 12),
                    x + 6, y + 12, PjmGuiUtils.TEXT_MUTED, false);
            y += SQUAD_ROW_H;
        }
    }

    private void drawSidebarButtons(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = left + 8;
        int w = SIDEBAR_WIDTH - 16;
        if (!ClientSquadState.inSquad()) {
            drawButton(g, x, createButtonY(top), w, mouseX, mouseY,
                    Component.translatable("gui.pjmbasemod.squad.create"),
                    PjmGuiUtils.BTN_GREEN, PjmGuiUtils.BTN_GREEN_HOVER, true);
            return;
        }
        drawButton(g, x, leaveButtonY(top), w, mouseX, mouseY,
                Component.translatable("gui.pjmbasemod.squad.leave"),
                PjmGuiUtils.BTN_AMBER, PjmGuiUtils.BTN_AMBER_HOVER, true);
        if (ClientSquadState.amLeader()) {
            drawButton(g, x, disbandButtonY(top), w, mouseX, mouseY,
                    Component.translatable("gui.pjmbasemod.squad.disband"),
                    PjmGuiUtils.BTN_RED, PjmGuiUtils.BTN_RED_HOVER, true);
        }
        CommanderButton commander = commanderButton();
        drawButton(g, x, commanderButtonY(top), w, mouseX, mouseY,
                commander.label(), commander.base(), commander.hover(), commander.enabled());
    }

    // ------------------------------------------------------ пост командира фракции

    /**
     * Состояние кнопки «Заявиться на пост КМД»: заявиться вправе только лидер отряда,
     * поэтому у остальных кнопка гаснет с подписью-причиной вместо пропажи.
     *
     * @param command команда {@code /pjm commander ...}; пусто у погашенной кнопки
     */
    private record CommanderButton(Component label, int base, int hover, boolean enabled, String command) {}

    private CommanderButton commanderButton() {
        ClientFactionCommanderState.State state = ClientFactionCommanderState.state();

        // Уже командир — кнопка предлагает сложить полномочия, а не заявиться.
        if (state.active()) {
            return new CommanderButton(Component.translatable("gui.pjmbasemod.squad.commander.resign"),
                    PjmGuiUtils.BTN_RED, PjmGuiUtils.BTN_RED_HOVER, true, "pjm commander resign");
        }
        if (!ClientSquadState.amLeader()) {
            return disabledCommanderButton(Component.translatable("gui.pjmbasemod.squad.commander.not_leader"));
        }
        int cooldown = ClientFactionCommanderState.reapplyCooldownMinutes();
        if (cooldown > 0) {
            return disabledCommanderButton(
                    Component.translatable("gui.pjmbasemod.squad.commander.cooldown", cooldown));
        }
        // Пост занят: заявка всё равно отказала бы — гасим с ником действующего командира.
        if (state.hasCommander()) {
            return disabledCommanderButton(
                    Component.translatable("gui.pjmbasemod.squad.commander.taken", state.commanderName()));
        }
        // Идут выборы — заявиться можно, но подпись говорит, что окно уже открыто.
        return new CommanderButton(Component.translatable(state.electionRunning()
                        ? "gui.pjmbasemod.squad.commander.apply_election"
                        : "gui.pjmbasemod.squad.commander.apply"),
                PjmGuiUtils.BTN_AMBER, PjmGuiUtils.BTN_AMBER_HOVER, true, "pjm commander apply");
    }

    private CommanderButton disabledCommanderButton(Component label) {
        return new CommanderButton(label, PjmGuiUtils.BTN_DISABLED, PjmGuiUtils.BTN_DISABLED, false, "");
    }

    private void drawDetails(GuiGraphics g, int left, int top, int mouseX, int mouseY) {
        int x = detailX(left);
        int w = detailWidth();
        SquadSyncPacket.Entry mine = ClientSquadState.mySquad();

        if (mine == null) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.squad.hint"),
                    x, top + HEADER_HEIGHT + 12, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        boolean leader = ClientSquadState.amLeader();
        int y = top + HEADER_HEIGHT + 8;

        // --- имя отряда
        g.drawString(font, Component.translatable("gui.pjmbasemod.squad.name"),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 11;
        if (leader) {
            if (boundSquadId != mine.id()) {
                boundSquadId = mine.id();
                nameBox.setValue(mine.name());
            }
            int boxW = w - 70;
            boolean focused = nameBox.isFocused();
            g.fill(x, y, x + boxW, y + 16, focused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
            PjmGuiUtils.drawBorder(g, x, y, boxW, 16, focused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
            nameBox.setX(x + 5);
            nameBox.setY(y + 4);
            nameBox.setWidth(boxW - 10);
            nameBox.render(g, mouseX, mouseY, 0);
            if (!focused && nameBox.getValue().isEmpty()) {
                g.drawString(font, Component.translatable("gui.pjmbasemod.squad.name.placeholder"),
                        x + 5, y + 4, PjmGuiUtils.TEXT_MUTED, false);
            }
            drawButton(g, x + w - 64, y - 2, 64, mouseX, mouseY,
                    Component.translatable("gui.pjmbasemod.squad.name.save"),
                    PjmGuiUtils.BTN_AMBER, PjmGuiUtils.BTN_AMBER_HOVER, true);
        } else {
            g.drawString(font, Squad.displayName(mine.callsign(), mine.name()),
                    x, y + 4, PjmGuiUtils.ACCENT, false);
        }
        y += 26;

        // --- открытый/закрытый
        if (leader) {
            drawButton(g, x, y, w, mouseX, mouseY,
                    Component.translatable(mine.open()
                            ? "gui.pjmbasemod.squad.set_closed"
                            : "gui.pjmbasemod.squad.set_open"),
                    PjmGuiUtils.SCREEN_ROW, PjmGuiUtils.SCREEN_ROW_HOVER, true);
        } else {
            g.drawString(font, Component.translatable(mine.open()
                            ? "gui.pjmbasemod.squad.state_open"
                            : "gui.pjmbasemod.squad.state_closed"),
                    x, y + 6, PjmGuiUtils.TEXT_MUTED, false);
        }
        y += 24;

        // --- состав
        g.drawString(font, Component.translatable("gui.pjmbasemod.squad.members",
                        mine.size(), ClientSquadState.maxSize()),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 11;

        List<SquadSyncPacket.Member> members = ClientSquadState.members();
        int rows = memberRows();
        memberScroll = clamp(memberScroll, members.size() - rows);
        for (int i = memberScroll; i < members.size() && i < memberScroll + rows; i++) {
            SquadSyncPacket.Member member = members.get(i);
            boolean selected = member.id().equals(selectedMember);
            boolean hovered = inside(mouseX, mouseY, x, y, w, MEMBER_ROW_H - 2);
            g.fill(x, y, x + w, y + MEMBER_ROW_H - 2,
                    selected ? PjmGuiUtils.SCREEN_SELECT
                            : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.fill(x + w - 10, y + 5, x + w - 6, y + 9, member.online() ? 0xFF7CD68A : 0xFF5A5A62);
            int color = member.leader() ? PjmGuiUtils.TEXT_GOLD
                    : member.online() ? PjmGuiUtils.TEXT_DIM : PjmGuiUtils.TEXT_MUTED;
            String name = (member.leader() ? "★ " : "") + member.name();
            g.drawString(font, PjmGuiUtils.ellipsize(font, name, w - 22), x + 6, y + 3, color, false);
            y += MEMBER_ROW_H;
        }
        y = memberListTop(top) + rows * MEMBER_ROW_H;

        if (!leader) return;

        // --- действия над выбранным
        boolean canAct = selectedMember != null && !selectedMember.equals(myId()) && inMySquad(selectedMember);
        int half = (w - 6) / 2;
        drawButton(g, x, y, half, mouseX, mouseY,
                Component.translatable("gui.pjmbasemod.squad.kick"),
                PjmGuiUtils.BTN_RED, PjmGuiUtils.BTN_RED_HOVER, canAct);
        drawButton(g, x + half + 6, y, half, mouseX, mouseY,
                Component.translatable("gui.pjmbasemod.squad.transfer"),
                PjmGuiUtils.BTN_AMBER, PjmGuiUtils.BTN_AMBER_HOVER, canAct);
        y += 26;

        // --- кандидаты на приглашение
        g.drawString(font, Component.translatable("gui.pjmbasemod.squad.recruits"),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 11;

        List<SquadSyncPacket.Member> recruits = ClientSquadState.recruits();
        if (recruits.isEmpty()) {
            g.drawString(font, Component.translatable("gui.pjmbasemod.squad.recruits_empty"),
                    x, y + 2, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }
        int recruitRows = recruitRows();
        recruitScroll = clamp(recruitScroll, recruits.size() - recruitRows);
        for (int i = recruitScroll; i < recruits.size() && i < recruitScroll + recruitRows; i++) {
            SquadSyncPacket.Member recruit = recruits.get(i);
            boolean hovered = inside(mouseX, mouseY, x, y, w, RECRUIT_ROW_H - 2);
            g.fill(x, y, x + w, y + RECRUIT_ROW_H - 2,
                    hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            g.drawString(font, PjmGuiUtils.ellipsize(font, recruit.name(), w - 60), x + 6, y + 2,
                    PjmGuiUtils.TEXT_DIM, false);
            if (hovered) {
                Component invite = Component.translatable("gui.pjmbasemod.squad.invite");
                g.drawString(font, invite, x + w - 6 - font.width(invite), y + 2,
                        PjmGuiUtils.ACCENT, false);
            }
            y += RECRUIT_ROW_H;
        }
    }

    // ------------------------------------------------------------------ клики

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);
        int left = guiLeft();
        int top = guiTop();

        if (mouseX >= left + GUI_WIDTH - 28 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_HEIGHT) {
            onClose();
            return true;
        }

        if (clickSidebar(mouseX, mouseY, left, top)) return true;
        if (clickDetails(mouseX, mouseY, left, top)) return true;
        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    private boolean clickSidebar(int mouseX, int mouseY, int left, int top) {
        int x = left + 8;
        int w = SIDEBAR_WIDTH - 16;

        if (!ClientSquadState.inSquad()) {
            if (inside(mouseX, mouseY, x, createButtonY(top), w, BTN_H)) {
                send(SquadActionPacket.simple(SquadActionPacket.Action.CREATE));
                return true;
            }
        } else {
            if (inside(mouseX, mouseY, x, leaveButtonY(top), w, BTN_H)) {
                send(SquadActionPacket.simple(SquadActionPacket.Action.LEAVE));
                return true;
            }
            if (ClientSquadState.amLeader() && inside(mouseX, mouseY, x, disbandButtonY(top), w, BTN_H)) {
                send(SquadActionPacket.simple(SquadActionPacket.Action.DISBAND));
                return true;
            }
            CommanderButton commander = commanderButton();
            if (inside(mouseX, mouseY, x, commanderButtonY(top), w, BTN_H)) {
                if (commander.enabled()) runCommand(commander.command());
                return true;
            }
        }

        // Вступление: только из «вне отряда» и только в открытый либо тот, куда позвали.
        if (ClientSquadState.inSquad()) return false;
        int y = squadListTop(top);
        for (SquadSyncPacket.Entry entry : ClientSquadState.squads()) {
            if (inside(mouseX, mouseY, x, y, w, SQUAD_ROW_H - 3)) {
                if (joinable(entry)) {
                    send(SquadActionPacket.forSquad(SquadActionPacket.Action.JOIN, entry.id()));
                }
                return true;
            }
            y += SQUAD_ROW_H;
        }
        return false;
    }

    private boolean clickDetails(int mouseX, int mouseY, int left, int top) {
        SquadSyncPacket.Entry mine = ClientSquadState.mySquad();
        if (mine == null) return false;
        int x = detailX(left);
        int w = detailWidth();
        boolean leader = ClientSquadState.amLeader();

        if (leader) {
            if (inside(mouseX, mouseY, x + w - 64, nameRowY(top) - 2, 64, BTN_H)) {
                saveName();
                return true;
            }
            if (inside(mouseX, mouseY, x, toggleRowY(top), w, BTN_H)) {
                send(SquadActionPacket.setOpen(!mine.open()));
                return true;
            }
        }

        // Выбор участника.
        List<SquadSyncPacket.Member> members = ClientSquadState.members();
        int rows = memberRows();
        int y = memberListTop(top);
        for (int i = memberScroll; i < members.size() && i < memberScroll + rows; i++) {
            if (inside(mouseX, mouseY, x, y, w, MEMBER_ROW_H - 2)) {
                selectedMember = members.get(i).id();
                PjmUiSounds.playPress(Minecraft.getInstance().getSoundManager());
                return true;
            }
            y += MEMBER_ROW_H;
        }

        if (!leader) return false;

        int actionsY = actionRowY(top);
        int half = (w - 6) / 2;
        boolean canAct = selectedMember != null && !selectedMember.equals(myId()) && inMySquad(selectedMember);
        if (canAct && inside(mouseX, mouseY, x, actionsY, half, BTN_H)) {
            send(SquadActionPacket.forTarget(SquadActionPacket.Action.KICK, selectedMember));
            selectedMember = null;
            return true;
        }
        if (canAct && inside(mouseX, mouseY, x + half + 6, actionsY, half, BTN_H)) {
            send(SquadActionPacket.forTarget(SquadActionPacket.Action.TRANSFER, selectedMember));
            return true;
        }

        List<SquadSyncPacket.Member> recruits = ClientSquadState.recruits();
        int recruitRows = recruitRows();
        y = recruitListTop(top);
        for (int i = recruitScroll; i < recruits.size() && i < recruitScroll + recruitRows; i++) {
            if (inside(mouseX, mouseY, x, y, w, RECRUIT_ROW_H - 2)) {
                send(SquadActionPacket.forTarget(SquadActionPacket.Action.INVITE, recruits.get(i).id()));
                return true;
            }
            y += RECRUIT_ROW_H;
        }
        return false;
    }

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolledScaled(mouseX, mouseY, scrollX, scrollY);
        int dir = -(int) Math.signum(scrollY);
        int top = guiTop();
        if (mouseY >= recruitListTop(top)) {
            recruitScroll = clamp(recruitScroll + dir, ClientSquadState.recruits().size() - recruitRows());
        } else {
            memberScroll = clamp(memberScroll + dir, ClientSquadState.members().size() - memberRows());
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (nameBox != null && nameBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                saveName();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                nameBox.setFocused(false);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void saveName() {
        if (nameBox == null) return;
        send(SquadActionPacket.rename(nameBox.getValue()));
        nameBox.setFocused(false);
    }

    private void send(SquadActionPacket packet) {
        PjmUiSounds.playPress(Minecraft.getInstance().getSoundManager());
        PjmNetworking.sendToServer(packet);
    }

    /**
     * Тот же путь, что и у страницы «Командование» радиалки: подсистема выборов своего
     * C→S-пакета не заводит, права всё равно перепроверяет сервер.
     */
    private void runCommand(String command) {
        PjmUiSounds.playPress(Minecraft.getInstance().getSoundManager());
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) connection.sendCommand(command);
    }

    // ------------------------------------------------------------------ геометрия

    private int squadListTop(int top) { return top + HEADER_HEIGHT + 22; }

    private int createButtonY(int top) { return top + GUI_HEIGHT - 30; }

    private int leaveButtonY(int top) { return top + GUI_HEIGHT - 30; }

    private int disbandButtonY(int top) { return top + GUI_HEIGHT - 56; }

    /** У рядового бойца ряда «Расформировать» нет — кнопка КМД занимает его место, без дырки. */
    private int commanderButtonY(int top) {
        return top + GUI_HEIGHT - (ClientSquadState.amLeader() ? 82 : 56);
    }

    private int detailX(int left) { return left + SIDEBAR_WIDTH + 12; }

    private int detailWidth() { return GUI_WIDTH - SIDEBAR_WIDTH - 24; }

    private int nameRowY(int top) { return top + HEADER_HEIGHT + 19; }

    private int toggleRowY(int top) { return nameRowY(top) + 26; }

    private int memberListTop(int top) { return toggleRowY(top) + 35; }

    private int actionRowY(int top) { return memberListTop(top) + memberRows() * MEMBER_ROW_H; }

    private int recruitListTop(int top) { return actionRowY(top) + 37; }

    /** Строк состава — фиксированно, чтобы блоки ниже не «прыгали» при смене размера отряда. */
    private int memberRows() { return 5; }

    private int recruitRows() {
        int available = guiTop() + GUI_HEIGHT - 10 - recruitListTop(guiTop());
        return Math.max(1, available / RECRUIT_ROW_H);
    }

    // ------------------------------------------------------------------ мелочи

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, Math.max(0, max)));
    }

    private static boolean joinable(SquadSyncPacket.Entry entry) {
        return (entry.open() || entry.invited()) && entry.size() < ClientSquadState.maxSize();
    }

    @Nullable
    private UUID myId() {
        return Minecraft.getInstance().player == null ? null : Minecraft.getInstance().player.getUUID();
    }

    private boolean inMySquad(UUID playerId) {
        for (SquadSyncPacket.Member member : ClientSquadState.members()) {
            if (member.id().equals(playerId)) return true;
        }
        return false;
    }

    private boolean inside(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private void drawButton(GuiGraphics g, int x, int y, int w, int mouseX, int mouseY,
                            Component label, int base, int hover, boolean enabled) {
        boolean hot = enabled && inside(mouseX, mouseY, x, y, w, BTN_H);
        g.fill(x, y, x + w, y + BTN_H, enabled ? (hot ? hover : base) : PjmGuiUtils.BTN_DISABLED);
        PjmGuiUtils.drawBorder(g, x, y, w, BTN_H, PjmGuiUtils.SCREEN_BORDER);
        g.drawCenteredString(font, label, x + w / 2, y + (BTN_H - 8) / 2,
                enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
    }
}
