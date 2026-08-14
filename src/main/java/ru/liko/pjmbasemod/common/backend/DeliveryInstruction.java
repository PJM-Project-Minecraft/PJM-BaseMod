package ru.liko.pjmbasemod.common.backend;

import com.google.gson.JsonObject;
import ru.liko.pjmbasemod.common.role.CombatRole;
import ru.liko.pjmbasemod.common.role.RoleUnlockPolicy;

import java.util.regex.Pattern;

/** Проверенная команда выдачи с внешней HTTP-границы. */
public record DeliveryInstruction(long id, String nick, Type type, String roleId,
                                  String itemId, int count, String permissionNode) {

    public enum Type { ROLE, ITEM }

    private static final Pattern NICK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private static final Pattern ITEM_ID = Pattern.compile("^[a-z0-9_.-]+:[a-z0-9_./-]+$");

    public static DeliveryInstruction parse(JsonObject root) {
        if (root == null) throw new IllegalArgumentException("нет выдачи");
        long id = requiredLong(root, "id");
        if (id <= 0) throw new IllegalArgumentException("некорректный id");
        String nick = requiredString(root, "nick");
        if (!NICK.matcher(nick).matches()) throw new IllegalArgumentException("некорректный ник");
        if (!root.has("delivery") || !root.get("delivery").isJsonObject()) {
            throw new IllegalArgumentException("нет действия выдачи");
        }
        JsonObject delivery = root.getAsJsonObject("delivery");
        String type = requiredString(delivery, "type");
        if ("role".equals(type)) {
            CombatRole role = CombatRole.byIdOrAlias(requiredString(delivery, "roleId"));
            if (role == null) {
                throw new IllegalArgumentException("неизвестная роль");
            }
            String path = RoleUnlockPolicy.permissionPath(role);
            if (path.isBlank()) {
                throw new IllegalArgumentException("роль не является платным unlock");
            }
            return new DeliveryInstruction(id, nick, Type.ROLE, role.id(), "", 0,
                    "pjmbasemod." + path);
        }
        if ("item".equals(type)) {
            String itemId = requiredString(delivery, "itemId").toLowerCase(java.util.Locale.ROOT);
            int count = Math.toIntExact(requiredLong(delivery, "count"));
            if (!ITEM_ID.matcher(itemId).matches() || count < 1 || count > 10_000) {
                throw new IllegalArgumentException("некорректный предмет");
            }
            return new DeliveryInstruction(id, nick, Type.ITEM, "", itemId, count, "");
        }
        throw new IllegalArgumentException("неизвестный тип выдачи");
    }

    public String luckPermsCommand() {
        if (type != Type.ROLE || permissionNode.isBlank()) {
            throw new IllegalStateException("это не выдача роли");
        }
        return "lp user " + nick + " permission set " + permissionNode + " true";
    }

    private static String requiredString(JsonObject object, String key) {
        try {
            String value = object.get(key).getAsString().trim();
            if (!value.isEmpty()) return value;
        } catch (Exception ignored) {
        }
        throw new IllegalArgumentException("нет поля " + key);
    }

    private static long requiredLong(JsonObject object, String key) {
        try {
            return object.get(key).getAsLong();
        } catch (Exception e) {
            throw new IllegalArgumentException("нет поля " + key, e);
        }
    }
}
