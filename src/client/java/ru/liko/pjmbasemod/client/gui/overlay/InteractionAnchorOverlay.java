package ru.liko.pjmbasemod.client.gui.overlay;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
import ru.liko.pjmbasemod.common.entity.RallyHitboxes;
import ru.liko.pjmbasemod.common.compat.SbwVehicleClassifier;
import ru.liko.pjmbasemod.common.init.PjmItems;
import ru.liko.pjmbasemod.common.teams.Teams;
import ru.liko.pjmapi.api.hitbox.HitboxRole;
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
    private static final ResourceLocation INTERACTION_KEYCAP = ResourceLocation.fromNamespaceAndPath(
            Pjmbasemod.MODID, "textures/gui/interaction_keycap.png");
    private static final int MARKER_HEIGHT = 16;
    private static final int TEXT_PADDING_LEFT = 4;
    private static final int TEXT_PADDING_RIGHT = 5;
    private static final int TEXT_ACTIVE = 0xFFF3F1EA;
    private static final int TEXT_DISABLED = 0xFF92938D;
    private static final int OPTION_TEXT = 0xC0B7B8B2;
    private static final int KEY_DISABLED = 0xFF77766E;
    private static final int KEY_BORDER = 0xFF6E4718;
    private static final int KEY_TEXT = 0xFF241E16;
    private static final int KEY_SHADOW = 0x72000000;
    private static final float KEY_GLYPH_X_OFFSET = 0.0F;
    private static final float KEY_GLYPH_Y_OFFSET = 1.5F;
    private static final int SCROLL_ARROW = 0xE0D7A24C;
    private static final int ACTION_ROW_STEP = 15;
    private static final long SCROLL_ANIMATION_MS = 160L;

    /** Матрицы и камера именно из мирового рендера текущего кадра. */
    private static Matrix4f viewProjection;
    private static Vec3 cameraPosition;
    private static float partialTick;
    private static int selectedEntityId = -1;
    private static int selectedActionIndex;
    private static double animationFromIndex;
    private static long animationStartedAt;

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
        int next = Mth.clamp(current + direction, 0, target.actions().size() - 1);
        if (next != current) {
            long now = Util.getMillis();
            animationFromIndex = animatedActionIndex(now);
            selectedActionIndex = next;
            animationStartedAt = now;
        }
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

        ScreenPoint anchor = project(target.anchor(), graphics.guiWidth(), graphics.guiHeight());
        if (anchor == null) return;

        int selectedIndex = selectedIndex(target);
        Action action = target.actions().get(selectedIndex);
        String key = INTERACTION_KEY.getDisplayName().getString().toUpperCase(Locale.ROOT);
        String label = action.label().getString().toUpperCase(Locale.ROOT);
        int keyWidth = MARKER_HEIGHT;
        int widestPanel = TEXT_PADDING_LEFT + minecraft.font.width(label) + TEXT_PADDING_RIGHT;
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

        drawKeyBadge(graphics, left, top, key, keyWidth, action.active());
        drawAnimatedActions(graphics, target, selectedIndex, animatedActionIndex(Util.getMillis()),
                panelX, top + (MARKER_HEIGHT - minecraft.font.lineHeight) / 2);

        int arrowX = left + keyWidth / 2;
        if (selectedIndex > 0) drawScrollArrow(graphics, arrowX, top - 5, true);
        if (selectedIndex + 1 < target.actions().size()) {
            drawScrollArrow(graphics, arrowX, top + MARKER_HEIGHT + 2, false);
        }
    }

    /** Переводит точный мировой якорь действия в GUI-координаты текущего кадра. */
    private static ScreenPoint project(Vec3 anchor, int guiWidth, int guiHeight) {
        Matrix4f projection = viewProjection;
        Vec3 camera = cameraPosition;
        if (projection == null || camera == null) return null;

        Vector4f clip = new Vector4f(
                (float) (anchor.x - camera.x),
                (float) (anchor.y - camera.y),
                (float) (anchor.z - camera.z),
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
        if (active) {
            // Нативная 16x16-текстура: блик сверху/слева, тёмные фаски справа/снизу
            // и тень уже сведены в один пиксельный ассет без растяжения.
            graphics.blit(INTERACTION_KEYCAP, x, y, 0, 0,
                    MARKER_HEIGHT, MARKER_HEIGHT, MARKER_HEIGHT, MARKER_HEIGHT);
        } else {
            graphics.fill(x + 1, y + 2, x + width + 1, y + MARKER_HEIGHT, KEY_SHADOW);
            fillRoundedBadge(graphics, x, y, width, MARKER_HEIGHT, KEY_BORDER);
            fillRoundedBadge(graphics, x + 1, y + 1, width - 2, MARKER_HEIGHT - 2, KEY_DISABLED);
        }
        // По X ванильная F оптически центрируется без поправки: +0.5 видимо сдвигает её вправо.
        // По Y нужен дробный translate между слишком высокой и слишком низкой целой строкой.
        graphics.pose().pushPose();
        graphics.pose().translate(KEY_GLYPH_X_OFFSET, KEY_GLYPH_Y_OFFSET, 0.0F);
        graphics.drawString(minecraft.font, key,
                x + (width - minecraft.font.width(key)) / 2,
                y + (MARKER_HEIGHT - minecraft.font.lineHeight) / 2,
                KEY_TEXT, false);
        graphics.pose().popPose();
    }

    private static void drawAnimatedActions(GuiGraphics graphics, Target target, int selectedIndex,
                                            double animatedIndex, int x, int centerY) {
        Minecraft minecraft = Minecraft.getInstance();
        for (int i = 0; i < target.actions().size(); i++) {
            double distance = i - animatedIndex;
            if (Math.abs(distance) > 1.05D) continue;
            Action action = target.actions().get(i);
            String label = action.label().getString().toUpperCase(Locale.ROOT);
            int color = i == selectedIndex
                    ? (action.active() ? TEXT_ACTIVE : TEXT_DISABLED)
                    : (action.active() ? OPTION_TEXT : TEXT_DISABLED);
            graphics.drawString(minecraft.font, label, x + TEXT_PADDING_LEFT,
                    centerY + (int) Math.round(distance * ACTION_ROW_STEP), color, true);
        }
    }

    /** Пятиточечный шеврон в колонке бинда, без зависимости от Unicode-шрифта. */
    private static void drawScrollArrow(GuiGraphics graphics, int centerX, int y, boolean up) {
        for (int offset = -2; offset <= 2; offset++) {
            int py = up ? y + Math.abs(offset) : y + 2 - Math.abs(offset);
            graphics.fill(centerX + offset, py, centerX + offset + 1, py + 1, SCROLL_ARROW);
        }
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
        Vec3 anchor = entity.position().add(0.0D, entity.getBbHeight() * 0.5D, 0.0D);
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
        } else if (entity instanceof RallyEntity rally) {
            if (rally.isStandaloneAmmoPallet()) {
                actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.refill",
                        "∞", "∞"), true, false));
                anchor = RallyHitboxes.ammoPalletBounds(rally.position(), rally.getYRot()).getCenter();
                return new Target(entity, anchor, List.copyOf(actions));
            }
            // Определяем не по расстоянию до двух центров, а по точному кубу модели,
            // пересечённому лучом. Иначе поддон у края ралли ошибочно считался ралли.
            boolean lookingAtPallet = false;
            if (rally.hasAmmoPallet()) {
                Vec3 eye = player.getEyePosition();
                Vec3 direction = hit.getLocation().subtract(eye).normalize();
                // Vanilla EntityHitResult заканчивается на входе broad-phase AABB, то есть
                // ещё до реального OBB. Продлеваем тот же луч до полной дальности взгляда.
                Vec3 rayEnd = eye.add(direction.scale(Math.max(6.0D, eye.distanceTo(hit.getLocation()) + 3.0D)));
                lookingAtPallet = RallyHitboxes.frame(rally)
                        .raycast(eye, rayEnd, HitboxRole.DAMAGE)
                        .map(exactHit -> exactHit.part().id().getPath().startsWith("ammo_pallet/"))
                        .orElse(false);
            }
            // Это две разные поверхности одной сущности: поддон обслуживает БК,
            // основная модель — только снятие ралли его владельцем. Не выводим
            // неактивную вторую строку, иначе создаётся впечатление общего действия.
            if (lookingAtPallet) {
                actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.ammo_bag.refill",
                        "∞", "∞"), true, false));
                anchor = RallyHitboxes.ammoPalletBounds(
                        rally.position().add(rally.ammoPalletOffset()), rally.getYRot()).getCenter();
            } else if (rally.isOwner(player.getUUID())) {
                actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.rally.remove"),
                        true, true));
            } else {
                return null;
            }
        } else if ((player.getMainHandItem().is(PjmItems.NOTEBOOK.get())
                || player.getMainHandItem().is(PjmItems.NOTEBOOK_AIR.get()))
                && SbwVehicleClassifier.isVehicleEntity(entity)) {
            actions = List.of(new Action(Component.translatable("interaction.pjmbasemod.garage.store_vehicle"),
                    true, false));
        } else {
            return null;
        }
        return new Target(entity, anchor, List.copyOf(actions));
    }

    private static int selectedIndex(Target target) {
        int entityId = target.entity().getId();
        if (selectedEntityId != entityId) {
            selectedEntityId = entityId;
            selectedActionIndex = 0;
            animationFromIndex = 0.0D;
            animationStartedAt = 0L;
        }
        int clamped = Mth.clamp(selectedActionIndex, 0, target.actions().size() - 1);
        if (clamped != selectedActionIndex) {
            selectedActionIndex = clamped;
            animationFromIndex = clamped;
            animationStartedAt = 0L;
        }
        return selectedActionIndex;
    }

    private static double animatedActionIndex(long now) {
        if (animationStartedAt == 0L || animationFromIndex == selectedActionIndex) {
            return selectedActionIndex;
        }
        double progress = Mth.clamp((now - animationStartedAt) / (double) SCROLL_ANIMATION_MS,
                0.0D, 1.0D);
        if (progress >= 1.0D) {
            animationFromIndex = selectedActionIndex;
            animationStartedAt = 0L;
            return selectedActionIndex;
        }
        double remaining = 1.0D - progress;
        double eased = 1.0D - remaining * remaining * remaining;
        return Mth.lerp(eased, animationFromIndex, selectedActionIndex);
    }

    private static Action selectedAction(Target target) {
        return target.actions().get(selectedIndex(target));
    }

    private record Action(Component label, boolean active, boolean secondary) {}
    private record ScreenPoint(int x, int y) {}
    private record Target(Entity entity, Vec3 anchor, List<Action> actions) {}
}
