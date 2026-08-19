package ru.liko.pjmbasemod.client.gui.screen;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.scores.Team;
import ru.liko.pjmbasemod.client.basezone.ClientBaseZoneState;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.worldmap.WorldMapEngine;
import ru.liko.pjmbasemod.client.worldmap.data.MapConstants;
import ru.liko.pjmbasemod.client.worldmap.gui.MapRenderer;
import ru.liko.pjmbasemod.client.worldmap.overlay.MapOverlays;
import ru.liko.pjmbasemod.common.basezone.BaseZoneView;
import ru.liko.pjmbasemod.common.deploy.DeploymentKind;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.DeploymentSelectPacket;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;
import ru.liko.pjmbasemod.common.network.packet.MapMarkerActionPacket;

/**
 * Экран развёртывания после смерти (Squad-style): полноэкранная карта, на которой
 * кликом выбирается точка возрождения — база своей команды или радио-рюкзак.
 * Открывается автоматически из {@link PjmDeathScreen} после кинематики.
 * Закрыть нельзя (игрок мёртв) — только выбор точки или выход в главное меню.
 */
public final class DeploymentMapScreen extends Screen {

    private static final double MIN_SCALE = 0.0625, MAX_SCALE = 50.0, ZOOM_STEP = 1.2;
    private static final int HIT_RADIUS = 16; // px: клик-зона иконок спавна

    private double cameraX, cameraZ;
    private double scale = 1.5, destScale = 1.5;
    private boolean dragging;
    private double downMouseX, downMouseY, downCamX, downCamZ;
    private boolean deployed; // защита от двойного клика
    private Component rejectionMessage = Component.empty();
    private long rejectionMessageUntil;

    /** Точка спавна на карте: база, рация или ралли. */
    private record SpawnPoint(String label, int x, int z, DeploymentOptionsPacket.Entry entry) {}

    public DeploymentMapScreen() {
        super(Component.literal("Развёртывание"));
    }

    @Override
    protected void init() {
        BaseZoneView base = ownBase();
        if (base != null) {
            cameraX = (base.minX() + base.maxX()) / 2.0;
            cameraZ = (base.minZ() + base.maxZ()) / 2.0;
        } else if (minecraft != null && minecraft.player != null) {
            cameraX = minecraft.player.getX();
            cameraZ = minecraft.player.getZ();
        }
        PjmNetworking.sendToServer(MapMarkerActionPacket.request()); // метки команды на карте
    }

    // ─── данные ───

    private String dimStr() {
        return (minecraft != null && minecraft.level != null)
                ? minecraft.level.dimension().location().toString() : "";
    }

    private String myTeam() {
        Team t = minecraft != null && minecraft.player != null ? minecraft.player.getTeam() : null;
        return t != null ? t.getName() : null;
    }

    private BaseZoneView ownBase() {
        String team = myTeam();
        if (team == null) return null;
        String dim = dimStr();
        for (BaseZoneView z : ClientBaseZoneState.zones()) {
            if (z.dimension().equals(dim) && z.owner().equalsIgnoreCase(team)) return z;
        }
        return null;
    }

    /** Отсчёт от момента получения списка, а не от смерти: сервер обновляет его раз в секунду. */
    private int cooldownLeft(DeploymentOptionsPacket.Entry e) {
        if (e.cooldownSeconds() <= 0) return 0;
        long since = Util.getMillis() - PjmDeathScreen.deploymentOptionsAt();
        return Math.max(0, (int) Math.ceil(e.cooldownSeconds() - since / 1000.0));
    }

    /**
     * Секунд до готовности этой точки: задержка матча, отсчитываемая от момента смерти.
     * Отдельная от кулдауна рации — тот блокирует саму рацию после чужого возрождения,
     * а эта задерживает конкретно этого игрока.
     */
    private int respawnDelayLeft(SpawnPoint p) {
        int delay = DeploymentKind.byId(p.entry().kind()) == DeploymentKind.BASE
                ? PjmDeathScreen.baseRespawnDelaySeconds()
                : PjmDeathScreen.radioRespawnDelaySeconds();
        if (delay <= 0) return 0;
        long elapsed = (Util.getMillis() - PjmDeathScreen.deathAtMs()) / 1000L;
        return (int) Math.max(0, delay - elapsed);
    }

    /** Отсчёт для отображения: больше из кулдауна рации и задержки респавна матча — визуально одно «не готово». */
    private int markerCooldown(SpawnPoint p) {
        return Math.max(cooldownLeft(p.entry()), respawnDelayLeft(p));
    }

    private List<SpawnPoint> spawnPoints() {
        List<SpawnPoint> points = new ArrayList<>();
        for (DeploymentOptionsPacket.Entry e : PjmDeathScreen.deploymentOptions()) {
            points.add(new SpawnPoint(MapOverlays.markerLabel(e), e.pos().getX(), e.pos().getZ(), e));
        }
        return points;
    }

    /** Подпись и цвет — общие с картой мира, чтобы точка выглядела там и там одинаково. */
    private static int markerRgb(DeploymentOptionsPacket.Entry e) {
        return MapOverlays.markerRgb(e);
    }

    // ─── рендер ───

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partial) {
        if (Math.abs(scale - destScale) > 1e-4) {
            scale = Mth.lerp(0.35, scale, destScale);
        }
        gg.fill(0, 0, width, height, MapConstants.BACKGROUND_ARGB);
        MapRenderer.render(gg, WorldMapEngine.get(), cameraX, cameraZ, scale, width, height);
        if (minecraft != null && minecraft.level != null) {
            MapOverlays.render(gg, font, cameraX, cameraZ, scale, width, height, dimStr(), null);
            MapOverlays.drawTacticalMarkers(gg, font, cameraX, cameraZ, scale, width, height, dimStr());
        }

        List<SpawnPoint> points = spawnPoints();
        SpawnPoint hovered = pointAtScreen(points, mouseX, mouseY);
        for (SpawnPoint p : points) {
            int sx = (int) MapRenderer.worldToScreenX(p.x() + 0.5, cameraX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(p.z() + 0.5, cameraZ, scale, height);
            if (sx < -40 || sx > width + 40 || sy < -40 || sy > height + 40) continue;
            if (p == hovered) { // подсветка наведения
                gg.fill(sx - 12, sy - 12, sx + 12, sy + 12, PjmGuiUtils.withAlpha(PjmGuiUtils.ACCENT, 0x30));
            }
            MapOverlays.drawSpawnMarker(gg, font, sx, sy, p.entry().label(), markerCooldown(p),
                    markerRgb(p.entry()), p.entry().kind() == DeploymentKind.RALLY.id(), scale);
        }

        drawHeader(gg);
        drawPanel(gg, mouseX, mouseY, points);
    }

    private void drawHeader(GuiGraphics gg) {
        String text = "ВЫБЕРИ ТОЧКУ ВОЗРОЖДЕНИЯ";
        int w = font.width(text);
        int x0 = width / 2 - w / 2 - 8, x1 = width / 2 + w / 2 + 8;
        gg.fill(x0, 6, x1, 22, PjmGuiUtils.SCREEN_HEADER);
        gg.fill(x0, 20, x1, 22, PjmGuiUtils.ACCENT_DIM);
        gg.drawCenteredString(font, text, width / 2, 10, PjmGuiUtils.ACCENT);
        if (!rejectionMessage.getString().isEmpty() && Util.getMillis() < rejectionMessageUntil) {
            String visibleMessage = font.plainSubstrByWidth(rejectionMessage.getString(), width - 36);
            int messageWidth = font.width(visibleMessage);
            int messageX = width / 2;
            gg.fill(messageX - messageWidth / 2 - 6, 27,
                    messageX + messageWidth / 2 + 6, 43, 0xD0200808);
            gg.drawCenteredString(font, visibleMessage, messageX, 31, 0xFFFF6666);
        }
    }

    // ─── панель-список слева ───

    private static final int PANEL_X = 8, PANEL_Y = 8, PANEL_W = 190, ROW_H = 16, HEADER_H = 18;

    private void drawPanel(GuiGraphics gg, int mouseX, int mouseY, List<SpawnPoint> points) {
        int rows = points.size() + 1; // + «Главное меню»
        int h = HEADER_H + rows * ROW_H + 6;
        PjmGuiUtils.drawScreenPanel(gg, PANEL_X, PANEL_Y, PANEL_W, h, 0, HEADER_H);
        gg.drawString(font, "РАЗВЁРТЫВАНИЕ", PANEL_X + 6, PANEL_Y + 5, PjmGuiUtils.TEXT_LABEL);
        int row = 0;
        for (SpawnPoint p : points) {
            int ry = rowY(row);
            boolean hover = inRow(mouseX, mouseY, row);
            int cd = markerCooldown(p);
            if (hover && cd == 0) gg.fill(PANEL_X + 1, ry - 2, PANEL_X + PANEL_W - 1, ry + ROW_H - 4, PjmGuiUtils.SCREEN_ROW_HOVER);
            String label = p.label();
            if (cd > 0) label += " — " + cd + "с";
            gg.drawString(font, PjmGuiUtils.ellipsize(font, label, PANEL_W - 12), PANEL_X + 6, ry,
                    cd > 0 ? PjmGuiUtils.TEXT_MUTED : (hover ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_PRIMARY));
            row++;
        }
        int ry = rowY(row);
        boolean hover = inRow(mouseX, mouseY, row);
        if (hover) gg.fill(PANEL_X + 1, ry - 2, PANEL_X + PANEL_W - 1, ry + ROW_H - 4, PjmGuiUtils.SCREEN_ROW_HOVER);
        gg.drawString(font, "⏻ Главное меню", PANEL_X + 6, ry, hover ? PjmGuiUtils.ACCENT : PjmGuiUtils.TEXT_DIM);
    }

    private int rowY(int row) {
        return PANEL_Y + HEADER_H + 4 + row * ROW_H;
    }

    private boolean inRow(double mx, double my, int row) {
        int ry = rowY(row);
        return mx >= PANEL_X && mx <= PANEL_X + PANEL_W && my >= ry - 2 && my < ry + ROW_H - 4;
    }

    // ─── выбор точки ───

    private SpawnPoint pointAtScreen(List<SpawnPoint> points, double mx, double my) {
        SpawnPoint best = null;
        double bestSq = Double.POSITIVE_INFINITY;
        for (SpawnPoint p : points) {
            double sx = MapRenderer.worldToScreenX(p.x() + 0.5, cameraX, scale, width);
            double sy = MapRenderer.worldToScreenY(p.z() + 0.5, cameraZ, scale, height);
            double d = (sx - mx) * (sx - mx) + (sy - my) * (sy - my);
            int radius = markerHitRadius(p);
            if (d <= (double) radius * radius && d < bestSq) {
                bestSq = d;
                best = p;
            }
        }
        return best;
    }

    /** Клик-зона ралли следует за иконкой, уменьшающейся на дальнем масштабе. */
    private int markerHitRadius(SpawnPoint point) {
        if (point.entry().kind() != DeploymentKind.RALLY.id()) return HIT_RADIUS;
        double multiplier = Mth.clamp(Math.sqrt(Math.max(scale, 0.0625D) / 1.5D), 0.35D, 1.0D);
        return Math.max(8, (int) Math.ceil(9.0D * multiplier) + 4);
    }

    private void deploy(SpawnPoint p) {
        if (deployed || minecraft == null || minecraft.player == null) return;
        if (respawnDelayLeft(p) > 0 || cooldownLeft(p.entry()) > 0) return;
        rejectionMessage = Component.empty();
        PjmNetworking.sendToServer(new DeploymentSelectPacket(p.entry().kind(), p.entry().id()));
        // Респавн инициирует сервер: только он знает, истекла ли задержка.
        deployed = true;
    }

    /** Сервер отказал до респавна: показываем причину и разрешаем выбрать другую точку. */
    public void showRejected(Component message) {
        deployed = false;
        rejectionMessage = message == null ? Component.empty() : message;
        rejectionMessageUntil = Util.getMillis() + 5_000L;
    }

    // ─── ввод ───

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        List<SpawnPoint> points = spawnPoints();
        // панель
        for (int i = 0; i < points.size(); i++) {
            if (inRow(mouseX, mouseY, i)) {
                deploy(points.get(i));
                return true;
            }
        }
        if (inRow(mouseX, mouseY, points.size())) {
            TacticalPauseMenuScreen.disconnectToTitle(minecraft);
            return true;
        }
        // иконка на карте
        SpawnPoint hit = pointAtScreen(points, mouseX, mouseY);
        if (hit != null) {
            deploy(hit);
            return true;
        }
        dragging = true;
        downMouseX = mouseX;
        downMouseY = mouseY;
        downCamX = cameraX;
        downCamZ = cameraZ;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging && button == 0) {
            cameraX = downCamX + (downMouseX - mouseX) / scale;
            cameraZ = downCamZ + (downMouseY - mouseY) / scale;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        destScale = Mth.clamp(destScale * Math.pow(ZOOM_STEP, scrollY), MIN_SCALE, MAX_SCALE);
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false; // игрок мёртв — уйти можно только выбором точки или в главное меню
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
