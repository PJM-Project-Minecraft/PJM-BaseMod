package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Чистые правила матча — без единого импорта Minecraft, чтобы покрываться юнит-тестами.
 * Вся арифметика раунда живёт здесь; {@code MatchManager} только подставляет данные мира.
 *
 * <p>Всё считается для произвольного числа сторон: сервер сконфигурирован на три
 * фракции, и дуэль — частный случай, а не наоборот.</p>
 */
public final class MatchRules {

    private MatchRules() {}

    /**
     * Пассивный дренаж тикетов: сторона теряет {@code perPointBehind} за каждую точку
     * отставания от лидера. Лидер (и все, кто с ним вровень) не течёт.
     *
     * <p>При трёх фракциях это то, что вообще завершает раунд: в патовом треугольнике
     * никто никого не додавливает, и без дренажа бой шёл бы вечно. Третье место течёт
     * пропорционально глубже второго.</p>
     *
     * @return списание по фракциям; фракции без отставания в карту не попадают
     */
    public static Map<String, Integer> drain(Map<String, Integer> pointsByTeam, int perPointBehind) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (perPointBehind <= 0 || pointsByTeam.isEmpty()) return result;
        int leader = Collections.max(pointsByTeam.values());
        for (Map.Entry<String, Integer> entry : pointsByTeam.entrySet()) {
            int behind = leader - entry.getValue();
            if (behind > 0) result.put(entry.getKey(), behind * perPointBehind);
        }
        return result;
    }

    /**
     * Обладатель максимума, <b>строго большего</b> второго места. Ничья наверху — {@code null}.
     * Строгость принципиальна: при трёх сторонах равенство двух лидеров не должно
     * произвольно отдавать победу тому, кто первым попался в итерации.
     */
    @Nullable
    public static String strictLeader(Map<String, Integer> byTeam) {
        String best = null;
        int bestValue = Integer.MIN_VALUE;
        int secondValue = Integer.MIN_VALUE;
        for (Map.Entry<String, Integer> entry : byTeam.entrySet()) {
            int value = entry.getValue();
            if (value > bestValue) {
                secondValue = bestValue;
                bestValue = value;
                best = entry.getKey();
            } else if (value > secondValue) {
                secondValue = value;
            }
        }
        return bestValue > secondValue ? best : null;
    }

    /**
     * Победитель по истечении времени боя: сначала по числу удерживаемых точек,
     * при неопределённости — по остатку тикетов. Ничья и там — победителя нет.
     */
    @Nullable
    public static String timeoutWinner(Map<String, Integer> pointsByTeam,
                                       Map<String, Integer> ticketsByTeam) {
        String byPoints = strictLeader(pointsByTeam);
        return byPoints != null ? byPoints : strictLeader(ticketsByTeam);
    }

    /**
     * Метка точки захвата для HUD: позиция в отсортированном по {@code order} списке →
     * буква. Названия точек в моде русские, поэтому первая буква {@code displayName}
     * меткой служить не может.
     *
     * @return {@code "A"}…{@code "Z"}; пустая строка вне диапазона — коробка рисуется без надписи
     */
    public static String pointLetter(int index) {
        if (index < 0 || index > 25) return "";
        return String.valueOf((char) ('A' + index));
    }

    /**
     * Личный счёт раунда → XP. Отрицательный итог (тимкиллы, штраф {@code raid_loss})
     * клампится к нулю: раунд может не дать ничего, но не может съесть накопленное
     * звание — ранги персистентны и раунд их не трогает.
     */
    public static int scoreToXp(int score, double multiplier) {
        if (score <= 0 || multiplier <= 0.0) return 0;
        return (int) Math.round(score * multiplier);
    }

    /**
     * Индекс ступени звания для набранного XP — последняя ступень, чей порог не выше
     * {@code xp}. Пороги обязаны идти по возрастанию, именно так их отдаёт
     * {@code ranks.json} после нормализации.
     *
     * <p>Нужен анимации на экране итогов: полоса едет от старого XP к новому и обязана
     * менять иконку и название прямо в кадре, когда пересекает порог.</p>
     *
     * @return индекс ступени или {@code -1}, если лестница пуста либо {@code xp} ниже первого порога
     */
    public static int rankStepIndex(int[] stepMinXp, int xp) {
        if (stepMinXp == null || stepMinXp.length == 0) return -1;
        int found = -1;
        for (int i = 0; i < stepMinXp.length; i++) {
            if (stepMinXp[i] > xp) break;
            found = i;
        }
        return found;
    }
}
