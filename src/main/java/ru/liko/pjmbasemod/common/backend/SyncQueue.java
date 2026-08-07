package ru.liko.pjmbasemod.common.backend;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Очереди синхронизации с бэкендом: кого выгружать (dirty-set) и какие правки уже
 * применены (ACK). Класс намеренно без импортов Minecraft — вся арифметика решения
 * «какой XP должен получиться» проверяется юнит-тестами, как {@code MatchRules}.
 *
 * <p>Потокобезопасен: наполняется с серверного треда, вычитывается с сетевого.</p>
 */
public final class SyncQueue {

    private final Set<UUID> dirty = new LinkedHashSet<>();
    private final List<Long> acks = new ArrayList<>();

    /** Игрок изменился — выгрузить при следующем флаше. */
    public synchronized void markDirty(UUID playerId) {
        if (playerId != null) dirty.add(playerId);
    }

    /** Забрать накопленных и очистить набор. */
    public synchronized Set<UUID> drainDirty() {
        if (dirty.isEmpty()) return Set.of();
        Set<UUID> copy = new LinkedHashSet<>(dirty);
        dirty.clear();
        return copy;
    }

    /**
     * Вернуть в очередь после неудачной отправки. Пометки, появившиеся пока шёл
     * запрос, сохраняются — потому это объединение, а не замена.
     */
    public synchronized void restoreDirty(Set<UUID> ids) {
        if (ids != null) dirty.addAll(ids);
    }

    /** Правка применена в игре — подтвердить бэкенду следующим опросом. */
    public synchronized void markApplied(long adjustmentId) {
        acks.add(adjustmentId);
    }

    public synchronized List<Long> drainAcks() {
        if (acks.isEmpty()) return List.of();
        List<Long> copy = new ArrayList<>(acks);
        acks.clear();
        return copy;
    }

    /**
     * Какой XP должен получиться после правки. {@code setValue != null} — выставить ровно
     * столько (админ задал значение), иначе прибавить дельту. Ниже нуля XP не опускается.
     *
     * <p>{@code delta} приходит с внешней границы доверия (веб-панель, Telegram-бот) как
     * {@code int64} без верхнего предела — сложение с {@code currentXp} обычным {@code +}
     * может переполнить {@code long} и уйти в отрицательное, а следующий {@code Math.max(0, …)}
     * тогда обнулит игрока вместо клампа в максимум. {@link Math#addExact} ловит переполнение,
     * насыщаем в сторону знака дельты.</p>
     */
    public static long resolveXp(long currentXp, long delta, Long setValue) {
        long result;
        if (setValue != null) {
            result = setValue;
        } else {
            try {
                result = Math.addExact(currentXp, delta);
            } catch (ArithmeticException overflow) {
                result = delta > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
            }
        }
        return Math.max(0L, result);
    }

    /**
     * Дельта XP (int — как принимает {@code RankService}) для достижения желаемого значения.
     * Клампим в границы int сам итоговый XP, а НЕ дельту напрямую: если сначала прижать
     * {@code target - currentXp} к {@code Integer.MAX_VALUE} независимо от {@code currentXp},
     * то {@code currentXp + delta} у вызывающей стороны (int-арифметика {@code RankService})
     * переполняется и уходит в отрицательное — а там его клампит в ноль, вместо максимума
     * получаем обнулённого игрока. Клампнутый target и currentXp оба лежат в границах int,
     * поэтому их разность гарантированно в них укладывается.
     */
    public static int resolveDelta(int currentXp, long delta, Long setValue) {
        long target = Math.min(resolveXp(currentXp, delta, setValue), Integer.MAX_VALUE);
        return (int) (target - currentXp);
    }
}
