package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.network.PjmNetworking;
import ru.liko.pjmbasemod.common.network.packet.ContextInteractPacket;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.entity.NotebookEntity;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.teams.Teams;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Контекстный world-space якорь в духе Arma Reforger. Подсказка остаётся
 * экранным UI читаемого размера, но её позиция каждый кадр проецируется
 * из центра самой интерактивной сущности, а не привязана к центру экрана.
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class InteractionAnchorOverlay {

    private static final InputConstants.Key INTERACTION_KEY =
            InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F);
    private static final int MARKER_HEIGHT = 16;
    private static final int TEXT_PADDING_LEFT = 4;
    private static final int TEXT_PADDING_RIGHT = 5;
    private static final int TEXT_ACTIVE = 0xFFF3F1EA;
    private static final int TEXT_DISABLED = 0xFF92938D;
    private static final int OPTION_TEXT = 0xC0B7B8B2;
    private static final int PANEL_BG = 0xB30B0D0E;
    private static final int KEY_ACTIVE = 0xFFE2A13E;
    private static final int KEY_DISABLED = 0xFF77766E;
    private static final int KEY_BORDER = 0xFF6E4718;
    private static final int KEY_TEXT = 0xFF241E16;
    private static final int KEY_SHADOW = 0x72000000;

    /** Матрицы и камера именно из мирового рендера текущего кадра. */
    private static Matrix4f viewProjection;
    private static Vec3 cameraPosition;
    private static float partialTick;
    private static int selectedEntityId = -1;
    private static int selectedActionIndex;

    public static final net.minecraft.client.gui.LayeredDraw.Layer OVERLAY =
            (graphics, deltaTracker) -> render(graphics);

    private InteractionAnchorOverlay() {}

    /**
     * GUI рисуется после мира, когда RenderSystem уже сменил проекцию на ортогональную.
     * Поэтому сохраняем мировую view-projection в конце рендера уровня. Так якорь
     * учитывает реальный FOV, ADS, hurt/bob и любую камеру от третьего лица.
     */
    @SubscribeEvent
    public static void captureWorldProjection(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        viewProjection = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        Camera camera = event.getCamera();
        cameraPosition = camera.getPosition();
        partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
    }

    public static boolean hasVisibleTarget() {
        return resolve(Minecraft.getInstance()) != null;
    }

    /**
     * Перехватывает F до ванильной раздачи по KeyMapping. Пока есть контекстная цель,
     * событие не должно попасть ни в один другой бинд; действие выполняется один раз на PRESS.
     */
    public static boolean handleKeyEvent(long window, int key, int action) {
        Minecraft minecraft = Minecraft.getInstance();
        if (window != minecraft.getWindow().getWindow() || key != GLFW.GLFW_KEY_F
                || minecraft.screen != null) {
            return false;
        }
        Target target = resolve(minecraft);
        if (target == null) return false;
        Action selected = selectedAction(target);
        if (action == GLFW.GLFW_PRESS && selected.active()) {
            PjmNetworking.sendToServer(new ContextInteractPacket(
                    target.entity().getId(), selected.secondary()));
        }
        return true;
    }

    /**
     * Колесо меняет контекстную строку только у цели с несколькими вариантами. Событие
     * отменяется и на границе списка, чтобы случайно не переключить слот хотбара.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (event.getScrollDeltaY() == 0.0D) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || minecraft.options.hideGui) return;
        Target target = resolve(minecraft);
        if (target == null || target.actions().size() < 2) return;

        int current = selectedIndex(target);
        int direction = event.getScrollDeltaY() > 0.0D ? -1 : 1;
        selectedActionIndex = Mth.clamp(current + direction, 0, target.actions().size() - 1);
        event.setCanceled(true);
    }

    /**
     * Сбрасывает уже зажатые/накопленные F-бинды при наведении на цель. Это закрывает случай,
     * когда игрок зажал F раньше, чем перевёл прицел на интерактивную сущность.
     */
    public static void suppressBoundKeys() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null || resolve(minecraft) == null) return;
        KeyMapping.set(INTERACTION_KEY, false);
        for (KeyMapping mapping : minecraft.options.keyMappings) {
            if (!mapping.matches(GLFW.GLFW_KEY_F, 0)) continue;
            mapping.setDown(false);
            while (mapping.consumeClick()) {
                // Удаляем клики всех назначенных на F действий, пока якорь захватил ввод.
            }
        }
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        Target target = resolve(minecraft);
        if (target == null || minecraft.options.hideGui || minecraft.screen != null) return;

        ScreenPoint anchor = project(target.entity(), graphics.guiWidth(), graphics.guiHeight());
        if (anchor == null) return;

        int selectedIndex = selectedIndex(target);
        Action action = target.actions().get(selectedIndex);
        String key = INTERACTION_KEY.getDisplayName().getString().toUpperCase(Locale.ROOT);
        String label = action.label().getString().toUpperCase(Locale.ROOT);
        int keyWidth = Math.max(MARKER_HEIGHT, minecraft.font.width(key) + 8);
        int panelWidth = TEXT_PADDING_LEFT + minecraft.font.width(label) + TEXT_PADDING_RIGHT;
        int widestPanel = panelWidth;
        for (Action candidate : target.actions()) {
            String candidateLabel = candidate.label().getString().toUpperCase(Locale.ROOT);
            widestPanel = Math.max(widestPanel,
                    TEXT_PADDING_LEFT + minecraft.font.width(candidateLabel) + TEXT_PADDING_RIGHT);
        }
        int markerWidth = keyWidth - 1 + widestPanel;

        // Клавиша сидит на world-space якоре, а текст уходит вправо —
        // та же композиция, что у маркера Arma Reforger на целевом референсе.
        int left = Mth.clamp(anchor.x() - keyWidth / 2, 4,
                Math.max(4, graphics.guiWidth() - markerWidth - 4));
        int optionSpace = minecraft.font.lineHeight + 2;
        int minTop = selectedIndex > 0 ? optionSpace + 4 : 4;
        int maxTop = graphics.guiHeight() - MARKER_HEIGHT - 4
                - (selectedIndex + 1 < target.actions().size() ? optionSpace : 0);
        int top = Mth.clamp(anchor.y() - MARKER_HEIGHT / 2, minTop, Math.max(minTop, maxTop));
        int panelX = left + keyWidth - 1;

        graphics.fill(panelX, top, panelX + panelWidth, top + MARKER_HEIGHT, PANEL_BG);
        drawKeyBadge(graphics, left, top, key, keyWidth, action.active());
        graphics.drawString(minecraft.font, label, panelX + TEXT_PADDING_LEFT,
                top + (MARKER_HEIGHT - minecraft.font.lineHeight) / 2,
                action.active() ? TEXT_ACTIVE : TEXT_DISABLED, true);

        if (selectedIndex > 0) {
            drawOption(graphics, target.actions().get(selectedIndex - 1), panelX,
                    top - minecraft.font.lineHeight - 2);
        }
        if (selectedIndex + 1 < target.actions().size()) {
            drawOption(graphics, target.actions().get(selectedIndex + 1), panelX,
                    top + MARKER_HEIGHT + 2);
        }
    }

    /** Переводит центр сущности из мира в GUI-координаты теми же матрицами, которыми был нарисован мир. */
    private static ScreenPoint project(Entity entity, int guiWidth, int guiHeight) {
        Matrix4f projection = viewProjection;
        Vec3 camera = cameraPosition;
        if (projection == null || camera == null) return null;

        double x = Mth.lerp(partialTick, entity.xo, entity.getX());
        double y = Mth.lerp(partialTick, entity.yo, entity.getY()) + entity.getBbHeight() * 0.5;
        double z = Mth.lerp(partialTick, entity.zo, entity.getZ());
        Vector4f clip = new Vector4f(
                (float) (x - camera.x),
                (float) (y - camera.y),
                (float) (z - camera.z),
                1.0F);
        projection.transform(clip);
        if (clip.w <= 1.0E-4F) return null;

        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        if (Math.abs(ndcX) > 1.0F || Math.abs(ndcY) > 1.0F) return null;
        int screenX = Math.round((ndcX * 0.5F + 0.5F) * guiWidth);
        int screenY = Math.round((0.5F - ndcY * 0.5F) * guiHeight);
        return new ScreenPoint(screenX, screenY);
    }

    private static void drawKeyBadge(GuiGraphics graphics, int x, int y, String key,
                                     int width, boolean active) {
        Minecraft minecraft = Minecraft.getInstance();
        // Радиус в два GUI-пикселя без текстуры: три прямоугольника дают
        // тот самый мягкий скруглённый таб, наложенный поверх тёмной плашки.
        graphics.fill(x + 1, y + 2, x + width + 1, y + MARKER_HEIGHT, KEY_SHADOW);
        fillRoundedBadge(graphics, x, y, width, MARKER_HEIGHT, KEY_BORDER);
        fillRoundedBadge(graphics, x + 1, y + 1, width - 2, MARKER_HEIGHT - 2,
                active ? KEY_ACTIVE : KEY_DISABLED);
        // У стандартного шрифта advance на пиксель шире видимой буквы: оптическая
        // поправка вправо и вниз ставит сам глиф, а не его метрики, ровно в центр таба.
        graphics.drawString(minecraft.font, key,
                x + (width - minecraft.font.width(key)) / 2 + 1,
                y + (MARKER_HEIGHT - minecraft.font.lineHeight) / 2 + 1, KEY_TEXT, false);
    }

    private static void drawOption(GuiGraphics graphics, Action action, int x, int y) {
        String label = action.label().getString().toUpperCase(Locale.ROOT);
        graphics.drawString(Minecraft.getInstance().font, label, x + TEXT_PADDING_LEFT, y,
                action.active() ? OPTION_TEXT : TEXT_DISABLED, true);
    }

    private static void fillRoundedBadge(GuiGraphics graphics, int x, int y,
                                         int width, int height, int color) {
        graphics.fill(x + 1, y, x + width - 1, y + height, color);
        graphics.fill(x, y + 1, x + width, y + height - 1, color);
    }

    private static Target resolve(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || player.isSpectator() || !(minecraft.hitResult instanceof EntityHitResult hit)) {
            return null;
        }
        Entity entity = hit.getEntity();
        List<Action> actions;
        if (entity instanceof AmmoBagEntity bag) {
            String playerTeam = player.getTeam() == null ? null : Teams.normalize(player.getTeam().getName());
            boolean ally = AmmoBagRules.sameTeam(playerTeam, bag.teamId());
            boolean owner = AmmoBagRules.isOwner(player.getUUID(), bag.ownerId());
            actions = new ArrayList<>(2);
            actions.add(new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.refill",
                    bag.remainingUses(), AmmoBagRules.MAX_USES), ally, false));
            if (owner) {
                actions.add(new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.pickup"),
                        true, true));
            }
        } else if (entity instanceof NotebookEntity) {
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.notebook.open"),
                    true, false));
        } else if (entity instanceof RallyEntity) {
            // У актуальной точки сбора нет ручного действия: спавны бесконечны.
            return null;
        } else if ((player.getMainHandItem().is(PjmItems.NOTEBOOK.get())
                || player.getMainHandItem().is(PjmItems.NOTEBOOK_AIR.get()))
                && SbwVehicleClassifier.isVehicleEntity(entity)) {
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.garage.store_vehicle"),
                    true, false));
        } else {
            return null;
        }
        return new Target(entity, List.copyOf(actions));
    }

    private static int selectedIndex(Target target) {
        int entityId = target.entity().getId();
        if (selectedEntityId != entityId) {
            selectedEntityId = entityId;
            selectedActionIndex = 0;
        }
        selectedActionIndex = Mth.clamp(selectedActionIndex, 0, target.actions().size() - 1);
        return selectedActionIndex;
    }

    private static Action selectedAction(Target target) {
        return target.actions().get(selectedIndex(target));
    }

    private record Action(Component label, boolean active, boolean secondary) {}
    private record ScreenPoint(int x, int y) {}
    private record Target(Entity entity, List<Action> actions) {}
}
