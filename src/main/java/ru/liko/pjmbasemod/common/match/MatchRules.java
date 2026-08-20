package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;
import java.util.Collection;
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
     * Сколько фракций должно быть заселено, чтобы раунд имел смысл. Не настройка: бой в одни
     * ворота — это не раунд, а {@code checkLastSurvivor} закончил бы его в первый же тик.
     */
    public static final int MIN_FACTIONS = 2;

    /**
     * Что мешает начать отсчёт лобби.
     *
     * @param reason {@code players} — не набралось {@code match.minPlayers};
     *               {@code factions} — все готовые в одной фракции;
     *               {@code base} — у заселённой фракции {@code teamId} не размечена зона базы
     * @param teamId фракция, к которой относится причина {@code base}, иначе пусто
     */
    public record LobbyGate(boolean open, String reason, String teamId) {

        /** Ключ дедупликации объявлений: пока он не изменился, повторять статус незачем. */
        public String key() {
            return reason + ":" + teamId;
        }
    }

    /**
     * Готов ли раунд к старту. Проверки идут от самой частой причины к самой редкой, чтобы
     * игрок в лобби видел ту, которую сам может устранить.
     *
     * <p>Зона базы обязательна каждой играющей фракции: без неё игроков не собрать на STAGING
     * (гейт подготовки нечем удержать) и негде выдать стартовую позицию. Держать отсчёт — честнее,
     * чем начать раунд, в котором одна сторона весь STAGING свободно занимает позиции: карту
     * админ поправит, а трактовать поломанную разметку за него — не наше дело.</p>
     *
     * @param populatedTeams фракции, в которых есть готовые игроки
     * @param teamsWithBase  фракции, у которых есть завершённая зона базы
     */
    public static LobbyGate lobbyGate(int ready, int required,
                                      Collection<String> populatedTeams,
                                      Collection<String> teamsWithBase) {
        return lobbyGate(ready, required, populatedTeams, teamsWithBase, true);
    }

    /**
     * @param withinSchedule внутри ли текущее время окна {@code match.scheduleWindows};
     *                       окон нет — всегда {@code true}
     */
    public static LobbyGate lobbyGate(int ready, int required,
                                      Collection<String> populatedTeams,
                                      Collection<String> teamsWithBase,
                                      boolean withinSchedule) {
        // Расписание проверяется первым: пока окно закрыто, остальные причины игрок всё равно
        // устранить не сможет, а «ждём 19:00» — единственный честный ответ на вопрос «когда бой».
        if (!withinSchedule) return new LobbyGate(false, "schedule", "");
        if (ready < required) return new LobbyGate(false, "players", "");
        if (populatedTeams.size() < MIN_FACTIONS) return new LobbyGate(false, "factions", "");
        for (String team : populatedTeams) {
            if (!teamsWithBase.contains(team)) return new LobbyGate(false, "base", team);
        }
        return new LobbyGate(true, "", "");
    }

    /**
     * Внутри ли минута суток {@code minuteOfDay} хотя бы одного окна вида {@code "19:00-23:30"}.
     * Пустой (и целиком мусорный) список окон означает «ограничения нет».
     *
     * <p>Окно через полночь ({@code "22:00-02:00"}) считается как объединение двух отрезков —
     * иначе его пришлось бы писать двумя строками, и половина серверов сделала бы это неверно.
     * Границы включительные: окно {@code "19:00-19:00"} — ровно одна минута, а не пустота.</p>
     */
    public static boolean withinSchedule(Collection<String> windows, int minuteOfDay) {
        if (windows == null || windows.isEmpty()) return true;
        boolean anyValid = false;
        for (String window : windows) {
            int dash = window == null ? -1 : window.indexOf('-');
            if (dash <= 0) continue;
            int from = parseMinute(window.substring(0, dash));
            int to = parseMinute(window.substring(dash + 1));
            if (from < 0 || to < 0) continue;
            anyValid = true;
            boolean inside = from <= to
                    ? minuteOfDay >= from && minuteOfDay <= to
                    : minuteOfDay >= from || minuteOfDay <= to;
            if (inside) return true;
        }
        return !anyValid;
    }

    /** {@code "19:05"} → 1145; {@code -1}, если строка не разбирается. */
    private static int parseMinute(String raw) {
        String value = raw == null ? "" : raw.trim();
        int colon = value.indexOf(':');
        if (colon <= 0) return -1;
        try {
            int hours = Integer.parseInt(value.substring(0, colon).trim());
            int minutes = Integer.parseInt(value.substring(colon + 1).trim());
            if (hours < 0 || hours > 23 || minutes < 0 || minutes > 59) return -1;
            return hours * 60 + minutes;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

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
     * Дедлайн отсчёта лобби по итогу {@link #lobbyGate}. Ноль означает «отсчёт не идёт» — то же
     * состояние, что и у {@code MatchSavedData.setPhase(LOBBY, 0)}.
     *
     * <p>Гейт закрыт → ноль, и это же отменяет уже начатый отсчёт: иначе раунд стартовал бы на
     * опустевшем сервере. Гейт открыт → уже идущий отсчёт не перезапускается (иначе каждый
     * вошедший отодвигал бы бой), а не начатый заводится от {@code nowMs}.</p>
     *
     * @param currentDeadlineMs текущий дедлайн фазы, {@code 0} если отсчёт ещё не шёл
     * @return новый дедлайн; {@code 0} — ждём выполнения условий
     */
    public static long lobbyDeadline(boolean gateOpen, long currentDeadlineMs,
                                     long nowMs, long lobbyMs) {
        if (!gateOpen) return 0L;
        return currentDeadlineMs != 0L ? currentDeadlineMs : nowMs + Math.max(0L, lobbyMs);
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
     * Победитель по истечении времени боя: сначала по числу удерживаемых точек, при
     * неопределённости — по накопленному владению, и только потом по остатку тикетов.
     * Ничья и там — победителя нет.
     *
     * <p>Средняя ступень принципиальна: срез точек на последней секунде — не то же, что ход
     * боя. Сторона, продержавшая точку весь час и потерявшая её перед сиреной, уходит в
     * тайбрейк вровень с той, что отбила её только что, и без накопленного владения раунд
     * решался бы остатком тикетов — величиной, к территории отношения не имеющей. Заодно это
     * единственное, что вообще различает стороны в патовом раунде, где точку нейтрализовали,
     * но никто не взял: в срезе она не даёт очка никому.</p>
     *
     * @param heldSecondsByTeam накопленные точко-секунды владения за раунд
     */
    @Nullable
    public static String timeoutWinner(Map<String, Integer> pointsByTeam,
                                       Map<String, Integer> heldSecondsByTeam,
                                       Map<String, Integer> ticketsByTeam) {
        String byPoints = strictLeader(pointsByTeam);
        if (byPoints != null) return byPoints;
        // pointsByTeam строится только для невыбывших фракций. Исторические точко-секунды
        // при выбывании намеренно не стираются (они нужны итоговой статистике), поэтому оба
        // тайбрейка обязаны использовать тот же живой состав. Иначе уже выбывшая сторона с
        // большим временем владения могла внезапно стать победителем на таймауте.
        Map<String, Integer> aliveHeld = restrictToTeams(heldSecondsByTeam, pointsByTeam.keySet());
        String byHeld = strictLeader(aliveHeld);
        return byHeld != null
                ? byHeld
                : strictLeader(restrictToTeams(ticketsByTeam, pointsByTeam.keySet()));
    }

    private static Map<String, Integer> restrictToTeams(Map<String, Integer> values,
                                                        Collection<String> teamIds) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String teamId : teamIds) {
            Integer value = values.get(teamId);
            if (value != null) result.put(teamId, value);
        }
        return result;
    }

    /**
     * Победитель Invasion-раунда. Общее правило «по числу точек, потом по тикетам» здесь не
     * действует: оборона выигрывает уже тем, что дотянула до конца, а атакующий — только взяв
     * всё поле. Выбывание по нулю тикетов сюда не попадает: его ловит общая проверка
     * последнего выжившего, и она одинакова для обоих режимов.
     *
     * @param activePoints сколько точек вообще участвует в сценарии (плацдармы не в счёт)
     * @return победитель либо {@code null}, если раунд ещё не решён
     */
    @Nullable
    public static String invasionWinner(int attackerPoints, int activePoints, boolean timedOut,
                                        String attacker, String defender) {
        if (activePoints > 0 && attackerPoints >= activePoints) return attacker;
        return timedOut ? defender : null;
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
     * Победитель голосования за сценарий следующего раунда.
     *
     * <p>Ничья и полное отсутствие голосов дают первого кандидата — а первым идёт следующий по
     * ротации. То есть пустой сервер (и сервер, где никто не проголосовал) ведёт себя ровно
     * как раньше, до появления голосования: ротация просто едет дальше.</p>
     *
     * <p>Голоса за то, чего нет в списке кандидатов, игнорируются: список мог смениться между
     * отправкой экрана и кликом (перезагрузка сценариев командой админа).</p>
     *
     * @param candidates кандидаты в порядке ротации; пустой список — {@code null}
     * @param votes      голоса игроков (значение — id сценария), по одному на игрока
     */
    @Nullable
    public static String voteWinner(java.util.List<String> candidates, Collection<String> votes) {
        if (candidates == null || candidates.isEmpty()) return null;
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String candidate : candidates) counts.put(candidate, 0);
        if (votes != null) {
            for (String vote : votes) counts.computeIfPresent(vote, (id, count) -> count + 1);
        }

        String best = candidates.get(0);
        int bestCount = counts.get(best);
        for (String candidate : candidates) {
            // Строго больше: при равенстве побеждает тот, кто раньше в ротации.
            if (counts.get(candidate) > bestCount) {
                best = candidate;
                bestCount = counts.get(candidate);
            }
        }
        return best;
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
