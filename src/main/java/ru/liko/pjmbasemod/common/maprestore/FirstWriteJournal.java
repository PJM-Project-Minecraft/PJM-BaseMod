package ru.liko.pjmbasemod.common.maprestore;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Журнал, сохраняющий значение ключа только при первом изменении.
 * Порядок вставки важен: восстановление идёт предсказуемыми порциями, не создавая
 * на каждом тике временный список всех разрушенных блоков.
 */
final class FirstWriteJournal<K, V> {

    private final LinkedHashMap<K, V> entries = new LinkedHashMap<>();

    boolean record(K key, V value) {
        if (entries.containsKey(key)) return false;
        entries.put(key, value);
        return true;
    }

    int size() {
        return entries.size();
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    void clear() {
        entries.clear();
    }

    Iterable<Map.Entry<K, V>> entries() {
        return entries.entrySet();
    }

    Map.Entry<K, V> first() {
        Iterator<Map.Entry<K, V>> iterator = entries.entrySet().iterator();
        if (!iterator.hasNext()) return null;
        Map.Entry<K, V> entry = iterator.next();
        return Map.entry(entry.getKey(), entry.getValue());
    }

    Map.Entry<K, V> removeFirst() {
        Iterator<Map.Entry<K, V>> iterator = entries.entrySet().iterator();
        if (!iterator.hasNext()) return null;
        Map.Entry<K, V> entry = iterator.next();
        Map.Entry<K, V> result = Map.entry(entry.getKey(), entry.getValue());
        iterator.remove();
        return result;
    }
}
