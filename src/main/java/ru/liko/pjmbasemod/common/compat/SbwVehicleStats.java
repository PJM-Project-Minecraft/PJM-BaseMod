package ru.liko.pjmbasemod.common.compat;

import com.atsuishio.superbwarfare.data.vehicle.DefaultVehicleData;
import com.atsuishio.superbwarfare.data.vehicle.subdata.SeatInfo;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.Entity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * ТТХ техники SuperbWarfare для карточки в экране гаража.
 *
 * <p><b>Инвариант тот же, что у {@link SbwVehicleSeats}:</b> тела методов жёстко ссылаются на
 * типы SuperbWarfare, поэтому класс линкуется только при первом вызове. Звать <b>только</b>
 * после {@link SbwVehicleClassifier#isVehicleEntity(Entity)} — это гарантирует, что SBW
 * загружен. Наружу торчат исключительно ванильные типы, поэтому вызывать можно и с клиента.</p>
 *
 * <p><b>Брони в списке нет намеренно.</b> В SBW она задаётся полем {@code DamageModifiers} —
 * это список правил вида «источник урона → операция», да ещё и помеченный {@code @ServerOnly},
 * то есть на клиенте его попросту нет. Сводить такой список к одному числу было бы враньём,
 * поэтому карточка показывает то, что клиенту реально доступно.</p>
 */
public final class SbwVehicleStats {

    private SbwVehicleStats() {}

    /**
     * ТТХ одной машины. Значение {@code < 0} у числового поля и пустая строка у текстового
     * означают «неизвестно» — такая строка в карточке просто не рисуется.
     *
     * @param health       текущее ПР конкретного экземпляра
     * @param maxHealth    максимум ПР
     * @param seats        всего мест
     * @param gunnerSeats  из них с вооружением
     * @param weapons      названия систем вооружения (id из данных техники)
     * @param vehicleClass класс техники (TANK / HELICOPTER / …), "" — не задан
     * @param engine       тип двигателя, "" — не задан
     * @param maxSpeedKmh  максимальная скорость хода в км/ч; {@code < 0} — неизвестна
     * @param maxEnergy    ёмкость батареи у электротехники; 0 — техника не электрическая
     */
    public record Stats(float health, float maxHealth, int seats, int gunnerSeats,
                        List<String> weapons, String vehicleClass, String engine,
                        float maxSpeedKmh, int maxEnergy) {}

    /**
     * Снимает ТТХ с сущности. {@code null} — это не техника SBW либо её данные не прочитались
     * (чужой мод волен упасть на превью-сущности вне мира; экран тогда рисует карточку без ТТХ).
     */
    @Nullable
    public static Stats of(@Nullable Entity entity) {
        if (!(entity instanceof VehicleEntity vehicle)) return null;
        try {
            DefaultVehicleData data = vehicle.computed();

            int seats = vehicle.getMaxPassengers();
            int gunnerSeats = 0;
            for (int i = 0; i < seats; i++) {
                SeatInfo seat = vehicle.getSeat(i);
                if (seat != null && !seat.weapons().isEmpty()) gunnerSeats++;
            }

            List<String> weapons = new ArrayList<>(data.weapons().keySet());

            return new Stats(vehicle.getHealth(), vehicle.getMaxHealth(), seats, gunnerSeats,
                    List.copyOf(weapons), enumName(data.getType()), enumName(data.getEngineType()),
                    maxSpeedKmh(data.getEngineInfo()), Math.max(0, data.getMaxEnergy()));
        } catch (Throwable t) {
            return null;
        }
    }

    /** {@code EMPTY} в SBW значит «не задано» — такую строку показывать нечего. */
    private static String enumName(@Nullable Enum<?> value) {
        if (value == null || "EMPTY".equals(value.name())) return "";
        return value.name();
    }

    /**
     * Блоков за тик → км/ч. Тем же множителем скорость показывает сам SuperbWarfare в HUD
     * техники ({@code absoluteSpeed * 72}): 20 тиков в секунду × 3.6 = 72.
     */
    private static final float TICKS_TO_KMH = 72f;

    /**
     * Максимальная скорость хода в км/ч из сырого JSON двигателя.
     *
     * <p>Читаем именно JSON, а не типизированный {@code EngineInfo}: у каждого вида двигателя
     * (колесо, гусеница, дирижабль, вертолёт) своя реализация со своими полями, и разбор
     * иерархии сломался бы на первом же новом типе в SBW. Ключ {@code MaxForwardSpeedRate}
     * общий для наземной и летающей техники и попадает прямо в {@code targetSpeed} движка
     * (блоков за тик); {@code MaxUpSpeedRate} — запасной вариант для техники, умеющей только
     * вертикальный ход.</p>
     */
    private static float maxSpeedKmh(@Nullable JsonObject engineInfo) {
        if (engineInfo == null) return -1f;
        for (String key : new String[]{"MaxForwardSpeedRate", "MaxUpSpeedRate"}) {
            if (!engineInfo.has(key)) continue;
            try {
                return Math.abs(engineInfo.get(key).getAsFloat()) * TICKS_TO_KMH;
            } catch (RuntimeException ignored) {
                // Поле есть, но это не число — считаем скорость неизвестной.
            }
        }
        return -1f;
    }
}
