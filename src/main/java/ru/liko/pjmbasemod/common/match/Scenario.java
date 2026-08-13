package ru.liko.pjmbasemod.common.match;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Пресет раунда: кто играет, с каким пулом тикетов и стартовой техникой, и с какой
 * расстановкой владельцев точек бой начинается.
 *
 * <p>Геометрия точек здесь не описывается — она рисуется в редакторе карты и живёт в
 * {@code CapturePointSavedData}. Сценарий только ссылается на id точек: точка, не перечисленная
 * в {@link #points()}, в этом раунде выключена (не тикает, не рисуется, не считается в дренаже).</p>
 *
 * <p>Поля сериализуются Gson напрямую (имена совпадают с ключами JSON), как в
 * {@code VehicleDefinition} — отдельного DTO не заводим.</p>
 */
public final class Scenario {

    /** Сторона сценария. Роль читается только в режиме {@link MatchMode#INVASION}. */
    public static final class Side {
        /** {@code attacker} / {@code defender}; в AAS игнорируется. */
        private String role;
        /** Стартовый пул тикетов; {@code 0} — взять {@code match.startTickets}. */
        private int tickets;
        /** Техника, бесплатно выставляемая на точки спавна гаража фракции в фазе STAGING. */
        private List<String> startVehicles;

        public String role() { return role == null ? "" : role.trim().toLowerCase(Locale.ROOT); }

        public int tickets() { return tickets; }

        public List<String> startVehicles() {
            return startVehicles == null ? List.of() : List.copyOf(startVehicles);
        }

        public boolean isAttacker() { return "attacker".equals(role()); }

        public boolean isDefender() { return "defender".equals(role()); }
    }

    private String id;
    private String displayName;
    private String mode;
    /** Длительность боя; {@code 0} — взять {@code match.battleMinutes}. */
    private int battleMinutes;
    private Map<String, Side> sides;
    /** id точки → id стартового владельца; пустая строка — точка стартует нейтральной. */
    private Map<String, String> points;

    private transient MatchMode parsedMode = MatchMode.AAS;

    public Scenario() {
        // для Gson
    }

    public String id() { return id == null ? "" : id; }

    void setId(String value) { this.id = value; }

    public String displayName() {
        return displayName == null || displayName.isBlank() ? id() : displayName;
    }

    public MatchMode mode() { return parsedMode; }

    public int battleMinutes() { return battleMinutes; }

    public Map<String, Side> sides() { return sides == null ? Map.of() : Map.copyOf(sides); }

    /** Замена набора сторон — нужна реестру, чтобы выбросить ссылки на несуществующие фракции. */
    void replaceSides(Map<String, Side> replacement) {
        sides = replacement == null ? new LinkedHashMap<>() : new LinkedHashMap<>(replacement);
    }

    public Map<String, String> points() { return points == null ? Map.of() : Map.copyOf(points); }

    @Nullable
    public Side side(String teamId) {
        return sides == null ? null : sides.get(teamId);
    }

    public boolean plays(String teamId) {
        return sides != null && sides.containsKey(teamId);
    }

    /** Атакующий Invasion-сценария; {@code null} в AAS или если роль не проставлена. */
    @Nullable
    public String attacker() {
        return roleHolder(true);
    }

    /** Обороняющийся Invasion-сценария; {@code null} в AAS или если роль не проставлена. */
    @Nullable
    public String defender() {
        return roleHolder(false);
    }

    @Nullable
    private String roleHolder(boolean attacker) {
        if (sides == null) return null;
        for (Map.Entry<String, Side> entry : sides.entrySet()) {
            if (attacker ? entry.getValue().isAttacker() : entry.getValue().isDefender()) {
                return entry.getKey();
            }
        }
        return null;
    }

    void normalize() {
        id = ScenarioRegistry.sanitizeId(id);
        parsedMode = MatchMode.byName(mode);
        mode = parsedMode.name().toLowerCase(Locale.ROOT);
        if (battleMinutes < 0) battleMinutes = 0;

        // id фракций приводятся к канону (trim + lowercase, как Teams.normalize): весь код
        // сравнивает стороны с Teams.resolvePlayerTeamId, который отдаёт нижний регистр, —
        // сторона «ЧВК» из JSON иначе проходила бы валидацию, но не находила своих игроков.
        if (sides != null) {
            Map<String, Side> cleaned = new LinkedHashMap<>();
            sides.forEach((team, side) -> {
                if (team == null || team.isBlank() || side == null) return;
                if (side.tickets < 0) side.tickets = 0;
                cleaned.put(team.trim().toLowerCase(Locale.ROOT), side);
            });
            sides = cleaned;
        }
        if (points != null) {
            Map<String, String> cleaned = new LinkedHashMap<>();
            points.forEach((point, owner) -> {
                if (point == null || point.isBlank()) return;
                cleaned.put(point.trim(),
                        owner == null ? "" : owner.trim().toLowerCase(Locale.ROOT));
            });
            points = cleaned;
        }
    }

    /**
     * Структурная валидность. Наличие точек и техники здесь не проверяется: они живут в мире и
     * в каталоге, которых на момент чтения файла может ещё не быть — про них предупреждает
     * {@code MatchManager} в момент применения сценария.
     */
    boolean isValid() {
        if (id().isBlank() || sides == null || sides.size() < MatchRules.MIN_FACTIONS) return false;
        if (parsedMode.isInvasion()) {
            // Штурм — это ровно две стороны с разными ролями: третьей в нём просто нет места,
            // а без ролей неизвестно, кто держит храповик и кто выигрывает по таймауту.
            return sides.size() == 2 && attacker() != null && defender() != null;
        }
        return true;
    }
}
