package ru.liko.pjmbasemod.common.squad;

import net.minecraft.network.chat.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Отряд (сквад) внутри фракции: позывной, лидер и состав.
 *
 * <p>Позывной хранится как id ({@code alpha}, {@code bravo}, ...) — отображение идёт через
 * ключ локализации, поэтому в NBT лежит язык-независимая строка.</p>
 */
public final class Squad {

    /** Пул позывных: сколько записей — столько максимум сквадов на фракцию (см. {@code squad.maxSquadsPerTeam}). */
    public static final String[] CALLSIGNS = {
            "alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "golf", "hotel"
    };

    /** Потолок длины пользовательского имени отряда. */
    public static final int MAX_NAME_LENGTH = 24;

    private final int id;
    private final String teamId;
    private final String callsign;
    /** Имя, заданное лидером; пустое — отряд зовётся по позывному. */
    private String name = "";
    private UUID leader;
    private final Set<UUID> members = new LinkedHashSet<>();
    private boolean open;

    public Squad(int id, String teamId, String callsign, UUID leader, boolean open) {
        this.id = id;
        this.teamId = teamId;
        this.callsign = callsign;
        this.leader = leader;
        this.open = open;
        if (leader != null) members.add(leader);
    }

    public int id() { return id; }
    public String teamId() { return teamId; }
    public String callsign() { return callsign; }
    public String name() { return name; }
    public UUID leader() { return leader; }
    public boolean isOpen() { return open; }
    public int size() { return members.size(); }
    public boolean isEmpty() { return members.isEmpty(); }
    public Collection<UUID> members() { return members; }
    public boolean contains(UUID playerId) { return playerId != null && members.contains(playerId); }
    public boolean isLeader(UUID playerId) { return playerId != null && playerId.equals(leader); }

    public void setOpen(boolean open) { this.open = open; }

    /** Ставит имя отряда; {@code null}/пустое сбрасывает на позывной. Строку санитайзит {@link #sanitizeName}. */
    public void setName(String name) { this.name = sanitizeName(name); }

    /**
     * Чистит пользовательский ввод: снимает форматирование (§), схлопывает пробелы и режет
     * по {@link #MAX_NAME_LENGTH}. Пустой результат = имени нет.
     */
    public static String sanitizeName(String raw) {
        if (raw == null) return "";
        String clean = raw.replaceAll("[§\\p{Cntrl}]", "").replaceAll("\\s+", " ").trim();
        return clean.length() > MAX_NAME_LENGTH ? clean.substring(0, MAX_NAME_LENGTH) : clean;
    }

    public boolean add(UUID playerId) {
        if (playerId == null) return false;
        if (members.isEmpty()) leader = playerId;
        return members.add(playerId);
    }

    /**
     * Убирает игрока из состава. Если ушёл лидер — лидерство переходит следующему
     * по порядку вступления; пустой сквад вызывающий обязан удалить.
     */
    public boolean remove(UUID playerId) {
        if (playerId == null || !members.remove(playerId)) return false;
        if (playerId.equals(leader)) {
            leader = members.stream().findFirst().orElse(null);
        }
        return true;
    }

    /** Передаёт лидерство члену сквада. Возвращает false, если цель вне состава. */
    public boolean setLeader(UUID playerId) {
        if (playerId == null || !members.contains(playerId)) return false;
        leader = playerId;
        return true;
    }

    /** Отображаемое имя отряда: заданное лидером либо позывной. */
    public Component displayName() {
        return displayName(callsign, name);
    }

    public static Component displayName(String callsign, String name) {
        return name == null || name.isEmpty() ? callsignName(callsign) : Component.literal(name);
    }

    public static Component callsignName(String callsign) {
        String fallback = callsign.isEmpty()
                ? callsign
                : Character.toUpperCase(callsign.charAt(0)) + callsign.substring(1);
        return Component.translatableWithFallback("squad.pjmbasemod.callsign." + callsign, fallback);
    }
}
