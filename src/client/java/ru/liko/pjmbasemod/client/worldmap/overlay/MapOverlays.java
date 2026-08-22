package ru.liko.pjmbasemod.client.worldmap.overlay;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import ru.liko.pjmbasemod.client.basezone.ClientBaseZoneState;
import ru.liko.pjmbasemod.client.construction.ClientConstructionZoneState;
import ru.liko.pjmbasemod.client.missile.ClientMissileState;
import ru.liko.pjmbasemod.client.capturepoint.ClientCapturePointState;
import ru.liko.pjmbasemod.client.gui.PjmGuiUtils;
import ru.liko.pjmbasemod.client.mapmarker.ClientMapMarkerState;
import ru.liko.pjmbasemod.client.maptrack.ClientMapTrackState;
import ru.liko.pjmbasemod.client.role.CombatRoleIcons;
import ru.liko.pjmbasemod.client.deploy.ClientDeploymentState;
import ru.liko.pjmbasemod.client.worldmap.MapSettings;
import ru.liko.pjmbasemod.client.worldmap.gui.MapRenderer;
import ru.liko.pjmbasemod.common.basezone.BaseZoneView;
import ru.liko.pjmbasemod.common.capturepoint.CapturePoint;
import ru.liko.pjmbasemod.common.network.packet.MapMarkerSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.MapTrackSyncPacket;
import ru.liko.pjmbasemod.common.network.packet.ConstructionZoneSyncPacket;
import ru.liko.pjmbasemod.common.maptrack.MapPlayerMarker;
import ru.liko.pjmbasemod.common.deploy.DeploymentKind;
import ru.liko.pjmbasemod.common.network.packet.DeploymentOptionsPacket;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmbasemod.common.role.CombatRole;

/**
 * Тактические оверлеи поверх карты: зоны баз (AABB команд) и точки захвата (полигоны).
 * Всё в мировых координатах через трансформ камеры {@link MapRenderer}. Данные — клиентские
 * зеркала {@link ClientBaseZoneState} / {@link ClientCapturePointState}.
 */
public final class MapOverlays {

    private static final int NEUTRAL_COLOR = 0x9B9B9B;
    private static final int CONTESTED_COLOR = 0xE0A020;
    private static final ResourceLocation RALLY_ICON =
            ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/rally.png");
    private static final ResourceLocation MISSILE_WARNING_ICON =
            ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/missile_warning.png");
    private static final int TACTICAL_ICON_TEX_SIZE = 32;

    private MapOverlays() {}

    public static void render(GuiGraphics gg, Font font, double camX, double camZ,
                              double scale, int width, int height, String dim, String skipCaptureId) {
        drawBaseZones(gg, font, camX, camZ, scale, width, height, dim);
        drawConstructionZones(gg, camX, camZ, scale, width, height, dim);
        drawMissileImpacts(gg, camX, camZ, scale, width, height, dim);
        drawMissileTracks(gg, camX, camZ, scale, width, height, dim);
        drawMissileAlerts(gg, font, camX, camZ, scale, width, height, dim);
        drawCapturePoints(gg, font, camX, camZ, scale, width, height, dim, skipCaptureId);
    }

    /** Круги ралли своей фракции; сервер не присылает клиенту чужие зоны. */
    private static void drawConstructionZones(GuiGraphics gg, double camX, double camZ,
                                              double scale, int width, int height, String dim) {
        for (ConstructionZoneSyncPacket.Entry zone : ClientConstructionZoneState.zones()) {
            if (!zone.dimension().equals(dim)) continue;
            double sx = MapRenderer.worldToScreenX(zone.x(), camX, scale, width);
            double sy = MapRenderer.worldToScreenY(zone.z(), camZ, scale, height);
            double radius = zone.radius() * scale;
            if (sx + radius < 0 || sx - radius > width || sy + radius < 0 || sy - radius > height) continue;

            int rgb = zone.color() & 0xFFFFFF;
            double[] xs = new double[IMPACT_SEGMENTS];
            double[] ys = new double[IMPACT_SEGMENTS];
            for (int index = 0; index < IMPACT_SEGMENTS; index++) {
                double angle = Math.PI * 2.0D * index / IMPACT_SEGMENTS;
                xs[index] = sx + Math.cos(angle) * radius;
                ys[index] = sy + Math.sin(angle) * radius;
            }
            MapRenderer.fillPolygon(gg, xs, ys, IMPACT_SEGMENTS, 0x26000000 | rgb, width, height);
            for (int index = 0; index < IMPACT_SEGMENTS; index++) {
                MapRenderer.line(gg, xs[index], ys[index],
                        xs[(index + 1) % IMPACT_SEGMENTS], ys[(index + 1) % IMPACT_SEGMENTS],
                        1.35F, 0xB8000000 | rgb);
            }
        }
    }

    private static final int TRACK_COLOR = 0xE6A640;

    /**
     * Стрелки живых ракет своей команды: позиция и курс, апдейт с сервера раз в 10 тиков.
     * Приватность гарантирует сервер — чужим командам трек просто не приходит.
     */
    private static void drawMissileTracks(GuiGraphics gg, double camX, double camZ,
                                          double scale, int width, int height, String dim) {
        for (ClientMissileState.Track track : ClientMissileState.tracks()) {
            if (!track.dimension().equals(dim)) continue;
            double sx = MapRenderer.worldToScreenX(track.x(), camX, scale, width);
            double sy = MapRenderer.worldToScreenY(track.z(), camZ, scale, height);
            if (sx < -24 || sx > width + 24 || sy < -24 || sy > height + 24) continue;

            // Курс из yaw сущности: направление полёта в мировых (x, z) = (-sin, cos).
            double a = Math.toRadians(track.yaw());
            double dx = -Math.sin(a), dz = Math.cos(a);
            double px = -dz, pz = dx;
            double[] xs = {sx + dx * 10, sx - dx * 6 + px * 5, sx - dx * 3, sx - dx * 6 - px * 5};
            double[] ys = {sy + dz * 10, sy - dz * 6 + pz * 5, sy - dz * 3, sy - dz * 6 - pz * 5};
            MapRenderer.fillPolygon(gg, xs, ys, 4, 0xCC000000 | TRACK_COLOR, width, height);
            for (int i = 0; i < 4; i++) {
                MapRenderer.line(gg, xs[i], ys[i], xs[(i + 1) % 4], ys[(i + 1) % 4],
                        1.5f, 0xFF000000 | TRACK_COLOR);
            }
        }
    }

    /**
     * Зоны предупреждения о летящих ракетах: пульсирующий круг зоны поражения.
     * Своей команде — янтарный с названием ракеты (появляется мгновенно при пуске),
     * остальным — красный без названия (сервер шлёт с задержкой ~8.5 с).
     */
    private static void drawMissileAlerts(GuiGraphics gg, Font font, double camX, double camZ,
                                          double scale, int width, int height, String dim) {
        long now = Util.getMillis();
        float pulse = 0.6f + 0.4f * (float) Math.sin(now / 220.0);
        for (ClientMissileState.StrikeAlert alert : ClientMissileState.alerts()) {
            if (!alert.dimension().equals(dim)) continue;
            int sx = (int) MapRenderer.worldToScreenX(alert.x(), camX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(alert.z(), camZ, scale, height);
            double rPx = alert.radius() * 2.0 * scale;
            if (sx + rPx < 0 || sx - rPx > width || sy + rPx < 0 || sy - rPx > height) continue;

            int rgb = (alert.ownTeam() ? CONTESTED_COLOR : 0xE04A3D) & 0xFFFFFF;
            double[] xs = new double[IMPACT_SEGMENTS];
            double[] ys = new double[IMPACT_SEGMENTS];
            for (int i = 0; i < IMPACT_SEGMENTS; i++) {
                double a = Math.PI * 2.0 * i / IMPACT_SEGMENTS;
                xs[i] = sx + Math.cos(a) * rPx;
                ys[i] = sy + Math.sin(a) * rPx;
            }
            int fillA = (int) (0x28 + 0x20 * pulse);
            MapRenderer.fillPolygon(gg, xs, ys, IMPACT_SEGMENTS, (fillA << 24) | rgb, width, height);
            int outline = 0xFF000000 | rgb;
            for (int i = 0; i < IMPACT_SEGMENTS; i++) {
                MapRenderer.line(gg, xs[i], ys[i],
                        xs[(i + 1) % IMPACT_SEGMENTS], ys[(i + 1) % IMPACT_SEGMENTS],
                        1.5f + pulse * 1.5f, outline);
            }
            int iconSize = tacticalIconSize(scale, 20);
            blitSprite(gg, MISSILE_WARNING_ICON, sx, sy, iconSize, TACTICAL_ICON_TEX_SIZE,
                    TACTICAL_ICON_TEX_SIZE, rgb, 1.0f);

            String label = alert.ownTeam() && !alert.missileName().isBlank()
                    ? alert.missileName()
                    : net.minecraft.network.chat.Component.translatable(
                            "gui.pjmbasemod.missile.warning.title").getString();
            if (scale >= 0.85D) {
                drawLabelPill(gg, font, sx, sy - iconSize / 2 - 8, label, rgb);
            }
        }
    }

    // ── поражения ракет ──

    private static final int IMPACT_COLOR = 0xE04A3D;
    private static final int IMPACT_SHOT_DOWN_COLOR = 0x9AA0A6;
    private static final int IMPACT_SEGMENTS = 32;
    private static final long IMPACT_FRESH_MS = 60_000L;

    /**
     * Отметки поражения ракет: круг реальной досягаемости урона (у SBW ~2× радиуса взрыва)
     * с крестом в эпицентре; свежий удар (первая минута) пульсирует пингом, отметка плавно
     * гаснет к концу {@link ClientMissileState#IMPACT_TTL_MS}. Сбитые ракеты — серым.
     */
    private static void drawMissileImpacts(GuiGraphics gg, double camX, double camZ,
                                           double scale, int width, int height, String dim) {
        long now = Util.getMillis();
        for (ClientMissileState.Impact impact : ClientMissileState.impacts()) {
            if (!impact.dimension().equals(dim)) continue;
            int sx = (int) MapRenderer.worldToScreenX(impact.x(), camX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(impact.z(), camZ, scale, height);
            double rPx = impact.radius() * 2.0 * scale;
            if (sx + rPx < 0 || sx - rPx > width || sy + rPx < 0 || sy - rPx > height) continue;

            long age = now - impact.timeMs();
            float fade = 1f - Mth.clamp((float) age / ClientMissileState.IMPACT_TTL_MS, 0f, 1f);
            float alpha = 0.35f + 0.65f * fade;
            int rgb = (impact.shotDown() ? IMPACT_SHOT_DOWN_COLOR : IMPACT_COLOR) & 0xFFFFFF;

            double[] xs = new double[IMPACT_SEGMENTS];
            double[] ys = new double[IMPACT_SEGMENTS];
            for (int i = 0; i < IMPACT_SEGMENTS; i++) {
                double a = Math.PI * 2.0 * i / IMPACT_SEGMENTS;
                xs[i] = sx + Math.cos(a) * rPx;
                ys[i] = sy + Math.sin(a) * rPx;
            }
            int fillA = (int) (0x38 * alpha);
            MapRenderer.fillPolygon(gg, xs, ys, IMPACT_SEGMENTS, (fillA << 24) | rgb, width, height);
            int lineA = (int) (0xE0 * alpha);
            int outline = (lineA << 24) | rgb;
            for (int i = 0; i < IMPACT_SEGMENTS; i++) {
                MapRenderer.line(gg, xs[i], ys[i],
                        xs[(i + 1) % IMPACT_SEGMENTS], ys[(i + 1) % IMPACT_SEGMENTS], 1.6f, outline);
            }

            // Крест эпицентра фиксированного экранного размера.
            int cross = 5;
            MapRenderer.line(gg, sx - cross, sy - cross, sx + cross, sy + cross, 2f, outline);
            MapRenderer.line(gg, sx - cross, sy + cross, sx + cross, sy - cross, 2f, outline);

            if (!impact.shotDown() && age < IMPACT_FRESH_MS) {
                float t = (now % 1400L) / 1400f;
                blitSprite(gg, PING, sx, sy, 14 + t * 22, PING_TW, PING_TH, rgb, (1f - t) * 0.8f);
            }
        }
    }

    /**
     * Точки возрождения своей команды — рации и точки сбора. Данные уже отфильтрованы
     * сервером по измерению и по команде.
     *
     * <p>База пропускается: она уже показана своей зоной, у неё свой маркер.</p>
     */
    public static void drawSpawnPoints(GuiGraphics gg, Font font, double camX, double camZ,
                                       double scale, int width, int height) {
        for (DeploymentOptionsPacket.Entry e : ClientDeploymentState.markers()) {
            if (DeploymentKind.byId(e.kind()) == DeploymentKind.BASE) continue;
            int sx = (int) MapRenderer.worldToScreenX(e.pos().getX() + 0.5, camX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(e.pos().getZ() + 0.5, camZ, scale, height);
            boolean rally = DeploymentKind.byId(e.kind()) == DeploymentKind.RALLY;
            int markerSize = rally ? tacticalIconSize(scale, 18) : 12;
            if (sx < -markerSize || sx > width + markerSize || sy < -markerSize || sy > height + markerSize) continue;
            drawSpawnMarker(gg, font, sx, sy, markerLabel(e), e.cooldownSeconds(), markerRgb(e), rally, scale);
        }
    }

    /** Цвет готового маяка рации. */
    public static final int RADIO_READY_RGB = 0x4CE05A;
    /** Цвет готовой точки сбора — тот же, что у пункта радиалки, лишь бы не путался с рацией. */
    public static final int RALLY_READY_RGB = 0x7FC8D8;

    /** Цвет готового маяка: ралли и рация рисуются одной формой и различаются только им. */
    public static int markerRgb(DeploymentOptionsPacket.Entry e) {
        return DeploymentKind.byId(e.kind()) == DeploymentKind.RALLY
                ? RALLY_READY_RGB : RADIO_READY_RGB;
    }

    /**
     * Подпись маркера. Развилка трёхсторонняя, а не «база / всё остальное»: прежнее
     * «остальное» подписывало точку сбора как «Рация: Точка сбора».
     */
    public static String markerLabel(DeploymentOptionsPacket.Entry e) {
        return switch (DeploymentKind.byId(e.kind())) {
            case BASE -> e.label();
            case RADIO -> "Рация: " + e.label();
            case RALLY -> e.label();
        };
    }

    /**
     * Маяк точки возрождения: у рации — диск с пингом, у ралли — только иконка без фоновой
     * точки. На дальнем масштабе иконка уменьшается и не превращается в огромную метку.
     */
    public static void drawSpawnMarker(GuiGraphics gg, Font font, int sx, int sy, String name,
                                       int cooldown, int readyRgb, boolean rally, double mapScale) {
        int rgb = cooldown > 0 ? 0x9AA0A6 : readyRgb;
        if (cooldown == 0 && !rally) {
            float t = (Util.getMillis() % 1600L) / 1600f;
            blitSprite(gg, PING, sx, sy, 12 + t * 18, PING_TW, PING_TH, rgb, (1f - t) * 0.7f);
        }
        int iconSize = rally ? tacticalIconSize(mapScale, 18) : 0;
        if (rally) {
            blitSprite(gg, RALLY_ICON, sx, sy, iconSize, TACTICAL_ICON_TEX_SIZE,
                    TACTICAL_ICON_TEX_SIZE, rgb, 1.0f);
        } else {
            drawDisc(gg, sx, sy, 6.0, 0xD00A0A12);
            drawDisc(gg, sx, sy, 4.5, 0xFF000000 | (rgb & 0xFFFFFF));
            gg.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xE00A0A12);
        }
        if (mapScale >= 0.85D) {
            drawLabelPill(gg, font, sx, sy + (rally ? iconSize / 2 + 3 : 8), name, rgb);
        }
        if (cooldown > 0 && mapScale >= 0.85D) {
            String cd = cooldown + "s";
            int cw = font.width(cd);
            int cooldownBottom = sy - (rally ? iconSize / 2 + 3 : 9);
            gg.fill(sx - cw / 2 - 2, cooldownBottom - 11, sx + cw / 2 + 2, cooldownBottom, PjmGuiUtils.SCREEN_HEADER);
            gg.drawCenteredString(font, cd, sx, cooldownBottom - 9, 0xFFFF7777);
        }
    }

    /**
     * Иконка рисуется в экранных пикселях, поэтому при удалении карты не должна раздуваться
     * вместе с обзором. Базовый размер — потолок; на дальнем масштабе она лишь плавно
     * уменьшается до малого, но всё ещё различимого минимума.
     */
    private static int tacticalIconSize(double mapScale, int baseSize) {
        double multiplier = Mth.clamp(Math.sqrt(Math.max(mapScale, 0.0625D) / 1.5D), 0.35D, 1.0D);
        return Math.max(1, (int) Math.round(baseSize * multiplier));
    }

    /** Для игроков диапазон ещё мягче: значок остаётся узнаваемым на любом зуме. */
    private static int playerIconSize(double mapScale, int baseSize) {
        double multiplier = Mth.clamp(Math.sqrt(Math.max(mapScale, 0.0625D) / 1.5D), 0.55D, 1.0D);
        return Math.max(1, (int) Math.round(baseSize * multiplier));
    }

    // ── тактические метки команды (иконки NATO-стиля, видны только своей команде) ──

    private static final ResourceLocation MATE_ICON =
            ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/player.png");
    private static final int MATE_TW = 196, MATE_TH = 301;
    private static final int SQUAD_RGB = PjmGuiUtils.ACCENT & 0xFFFFFF;
    private static final int COMMANDER_RGB = 0xF0B43A;
    private static final int MATE_FALLBACK_RGB = 0x7FB2FF;

    /**
     * Живые тиммейты: иконка игрока, повёрнутая по взгляду. Свой отряд — акцентным цветом и
     * с ником, остальная фракция — цветом команды и без ника (иначе на 40 игроках карта
     * превращается в кашу; ник остальных проявляется на зуме).
     */
    public static void drawTeammates(GuiGraphics gg, Font font, double camX, double camZ,
                                     double scale, int width, int height, String dim) {
        Minecraft mc = Minecraft.getInstance();
        String self = mc.player == null ? "" : mc.player.getGameProfile().getName();
        int mySquad = ru.liko.pjmbasemod.client.squad.ClientSquadState.mySquadId();
        int teamRgb = ownTeamRgb();
        for (MapTrackSyncPacket.Mate m : ClientMapTrackState.mates()) {
            if (!m.dimension().equals(dim) || m.name().equals(self)) continue;
            double[] pos = ClientMapTrackState.matePos(m);
            float sx = (float) MapRenderer.worldToScreenX(pos[0], camX, scale, width);
            float sy = (float) MapRenderer.worldToScreenY(pos[1], camZ, scale, height);
            if (sx < -20 || sx > width + 20 || sy < -24 || sy > height + 24) continue;

            boolean sameSquad = mySquad >= 0 && m.squadId() == mySquad;
            int rgb = sameSquad ? SQUAD_RGB : teamRgb;
            drawPlayerMarker(gg, sx, sy, scale, m.yaw(), rgb, m.marker(), width, height);

            boolean leader = m.marker() != MapPlayerMarker.PLAYER;
            int labelRgb = m.marker() == MapPlayerMarker.FACTION_COMMANDER ? COMMANDER_RGB : rgb;
            if (scale >= 0.85D && (leader || sameSquad || scale >= 2.0D)) {
                drawLabelPill(gg, font, (int) sx, (int) sy + 10, m.name(), labelRgb);
            }
        }
    }

    /**
     * Единая отрисовка людей для союзников и локального игрока: командир — золотая звезда,
     * лидер отряда — та же пиктограмма Squad Leader, что в меню китов, остальные —
     * направленная иконка игрока.
     */
    public static void drawPlayerMarker(GuiGraphics gg, float sx, float sy, double scale, float yaw,
                                        int rgb, MapPlayerMarker marker, int width, int height) {
        MapPlayerMarker safeMarker = marker == null ? MapPlayerMarker.PLAYER : marker;
        switch (safeMarker) {
            case FACTION_COMMANDER -> drawCommanderStar(gg, sx, sy,
                    playerIconSize(scale, 17), width, height);
            case SQUAD_LEADER -> drawSquadLeaderIcon(gg, sx, sy,
                    playerIconSize(scale, 16));
            case PLAYER -> drawDirectionalPlayer(gg, sx, sy, scale, yaw, rgb);
        }
    }

    private static void drawDirectionalPlayer(GuiGraphics gg, float sx, float sy, double scale,
                                              float yaw, int rgb) {
        int iw = playerIconSize(scale, 9);
        int ih = playerIconSize(scale, 14);
        gg.pose().pushPose();
        gg.pose().translate(sx, sy, 0);
        gg.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(yaw));
        gg.setColor(((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f,
                (rgb & 0xFF) / 255f, 1f);
        gg.blit(MATE_ICON, -iw / 2, -ih / 2, iw, ih, 0f, 0f,
                MATE_TW, MATE_TH, MATE_TW, MATE_TH);
        gg.setColor(1f, 1f, 1f, 1f);
        gg.pose().popPose();
    }

    private static void drawCommanderStar(GuiGraphics gg, float sx, float sy, int size,
                                          int width, int height) {
        double outer = size / 2.0;
        double inner = outer * 0.43;
        double[] xs = new double[10];
        double[] ys = new double[10];
        starPoints(xs, ys, sx, sy, outer + 1.5, inner + 1.0);
        MapRenderer.fillPolygon(gg, xs, ys, 10, 0xE6101218, width, height);
        starPoints(xs, ys, sx, sy, outer, inner);
        MapRenderer.fillPolygon(gg, xs, ys, 10, 0xFFF0B43A, width, height);
        for (int i = 0; i < 10; i++) {
            MapRenderer.line(gg, xs[i], ys[i], xs[(i + 1) % 10], ys[(i + 1) % 10],
                    1.0f, 0xFF7A5410);
        }
    }

    private static void starPoints(double[] xs, double[] ys, float sx, float sy,
                                   double outer, double inner) {
        for (int i = 0; i < 10; i++) {
            double angle = -Math.PI / 2.0 + i * Math.PI / 5.0;
            double radius = (i & 1) == 0 ? outer : inner;
            xs[i] = sx + Math.cos(angle) * radius;
            ys[i] = sy + Math.sin(angle) * radius;
        }
    }

    private static void drawSquadLeaderIcon(GuiGraphics gg, float sx, float sy, int size) {
        drawDisc(gg, (int) sx, (int) sy, size / 2.0 + 1.0, 0xC0101218);
        CombatRoleIcons.draw(gg, CombatRole.SQUAD_LEADER,
                Math.round(sx - size / 2f), Math.round(sy - size / 2f), size);
    }

    /**
     * Техника и борта своей фракции: тактическая метка по виду ({@code vehicle} / {@code drone}),
     * подпись — на зуме.
     */
    public static void drawVehicles(GuiGraphics gg, Font font, double camX, double camZ,
                                    double scale, int width, int height, String dim) {
        int rgb = ownTeamRgb();
        int size = 14, half = size / 2;
        for (MapTrackSyncPacket.Vehicle v : ClientMapTrackState.vehicles()) {
            if (!v.dimension().equals(dim)) continue;
            double[] pos = ClientMapTrackState.vehiclePos(v);
            int sx = (int) MapRenderer.worldToScreenX(pos[0], camX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(pos[1], camZ, scale, height);
            if (sx < -size || sx > width + size || sy < -size || sy > height + size) continue;

            ItemStack icon = iconItem(v.kind());
            if (icon.isEmpty()) {
                blitSprite(gg, markerFor(v.kind()), sx, sy, size, MARKER_TEX, MARKER_TEX, rgb, 1f);
            } else {
                drawItemIcon(gg, icon, sx, sy, size);
            }
            // Борта подписаны всегда, техника — на зуме. Техники в поле бывают десятки, и её
            // подписи на общем плане сливаются в кашу; бортов в воздухе единицы, а вопрос
            // «чей это дрон и какой» стоит ровно тогда, когда смотришь на карту целиком.
            if (scale >= 2.0 || isDrone(v.kind())) {
                drawLabelPill(gg, font, sx, sy + half + 2, vehicleLabel(v, icon), rgb);
            }
        }
    }

    private static boolean isDrone(String kind) {
        return kind != null
                && (kind.indexOf(':') >= 0 || MapTrackSyncPacket.KIND_DRONE.equals(kind));
    }

    /**
     * Подпись метки. У техники это её название из каталога, у борта сервер шлёт ник пилота, а
     * что за борт — дописывает клиент названием предмета: локализация живёт у него, и подпись
     * читается на языке смотрящего, а не сервера.
     *
     * @param icon предмет борта либо пустой стек (техника, незнакомый тип борта)
     */
    private static String vehicleLabel(MapTrackSyncPacket.Vehicle v, ItemStack icon) {
        if (icon.isEmpty()) return v.name();
        return icon.getHoverName().getString() + " · " + v.name();
    }

    /**
     * Иконка предмета для метки, вид которой пришёл id-шником ({@code fpvdrone:mavic_drone}).
     * Пустой стек — рисуй тактический маркер: без двоеточия это и не предмет, а мод-владелец
     * предмета мог быть не установлен (тогда реестр отдаёт воздух).
     */
    private static ItemStack iconItem(String kind) {
        if (kind == null || kind.indexOf(':') < 0) return ItemStack.EMPTY;
        ItemStack cached = ITEM_ICONS.get(kind);
        if (cached != null) return cached;

        ResourceLocation rl = ResourceLocation.tryParse(kind);
        Item item = rl == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
        ItemStack stack = item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        ITEM_ICONS.put(kind, stack);
        return stack;
    }

    /**
     * Стеки живут до конца сессии: реестр предметов в рантайме не меняется, а резолв идёт из
     * кода отрисовки — на каждый борт каждый кадр.
     */
    private static final Map<String, ItemStack> ITEM_ICONS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Инвентарная иконка по центру метки. Цветом фракции не тинтуется намеренно: смысл этой
     * иконки — отличить FPV от «Мавика» и «Ланцета», а перекраска в один цвет команды ровно
     * это и стёрла бы. Ванильный рендер предмета работает в 16×16, поэтому размер метки
     * доводится масштабом.
     */
    private static void drawItemIcon(GuiGraphics gg, ItemStack stack, int sx, int sy, int size) {
        float factor = size / 16f;
        gg.pose().pushPose();
        gg.pose().translate(sx - size / 2f, sy - size / 2f, 0);
        gg.pose().scale(factor, factor, 1f);
        gg.renderItem(stack, 0, 0);
        gg.pose().popPose();
    }

    /**
     * Тактический маркер по виду метки. Вид приходит с сервера строкой, поэтому неизвестное
     * значение (сервер новее клиента, чужой ресурспак без арта) падает на «технику», а не на
     * розово-чёрный квадрат отсутствующей текстуры.
     */
    private static ResourceLocation markerFor(String kind) {
        ResourceLocation icon = kind == null ? null : MARKER_ICONS.get(kind);
        if (icon == null) return MARKER_ICONS.get("vehicle");
        return ru.liko.pjmbasemod.client.gui.PjmOptionalIcons.find(
                "textures/gui/map/marker_" + kind + ".png") == null
                ? MARKER_ICONS.get("vehicle") : icon;
    }

    /** Цвет своей scoreboard-команды у локального игрока ({@link #MATE_FALLBACK_RGB} — вне команды). */
    private static int ownTeamRgb() {
        var player = Minecraft.getInstance().player;
        var team = player == null ? null : player.getTeam();
        Integer color = team instanceof net.minecraft.world.scores.PlayerTeam pt
                ? pt.getColor().getColor() : null;
        return color == null ? MATE_FALLBACK_RGB : color & 0xFFFFFF;
    }

    private static final int MARKER_SIZE = 18, MARKER_TEX = 64;
    private static final Map<String, ResourceLocation> MARKER_ICONS = Map.of(
            "arrow", markerRl("marker_arrow"),
            "infantry", markerRl("marker_infantry"),
            "vehicle", markerRl("marker_vehicle"),
            "drone", markerRl("marker_drone"),
            "danger", markerRl("marker_danger"));
    private static final ResourceLocation ARROWHEAD = markerRl("marker_arrowhead");
    private static final int ARROW_RGB = PjmGuiUtils.ACCENT & 0xFFFFFF;

    private static ResourceLocation markerRl(String name) {
        return ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/" + name + ".png");
    }

    /** Метки своей команды: фиксированный экранный размер, ник автора — пилюлей под меткой при зуме.
     *  Стрелки — Squad-style (линия от якоря до конца + наконечник). Командирские метки подсвечены. */
    public static void drawTacticalMarkers(GuiGraphics gg, Font font, double camX, double camZ,
                                           double scale, int width, int height, String dim) {
        int half = MARKER_SIZE / 2;
        for (MapMarkerSyncPacket.Entry m : ClientMapMarkerState.markers()) {
            if (!m.dimension().equals(dim)) continue;
            int sx = (int) MapRenderer.worldToScreenX(m.x() + 0.5, camX, scale, width);
            int sy = (int) MapRenderer.worldToScreenY(m.z() + 0.5, camZ, scale, height);

            if ("arrow".equals(m.type()) && m.directional()) {
                int ex = (int) MapRenderer.worldToScreenX(m.x2() + 0.5, camX, scale, width);
                int ey = (int) MapRenderer.worldToScreenY(m.z2() + 0.5, camZ, scale, height);
                int pad = 40;
                if ((sx < -pad || sx > width + pad || sy < -pad || sy > height + pad)
                        && (ex < -pad || ex > width + pad || ey < -pad || ey > height + pad)) continue;
                if (m.commander()) drawCommanderRing(gg, sx, sy);
                drawArrowShape(gg, sx, sy, ex, ey, scale, ARROW_RGB, 1f);
                if (scale >= 2.0) {
                    drawLabelPill(gg, font, sx, sy + 6, ownerLabel(m), ARROW_RGB);
                }
                continue;
            }

            ResourceLocation icon = MARKER_ICONS.get(m.type());
            if (icon == null) continue;
            if (sx < -MARKER_SIZE || sx > width + MARKER_SIZE
                    || sy < -MARKER_SIZE || sy > height + MARKER_SIZE) continue;
            if (m.commander()) drawCommanderRing(gg, sx, sy);
            gg.blit(icon, sx - half, sy - half, MARKER_SIZE, MARKER_SIZE,
                    0f, 0f, MARKER_TEX, MARKER_TEX, MARKER_TEX, MARKER_TEX);
            if (scale >= 2.0) {
                drawLabelPill(gg, font, sx, sy + half + 2, ownerLabel(m), ARROW_RGB);
            }
        }
    }

    private static String ownerLabel(MapMarkerSyncPacket.Entry m) {
        return m.commander() ? "★ " + m.owner() : m.owner();
    }

    /** Подсветка командирской метки: пульсирующее янтарное кольцо под иконкой. */
    private static void drawCommanderRing(GuiGraphics gg, int sx, int sy) {
        float pulse = 0.75f + 0.25f * (float) Math.sin(Util.getMillis() / 300.0);
        blitSprite(gg, PING, sx, sy, 26, PING_TW, PING_TH, ARROW_RGB, pulse);
    }

    /**
     * Squad-style стрелка в экранных координатах: тёмная подложка + янтарная линия,
     * наконечник повёрнут по направлению. Используется и для превью при установке.
     */
    public static void drawArrowShape(GuiGraphics gg, double x0, double y0, double x1, double y1,
                                      double scale, int rgb, float alpha) {
        float th = (float) Math.min(9.0, Math.max(3.0, scale * 1.2));
        int headSize = (int) Math.min(36.0, Math.max(16.0, scale * 5.0));
        // укорачиваем линию, чтобы она не торчала из наконечника
        double dx = x1 - x0, dy = y1 - y0;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 1) return;
        double tx = x1 - dx / len * headSize * 0.35;
        double ty = y1 - dy / len * headSize * 0.35;
        int a = Math.round(alpha * 255);
        MapRenderer.line(gg, x0, y0, tx, ty, th + 3f, ((a * 230 / 255) << 24) | 0x0A0A12);
        MapRenderer.line(gg, x0, y0, tx, ty, th, (a << 24) | (rgb & 0xFFFFFF));
        float angle = (float) Math.toDegrees(Math.atan2(dy, dx)) + 90f; // текстура смотрит вверх
        gg.pose().pushPose();
        gg.pose().translate(x1, y1, 0);
        gg.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(angle));
        gg.setColor(1f, 1f, 1f, alpha);
        gg.blit(ARROWHEAD, -headSize / 2, -headSize / 2, headSize, headSize,
                0f, 0f, MARKER_TEX, MARKER_TEX, MARKER_TEX, MARKER_TEX);
        gg.setColor(1f, 1f, 1f, 1f);
        gg.pose().popPose();
    }

    private static void drawBaseZones(GuiGraphics gg, Font font, double camX, double camZ,
                                      double scale, int width, int height, String dim) {
        for (BaseZoneView z : ClientBaseZoneState.zones()) {
            if (!z.dimension().equals(dim)) continue;
            double sx0 = MapRenderer.worldToScreenX(z.minX(), camX, scale, width);
            double sy0 = MapRenderer.worldToScreenY(z.minZ(), camZ, scale, height);
            double sx1 = MapRenderer.worldToScreenX(z.maxX() + 1, camX, scale, width);
            double sy1 = MapRenderer.worldToScreenY(z.maxZ() + 1, camZ, scale, height);
            int x0 = (int) Math.min(sx0, sx1), y0 = (int) Math.min(sy0, sy1);
            int x1 = (int) Math.max(sx0, sx1), y1 = (int) Math.max(sy0, sy1);
            if (x1 < 0 || y1 < 0 || x0 > width || y0 > height) continue;

            int rgb = z.ownerColor() & 0xFFFFFF;
            gg.fill(x0, y0, x1, y1, (0x30 << 24) | rgb);      // полупрозрачная заливка территории
            int border = 0xFF000000 | rgb;
            gg.fill(x0, y0, x1, y0 + 2, border);
            gg.fill(x0, y1 - 2, x1, y1, border);
            gg.fill(x0, y0, x0 + 2, y1, border);
            gg.fill(x1 - 2, y0, x1, y1, border);
            gg.drawCenteredString(font, z.displayName(), (x0 + x1) / 2, (y0 + y1) / 2 - 4, 0xFFFFFFFF);
        }
    }

    private static void drawCapturePoints(GuiGraphics gg, Font font, double camX, double camZ,
                                          double scale, int width, int height, String dim, String skipCaptureId) {
        // Цепочка захвата (граф links): игрокам — при sequential, OP — всегда в режиме редактора.
        if (ClientCapturePointState.sequential()
                || ru.liko.pjmbasemod.client.worldmap.edit.CapturePointEditor.get().enabled()) {
            drawChainLinks(gg, camX, camZ, scale, width, height, dim);
        }
        float pulse = 0.5f + 0.5f * (float) Math.sin(Util.getMillis() / 380.0);
        // Точки, доступные команде игрока прямо сейчас — очередной шаг цепочки.
        Set<String> attackable = ClientCapturePointState.sequential()
                ? attackable(ClientCapturePointState.points(), dim, ownTeam())
                : Set.of();
        // Цель боевого приказа фракции — подсвечиваем отдельно от цепочки захвата.
        String orderTarget = ru.liko.pjmbasemod.client.faction.ClientFactionOrderState.targetPointId();
        ru.liko.pjmbasemod.client.faction.ClientFactionOrderState.State order =
                ru.liko.pjmbasemod.client.faction.ClientFactionOrderState.current();
        for (CapturePoint cp : ClientCapturePointState.points()) {
            if (!cp.dimension().equals(dim)) continue;
            if (skipCaptureId != null && cp.id().equals(skipCaptureId)) continue; // рисует редактор
            List<CapturePoint.Vertex> vs = cp.vertices();
            int n = vs.size();
            if (n < 2) continue;

            boolean contested = cp.contested();
            boolean owned = !cp.ownerTeamId().isEmpty();
            int rgb = (contested ? CONTESTED_COLOR : owned ? cp.ownerColor() : NEUTRAL_COLOR) & 0xFFFFFF;

            double[] xs = new double[n];
            double[] ys = new double[n];
            for (int i = 0; i < n; i++) {
                xs[i] = MapRenderer.worldToScreenX(vs.get(i).x() + 0.5, camX, scale, width);
                ys[i] = MapRenderer.worldToScreenY(vs.get(i).z() + 0.5, camZ, scale, height);
            }

            // Заливка территории (контест пульсирует), затем контур.
            if (n >= 3) {
                int fillA = contested ? (int) (0x2E + pulse * 0x3C) : (owned ? 0x2A : 0x1C);
                MapRenderer.fillPolygon(gg, xs, ys, n, (fillA << 24) | rgb, width, height);
            }
            float th = contested ? 2f + pulse * 1.6f : 2f;
            if (attackable.contains(cp.id())) {          // янтарный ореол «можно брать»
                int glowA = (int) (0x40 + pulse * 0x50);
                for (int i = 0; i < n; i++) {
                    MapRenderer.line(gg, xs[i], ys[i], xs[(i + 1) % n], ys[(i + 1) % n],
                            th + 3f + pulse * 2f, (glowA << 24) | CHAIN_ACTIVE_COLOR);
                }
            }
            boolean isOrderTarget = orderTarget != null && orderTarget.equals(cp.id());
            if (isOrderTarget && order != null) {   // пульсирующая обводка цветом типа приказа
                int orderRgb = order.type().accentColor();
                int glowA = (int) (0x60 + pulse * 0x70);
                for (int i = 0; i < n; i++) {
                    MapRenderer.line(gg, xs[i], ys[i], xs[(i + 1) % n], ys[(i + 1) % n],
                            th + 4f + pulse * 2.5f, (glowA << 24) | orderRgb);
                }
            }
            int outline = 0xFF000000 | rgb;
            for (int i = 0; i < n; i++) {
                MapRenderer.line(gg, xs[i], ys[i], xs[(i + 1) % n], ys[(i + 1) % n], th, outline);
            }

            // Маркер + подпись + прогресс в центроиде.
            CapturePoint.Vertex c = CapturePoint.centroid(vs);
            int cx = (int) MapRenderer.worldToScreenX(c.x() + 0.5, camX, scale, width);
            int cy = (int) MapRenderer.worldToScreenY(c.z() + 0.5, camZ, scale, height);
            drawPointIcon(gg, cx, cy, rgb, contested ? pulse : -1f, width, height);
            // Звезда у подписи = точка привязана к зоне базы: неотбираемый плацдарм фракции.
            drawLabelPill(gg, font, cx, cy - 30,
                    cp.baseZone().isBlank() ? cp.displayName() : "★ " + cp.displayName(), rgb);
            if (isOrderTarget && order != null) {
                drawLabelPill(gg, font, cx, cy - 42,
                        net.minecraft.network.chat.Component.translatable(order.type().translationKey()).getString().toUpperCase(java.util.Locale.ROOT),
                        order.type().accentColor());
            }
            if (!cp.captureTeamId().isEmpty() && cp.progressPercent() > 0) {
                drawProgressBar(gg, cx, cy + 4, cp.progressPercent(), rgb);
            }
        }
    }

    private static final int CHAIN_ACTIVE_COLOR = PjmGuiUtils.ACCENT & 0xFFFFFF;

    /**
     * Рёбра цепочки захвата: линия центроид—центроид, каждое ребро один раз.
     * Ребро, у которого ровно один конец принадлежит команде игрока, — янтарное:
     * это направление ближайшего шага (или угроза с той стороны).
     */
    private static void drawChainLinks(GuiGraphics gg, double camX, double camZ,
                                       double scale, int width, int height, String dim) {
        List<CapturePoint> points = ClientCapturePointState.points();
        String own = ownTeam();
        Set<String> drawn = new HashSet<>();
        for (CapturePoint cp : points) {
            if (!cp.dimension().equals(dim) || cp.vertices().isEmpty()) continue;
            CapturePoint.Vertex a = CapturePoint.centroid(cp.vertices());
            for (CapturePoint other : neighbors(points, cp)) {
                String key = cp.id().compareTo(other.id()) < 0
                        ? cp.id() + '\0' + other.id() : other.id() + '\0' + cp.id();
                if (!drawn.add(key)) continue;              // рёбра симметричны — по одному разу
                CapturePoint.Vertex b = CapturePoint.centroid(other.vertices());
                double ax = MapRenderer.worldToScreenX(a.x() + 0.5, camX, scale, width);
                double ay = MapRenderer.worldToScreenY(a.z() + 0.5, camZ, scale, height);
                double bx = MapRenderer.worldToScreenX(b.x() + 0.5, camX, scale, width);
                double by = MapRenderer.worldToScreenY(b.z() + 0.5, camZ, scale, height);
                boolean front = !own.isEmpty()
                        && own.equals(cp.ownerTeamId()) != own.equals(other.ownerTeamId());
                MapRenderer.line(gg, ax, ay, bx, by, front ? 4f : 3f, 0x60000000);
                MapRenderer.line(gg, ax, ay, bx, by, front ? 2.5f : 1.5f,
                        front ? (0xD0000000 | CHAIN_ACTIVE_COLOR) : 0xA0FFFFFF);
            }
        }
    }

    /**
     * Соседи точки в цепочке — то же правило, что и серверный гейт
     * {@code CapturePointManager.canAttack}: явные {@code links}, а если их нет —
     * ближайшие точки по {@code order} в том же измерении.
     * ponytail: O(n²) перебор на кадр, точек единицы — не индексирую.
     */
    private static List<CapturePoint> neighbors(List<CapturePoint> points, CapturePoint cp) {
        List<CapturePoint> out = new ArrayList<>(2);
        if (!cp.links().isEmpty()) {
            for (CapturePoint c : points) {
                if (c != cp && cp.links().contains(c.id())
                        && c.dimension().equals(cp.dimension()) && !c.vertices().isEmpty()) out.add(c);
            }
            return out;
        }
        CapturePoint prev = null, next = null;
        for (CapturePoint c : points) {
            if (c == cp || !c.dimension().equals(cp.dimension()) || c.vertices().isEmpty()) continue;
            if (c.order() < cp.order() && (prev == null || c.order() > prev.order())) prev = c;
            if (c.order() > cp.order() && (next == null || c.order() < next.order())) next = c;
        }
        if (prev != null) out.add(prev);
        if (next != null) out.add(next);
        return out;
    }

    /**
     * id точек, которые команда игрока может брать прямо сейчас (владеет соседом по цепочке).
     * Союзов между фракциями в моде нет — каждая из трёх сама за себя, — поэтому цепочка
     * считается строго по своей команде.
     */
    private static Set<String> attackable(List<CapturePoint> points, String dim, String own) {
        if (own.isEmpty()) return Set.of();
        Set<String> out = new HashSet<>();
        for (CapturePoint cp : points) {
            if (!cp.dimension().equals(dim) || own.equals(cp.ownerTeamId())) continue;
            if (!cp.baseZone().isBlank()) continue;          // плацдарм на базе не отбирается
            List<CapturePoint> ns = neighbors(points, cp);
            if (ns.isEmpty() && cp.links().isEmpty()) { out.add(cp.id()); continue; } // без гейта
            for (CapturePoint n : ns) {
                if (own.equals(n.ownerTeamId())) { out.add(cp.id()); break; }
            }
        }
        return out;
    }

    /** Команда локального игрока по ванильному scoreboard ({@code ""} — вне команды). */
    private static String ownTeam() {
        var player = Minecraft.getInstance().player;
        var team = player == null ? null : player.getTeam();
        return team == null ? "" : Teams.normalize(team.getName());
    }

    private static final ResourceLocation POINT_ICON =
            ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/point.png");
    private static final int ICON_W = 15, ICON_H = 18, ICON_TW = 165, ICON_TH = 196;

    /** Маркер-знамя точки (иконка Xaero, тинт по владельцу), остриём в центроид; контест — пинг-вспышка. */
    private static void drawPointIcon(GuiGraphics gg, int cx, int cy, int rgb, float contested, int w, int h) {
        int c = rgb & 0xFFFFFF;
        if (contested >= 0f) {
            float t = (Util.getMillis() % 1400L) / 1400f;
            blitSprite(gg, PING, cx, cy - ICON_H / 2.0, 10 + t * 16, PING_TW, PING_TH, c, (1f - t) * 0.6f);
        }
        gg.setColor(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, 1f);
        gg.blit(POINT_ICON, cx - ICON_W / 2, cy - ICON_H, ICON_W, ICON_H, 0f, 0f, ICON_TW, ICON_TH, ICON_TW, ICON_TH);
        gg.setColor(1f, 1f, 1f, 1f);
    }

    private static final ResourceLocation PING =
            ResourceLocation.fromNamespaceAndPath("pjmbasemod", "textures/gui/map/ping.png");
    private static final int PING_TW = 107, PING_TH = 105;

    /** Диск фиксированного экранного размера (16 сегментов) — маркер без текстуры. */
    private static void drawDisc(GuiGraphics gg, int cx, int cy, double r, int argb) {
        int n = 16;
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2.0 * i / n;
            xs[i] = cx + Math.cos(a) * r;
            ys[i] = cy + Math.sin(a) * r;
        }
        MapRenderer.fillPolygon(gg, xs, ys, n, argb, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    /** Спрайт из атласа: центрированно, с тинтом и масштабом. */
    private static void blitSprite(GuiGraphics gg, ResourceLocation rl, double cx, double cy,
                                   double size, int tw, int th, int rgb, float alpha) {
        int c = rgb & 0xFFFFFF;
        gg.setColor(((c >> 16) & 0xFF) / 255f, ((c >> 8) & 0xFF) / 255f, (c & 0xFF) / 255f, alpha);
        int s = (int) Math.round(size);
        gg.blit(rl, (int) Math.round(cx - size / 2), (int) Math.round(cy - size / 2), s, s, 0f, 0f, tw, th, tw, th);
        gg.setColor(1f, 1f, 1f, 1f);
    }

    /** Подпись-пилюля; масштабируется настройкой {@link MapSettings#labelScale()} вокруг своего якоря. */
    private static void drawLabelPill(GuiGraphics gg, Font font, int cx, int topY, String text, int rgb) {
        float s = MapSettings.get().labelScale();
        int tw = font.width(text);
        int x0 = -tw / 2 - 4;
        int x1 = tw / 2 + 4;
        gg.pose().pushPose();
        gg.pose().translate(cx, topY, 0);
        gg.pose().scale(s, s, 1f);
        gg.fill(x0, 0, x1, 11, PjmGuiUtils.SCREEN_HEADER);
        gg.fill(x0, 0, x1, 1, 0xFF000000 | (rgb & 0xFFFFFF));
        gg.drawCenteredString(font, text, 0, 2, PjmGuiUtils.TEXT_PRIMARY);
        gg.pose().popPose();
    }

    private static void drawProgressBar(GuiGraphics gg, int cx, int y, int pct, int rgb) {
        int bw = 34;
        int x0 = cx - bw / 2;
        gg.fill(x0 - 1, y - 1, x0 + bw + 1, y + 4, 0xC00A0A12);
        gg.fill(x0, y, x0 + bw, y + 3, 0xFF2A2A2E);
        int fillW = Math.max(1, bw * Math.min(100, pct) / 100);
        gg.fill(x0, y, x0 + fillW, y + 3, 0xFF000000 | (rgb & 0xFFFFFF));
    }
}
