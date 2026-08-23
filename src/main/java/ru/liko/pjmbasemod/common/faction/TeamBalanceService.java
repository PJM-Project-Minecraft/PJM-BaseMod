package ru.liko.pjmbasemod.common.faction;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Автобалансер выбора стороны по модели Reforger. Игрок выбирает фракцию сам, но вступить можно
 * только в одну из наименьших публичных сторон. При равном составе доступны все; уже состоящий
 * в целевой команде игрок не блокируется.
 *
 * <p>Закрытые по приглашениям, выбывшие и не участвующие в текущем сценарии фракции в расчёте
 * не участвуют: они иначе становились ложными «наименьшими» и блокировали публичные стороны.
 * При выключенных матчах участвуют все настроенные публичные фракции.</p>
 */
public final class TeamBalanceService {

    private TeamBalanceService() {}

    /** Итог проверки: разрешено ли вступление и подсказка по наименьшей команде. */
    public record Decision(boolean allowed, String suggestedTeamId) {}

    /** Текущий онлайн фракции для экрана выбора в стиле Reforger. */
    public static int onlineCount(MinecraftServer server, String teamId) {
        if (server == null || teamId == null || teamId.isBlank()) return 0;
        int count = 0;
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (online.hasPermissions(2)) continue;
            if (teamId.equalsIgnoreCase(Teams.resolvePlayerTeamId(online))) count++;
        }
        return count;
    }

    public static Decision check(MinecraftServer server, ServerPlayer player, String targetTeamId) {
        if (!Config.isTeamBalancerEnabled() || server == null
                || targetTeamId == null || targetTeamId.isBlank()) {
            return new Decision(true, targetTeamId);
        }
        // OPs are administrators, not a balancing resource: they may enter a
        // full side and are excluded from all visible/current team counts.
        if (player != null && player.hasPermissions(2)) {
            return new Decision(true, targetTeamId);
        }

        // Закрытая фракция комплектуется только по приглашениям/whitelist и не подчиняется
        // публичному автобалансу ни как цель, ни как часть общей численности.
        if (Config.isTeamInviteOnly(targetTeamId)) {
            return new Decision(true, targetTeamId);
        }

        // Остаться в своей команде (смена роли) никогда не ухудшает баланс.
        String currentTeam = Teams.resolvePlayerTeamId(player);
        if (currentTeam != null && currentTeam.equalsIgnoreCase(targetTeamId)) {
            return new Decision(true, targetTeamId);
        }

        // Онлайн-состав боевых команд, исключая самого игрока (он мог быть в другой команде).
        // Скрытые сценарием и выбывшие фракции в карту не попадают — ни как кандидат на
        // «наименьшую», ни как слагаемое знаменателя доли.
        Map<String, Integer> counts = new HashMap<>();
        for (Config.ConfiguredTeam team : Teams.all()) {
            boolean playing = ru.liko.pjmbasemod.common.match.MatchManager.isTeamPlaying(server, team.id());
            boolean eliminated = ru.liko.pjmbasemod.common.match.MatchManager.isTeamEliminated(server, team.id());
            if (!TeamBalanceRules.includeTeam(Config.isTeamInviteOnly(team.id()), playing, eliminated)) continue;
            counts.put(team.id().toLowerCase(Locale.ROOT), 0);
        }
        UUID self = player.getUUID();
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (online.getUUID().equals(self)) continue;
            if (online.hasPermissions(2)) continue;
            String team = Teams.resolvePlayerTeamId(online);
            if (team == null || !Teams.isCombatTeam(team)) continue;
            String key = team.toLowerCase(Locale.ROOT);
            if (!counts.containsKey(key)) continue;
            counts.merge(key, 1, Integer::sum);
        }

        TeamBalanceRules.Decision decision = TeamBalanceRules.check(counts,
                Teams.all().stream().map(Config.ConfiguredTeam::id).toList(), targetTeamId);
        return new Decision(decision.allowed(), decision.suggestedTeamId());
    }
}
