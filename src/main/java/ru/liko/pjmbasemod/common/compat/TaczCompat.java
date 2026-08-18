package ru.liko.pjmbasemod.common.compat;

import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;

/** Безопасный опциональный мост к TACZ: сборка и опознание стволов, индекс ганпака. */
public final class TaczCompat {

    private TaczCompat() {}

    public static boolean isLoaded() {
        return ModList.get().isLoaded("tacz");
    }

    /** Registers the optional TaCZ server fire guard without loading TaCZ classes when absent. */
    public static void registerTraversalFireGuard() {
        if (isLoaded()) TaczIntegration.registerTraversalFireGuard();
    }

    /**
     * Повторяет штатную синхронизацию часов стрельбы TACZ после окончательного респавна.
     * Нужна после PJM-телепорта из {@code PlayerRespawnEvent}: ранний пакет TACZ может
     * относиться к промежуточному экземпляру игрока, и сервер затем отклоняет все выстрелы.
     */
    public static void resyncShootClockAfterRespawn(ServerPlayer player) {
        if (player != null && isLoaded()) TaczIntegration.resyncShootClock(player);
    }

    public static boolean canResolve(ResourceLocation configuredId) {
        return isLoaded() && TaczIntegration.canResolve(configuredId);
    }

    public static ItemStack createStack(ResourceLocation configuredId, int count) {
        return isLoaded() ? TaczIntegration.createStack(configuredId, count) : ItemStack.EMPTY;
    }

    public static boolean matches(ItemStack stack, ResourceLocation configuredId) {
        return isLoaded() && TaczIntegration.matches(stack, configuredId);
    }

    /** true, если TACZ загружен и предмет — TACZ-ствол (IGun). */
    public static boolean isGun(ItemStack stack) {
        return isLoaded() && TaczIntegration.isGun(stack);
    }

    /** true, если TACZ загружен и стек является патроном ганпака. */
    public static boolean isAmmo(ItemStack stack) {
        return isLoaded() && TaczIntegration.isAmmo(stack);
    }

    /**
     * Тип TACZ-ствола в нижнем регистре ({@code pistol}, {@code smg}, {@code rifle}, {@code sniper},
     * {@code shotgun}, {@code rpg}, {@code mg} — или произвольный тип из стороннего ганпака).
     * {@code null}, если TACZ не загружен, стек — не ствол, либо индекс ганпака недоступен.
     */
    @Nullable
    public static String gunType(ItemStack stack) {
        return isLoaded() ? TaczIntegration.gunType(stack) : null;
    }

    /**
     * Считывает реальный TACZ-id «простого» предмета (патрон/обвес) — у которого один базовый Item,
     * а конкретика в NBT. Возвращает {@code null}, если TACZ не загружен или стек — не патрон/обвес.
     * Стволы не обрабатывает (для них {@link #captureGun}). Сборка по id — через {@link #createStack}.
     */
    @Nullable
    public static String captureSimpleTaczId(ItemStack stack) {
        return isLoaded() ? TaczIntegration.captureSimpleTaczId(stack) : null;
    }

    /**
     * Считанные из стека данные TACZ-ствола в декларативной форме (для записи в конфиг склада).
     * Plain-record без ссылок на классы TACZ — безопасен для сборок без мода.
     */
    public record CapturedGun(String gunId, int ammo, String fireMode, boolean ammoInBarrel,
                              Map<String, String> attachments) {}

    /**
     * Считывает данные TACZ-ствола из стека (gunId, патроны, режим огня, патрон в стволе, обвесы).
     * Возвращает {@code null}, если TACZ не загружен или стек — не ствол.
     */
    public static CapturedGun captureGun(ItemStack stack) {
        return isLoaded() ? TaczIntegration.captureGun(stack) : null;
    }

    /** Собирает декларативно описанный TACZ-ствол (id, патроны, режим огня, обвесы по слотам). */
    public static ItemStack createGun(HolderLookup.Provider lookup, String gunId, int ammo, String fireMode,
                                      Boolean ammoInBarrel, Map<String, String> attachments, int count) {
        return isLoaded()
                ? TaczIntegration.createGun(lookup, gunId, ammo, fireMode, ammoInBarrel, attachments, count)
                : ItemStack.EMPTY;
    }

    /** Все id стволов ганпака, отсортированные. Пусто, если TACZ не установлен. */
    public static List<String> allGunIds() {
        return isLoaded() ? TaczIntegration.allGunIds() : List.of();
    }

    /** Все id обвесов ганпака, отсортированные. Пусто, если TACZ не установлен. */
    public static List<String> allAttachmentIds() {
        return isLoaded() ? TaczIntegration.allAttachmentIds() : List.of();
    }

    /** Слоты обвесов, которые принимает ствол (scope/muzzle/stock/grip/laser/extended_mag). */
    public static List<String> attachmentSlots(String gunId) {
        return isLoaded() ? TaczIntegration.attachmentSlots(gunId) : List.of();
    }

    /**
     * Слот, в который ставится сам обвес (scope/muzzle/stock/grip/laser/extended_mag).
     * Пусто — обвес неизвестен ганпаку или TACZ не установлен. Нужен потому, что
     * {@link #attachmentFits} слота не знает — это совместимость уровня «ствол↔обвес».
     */
    public static String attachmentType(String attachmentId) {
        return isLoaded() ? TaczIntegration.attachmentType(attachmentId) : "";
    }

    /** Совместим ли обвес с этим стволом по тегам ганпака. */
    public static boolean attachmentFits(String gunId, String attachmentId) {
        return isLoaded() && TaczIntegration.attachmentFits(gunId, attachmentId);
    }

    /** Ёмкость магазина ствола; 0 — ствол неизвестен или TACZ не установлен. */
    public static int magazineSize(String gunId) {
        return isLoaded() ? TaczIntegration.magazineSize(gunId) : 0;
    }

    /** Ёмкость уже собранного ствола с учётом его увеличенного магазина. */
    public static int magazineSize(ItemStack gun) {
        return isLoaded() ? TaczIntegration.magazineSize(gun) : 0;
    }

    /** Заполняет магазин собранного ствола до указанного количества. */
    public static void fillMagazine(ItemStack gun, int count) {
        if (isLoaded()) TaczIntegration.fillMagazine(gun, count);
    }

    /**
     * Ёмкость магазина ствола с учётом обвеса «расширенный магазин».
     * Если в attachments есть {@code extended_mag}, читает уровень из данных обвеса
     * и возвращает соответствующий размер из {@code extended_mag_ammo_amount}.
     * Без обвеса — возвращает базовый размер.
     */
    public static int magazineSizeWithAttachments(String gunId, java.util.Map<String, String> attachments) {
        return isLoaded() ? TaczIntegration.magazineSizeWithAttachments(gunId, attachments) : 0;
    }

    /** TACZ-id патрона ствола; пусто — ствол неизвестен или TACZ не установлен. */
    public static String ammoId(String gunId) {
        return isLoaded() ? TaczIntegration.ammoId(gunId) : "";
    }

    /** Режимы огня ствола (AUTO/SEMI/BURST). */
    public static List<String> fireModes(String gunId) {
        return isLoaded() ? TaczIntegration.fireModes(gunId) : List.of();
    }

    /** Тип ствола из ганпака (rifle/pistol/...); пусто — неизвестен. */
    public static String gunTypeById(String gunId) {
        return isLoaded() ? TaczIntegration.gunTypeById(gunId) : "";
    }

    // -------------------------------------------------------------------------
    // Боевые характеристики ствола. Без TACZ и на неизвестном стволе — нули:
    // ни один путь не бросает, вызывающему достаточно проверить «> 0».
    // -------------------------------------------------------------------------

    /** Урон одной пули. */
    public static float bulletDamage(String gunId) {
        return isLoaded() ? TaczIntegration.bulletDamage(gunId) : 0f;
    }

    /** Пуль за выстрел: 1 у обычного ствола, больше — у дробовика. */
    public static int pelletCount(String gunId) {
        return isLoaded() ? TaczIntegration.pelletCount(gunId) : 0;
    }

    /** Выстрелов в минуту. */
    public static int roundsPerMinute(String gunId) {
        return isLoaded() ? TaczIntegration.roundsPerMinute(gunId) : 0;
    }

    /**
     * Эффективная дальность в метрах — приблизительная оценка по кривой падения урона,
     * точного поля у TACZ нет. Формула и её оговорки — в {@code TaczIntegration.effectiveRange}.
     */
    public static float effectiveRange(String gunId) {
        return isLoaded() ? TaczIntegration.effectiveRange(gunId) : 0f;
    }

    /** Амплитуда отдачи по тангажу (пик по кадрам {@code recoil.pitch}). */
    public static float recoil(String gunId) {
        return isLoaded() ? TaczIntegration.recoil(gunId) : 0f;
    }

    /** Итоговая отдача собранного стека с учётом установленных обвесов. */
    public static float recoil(ItemStack stack) {
        return isLoaded() ? TaczIntegration.recoil(stack) : 0f;
    }

    /** Разброс при стрельбе от бедра стоя ({@code inaccuracy.stand}). */
    public static float spread(String gunId) {
        return isLoaded() ? TaczIntegration.spread(gunId) : 0f;
    }

    /** Известен ли ганпаку такой ствол. */
    public static boolean gunExists(String gunId) {
        return isLoaded() && !TaczIntegration.ammoId(gunId).isEmpty();
    }
}
