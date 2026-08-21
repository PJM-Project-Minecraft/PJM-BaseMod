package ru.liko.pjmbasemod.client.gui.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.gui.PjmUiSounds;
import ru.liko.pjmbasemod.client.squad.ClientSquadState;
import ru.liko.pjmbasemod.common.faction.FactionSelectionSnapshot;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.SquadSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.SubmitFactionSelectionPacket;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.squad.Squad;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Экран выбора фракции и отряда при первом заходе. Дизайн выдержан в едином стиле
 * с остальными меню мода (Garage / TacticalMainMenu): ванильный блюр-фон, карточки с hover-анимацией
 * и левой акцент-линией, сглаженные иконки и понятные состояния недоступных фракций.
 *
 * <p>Мастер двухшаговый: фракция (сайдбар, виден всегда) → отряд. Роль здесь не выбирается:
 * сервер назначает штурмовика по умолчанию, а дальнейшее управление ролями остаётся в штатном
 * меню ролей. При выключенных отрядах ({@code ClientSquadState.enabled() == false}) остаётся
 * только подтверждение фракции.</p>
 *
 * <p>Отряды выбранной фракции приходят в самом снимке ({@code TeamEntry.squads}): на втором шаге
 * игрок в команду ещё не вступил, и {@code ClientSquadState} отрядов этой фракции не знает.</p>
 */
public class FactionSelectionScreen extends PjmBaseScreen {

    private static final int GUI_WIDTH = 520;
    private static final int GUI_HEIGHT = 320;
    private static final int HEADER_HEIGHT = 28;
    private static final int SIDEBAR_WIDTH = 168;
    private static final int TEAM_ROW_HEIGHT = 34;
    private static final int SQUAD_ROW_HEIGHT = 26;
    private static final int CONFIRM_HEIGHT = 26;
    /** Ширина кнопки «Назад» в нижнем ряду шага отряда. */
    private static final int BACK_WIDTH = 76;

    /** Отряд не выбран — игрок уйдёт в мир один. */
    private static final int SQUAD_NONE = -1;
    /** Выбран пункт «Создать свой отряд» — позывной подберёт сервер. */
    private static final int SQUAD_CREATE = -2;

    // Цвета берутся из PjmGuiUtils (amber-tactical палитра)
    private static final int COLOR_SCRIM         = PjmGuiUtils.SCREEN_SCRIM;
    private static final int COLOR_PANEL         = PjmGuiUtils.SCREEN_BG;
    private static final int COLOR_BORDER        = PjmGuiUtils.SCREEN_BORDER;
    private static final int COLOR_HEADER        = PjmGuiUtils.SCREEN_HEADER;
    private static final int COLOR_SIDEBAR       = PjmGuiUtils.SCREEN_SIDEBAR;
    private static final int COLOR_ROW           = PjmGuiUtils.SCREEN_ROW;
    private static final int COLOR_ROW_HOVER     = PjmGuiUtils.SCREEN_ROW_HOVER;
    private static final int COLOR_ROW_LOCKED    = PjmGuiUtils.SCREEN_ROW_LOCKED;
    private static final int COLOR_SELECT        = PjmGuiUtils.SCREEN_SELECT;
    private static final int COLOR_GOLD          = PjmGuiUtils.TEXT_GOLD;
    private static final int COLOR_LABEL         = PjmGuiUtils.TEXT_LABEL;
    private static final int COLOR_TEXT          = PjmGuiUtils.TEXT_PRIMARY;
    private static final int COLOR_TEXT_DIM      = PjmGuiUtils.TEXT_DIM;
    private static final int COLOR_TEXT_MUTED    = PjmGuiUtils.TEXT_MUTED;
    private static final int COLOR_CONFIRM       = PjmGuiUtils.BTN_GREEN;
    private static final int COLOR_CONFIRM_HOVER = PjmGuiUtils.BTN_GREEN_HOVER;
    private static final int COLOR_CONFIRM_DISABLED = PjmGuiUtils.BTN_DISABLED;

    private static final ResourceLocation LOCK_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            Pjmbasemod.MODID, "textures/icon/lock.png");

    private FactionSelectionSnapshot snapshot;
    private int selectedTeam;
    private float appear;
    private boolean submitted;
    private int teamScroll;

    /** Второй шаг открыт: правая половина показывает отряды. */
    private boolean squadStep;
    private int selectedSquad = SQUAD_NONE;
    private int squadScroll;

    // Состояния hover-анимаций (lerp к 0/1)
    private float[] teamAnim = new float[0];
    private float confirmAnim;

    // Для FPS-независимых hover-анимаций: время предыдущего кадра и текущий шаг сглаживания.
    private long lastFrameNanos;
    private float animStep = 0.3F;

    public FactionSelectionScreen(FactionSelectionSnapshot snapshot) {
        super(Component.translatable("gui.pjmbasemod.faction.selection.title"), GUI_WIDTH, GUI_HEIGHT);
        this.snapshot = snapshot;
        initSelection();
    }

    public static void open(FactionSelectionSnapshot snapshot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof FactionSelectionScreen screen) {
            screen.updateSnapshot(snapshot);
            return;
        }
        mc.setScreen(new FactionSelectionScreen(snapshot));
    }

    public void updateSnapshot(FactionSelectionSnapshot snapshot) {
        String teamId = selectedTeamEntry() == null ? snapshot.currentTeam() : selectedTeamEntry().id();
        this.snapshot = snapshot;
        selectTeam(teamId);
        // Отряды выключили на сервере, пока экран открыт — шаг исчезает вместе с выбором.
        if (squadStep && !squadStepAvailable()) resetSquadStep();
        if (!canCreateSquad() && selectedSquad == SQUAD_CREATE) selectedSquad = SQUAD_NONE;
        clampScroll();
    }

    private void initSelection() {
        teamAnim = new float[snapshot.teams().size()];
        selectTeam(snapshot.currentTeam());
    }


    private int contentLeft(int left) {
        return left + SIDEBAR_WIDTH + 14;
    }

    private int contentWidth() {
        return GUI_WIDTH - SIDEBAR_WIDTH - 28;
    }

    private int contentRowsTop(int top) {
        return top + HEADER_HEIGHT + 26;
    }

    private int contentRowsBottom(int top) {
        return top + GUI_HEIGHT - CONFIRM_HEIGHT - 18;
    }

    // Скролл сайдбара фракций — иначе при большом числе фракций нижние уходят за панель.
    private int teamsTop(int top) {
        return top + HEADER_HEIGHT + 22;
    }

    private int teamsBottom(int top) {
        return top + GUI_HEIGHT - 10;
    }

    private int teamsVisible(int top) {
        return Math.max(1, (teamsBottom(top) - teamsTop(top)) / TEAM_ROW_HEIGHT);
    }

    @Override
    public void tick() {
        super.tick();
        appear += (1.0F - appear) * 0.18F;
    }

    @Override
    protected void renderScaled(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // FPS-независимый шаг hover-анимаций: коэффициент сглаживания зависит от реального
        // времени кадра, а не от частоты кадров. При ~60 FPS поведение совпадает со старым 0.3.
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 1f / 60f : (now - lastFrameNanos) / 1_000_000_000f;
        lastFrameNanos = now;
        dt = Mth.clamp(dt, 0f, 0.1f); // защита от скачков (лаг/пауза)
        animStep = 1f - (float) Math.exp(-dt * 21.3f); // 21.3 ≈ соответствует 0.3 при 60 FPS

        // Затемнение поверх блюра
        graphics.fill(0, 0, vWidth(), vHeight(), COLOR_SCRIM);

        float eased = easeOut(appear);
        int alpha = Math.round(255 * eased);
        int left = guiLeft();
        int top = guiTop() + Math.round((1.0F - eased) * 18.0F);

        // Корпус + обводка
        graphics.fill(left, top, left + GUI_WIDTH, top + GUI_HEIGHT, withAlpha(COLOR_PANEL, Math.round(206 * eased)));
        drawBorder(graphics, left, top, GUI_WIDTH, GUI_HEIGHT, withAlpha(COLOR_BORDER, alpha));

        // Хедер + цветная акцент-полоса выбранной фракции
        FactionSelectionSnapshot.TeamEntry team = selectedTeamEntry();
        int accent = team == null ? PjmGuiUtils.ACCENT : 0xFF000000 | team.color();
        graphics.fill(left, top, left + GUI_WIDTH, top + HEADER_HEIGHT, withAlpha(COLOR_HEADER, alpha));
        graphics.fill(left, top + HEADER_HEIGHT - 2, left + GUI_WIDTH, top + HEADER_HEIGHT, withAlpha(accent, Math.round(220 * eased)));

        graphics.drawString(font, getTitle(), left + 10, top + 10, COLOR_TEXT, false);
        Component required = Component.translatable("gui.pjmbasemod.faction.selection.required");
        graphics.drawString(font, required, left + GUI_WIDTH - font.width(required) - 12, top + 10, COLOR_GOLD, false);

        // Сайдбар фракций
        graphics.fill(left, top + HEADER_HEIGHT, left + SIDEBAR_WIDTH, top + GUI_HEIGHT, withAlpha(COLOR_SIDEBAR, alpha));

        drawTeams(graphics, left, top, mouseX, mouseY);
        if (squadStep) drawSquads(graphics, left, top, mouseX, mouseY);
        else drawFactionOverview(graphics, left, top);
        drawConfirm(graphics, left, top, mouseX, mouseY);
    }

    private void drawFactionOverview(GuiGraphics graphics, int left, int top) {
        FactionSelectionSnapshot.TeamEntry team = selectedTeamEntry();
        int x = contentLeft(left);
        int y = top + HEADER_HEIGHT + 12;
        graphics.drawString(font, Component.translatable(
                "gui.pjmbasemod.faction.selection.selected_faction"), x, y, COLOR_LABEL, false);
        if (team == null) return;
        graphics.drawString(font, team.displayName(), x, y + 20, 0xFF000000 | team.color(), false);
        graphics.drawWordWrap(font, Component.translatable(
                        "gui.pjmbasemod.faction.selection.default_role_hint",
                        Component.translatable(CombatRole.DEFAULT.translationKey())),
                x, y + 44, contentWidth(), COLOR_TEXT_DIM);
    }

    /** Второй шаг доступен только при включённой подсистеме отрядов. */
    private boolean squadStepAvailable() {
        return ClientSquadState.enabled();
    }

    private List<SquadSyncPacket.Entry> squads() {
        FactionSelectionSnapshot.TeamEntry team = selectedTeamEntry();
        return team == null ? List.of() : team.squads();
    }

    /** Вступить можно в открытый или в тот, куда позвали, и только пока есть место — как в {@code SquadScreen}. */
    private boolean joinable(SquadSyncPacket.Entry entry) {
        return (entry.open() || entry.invited()) && entry.size() < ClientSquadState.maxSize();
    }

    /** Выбранный отряд ещё существует: список обновляется синком, пока игрок стоит на шаге. */
    private boolean selectedSquadAlive() {
        if (selectedSquad != SQUAD_CREATE && selectedSquad < 0) return false;
        if (selectedSquad == SQUAD_CREATE) return canCreateSquad();
        for (SquadSyncPacket.Entry entry : squads()) {
            if (entry.id() == selectedSquad) return joinable(entry);
        }
        return false;
    }

    private int squadsVisible(int top) {
        return Math.max(1, (contentRowsBottom(top) - contentRowsTop(top)) / SQUAD_ROW_HEIGHT);
    }

    /** Новый игрок может создать отряд: роль командира сервер выдаст атомарно при создании. */
    private boolean canCreateSquad() {
        return true;
    }

    private int squadRowCount() {
        return squads().size() + (canCreateSquad() ? 1 : 0);
    }

    private void drawSquads(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = contentLeft(left);
        int w = contentWidth();
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.selection.squads"),
                x, top + HEADER_HEIGHT + 8, COLOR_LABEL, false);

        // Создание доступно без заранее назначенной роли; ниже остаются существующие отряды.
        List<SquadSyncPacket.Entry> squads = squads();
        int rows = squadsVisible(top);
        int y = contentRowsTop(top);
        boolean canCreate = canCreateSquad();
        for (int i = squadScroll; i < squadRowCount() && i < squadScroll + rows; i++) {
            if (canCreate && i == 0) {
                drawSquadCreateRow(graphics, x, y, w, mouseX, mouseY);
            } else {
                drawSquadRow(graphics, squads.get(i - (canCreate ? 1 : 0)), x, y, w, mouseX, mouseY);
            }
            y += SQUAD_ROW_HEIGHT;
        }

        if (!canCreate && squads.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.selection.squads_empty"),
                    x, contentRowsTop(top) + (canCreate ? SQUAD_ROW_HEIGHT : 0) + 6, COLOR_TEXT_MUTED, false);
        }

        PjmGuiUtils.drawScrollbar(graphics, x + w + 2, contentRowsTop(top),
                contentRowsBottom(top) - contentRowsTop(top),
                squadRowCount(), rows, squadScroll);
    }

    private void drawSquadCreateRow(GuiGraphics graphics, int x, int y, int w, int mouseX, int mouseY) {
        boolean selected = selectedSquad == SQUAD_CREATE;
        boolean hovered = inside(mouseX, mouseY, x, y, w, SQUAD_ROW_HEIGHT - 4);
        graphics.fill(x, y, x + w, y + SQUAD_ROW_HEIGHT - 4,
                selected ? COLOR_SELECT : hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        graphics.fill(x, y, x + 3, y + SQUAD_ROW_HEIGHT - 4, PjmGuiUtils.BTN_GREEN_HOVER);
        if (selected) {
            graphics.renderOutline(x, y, w, SQUAD_ROW_HEIGHT - 4, withAlpha(PjmGuiUtils.BTN_GREEN_HOVER, 200));
        }
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.selection.squad_create"),
                x + 10, y + 4, selected ? 0xFFFFFFFF : COLOR_TEXT, false);
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.selection.squad_create_hint"),
                x + 10, y + 13, COLOR_LABEL, false);
    }

    private void drawSquadRow(GuiGraphics graphics, SquadSyncPacket.Entry entry,
                              int x, int y, int w, int mouseX, int mouseY) {
        boolean open = joinable(entry);
        boolean selected = selectedSquad == entry.id();
        boolean hovered = open && inside(mouseX, mouseY, x, y, w, SQUAD_ROW_HEIGHT - 4);
        graphics.fill(x, y, x + w, y + SQUAD_ROW_HEIGHT - 4,
                !open ? COLOR_ROW_LOCKED : selected ? COLOR_SELECT : hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        graphics.fill(x, y, x + 3, y + SQUAD_ROW_HEIGHT - 4,
                open ? PjmGuiUtils.ACCENT : withAlpha(PjmGuiUtils.ACCENT, 120));
        if (selected) {
            graphics.renderOutline(x, y, w, SQUAD_ROW_HEIGHT - 4, withAlpha(PjmGuiUtils.ACCENT, 200));
        }

        // Замок закрытого отряда рисуем так же, как в SquadScreen — префиксом в названии.
        String title = Squad.displayName(entry.callsign(), entry.name()).getString();
        if (!entry.open()) title = "🔒 " + title;
        graphics.drawString(font, ellipsize(title, w - 60), x + 10, y + 4,
                !open ? COLOR_TEXT_MUTED : selected ? 0xFFFFFFFF : COLOR_TEXT, false);
        graphics.drawString(font, ellipsize(entry.leaderName(), w - 60), x + 10, y + 13, COLOR_LABEL, false);

        String count = entry.size() + "/" + ClientSquadState.maxSize();
        graphics.drawString(font, count, x + w - font.width(count) - 8, y + 4,
                open ? COLOR_LABEL : COLOR_GOLD, false);
        if (!open) {
            Component reason = Component.translatable(entry.size() >= ClientSquadState.maxSize()
                    ? "gui.pjmbasemod.faction.selection.squad_full"
                    : "gui.pjmbasemod.faction.selection.squad_closed");
            graphics.drawString(font, reason, x + w - font.width(reason) - 8, y + 13, COLOR_GOLD, false);
        }
    }

    private void drawTeams(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int x = left + 10;
        int y = top + HEADER_HEIGHT + 8;
        int rowW = SIDEBAR_WIDTH - 20;
        graphics.drawString(font, Component.translatable("gui.pjmbasemod.faction.selection.teams"), x, y, COLOR_LABEL, false);
        y += 14;

        if (teamAnim.length != snapshot.teams().size()) {
            teamAnim = new float[snapshot.teams().size()];
        }

        int teamRows = teamsVisible(top);
        for (int i = teamScroll; i < snapshot.teams().size() && i < teamScroll + teamRows; i++) {
            FactionSelectionSnapshot.TeamEntry team = snapshot.teams().get(i);
            boolean locked = team.unavailable();
            boolean selected = i == selectedTeam;
            boolean hovered = !locked && inside(mouseX, mouseY, x, y, rowW, TEAM_ROW_HEIGHT - 4);
            teamAnim[i] = lerp(teamAnim[i], selected || hovered ? 1.0F : 0.0F);

            int teamColor = 0xFF000000 | team.color();
            int bg = locked ? COLOR_ROW_LOCKED
                    : selected ? COLOR_SELECT
                    : lerpColor(COLOR_ROW, COLOR_ROW_HOVER, teamAnim[i]);
            graphics.fill(x, y, x + rowW, y + TEAM_ROW_HEIGHT - 4, bg);
            // Левая цветная акцент-линия с яркостью по hover
            int lineW = 3 + Math.round(teamAnim[i] * 1.0F);
            graphics.fill(x, y, x + lineW, y + TEAM_ROW_HEIGHT - 4,
                    locked ? withAlpha(teamColor, 120) : teamColor);
            if (selected) {
                graphics.renderOutline(x, y, rowW, TEAM_ROW_HEIGHT - 4, withAlpha(teamColor, 200));
            }

            int textX = x + 12 + Math.round(teamAnim[i] * 3.0F);
            graphics.drawString(font, ellipsize(team.displayName(), rowW - 62), textX, y + 6,
                    locked ? COLOR_TEXT_MUTED : selected ? 0xFFFFFFFF : COLOR_TEXT_DIM, false);
            String count = Integer.toString(team.playerCount());
            graphics.drawString(font, count, x + rowW - font.width(count) - 8, y + 6,
                    locked ? COLOR_TEXT_MUTED : COLOR_LABEL, false);
            if (locked) {
                drawSmoothIcon(graphics, LOCK_TEXTURE, x + rowW - 16, y + 17, 10, 10, 1.0F);
                // Причина недоступности: выбывание важнее замка приглашения — оно временное
                // и объясняет отказ там, где фракция обычно открыта.
                graphics.drawString(font, Component.translatable(team.eliminated()
                                ? "gui.pjmbasemod.faction.selection.eliminated"
                                : team.locked()
                                ? "gui.pjmbasemod.faction.selection.invite_only"
                                : "gui.pjmbasemod.faction.selection.balance_unavailable"),
                        textX, y + 17, COLOR_GOLD, false);
            }
            y += TEAM_ROW_HEIGHT;
        }

        PjmGuiUtils.drawScrollbar(graphics, x + rowW + 2, teamsTop(top), teamsBottom(top) - teamsTop(top),
                snapshot.teams().size(), teamRows, teamScroll);
    }

    private void drawConfirm(GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        int y = confirmY(top);

        if (squadStep) {
            // «Назад» — вернуться к фракции; правая кнопка и подтверждает выбор отряда,
            // и пропускает шаг: без отряда игрок обязан иметь возможность уйти в мир.
            int backX = contentLeft(left);
            boolean backHovered = !submitted && inside(mouseX, mouseY, backX, y, BACK_WIDTH, CONFIRM_HEIGHT);
            graphics.fill(backX, y, backX + BACK_WIDTH, y + CONFIRM_HEIGHT,
                    backHovered ? COLOR_ROW_HOVER : COLOR_ROW);
            drawBorder(graphics, backX, y, BACK_WIDTH, CONFIRM_HEIGHT, COLOR_BORDER);
            graphics.drawCenteredString(font, Component.translatable("gui.pjmbasemod.faction.selection.back"),
                    backX + BACK_WIDTH / 2, y + 9, COLOR_TEXT_DIM);
        }

        int x = mainButtonX(left);
        int w = mainButtonWidth();
        boolean enabled = mainButtonEnabled();
        boolean hovered = enabled && inside(mouseX, mouseY, x, y, w, CONFIRM_HEIGHT);
        confirmAnim = lerp(confirmAnim, hovered ? 1.0F : 0.0F);

        int color = !enabled ? COLOR_CONFIRM_DISABLED : lerpColor(COLOR_CONFIRM, COLOR_CONFIRM_HOVER, confirmAnim);
        graphics.fill(x, y, x + w, y + CONFIRM_HEIGHT, color);
        if (enabled) {
            graphics.renderOutline(x, y, w, CONFIRM_HEIGHT, withAlpha(0xFF6CCB78, Math.round(60 + confirmAnim * 140)));
        }
        graphics.drawCenteredString(font, Component.translatable(mainButtonKey()),
                x + w / 2, y + 9, enabled ? 0xFFFFFFFF : COLOR_TEXT_MUTED);
    }

    private int confirmY(int top) {
        return top + GUI_HEIGHT - CONFIRM_HEIGHT - 10;
    }

    private int mainButtonX(int left) {
        return squadStep ? contentLeft(left) + BACK_WIDTH + 6 : contentLeft(left);
    }

    private int mainButtonWidth() {
        return squadStep ? contentWidth() - BACK_WIDTH - 6 : contentWidth();
    }

    /** На шаге отряда кнопка активна всегда: пустой выбор = пропуск шага. */
    private boolean mainButtonEnabled() {
        if (submitted) return false;
        return squadStep || confirmEnabled();
    }

    private String mainButtonKey() {
        if (submitted) return "gui.pjmbasemod.faction.selection.submitted";
        if (squadStep) {
            return selectedSquadAlive()
                    ? "gui.pjmbasemod.faction.selection.confirm"
                    : "gui.pjmbasemod.faction.selection.skip_squad";
        }
        return squadStepAvailable()
                ? "gui.pjmbasemod.faction.selection.next_squad"
                : "gui.pjmbasemod.faction.selection.confirm";
    }

    @Override
    protected boolean mouseScrolledScaled(int mouseX, int mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) {
            int step = (int) Math.signum(scrollY);
            if (mouseX < guiLeft() + SIDEBAR_WIDTH) {
                teamScroll -= step; // курсор над сайдбаром фракций
            } else if (squadStep) {
                squadScroll -= step;
            }
            clampScroll();
            return true;
        }
        return super.mouseScrolledScaled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected boolean mouseClickedScaled(int mouseX, int mouseY, int button) {
        if (button != 0) return super.mouseClickedScaled(mouseX, mouseY, button);

        int left = guiLeft();
        int top = guiTop() + Math.round((1.0F - easeOut(appear)) * 18.0F);

        // Фракции
        int teamX = left + 10;
        int teamY = teamsTop(top);
        int teamW = SIDEBAR_WIDTH - 20;
        int teamRows = teamsVisible(top);
        for (int i = teamScroll; i < snapshot.teams().size() && i < teamScroll + teamRows; i++) {
            int y = teamY + (i - teamScroll) * TEAM_ROW_HEIGHT;
            if (inside((double)mouseX, (double)mouseY, teamX, y, teamW, TEAM_ROW_HEIGHT - 4)) {
                if (snapshot.teams().get(i).unavailable()) return true;
                if (selectedTeam != i) {
                    selectedTeam = i;
                    // Смена фракции обнуляет следующий шаг: отряды у каждой стороны свои.
                    resetSquadStep();
                    clampScroll();
                    PjmUiSounds.playClick();
                }
                return true;
            }
        }

        if (squadStep) return clickSquadStep(mouseX, mouseY, left, top);

        // Нижний ряд: «Далее к отряду» либо немедленное подтверждение фракции.
        if (mainButtonEnabled() && inside((double) mouseX, (double) mouseY,
                mainButtonX(left), confirmY(top), mainButtonWidth(), CONFIRM_HEIGHT)) {
            if (squadStepAvailable()) {
                squadStep = true;
                squadScroll = 0;
                PjmUiSounds.playClick();
            } else {
                submitSelection();
            }
            return true;
        }

        return super.mouseClickedScaled(mouseX, mouseY, button);
    }

    /** Клики второго шага: список отрядов + нижний ряд «Назад» / «Подтвердить»-«Пропустить». */
    private boolean clickSquadStep(int mouseX, int mouseY, int left, int top) {
        int x = contentLeft(left);
        int w = contentWidth();
        int y = contentRowsTop(top);
        List<SquadSyncPacket.Entry> squads = squads();
        int rows = squadsVisible(top);
        boolean canCreate = canCreateSquad();
        for (int i = squadScroll; i < squadRowCount() && i < squadScroll + rows; i++) {
            if (inside((double) mouseX, (double) mouseY, x, y, w, SQUAD_ROW_HEIGHT - 4)) {
                if (canCreate && i == 0) {
                    // Повторный клик снимает выбор — это и есть «уйти без отряда».
                    selectedSquad = selectedSquad == SQUAD_CREATE ? SQUAD_NONE : SQUAD_CREATE;
                    PjmUiSounds.playClick();
                } else {
                    SquadSyncPacket.Entry entry = squads.get(i - (canCreate ? 1 : 0));
                    if (!joinable(entry)) {
                        PjmUiSounds.playDenied();
                    } else {
                        selectedSquad = selectedSquad == entry.id() ? SQUAD_NONE : entry.id();
                        PjmUiSounds.playClick();
                    }
                }
                return true;
            }
            y += SQUAD_ROW_HEIGHT;
        }

        int rowY = confirmY(top);
        if (!submitted && inside((double) mouseX, (double) mouseY, x, rowY, BACK_WIDTH, CONFIRM_HEIGHT)) {
            squadStep = false;
            PjmUiSounds.playClick();
            return true;
        }
        if (mainButtonEnabled() && inside((double) mouseX, (double) mouseY,
                mainButtonX(left), rowY, mainButtonWidth(), CONFIRM_HEIGHT)) {
            submitSelection();
            return true;
        }
        return true; // шаг перехватывает клики по своей половине панели
    }

    private void submitSelection() {
        FactionSelectionSnapshot.TeamEntry team = selectedTeamEntry();
        if (team == null) return;
        submitted = true;
        PjmUiSounds.playPress();
        // Пропавший из списка отряд трактуем как пропуск шага, а не как ошибку сервера.
        int squadId = selectedSquadAlive() ? selectedSquad : SubmitFactionSelectionPacket.NO_SQUAD;
        boolean create = selectedSquad == SQUAD_CREATE;
        PjmNetworking.sendToServer(new SubmitFactionSelectionPacket(team.id(), squadId, create));
        Minecraft.getInstance().setScreen(null);
    }

    /** Сброс шага отряда: смена фракции делает выбранный отряд бессмысленным. */
    private void resetSquadStep() {
        squadStep = false;
        selectedSquad = SQUAD_NONE;
        squadScroll = 0;
    }

    private void clampScroll() {
        int teamMax = Math.max(0, snapshot.teams().size() - teamsVisible(guiTop()));
        teamScroll = Mth.clamp(teamScroll, 0, teamMax);
        int squadMax = Math.max(0, squadRowCount() - squadsVisible(guiTop()));
        squadScroll = Mth.clamp(squadScroll, 0, squadMax);
    }

    private boolean confirmEnabled() {
        FactionSelectionSnapshot.TeamEntry team = selectedTeamEntry();
        return team != null && !submitted && !team.unavailable();
    }

    @Nullable
    private FactionSelectionSnapshot.TeamEntry selectedTeamEntry() {
        List<FactionSelectionSnapshot.TeamEntry> teams = snapshot.teams();
        return selectedTeam >= 0 && selectedTeam < teams.size() ? teams.get(selectedTeam) : null;
    }

    private void selectTeam(String teamId) {
        selectedTeam = firstUnlockedTeam();
        if (teamId == null || teamId.isBlank()) return;
        for (int i = 0; i < snapshot.teams().size(); i++) {
            if (snapshot.teams().get(i).id().equals(teamId)) {
                selectedTeam = i;
                return;
            }
        }
    }

    private int firstUnlockedTeam() {
        for (int i = 0; i < snapshot.teams().size(); i++) {
            if (!snapshot.teams().get(i).unavailable()) return i;
        }
        return 0;
    }

    private String ellipsize(String text, int maxWidth) {
        return PjmGuiUtils.ellipsize(font, text, maxWidth);
    }

    private void drawSmoothIcon(GuiGraphics graphics, ResourceLocation icon, int x, int y, int w, int h, float alpha) {
        PjmGuiUtils.drawSmoothIcon(graphics, icon, x, y, w, h, alpha);
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
    }

    private void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        PjmGuiUtils.drawBorder(graphics, x, y, w, h, color);
    }

    private static int withAlpha(int color, int alpha) {
        return PjmGuiUtils.withAlpha(color, alpha);
    }

    private float lerp(float current, float target) {
        float next = current + (target - current) * animStep;
        return Math.abs(target - next) < 0.001F ? target : next;
    }

    private static int lerpColor(int from, int to, float t) {
        return PjmGuiUtils.lerpColor(from, to, t);
    }

    private static float easeOut(float value) {
        float t = Mth.clamp(value, 0.0F, 1.0F);
        return 1.0F - (1.0F - t) * (1.0F - t);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void onClose() {
        if (!snapshot.required() || submitted) {
            super.onClose();
        }
    }
}
