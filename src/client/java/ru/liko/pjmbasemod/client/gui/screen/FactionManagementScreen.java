package ru.liko.pjmbasemod.client.gui.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;
import ru.liko.pjmbasemod.client.faction.FactionRankIcons;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.common.faction.DeputyPermission;
import ru.liko.pjmbasemod.common.faction.FactionManagementSnapshot;
import ru.liko.pjmbasemod.common.faction.FactionSelectionSnapshot;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionDeputyPacket;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionInvitePacket;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionKickPacket;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionRolePacket;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionSupplyPacket;
import ru.liko.pjmbasemod.common.network.packet.ManageFactionBrigPacket;
import ru.liko.pjmbasemod.common.faction.OrderType;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.common.network.packet.SetFactionOrderPacket;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class FactionManagementScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 520;
    private static final int GUI_HEIGHT = 300;
    private static final int HEADER_HEIGHT = 24;
    private static final int SIDEBAR_WIDTH = 184;
    private static final int MEMBER_ROW_HEIGHT = 28;
    private static final int ROLE_ROW_HEIGHT = 28;
    private static final int TAB_HEIGHT = 18;
    private static final int ORDER_MAX_LEN = 120;
    private static final int[] TTL_PRESETS = {0, 15, 30, 60, 120, 240}; // 0 = бессрочно (минуты)

    private enum Tab { ROLE, DEPUTY, ORDER, INVITE, SUPPLY, BRIG }

    /** Строк списка «на посадку» видно одновременно во вкладке «Гауптвахта» (со своим скроллом). */
    private static final int BRIG_MEMBER_ROWS = 3;
    private static final int BRIG_ROW_HEIGHT = 20;

    private FactionManagementSnapshot snapshot;
    private int selectedMember;
    private int scroll;
    private float appear;

    private Tab activeTab;
    private static final OrderType[] ORDER_TYPES = {OrderType.TEXT, OrderType.ATTACK, OrderType.DEFEND};
    private static final int ORDER_POINT_ROWS = 6;

    private EditBox orderEditBox;
    /** Выбранный тип приказа во вкладке «Приказ». */
    private OrderType orderType = OrderType.TEXT;
    /** id выбранной точки для боевого приказа. */
    private String orderPointId = "";
    private EditBox searchBox;
    private EditBox inviteBox;
    private EditBox brigReasonBox;
    private EditBox brigMinutesBox;
    private int roleScroll;
    private int deputyScroll;
    private int inviteScroll;
    private int supplyScroll;
    private int brigMemberScroll;
    private int brigJailedScroll;
    private int ttlIndex = 2; // default 30 мин

    public FactionManagementScreen(FactionManagementSnapshot snapshot) {
        super(Component.translatable("gui.pjmbasemod.faction.manage.title"), GUI_WIDTH, GUI_HEIGHT);
        this.snapshot = snapshot;
    }

    public static void open(FactionManagementSnapshot snapshot) {
        Minecraft.getInstance().setScreen(new FactionManagementScreen(snapshot));
    }

    public void updateSnapshot(FactionManagementSnapshot snapshot) {
        UUID previous = selectedMemberEntry() == null ? null : selectedMemberEntry().playerId();
        this.snapshot = snapshot;
        selectedMember = 0;
        if (previous != null) {
            List<FactionManagementSnapshot.MemberEntry> members = visibleMembers();
            for (int i = 0; i < members.size(); i++) {
                if (previous.equals(members.get(i).playerId())) {
                    selectedMember = i;
                    break;
                }
            }
        }
        clampScroll();
        ensureTab();
    }

    @Override
    protected void init() {
        super.init();
        ensureTab();
        
        String currentOrder = this.orderEditBox != null ? this.orderEditBox.getValue() : "";
        this.orderEditBox = new EditBox(this.font, 0, 0, 100, 22, Component.empty());
        this.orderEditBox.setMaxLength(ORDER_MAX_LEN);
        this.orderEditBox.setBordered(false);
        this.orderEditBox.setTextColor(0xFFE8E8E8);
        this.orderEditBox.setValue(currentOrder);
        this.addWidget(this.orderEditBox);

        String currentInvite = this.inviteBox != null ? this.inviteBox.getValue() : "";
        this.inviteBox = new EditBox(this.font, 0, 0, 100, 22, Component.empty());
        this.inviteBox.setMaxLength(16);
        this.inviteBox.setBordered(false);
        this.inviteBox.setTextColor(0xFFE8E8E8);
        this.inviteBox.setValue(currentInvite);
        this.addWidget(this.inviteBox);

        String currentBrigReason = this.brigReasonBox != null ? this.brigReasonBox.getValue() : "";
        this.brigReasonBox = new EditBox(this.font, 0, 0, 100, 22, Component.empty());
        this.brigReasonBox.setMaxLength(ORDER_MAX_LEN);
        this.brigReasonBox.setBordered(false);
        this.brigReasonBox.setTextColor(0xFFE8E8E8);
        this.brigReasonBox.setValue(currentBrigReason);
        this.addWidget(this.brigReasonBox);

        String currentBrigMinutes = this.brigMinutesBox != null ? this.brigMinutesBox.getValue()
                : String.valueOf(Math.min(30, Math.max(1, snapshot.brigMaxMinutes())));
        this.brigMinutesBox = new EditBox(this.font, 0, 0, 100, 22, Component.empty());
        this.brigMinutesBox.setMaxLength(4);
        this.brigMinutesBox.setBordered(false);
        this.brigMinutesBox.setTextColor(0xFFE8E8E8);
        this.brigMinutesBox.setFilter(value -> value.chars().allMatch(Character::isDigit));
        this.brigMinutesBox.setValue(currentBrigMinutes);
        this.addWidget(this.brigMinutesBox);

        String currentSearch = this.searchBox != null ? this.searchBox.getValue() : "";
        this.searchBox = new EditBox(this.font, 0, 0, 100, 12, Component.empty());
        this.searchBox.setMaxLength(32);
        this.searchBox.setBordered(false);
        this.searchBox.setTextColor(0xFFE8E8E8);
        this.searchBox.setValue(currentSearch);
        this.searchBox.setResponder(value -> {
            scroll = 0;
            selectedMember = 0;
            clampScroll();
        });
        this.addWidget(this.searchBox);
    }

    /** Члены после фильтра поиска — весь UI списка работает по этому списку, а не по снапшоту. */
    private List<FactionManagementSnapshot.MemberEntry> visibleMembers() {
        String query = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) return snapshot.members();
        List<FactionManagementSnapshot.MemberEntry> filtered = new ArrayList<>();
        for (FactionManagementSnapshot.MemberEntry member : snapshot.members()) {
            if (member.name().toLowerCase(Locale.ROOT).contains(query)) filtered.add(member);
        }
        return filtered;
    }

    /** Верх списка членов: под заголовком и полем поиска. */
    private int memberListTop(int top) {
        return top + HEADER_HEIGHT + 38;
    }

    private List<Tab> availableTabs() {
        List<Tab> tabs = new ArrayList<>();
        if (snapshot.viewerCanAssignRoles()) tabs.add(Tab.ROLE);
        if (snapshot.viewerCanManageDeputies()) tabs.add(Tab.DEPUTY);
        if (snapshot.viewerCanSetOrder()) tabs.add(Tab.ORDER);
        if (snapshot.inviteOnly() && snapshot.viewerCanInvite()) tabs.add(Tab.INVITE);
        if (snapshot.viewerCanApprove()) tabs.add(Tab.SUPPLY);
        if (snapshot.viewerCanBrig()) tabs.add(Tab.BRIG);
        return tabs;
    }

    private void ensureTab() {
        List<Tab> tabs = availableTabs();
        if (tabs.isEmpty()) {
            activeTab = null;
            return;
        }
        if (activeTab == null || !tabs.contains(activeTab)) {
            activeTab = tabs.get(0);
        }
    }

    private int rowsVisible() {
        // Если зритель может кикать — внизу сайдбара резервируем строку под кнопку «Исключить».
        int reserved = snapshot.viewerCanKick() ? 30 : 0;
        return Math.max(1, (GUI_HEIGHT - HEADER_HEIGHT - 46 - reserved) / MEMBER_ROW_HEIGHT);
    }

    /** Прямоугольник кнопки «Исключить» внизу сайдбара (доступна только при праве KICK). */
    private int[] kickButtonRect(int left, int top) {
        int x = left + 8;
        int w = SIDEBAR_WIDTH - 16;
        int y = top + GUI_HEIGHT - 28;
        return new int[]{x, y, w, 22};
    }

    /** Можно ли кикнуть выбранного участника: право есть, кто-то выбран, не командир и не сам зритель. */
    private boolean canKickSelected() {
        if (!snapshot.viewerCanKick()) return false;
        FactionManagementSnapshot.MemberEntry member = selectedMemberEntry();
        if (member == null || member.commander()) return false;
        return Minecraft.getInstance().player == null
                || !member.playerId().equals(Minecraft.getInstance().player.getUUID());
    }

    private void clampScroll() {
        int visible = visibleMembers().size();
        int max = Math.max(0, visible - rowsVisible());
        if (scroll > max) scroll = max;
        if (scroll < 0) scroll = 0;
        if (selectedMember >= visible) selectedMember = Math.max(0, visible - 1);
        
        int roleRowsVisible = Math.max(1, (GUI_HEIGHT - 32 - contentTop(0) - 30) / ROLE_ROW_HEIGHT);
        int maxRoles = Math.max(0, snapshot.roles().size() - roleRowsVisible);
        if (roleScroll > maxRoles) roleScroll = maxRoles;
        if (roleScroll < 0) roleScroll = 0;

        int deputyRowsVisible = Math.max(1, (GUI_HEIGHT - 10 - contentTop(0) - 66) / 24);
        int maxDeps = Math.max(0, DeputyPermission.values().length - deputyRowsVisible);
        if (deputyScroll > maxDeps) deputyScroll = maxDeps;
        if (deputyScroll < 0) deputyScroll = 0;

        int inviteRowsVisible = Math.max(1, (GUI_HEIGHT - 10 - contentTop(0) - 58) / 20);
        int maxInvites = Math.max(0, snapshot.invites().size() - inviteRowsVisible);
        if (inviteScroll > maxInvites) inviteScroll = maxInvites;
        if (inviteScroll < 0) inviteScroll = 0;

        int supplyRowsVisible = Math.max(1, (GUI_HEIGHT - 10 - contentTop(0)) / 24);
        int maxSupply = Math.max(0, snapshot.requests().size() - supplyRowsVisible);
        if (supplyScroll > maxSupply) supplyScroll = maxSupply;
        if (supplyScroll < 0) supplyScroll = 0;

        int maxBrigMembers = Math.max(0, snapshot.members().size() - BRIG_MEMBER_ROWS);
        if (brigMemberScroll > maxBrigMembers) brigMemberScroll = maxBrigMembers;
        if (brigMemberScroll < 0) brigMemberScroll = 0;

        int brigJailedRowsVisible = Math.max(1, (GUI_HEIGHT - 10 - brigJailedY(0)) / 22);
        int maxBrigJailed = Math.max(0, snapshot.jailed().size() - brigJailedRowsVisible);
        if (brigJailedScroll > maxBrigJailed) brigJailedScroll = maxBrigJailed;
        if (brigJailedScroll < 0) brigJailedScroll = 0;
    }

    @Override
    public void tick() {
        super.tick();
        appear += (1.0F - appear) * 0.2F;
    }

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int dir = -(int) Math.signum(scrollY);
            if (activeTab == Tab.ROLE) {
                int x = guiLeft() + SIDEBAR_WIDTH + 12;
                int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
                int y = contentTop(guiTop()) + 30;
                int h = (GUI_HEIGHT - 32) - 10 - y;
                if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h) {
                    roleScroll += dir;
                    clampScroll();
                    return true;
                }
            } else if (activeTab == Tab.DEPUTY) {
                 int x = guiLeft() + SIDEBAR_WIDTH + 12;
                 int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
                 int y = contentTop(guiTop()) + 66;
                 if (mouseX >= x && mouseX <= x + w && mouseY >= y) {
                     deputyScroll += dir;
                     clampScroll();
                     return true;
                 }
            } else if (activeTab == Tab.INVITE) {
                 int x = guiLeft() + SIDEBAR_WIDTH + 12;
                 int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
                 int y = contentTop(guiTop()) + 58;
                 if (mouseX >= x && mouseX <= x + w && mouseY >= y) {
                     inviteScroll += dir;
                     clampScroll();
                     return true;
                 }
            } else if (activeTab == Tab.SUPPLY) {
                 int x = guiLeft() + SIDEBAR_WIDTH + 12;
                 int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
                 int y = contentTop(guiTop());
                 if (mouseX >= x && mouseX <= x + w && mouseY >= y) {
                     supplyScroll += dir;
                     clampScroll();
                     return true;
                 }
            } else if (activeTab == Tab.BRIG) {
                 int x = guiLeft() + SIDEBAR_WIDTH + 12;
                 int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
                 int top = guiTop();
                 int membersY = brigMembersY(top);
                 int jailedY = brigJailedY(top);
                 if (mouseX >= x && mouseX <= x + w && mouseY >= membersY && mouseY < jailedY) {
                     brigMemberScroll += dir;
                     clampScroll();
                     return true;
                 }
                 if (mouseX >= x && mouseX <= x + w && mouseY >= jailedY) {
                     brigJailedScroll += dir;
                     clampScroll();
                     return true;
                 }
            }
            scroll += dir;
            clampScroll();
            return true;
        }
        return super.mouseScrolledScaled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float eased = easeOut(appear);
        int left = guiLeft();
        int top = guiTop() + Math.round((1.0F - eased) * 14.0F);
        int accent = 0xFF000000 | snapshot.teamColor();

        PjmGuiUtils.drawScreenPanel(graphics, left, top, GUI_WIDTH, GUI_HEIGHT, SIDEBAR_WIDTH, HEADER_HEIGHT);
        graphics.fill(left, top + HEADER_HEIGHT - 2, left + GUI_WIDTH, top + HEADER_HEIGHT, accent);

        graphics.drawString(font, getTitle(), left + 8, top + 8, PjmGuiUtils.TEXT_PRIMARY, false);
        graphics.drawString(font, ellipsize(snapshot.teamName(), 160), left + 180, top + 8, PjmGuiUtils.TEXT_DIM, false);
        boolean closeHovered = mouseX >= left + GUI_WIDTH - 28 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_HEIGHT;
        graphics.drawString(font, "X", left + GUI_WIDTH - 18, top + 8,
                closeHovered ? 0xFFD06060 : 0xFFB05050, false);

        drawMembers(graphics, left, top, mouseX, mouseY);
        drawKickButton(graphics, left, top, mouseX, mouseY);
        drawTabs(graphics, left, top, mouseX, mouseY);

        if (activeTab == Tab.ROLE) {
            drawRolePanel(graphics, left, top, mouseX, mouseY);
        } else if (activeTab == Tab.DEPUTY) {
            drawDeputyPanel(graphics, left, top, mouseX, mouseY);
        } else if (activeTab == Tab.ORDER) {
            drawOrderPanel(graphics, left, top, mouseX, mouseY);
        } else if (activeTab == Tab.INVITE) {
            drawInvitePanel(graphics, left, top, mouseX, mouseY);
        } else if (activeTab == Tab.SUPPLY) {
            drawSupplyPanel(graphics, left, top, mouseX, mouseY);
        } else if (activeTab == Tab.BRIG) {
            drawBrigPanel(graphics, left, top, mouseX, mouseY);
        }
    }

    private void drawMembers(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + 8;
        int right = left + SIDEBAR_WIDTH - 8;
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.members"),
                x, top + HEADER_HEIGHT + 8, PjmGuiUtils.TEXT_LABEL, false);

        drawSearchBox(graphics, x, top + HEADER_HEIGHT + 20, right - x, mouseX, mouseY);

        int y = memberListTop(top);
        List<FactionManagementSnapshot.MemberEntry> members = visibleMembers();
        int rows = rowsVisible();
        for (int i = scroll; i < members.size() && i < scroll + rows; i++) {
            FactionManagementSnapshot.MemberEntry member = members.get(i);
            boolean selected = i == selectedMember;
            boolean hovered = mouseX >= x && mouseX <= right && mouseY >= y && mouseY <= y + MEMBER_ROW_HEIGHT - 4;
            int bg = selected ? PjmGuiUtils.SCREEN_SELECT : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
            graphics.fill(x, y, right, y + MEMBER_ROW_HEIGHT - 4, bg);
            int textX = x + 8;
            if (member.commander()) {
                FactionRankIcons.draw(graphics, FactionRankIcons.COMMANDER, x + 6, y + 4, 16);
                textX = x + 26;
            } else if (member.deputy()) {
                FactionRankIcons.draw(graphics, FactionRankIcons.DEPUTY, x + 6, y + 4, 16);
                textX = x + 26;
            }
            // Точка статуса справа: зелёная — онлайн, серая — оффлайн.
            graphics.fill(right - 8, y + 9, right - 4, y + 13,
                    member.online() ? 0xFF7CD68A : 0xFF5A5A62);
            int avail = right - textX - 14;
            int nameColor = selected ? PjmGuiUtils.ACCENT : member.online() ? PjmGuiUtils.TEXT_DIM : PjmGuiUtils.TEXT_MUTED;
            graphics.drawString(font, ellipsize(member.name(), avail), textX, y + 5, nameColor, false);
            graphics.drawString(font, roleName(member.roleId()), textX, y + 16,
                    member.roleId().isBlank() ? PjmGuiUtils.TEXT_MUTED : PjmGuiUtils.TEXT_GOLD, false);
            y += MEMBER_ROW_HEIGHT;
        }

        if (members.isEmpty()) {
            graphics.drawString(font, Component.translatable(snapshot.members().isEmpty()
                            ? "gui.pjmbasemod.faction.manage.no_members"
                            : "gui.pjmbasemod.faction.manage.search.no_match"),
                    x, y + 4, 0xFF777777, false);
        }
    }

    private void drawKickButton(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        if (!snapshot.viewerCanKick()) return;
        int[] r = kickButtonRect(left, top);
        boolean enabled = canKickSelected();
        boolean hovered = enabled && mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3];
        int bg = !enabled ? PjmGuiUtils.BTN_DISABLED : hovered ? PjmGuiUtils.BTN_RED_HOVER : PjmGuiUtils.BTN_RED;
        graphics.fill(r[0], r[1], r[0] + r[2], r[1] + r[3], bg);
        graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.manage.kick"),
                r[0] + r[2] / 2, r[1] + 7, enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
    }

    private void drawSearchBox(GuiGraphics graphics, int x, int y, int w, int mouseX, int mouseY) {
        if (searchBox == null) return;
        boolean focused = searchBox.isFocused();
        graphics.fill(x, y, x + w, y + 14, focused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
        drawBorder(graphics, x, y, w, 14, focused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        searchBox.setX(x + 5);
        searchBox.setY(y + 3);
        searchBox.setWidth(w - 10);
        searchBox.render(graphics, mouseX, mouseY, 0);
        if (!focused && searchBox.getValue().isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.search.placeholder"),
                    x + 5, y + 3, PjmGuiUtils.TEXT_MUTED, false);
        }
    }

    private void drawTabs(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        List<Tab> tabs = availableTabs();
        if (tabs.isEmpty()) return;
        int x = left + SIDEBAR_WIDTH + 12;
        int y = top + HEADER_HEIGHT + 6;
        int panelW = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int tabW = panelW / tabs.size();
        for (int i = 0; i < tabs.size(); i++) {
            Tab tab = tabs.get(i);
            int tx = x + i * tabW;
            boolean current = tab == activeTab;
            boolean hovered = mouseX >= tx && mouseX <= tx + tabW - 2 && mouseY >= y && mouseY <= y + TAB_HEIGHT;
            int bg = current ? PjmGuiUtils.SCREEN_SELECT : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
            graphics.fill(tx, y, tx + tabW - 2, y + TAB_HEIGHT, bg);
            if (current) graphics.fill(tx, y, tx + 3, y + TAB_HEIGHT, PjmGuiUtils.ACCENT);
            graphics.drawCenteredString(font, tabTitle(tab), tx + (tabW - 2) / 2, y + 5,
                    current ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
        }
    }

    private Component tabTitle(Tab tab) {
        return switch (tab) {
            case ROLE -> Component.translatable("gui.pjmbasemod.faction.manage.tab.role");
            case DEPUTY -> Component.translatable("gui.pjmbasemod.faction.manage.tab.deputy");
            case ORDER -> Component.translatable("gui.pjmbasemod.faction.manage.tab.order");
            case INVITE -> Component.translatable("gui.pjmbasemod.faction.manage.tab.invite");
            case SUPPLY -> Component.translatable("gui.pjmbasemod.faction.manage.tab.supply");
            case BRIG -> Component.translatable("gui.pjmbasemod.faction.manage.tab.brig");
        };
    }

    private int contentTop(int top) {
        return top + HEADER_HEIGHT + 6 + TAB_HEIGHT + 8;
    }

    private void drawRolePanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        FactionManagementSnapshot.MemberEntry member = selectedMemberEntry();
        int x = left + SIDEBAR_WIDTH + 12;
        int y = contentTop(top);
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;

        if (member == null) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.select_member"),
                    x, y, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        graphics.drawString(font, member.name(), x, y, PjmGuiUtils.TEXT_PRIMARY, false);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.current_role",
                roleName(member.roleId())), x, y + 12, PjmGuiUtils.TEXT_LABEL, false);
        y += 30;

        int listBottom = top + GUI_HEIGHT - 32;
        int rowsVisible = Math.max(1, (listBottom - y) / ROLE_ROW_HEIGHT);
        List<FactionSelectionSnapshot.RoleEntry> roles = snapshot.roles();

        for (int i = roleScroll; i < roles.size() && i < roleScroll + rowsVisible; i++) {
            FactionSelectionSnapshot.RoleEntry role = roles.get(i);
            boolean selected = role.id().equals(member.roleId());
            boolean available = role.available() || selected;
            boolean hovered = available && mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + ROLE_ROW_HEIGHT - 4;
            int bg = !available ? PjmGuiUtils.SCREEN_ROW_LOCKED : selected ? PjmGuiUtils.SCREEN_SELECT : hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
            graphics.fill(x, y, x + w, y + ROLE_ROW_HEIGHT - 4, bg);
            graphics.fill(x, y, x + 3, y + ROLE_ROW_HEIGHT - 4, 0xFF000000 | role.color());
            graphics.drawString(font, ellipsize(role.displayName(), w - 116),
                    x + 10, y + 7, available ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);
            graphics.drawString(font, roleLimitText(role), x + w - 82, y + 7,
                    role.disabled() || role.full() ? PjmGuiUtils.TEXT_GOLD : PjmGuiUtils.TEXT_LABEL, false);
            y += ROLE_ROW_HEIGHT;
        }

        int clearY = top + GUI_HEIGHT - 32;
        boolean clearHovered = mouseX >= x && mouseX <= x + w && mouseY >= clearY && mouseY <= clearY + 22;
        graphics.fill(x, clearY, x + w, clearY + 22, clearHovered ? PjmGuiUtils.BTN_RED_HOVER : PjmGuiUtils.BTN_RED);
        graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.manage.clear_role"),
                x + w / 2, clearY + 7, PjmGuiUtils.TEXT_PRIMARY);
    }

    private void drawDeputyPanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        FactionManagementSnapshot.MemberEntry member = selectedMemberEntry();
        int x = left + SIDEBAR_WIDTH + 12;
        int y = contentTop(top);
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;

        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.deputy.count",
                snapshot.deputyCount(), snapshot.maxDeputies()), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 18;

        if (member == null) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.select_member"),
                    x, y, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        graphics.drawString(font, member.name(), x, y, PjmGuiUtils.TEXT_PRIMARY, false);
        y += 18;

        // Переключатель «Назначить замом»
        boolean isDeputy = member.deputy();
        boolean toggleHovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 22;
        int toggleBg = isDeputy ? PjmGuiUtils.BTN_GREEN : toggleHovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
        graphics.fill(x, y, x + w, y + 22, toggleBg);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.deputy.toggle"), x + 10, y + 7,
                PjmGuiUtils.TEXT_PRIMARY, false);
        graphics.drawString(font, isDeputy ? "ON" : "OFF", x + w - 30, y + 7, isDeputy ? 0xFF7CD68A : PjmGuiUtils.TEXT_MUTED, false);
        y += 30;

        // Чекбоксы прав (активны только если зам)
        DeputyPermission[] perms = DeputyPermission.values();
        int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / 24);

        for (int i = deputyScroll; i < perms.length && i < deputyScroll + rowsVisible; i++) {
            DeputyPermission perm = perms[i];
            boolean checked = DeputyPermission.has(member.deputyPerms(), perm);
            boolean enabled = isDeputy;
            boolean hovered = enabled && mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 20;
            int bg = hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW;
            graphics.fill(x, y, x + w, y + 20, bg);
            int box = enabled ? (checked ? 0xFF7CD68A : 0xFF555560) : 0xFF333338;
            graphics.fill(x + 6, y + 5, x + 16, y + 15, box);
            graphics.drawString(font, permTitle(perm), x + 24, y + 6,
                    enabled ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);
            y += 24;
        }
    }

    private Component permTitle(DeputyPermission perm) {
        return switch (perm) {
            case ASSIGN_ROLES -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.assign_roles");
            case SET_ORDER -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.set_order");
            case OPEN_GUI -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.open_gui");
            case INVITE -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.invite");
            case KICK -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.kick");
            case LAUNCH_MISSILE -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.launch_missile");
            case APPROVE_SUPPLY -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.approve_supply");
            case BRIG -> Component.translatable("gui.pjmbasemod.faction.manage.deputy.perm.brig");
        };
    }

    private void drawOrderPanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + SIDEBAR_WIDTH + 12;
        int y = contentTop(top);
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;

        // Текущий приказ
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.current"), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;
        if (snapshot.orderText().isBlank()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.none"), x, y, PjmGuiUtils.TEXT_MUTED, false);
        } else {
            graphics.drawString(font, ellipsize(snapshot.orderText(), w), x, y, PjmGuiUtils.TEXT_PRIMARY, false);
            y += 11;
            String meta = Component.translatable("gui.pjmbasemod.faction.order.author", snapshot.orderAuthor()).getString();
            if (snapshot.orderSecondsRemaining() >= 0) {
                meta += "  " + Component.translatable("gui.pjmbasemod.faction.order.remaining",
                        snapshot.orderSecondsRemaining()).getString();
            } else {
                meta += "  " + Component.translatable("gui.pjmbasemod.faction.order.remaining_permanent").getString();
            }
            graphics.drawString(font, meta, x, y, PjmGuiUtils.TEXT_MUTED, false);
        }
        y += 22;

        // Переключатель типа приказа
        int typeW = (w - 8) / 3;
        for (int i = 0; i < ORDER_TYPES.length; i++) {
            OrderType type = ORDER_TYPES[i];
            int tx = x + i * (typeW + 4);
            boolean selected = type == orderType;
            boolean hovered = mouseX >= tx && mouseX <= tx + typeW && mouseY >= y && mouseY <= y + 20;
            graphics.fill(tx, y, tx + typeW, y + 20,
                    selected ? PjmGuiUtils.SCREEN_ROW_HOVER : (hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW));
            if (selected) drawBorder(graphics, tx, y, typeW, 20, PjmGuiUtils.ACCENT_DIM);
            graphics.drawCenteredString(font, Component.translatable(type.translationKey()),
                    tx + typeW / 2, y + 6, selected ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
        }
        y += 26;

        int boxH = 22;
        if (orderType.isCombat()) {
            // Список точек захвата — цель боевого приказа
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.pick_point"),
                    x, y, PjmGuiUtils.TEXT_LABEL, false);
            y += 12;
            List<CapturePoint> points = orderPoints();
            if (points.isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.no_points"),
                        x, y, PjmGuiUtils.TEXT_MUTED, false);
            }
            int rowH = 18;
            for (int i = 0; i < points.size() && i < ORDER_POINT_ROWS; i++) {
                CapturePoint cp = points.get(i);
                int ry = y + i * rowH;
                boolean selected = cp.id().equals(orderPointId);
                boolean hovered = mouseX >= x && mouseX <= x + w && mouseY >= ry && mouseY <= ry + rowH - 2;
                graphics.fill(x, ry, x + w, ry + rowH - 2,
                        selected || hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
                if (selected) drawBorder(graphics, x, ry, w, rowH - 2, PjmGuiUtils.ACCENT_DIM);
                graphics.fill(x + 4, ry + 5, x + 10, ry + 11, 0xFF000000 | cp.ownerColor());
                graphics.drawString(font, cp.displayName(), x + 16, ry + 4,
                        selected ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);
            }
            y += ORDER_POINT_ROWS * rowH + 8;
        } else {
            // Поле ввода
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.title"), x, y, PjmGuiUtils.TEXT_LABEL, false);
            y += 12;
            boolean isFocused = orderEditBox.isFocused();
            graphics.fill(x, y, x + w, y + boxH, isFocused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
            drawBorder(graphics, x, y, w, boxH, isFocused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);

            orderEditBox.setX(x + 6);
            orderEditBox.setY(y + 3);
            orderEditBox.setWidth(w - 12);
            orderEditBox.render(graphics, mouseX, mouseY, 0);

            if (!isFocused && orderEditBox.getValue().isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.placeholder"), x + 6, y + 7, PjmGuiUtils.TEXT_MUTED, false);
            }
            y += boxH + 8;
        }

        // TTL-переключатель
        int ttlW = w / 2 - 4;
        boolean ttlHovered = mouseX >= x && mouseX <= x + ttlW && mouseY >= y && mouseY <= y + 22;
        graphics.fill(x, y, x + ttlW, y + 22, ttlHovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.order.ttl", ttlLabel()),
                x + 8, y + 7, PjmGuiUtils.TEXT_PRIMARY, false);

        // Кнопка «Отправить»
        int sendX = x + ttlW + 8;
        int sendW = w - ttlW - 8;
        boolean sendHovered = mouseX >= sendX && mouseX <= sendX + sendW && mouseY >= y && mouseY <= y + 22;
        graphics.fill(sendX, y, sendX + sendW, y + 22, sendHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN);
        graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.order.send"),
                sendX + sendW / 2, y + 7, PjmGuiUtils.TEXT_PRIMARY);
        y += 30;

        // Кнопка «Снять»
        boolean clearHovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 22;
        graphics.fill(x, y, x + w, y + 22, clearHovered ? PjmGuiUtils.BTN_RED_HOVER : PjmGuiUtils.BTN_RED);
        graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.order.clear"),
                x + w / 2, y + 7, PjmGuiUtils.TEXT_PRIMARY);
    }

    private void drawInvitePanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + SIDEBAR_WIDTH + 12;
        int y = contentTop(top);
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;

        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.invite.title"),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;

        // Поле ввода ника + кнопка «Пригласить» в одной строке
        int boxH = 22;
        int btnW = 74;
        int boxW = w - btnW - 8;
        boolean focused = inviteBox.isFocused();
        graphics.fill(x, y, x + boxW, y + boxH, focused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
        drawBorder(graphics, x, y, boxW, boxH, focused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        inviteBox.setX(x + 6);
        inviteBox.setY(y + 3);
        inviteBox.setWidth(boxW - 12);
        inviteBox.render(graphics, mouseX, mouseY, 0);
        if (!focused && inviteBox.getValue().isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.invite.placeholder"),
                    x + 6, y + 7, PjmGuiUtils.TEXT_MUTED, false);
        }

        int btnX = x + boxW + 8;
        boolean canSend = !inviteBox.getValue().isBlank();
        boolean btnHovered = canSend && mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= y && mouseY <= y + boxH;
        graphics.fill(btnX, y, btnX + btnW, y + boxH,
                !canSend ? PjmGuiUtils.BTN_DISABLED : btnHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN);
        graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.manage.invite.button"),
                btnX + btnW / 2, y + 7, canSend ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
        y += boxH + 10;

        // Список активных приглашений: ник + остаток срока + ✕ для отзыва
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.invite.active",
                snapshot.invites().size()), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 14;

        List<FactionManagementSnapshot.InviteEntry> invites = snapshot.invites();
        if (invites.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.invite.list_empty"),
                    x, y + 2, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }
        int rowH = 20;
        int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / rowH);
        for (int i = inviteScroll; i < invites.size() && i < inviteScroll + rowsVisible; i++) {
            FactionManagementSnapshot.InviteEntry invite = invites.get(i);
            boolean hovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + rowH - 2;
            graphics.fill(x, y, x + w, y + rowH - 2, hovered ? PjmGuiUtils.SCREEN_ROW_HOVER : PjmGuiUtils.SCREEN_ROW);
            graphics.drawString(font, ellipsize(invite.name(), w - 90), x + 6, y + 5, PjmGuiUtils.TEXT_PRIMARY, false);
            String expiry = invite.minutesRemaining() < 0
                    ? Component.translatable("gui.pjmbasemod.faction.invite.no_expiry").getString()
                    : Component.translatable("gui.pjmbasemod.faction.invite.expires_minutes",
                            invite.minutesRemaining()).getString();
            graphics.drawString(font, expiry, x + w - font.width(expiry) - 22, y + 5, PjmGuiUtils.TEXT_MUTED, false);
            boolean removeHovered = mouseX >= x + w - 16 && mouseX <= x + w - 4 && mouseY >= y && mouseY <= y + rowH - 2;
            graphics.drawString(font, "✕", x + w - 13, y + 5, removeHovered ? 0xFFD06060 : 0xFFB05050, false);
            y += rowH;
        }
    }

    private void drawSupplyPanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + SIDEBAR_WIDTH + 12;
        int y = contentTop(top);
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;

        List<FactionManagementSnapshot.RequestEntry> requests = snapshot.requests();
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.supply.title",
                requests.size()), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 14;

        if (requests.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.supply.empty"),
                    x, y + 2, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }

        int rowH = 24;
        int btnW = 58;
        int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / rowH);
        for (int i = supplyScroll; i < requests.size() && i < supplyScroll + rowsVisible; i++) {
            FactionManagementSnapshot.RequestEntry request = requests.get(i);
            graphics.fill(x, y, x + w, y + rowH - 4, PjmGuiUtils.SCREEN_ROW);

            String info = request.playerName() + " — " + request.displayName() + " (" + request.cost() + ")";
            graphics.drawString(font, ellipsize(info, w - 2 * btnW - 20), x + 6, y + 4, PjmGuiUtils.TEXT_PRIMARY, false);
            graphics.drawString(font, formatSeconds(request.secondsRemaining()), x + 6, y + 13, PjmGuiUtils.TEXT_MUTED, false);

            int denyX = x + w - btnW;
            int approveX = denyX - btnW - 4;
            boolean approveHovered = mouseX >= approveX && mouseX <= approveX + btnW && mouseY >= y && mouseY <= y + rowH - 4;
            boolean denyHovered = mouseX >= denyX && mouseX <= denyX + btnW && mouseY >= y && mouseY <= y + rowH - 4;
            graphics.fill(approveX, y + 2, approveX + btnW, y + rowH - 6, approveHovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN);
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.manage.supply.approve"),
                    approveX + btnW / 2, y + 6, PjmGuiUtils.TEXT_PRIMARY);
            graphics.fill(denyX, y + 2, denyX + btnW, y + rowH - 6, denyHovered ? PjmGuiUtils.BTN_RED_HOVER : PjmGuiUtils.BTN_RED);
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.manage.supply.deny"),
                    denyX + btnW / 2, y + 6, PjmGuiUtils.TEXT_PRIMARY);

            y += rowH;
        }
    }

    /** Верх списка «на посадку» — сразу под причиной и полем минут (без учёта скролла и count'а). */
    private int brigMembersY(int top) {
        return contentTop(top) + 12 + 22 + 8 + 22 + 10 + 12;
    }

    /** Верх списка сидящих — под фиксированной высотой списка «на посадку» (BRIG_MEMBER_ROWS строк). */
    private int brigJailedY(int top) {
        return brigMembersY(top) + BRIG_MEMBER_ROWS * BRIG_ROW_HEIGHT + 8 + 12;
    }

    /** Можно ли посадить: онлайн, не командир, не сам зритель и ещё не сидит. */
    private boolean canJail(FactionManagementSnapshot.MemberEntry member) {
        if (!member.online() || member.commander()) return false;
        if (minecraft != null && minecraft.player != null
                && member.playerId().equals(minecraft.player.getUUID())) return false;
        for (FactionManagementSnapshot.BrigEntry entry : snapshot.jailed()) {
            if (entry.playerId().equals(member.playerId()) && entry.secondsRemaining() > 0) return false;
        }
        return true;
    }

    /** Минуты из поля ввода, зажатые в {@code 1..brigMaxMinutes()}. Пустое/битое значение — 30 (или максимум). */
    private int brigMinutesValue() {
        int max = Math.max(1, snapshot.brigMaxMinutes());
        if (brigMinutesBox == null) return Math.min(30, max);
        try {
            return Mth.clamp(Integer.parseInt(brigMinutesBox.getValue().trim()), 1, max);
        } catch (NumberFormatException e) {
            return Math.min(30, max);
        }
    }

    private void drawBrigPanel(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top);
        int boxH = 22;

        // Причина
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.brig.reason"), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;
        boolean reasonFocused = brigReasonBox.isFocused();
        graphics.fill(x, y, x + w, y + boxH, reasonFocused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
        drawBorder(graphics, x, y, w, boxH, reasonFocused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        brigReasonBox.setX(x + 6);
        brigReasonBox.setY(y + 3);
        brigReasonBox.setWidth(w - 12);
        brigReasonBox.render(graphics, mouseX, mouseY, 0);
        if (!reasonFocused && brigReasonBox.getValue().isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.brig.reason_placeholder"),
                    x + 6, y + 7, PjmGuiUtils.TEXT_MUTED, false);
        }
        y += boxH + 8;

        // Минуты
        Component minutesLabel = Component.translatable("gui.pjmbasemod.brig.minutes", snapshot.brigMaxMinutes());
        graphics.drawString(font, minutesLabel, x, y + 7, PjmGuiUtils.TEXT_LABEL, false);
        int minutesBoxX = x + font.width(minutesLabel) + 8;
        int minutesW = 50;
        boolean minutesFocused = brigMinutesBox.isFocused();
        graphics.fill(minutesBoxX, y, minutesBoxX + minutesW, y + boxH, minutesFocused ? 0xBB151510 : PjmGuiUtils.SCREEN_ROW);
        drawBorder(graphics, minutesBoxX, y, minutesW, boxH, minutesFocused ? PjmGuiUtils.ACCENT_DIM : PjmGuiUtils.SCREEN_BORDER);
        brigMinutesBox.setX(minutesBoxX + 6);
        brigMinutesBox.setY(y + 3);
        brigMinutesBox.setWidth(minutesW - 12);
        brigMinutesBox.render(graphics, mouseX, mouseY, 0);
        y += boxH + 10;

        // Список членов «на посадку»
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.brig.members"), x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;
        List<FactionManagementSnapshot.MemberEntry> members = snapshot.members();
        if (members.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.manage.no_members"),
                    x, y + 4, PjmGuiUtils.TEXT_MUTED, false);
        }
        for (int i = brigMemberScroll; i < members.size() && i < brigMemberScroll + BRIG_MEMBER_ROWS; i++) {
            FactionManagementSnapshot.MemberEntry member = members.get(i);
            int ry = y + (i - brigMemberScroll) * BRIG_ROW_HEIGHT;
            boolean jailable = canJail(member);
            graphics.fill(x, ry, x + w, ry + BRIG_ROW_HEIGHT - 2, PjmGuiUtils.SCREEN_ROW);
            int btnW = 66;
            int btnX = x + w - btnW;
            graphics.drawString(font, ellipsize(member.name(), btnX - x - 12), x + 6, ry + 5,
                    jailable ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED, false);
            boolean hovered = jailable && mouseX >= btnX && mouseX <= btnX + btnW
                    && mouseY >= ry && mouseY <= ry + BRIG_ROW_HEIGHT - 2;
            graphics.fill(btnX, ry, btnX + btnW, ry + BRIG_ROW_HEIGHT - 2,
                    !jailable ? PjmGuiUtils.BTN_DISABLED : hovered ? PjmGuiUtils.BTN_RED_HOVER : PjmGuiUtils.BTN_RED);
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.brig.jail"),
                    btnX + btnW / 2, ry + 6, jailable ? PjmGuiUtils.TEXT_PRIMARY : PjmGuiUtils.TEXT_MUTED);
        }
        y += BRIG_MEMBER_ROWS * BRIG_ROW_HEIGHT + 8;

        // Список сидящих
        List<FactionManagementSnapshot.BrigEntry> jailed = snapshot.jailed();
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.brig.jailed", jailed.size()),
                x, y, PjmGuiUtils.TEXT_LABEL, false);
        y += 12;
        if (jailed.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.brig.jailed_empty"),
                    x, y + 2, PjmGuiUtils.TEXT_MUTED, false);
            return;
        }
        int jailedRowH = 22;
        int jailedRowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / jailedRowH);
        int btnW = 74;
        for (int i = brigJailedScroll; i < jailed.size() && i < brigJailedScroll + jailedRowsVisible; i++) {
            FactionManagementSnapshot.BrigEntry entry = jailed.get(i);
            int ry = y + (i - brigJailedScroll) * jailedRowH;
            graphics.fill(x, ry, x + w, ry + jailedRowH - 2, PjmGuiUtils.SCREEN_ROW);
            int btnX = x + w - btnW;
            String info = entry.name() + " — " + formatSeconds(entry.secondsRemaining());
            graphics.drawString(font, ellipsize(info, btnX - x - 12), x + 6, ry + 4, PjmGuiUtils.TEXT_PRIMARY, false);
            graphics.drawString(font, ellipsize(entry.reason(), btnX - x - 12), x + 6, ry + 13, PjmGuiUtils.TEXT_MUTED, false);
            boolean hovered = mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= ry && mouseY <= ry + jailedRowH - 2;
            graphics.fill(btnX, ry + 2, btnX + btnW, ry + jailedRowH - 4,
                    hovered ? PjmGuiUtils.BTN_GREEN_HOVER : PjmGuiUtils.BTN_GREEN);
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.brig.release"),
                    btnX + btnW / 2, ry + 8, PjmGuiUtils.TEXT_PRIMARY);
        }
    }

    /** Остаток срока заявки в формате мм:сс. */
    private String formatSeconds(int seconds) {
        int s = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60);
    }

    private String ttlLabel() {
        int ttl = TTL_PRESETS[ttlIndex];
        return ttl <= 0
                ? Component.translatable("gui.pjmbasemod.faction.order.ttl_permanent").getString()
                : Component.translatable("gui.pjmbasemod.faction.order.ttl_minutes", ttl).getString();
    }

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);
        int left = guiLeft();
        int top = guiTop() + Math.round((1.0F - easeOut(appear)) * 14.0F);

        // Закрытие
        if (mouseX >= left + GUI_WIDTH - 28 && mouseX <= left + GUI_WIDTH
                && mouseY >= top && mouseY <= top + HEADER_HEIGHT) {
            PjmUiSounds.playClick();
            onClose();
            return true;
        }

        // Поле поиска — фокус ставит сам EditBox через Screen.mouseClicked
        int memberX = left + 8;
        int memberRight = left + SIDEBAR_WIDTH - 8;
        int searchY = top + HEADER_HEIGHT + 20;
        if (mouseX >= memberX && mouseX <= memberRight && mouseY >= searchY && mouseY <= searchY + 14) {
            return super.mouseClickedScaled(mouseX, mouseY, button);
        }

        // Список членов
        int memberY = memberListTop(top);
        List<FactionManagementSnapshot.MemberEntry> members = visibleMembers();
        for (int i = scroll; i < members.size() && i < scroll + rowsVisible(); i++) {
            int y = memberY + (i - scroll) * MEMBER_ROW_HEIGHT;
            if (mouseX >= memberX && mouseX <= memberRight
                    && mouseY >= y && mouseY <= y + MEMBER_ROW_HEIGHT - 4) {
                selectedMember = i;
                PjmUiSounds.playClick();
                return true;
            }
        }

        // Кнопка «Исключить» внизу сайдбара
        if (snapshot.viewerCanKick()) {
            int[] kr = kickButtonRect(left, top);
            if (mouseX >= kr[0] && mouseX <= kr[0] + kr[2] && mouseY >= kr[1] && mouseY <= kr[1] + kr[3]) {
                if (canKickSelected()) {
                    PjmUiSounds.playPress();
                    PjmNetworking.sendToServer(new ManageFactionKickPacket(selectedMemberEntry().playerId()));
                }
                return true;
            }
        }

        // Табы
        List<Tab> tabs = availableTabs();
        int tabX = left + SIDEBAR_WIDTH + 12;
        int tabY = top + HEADER_HEIGHT + 6;
        int panelW = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        if (!tabs.isEmpty()) {
            int tabW = panelW / tabs.size();
            for (int i = 0; i < tabs.size(); i++) {
                int tx = tabX + i * tabW;
                if (mouseX >= tx && mouseX <= tx + tabW - 2 && mouseY >= tabY && mouseY <= tabY + TAB_HEIGHT) {
                    activeTab = tabs.get(i);
                    PjmUiSounds.playClick();
                    return true;
                }
            }
        }

        if (activeTab == Tab.ROLE) return roleClick(left, top, mouseX, mouseY);
        if (activeTab == Tab.DEPUTY) return deputyClick(left, top, mouseX, mouseY);
        if (activeTab == Tab.ORDER) return orderClick(left, top, mouseX, mouseY, button);
        if (activeTab == Tab.INVITE) return inviteClick(left, top, mouseX, mouseY, button);
        if (activeTab == Tab.SUPPLY) return supplyClick(left, top, mouseX, mouseY);
        if (activeTab == Tab.BRIG) return brigClick(left, top, mouseX, mouseY, button);
        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    private boolean roleClick(int left, int top, int mouseX, int mouseY) {
        FactionManagementSnapshot.MemberEntry member = selectedMemberEntry();
        if (member == null) return true;
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top) + 30;
        int listBottom = top + GUI_HEIGHT - 32;
        int rowsVisible = Math.max(1, (listBottom - y) / ROLE_ROW_HEIGHT);
        List<FactionSelectionSnapshot.RoleEntry> roles = snapshot.roles();
        
        for (int i = roleScroll; i < roles.size() && i < roleScroll + rowsVisible; i++) {
            FactionSelectionSnapshot.RoleEntry role = roles.get(i);
            boolean selected = role.id().equals(member.roleId());
            boolean available = role.available() || selected;
            if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + ROLE_ROW_HEIGHT - 4) {
                if (available) {
                    PjmUiSounds.playPress();
                    PjmNetworking.sendToServer(new ManageFactionRolePacket(member.playerId(), role.id()));
                }
                return true;
            }
            y += ROLE_ROW_HEIGHT;
        }
        int clearY = top + GUI_HEIGHT - 32;
        if (mouseX >= x && mouseX <= x + w && mouseY >= clearY && mouseY <= clearY + 22) {
            PjmUiSounds.playPress();
            PjmNetworking.sendToServer(new ManageFactionRolePacket(member.playerId(), ""));
            return true;
        }
        return true;
    }

    private boolean deputyClick(int left, int top, int mouseX, int mouseY) {
        FactionManagementSnapshot.MemberEntry member = selectedMemberEntry();
        if (member == null) return true;
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top) + 18 + 18; // count + name

        // Toggle
        if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 22) {
            boolean newDeputy = !member.deputy();
            int perms = newDeputy ? member.deputyPerms() : 0;
            PjmUiSounds.playPress();
            PjmNetworking.sendToServer(new ManageFactionDeputyPacket(member.playerId(), newDeputy, perms));
            return true;
        }
        y += 30;

        // Чекбоксы прав
        if (member.deputy()) {
            DeputyPermission[] perms = DeputyPermission.values();
            int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / 24);
            for (int i = deputyScroll; i < perms.length && i < deputyScroll + rowsVisible; i++) {
                DeputyPermission perm = perms[i];
                if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 20) {
                    int permsMask = member.deputyPerms() ^ perm.bit();
                    PjmUiSounds.playClick();
                    PjmNetworking.sendToServer(new ManageFactionDeputyPacket(member.playerId(), true,
                            DeputyPermission.sanitize(permsMask)));
                    return true;
                }
                y += 24;
            }
        }
        return true;
    }

    private boolean orderClick(int left, int top, int mouseX, int mouseY, int button) {
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top);
        // высота блока «текущий приказ»
        y += 12 + (snapshot.orderText().isBlank() ? 11 : 22) + 22;
        // переключатель типа приказа
        int typeW = (w - 8) / 3;
        if (mouseY >= y && mouseY <= y + 20) {
            for (int i = 0; i < ORDER_TYPES.length; i++) {
                int tx = x + i * (typeW + 4);
                if (mouseX >= tx && mouseX <= tx + typeW) {
                    orderType = ORDER_TYPES[i];
                    PjmUiSounds.playClick();
                    return true;
                }
            }
        }
        y += 26;

        int boxH = 22;
        if (orderType.isCombat()) {
            y += 12;
            List<CapturePoint> points = orderPoints();
            int rowH = 18;
            for (int i = 0; i < points.size() && i < ORDER_POINT_ROWS; i++) {
                int ry = y + i * rowH;
                if (mouseX >= x && mouseX <= x + w && mouseY >= ry && mouseY <= ry + rowH - 2) {
                    orderPointId = points.get(i).id();
                    PjmUiSounds.playClick();
                    return true;
                }
            }
            y += ORDER_POINT_ROWS * rowH + 8;
        } else {
            y += 12;
            // Поле ввода обрабатывается самим EditBox через super.mouseClicked
            if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + boxH) {
                return super.mouseClickedScaled(mouseX, mouseY, button);
            }
            y += boxH + 8;
        }

        int ttlW = w / 2 - 4;
        if (mouseX >= x && mouseX <= x + ttlW && mouseY >= y && mouseY <= y + 22) {
            ttlIndex = (ttlIndex + 1) % TTL_PRESETS.length;
            PjmUiSounds.playClick();
            return true;
        }
        int sendX = x + ttlW + 8;
        int sendW = w - ttlW - 8;
        if (mouseX >= sendX && mouseX <= sendX + sendW && mouseY >= y && mouseY <= y + 22) {
            sendOrder();
            return true;
        }
        y += 30;
        if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + 22) {
            PjmUiSounds.playPress();
            PjmNetworking.sendToServer(SetFactionOrderPacket.text("", 0));
            return true;
        }
        return true;
    }

    private boolean inviteClick(int left, int top, int mouseX, int mouseY, int button) {
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top) + 12;
        int boxH = 22;
        int btnW = 74;
        int boxW = w - btnW - 8;

        // Поле ввода — фокус ставит сам EditBox
        if (mouseX >= x && mouseX <= x + boxW && mouseY >= y && mouseY <= y + boxH) {
            return super.mouseClickedScaled(mouseX, mouseY, button);
        }
        int btnX = x + boxW + 8;
        if (mouseX >= btnX && mouseX <= btnX + btnW && mouseY >= y && mouseY <= y + boxH) {
            sendInvite();
            return true;
        }
        y += boxH + 10 + 14;

        List<FactionManagementSnapshot.InviteEntry> invites = snapshot.invites();
        int rowH = 20;
        int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / rowH);
        for (int i = inviteScroll; i < invites.size() && i < inviteScroll + rowsVisible; i++) {
            if (mouseX >= x + w - 16 && mouseX <= x + w - 4 && mouseY >= y && mouseY <= y + rowH - 2) {
                PjmUiSounds.playPress();
                PjmNetworking.sendToServer(new ManageFactionInvitePacket(invites.get(i).name(), false));
                return true;
            }
            y += rowH;
        }
        return true;
    }

    private boolean supplyClick(int left, int top, int mouseX, int mouseY) {
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top) + 14;

        List<FactionManagementSnapshot.RequestEntry> requests = snapshot.requests();
        if (requests.isEmpty()) return true;

        int rowH = 24;
        int btnW = 58;
        int rowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / rowH);
        for (int i = supplyScroll; i < requests.size() && i < supplyScroll + rowsVisible; i++) {
            FactionManagementSnapshot.RequestEntry request = requests.get(i);
            int denyX = x + w - btnW;
            int approveX = denyX - btnW - 4;
            if (mouseY >= y && mouseY <= y + rowH - 4) {
                if (mouseX >= approveX && mouseX <= approveX + btnW) {
                    PjmUiSounds.playPress();
                    PjmNetworking.sendToServer(new ManageFactionSupplyPacket(request.id(), true));
                    return true;
                }
                if (mouseX >= denyX && mouseX <= denyX + btnW) {
                    PjmUiSounds.playPress();
                    PjmNetworking.sendToServer(new ManageFactionSupplyPacket(request.id(), false));
                    return true;
                }
            }
            y += rowH;
        }
        return true;
    }

    private boolean brigClick(int left, int top, int mouseX, int mouseY, int button) {
        int x = left + SIDEBAR_WIDTH + 12;
        int w = GUI_WIDTH - SIDEBAR_WIDTH - 24;
        int y = contentTop(top);
        int boxH = 22;

        // Причина — фокус ставит сам EditBox
        y += 12;
        if (mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + boxH) {
            return super.mouseClickedScaled(mouseX, mouseY, button);
        }
        y += boxH + 8;

        // Минуты — фокус ставит сам EditBox
        Component minutesLabel = Component.translatable("gui.pjmbasemod.brig.minutes", snapshot.brigMaxMinutes());
        int minutesBoxX = x + font.width(minutesLabel) + 8;
        int minutesW = 50;
        if (mouseX >= minutesBoxX && mouseX <= minutesBoxX + minutesW && mouseY >= y && mouseY <= y + boxH) {
            return super.mouseClickedScaled(mouseX, mouseY, button);
        }
        y += boxH + 10;

        // Список членов «на посадку»
        y += 12;
        List<FactionManagementSnapshot.MemberEntry> members = snapshot.members();
        int btnW = 66;
        for (int i = brigMemberScroll; i < members.size() && i < brigMemberScroll + BRIG_MEMBER_ROWS; i++) {
            FactionManagementSnapshot.MemberEntry member = members.get(i);
            int ry = y + (i - brigMemberScroll) * BRIG_ROW_HEIGHT;
            int btnX = x + w - btnW;
            if (canJail(member) && mouseX >= btnX && mouseX <= btnX + btnW
                    && mouseY >= ry && mouseY <= ry + BRIG_ROW_HEIGHT - 2) {
                PjmUiSounds.playPress();
                PjmNetworking.sendToServer(new ManageFactionBrigPacket(
                        member.playerId(), brigMinutesValue(), brigReasonBox.getValue().trim()));
                return true;
            }
        }
        y += BRIG_MEMBER_ROWS * BRIG_ROW_HEIGHT + 8;

        // Список сидящих
        y += 12;
        List<FactionManagementSnapshot.BrigEntry> jailed = snapshot.jailed();
        int jailedRowH = 22;
        int jailedRowsVisible = Math.max(1, (top + GUI_HEIGHT - 10 - y) / jailedRowH);
        int releaseBtnW = 74;
        for (int i = brigJailedScroll; i < jailed.size() && i < brigJailedScroll + jailedRowsVisible; i++) {
            int ry = y + (i - brigJailedScroll) * jailedRowH;
            int btnX = x + w - releaseBtnW;
            if (mouseX >= btnX && mouseX <= btnX + releaseBtnW && mouseY >= ry && mouseY <= ry + jailedRowH - 2) {
                PjmUiSounds.playPress();
                PjmNetworking.sendToServer(new ManageFactionBrigPacket(jailed.get(i).playerId(), 0, ""));
                return true;
            }
        }
        return true;
    }

    private void sendInvite() {
        if (inviteBox == null || inviteBox.getValue().isBlank()) return;
        PjmUiSounds.playPress();
        PjmNetworking.sendToServer(new ManageFactionInvitePacket(inviteBox.getValue().trim(), true));
        inviteBox.setValue("");
        inviteBox.setFocused(false);
    }

    private void sendOrder() {
        if (orderType.isCombat()) {
            if (orderPointId.isBlank()) return;
            PjmUiSounds.playPress();
            PjmNetworking.sendToServer(
                    SetFactionOrderPacket.combat(orderType, orderPointId, TTL_PRESETS[ttlIndex]));
            return;
        }
        if (orderEditBox == null || orderEditBox.getValue().isBlank()) return;
        PjmUiSounds.playPress();
        PjmNetworking.sendToServer(SetFactionOrderPacket.text(orderEditBox.getValue().trim(), TTL_PRESETS[ttlIndex]));
        orderEditBox.setValue("");
        orderEditBox.setFocused(false);
    }

    /** Точки захвата текущего измерения — кандидаты в цель боевого приказа. */
    private List<CapturePoint> orderPoints() {
        if (minecraft == null || minecraft.level == null) return List.of();
        String dim = minecraft.level.dimension().location().toString();
        List<CapturePoint> out = new ArrayList<>();
        for (CapturePoint cp : ClientCapturePointState.points()) {
            if (cp.dimension().equals(dim) && cp.vertices().size() >= 3) out.add(cp);
        }
        return out;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // ESC в поиске снимает фокус, а не закрывает экран.
        if (searchBox != null && searchBox.isFocused() && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            searchBox.setFocused(false);
            return true;
        }
        if (activeTab == Tab.ORDER && orderEditBox != null && orderEditBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                sendOrder();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                orderEditBox.setFocused(false);
                return true;
            }
        }
        if (activeTab == Tab.INVITE && inviteBox != null && inviteBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                sendInvite();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                inviteBox.setFocused(false);
                return true;
            }
        }
        if (activeTab == Tab.BRIG && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (brigReasonBox != null && brigReasonBox.isFocused()) {
                brigReasonBox.setFocused(false);
                return true;
            }
            if (brigMinutesBox != null && brigMinutesBox.isFocused()) {
                brigMinutesBox.setFocused(false);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Nullable
    private FactionManagementSnapshot.MemberEntry selectedMemberEntry() {
        List<FactionManagementSnapshot.MemberEntry> members = visibleMembers();
        return selectedMember >= 0 && selectedMember < members.size() ? members.get(selectedMember) : null;
    }

    private String roleName(String roleId) {
        if (roleId == null || roleId.isBlank()) {
            return Component.translatable("gui.pjmbasemod.radial.role_none").getString();
        }
        return Component.translatable("role.pjmbasemod." + roleId).getString();
    }

    private String roleLimitText(FactionSelectionSnapshot.RoleEntry role) {
        if (role.limit() < 0) {
            return Component.translatable("gui.pjmbasemod.faction.role_limit_unlimited", role.current()).getString();
        }
        return Component.translatable("gui.pjmbasemod.faction.role_limit", role.current(), role.limit()).getString();
    }

    private String ellipsize(String text, int maxWidth) {
        return PjmGuiUtils.ellipsize(font, text, maxWidth);
    }

    private void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        PjmGuiUtils.drawBorder(graphics, x, y, w, h, color);
    }

    private static float easeOut(float value) {
        float t = Mth.clamp(value, 0.0F, 1.0F);
        return 1.0F - (1.0F - t) * (1.0F - t);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
