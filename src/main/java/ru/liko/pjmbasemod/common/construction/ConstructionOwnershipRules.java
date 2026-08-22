package ru.liko.pjmbasemod.common.construction;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/** Чистые правила владения постройками, общие для client-preview и сервера. */
public final class ConstructionOwnershipRules {

    private ConstructionOwnershipRules() {}

    public static boolean canDismantle(UUID playerId, boolean squadLeader,
                                       @Nullable String playerTeam, int playerSquadId,
                                       @Nullable UUID ownerId, @Nullable String constructionTeam,
                                       int constructionSquadId) {
        if (playerId == null) return false;
        if (playerId.equals(ownerId)) return true;
        if (!squadLeader || playerSquadId < 0 || constructionSquadId < 0
                || playerSquadId != constructionSquadId) {
            return false;
        }
        String playerTeamId = normalizeTeam(playerTeam);
        return !playerTeamId.isEmpty() && playerTeamId.equals(normalizeTeam(constructionTeam));
    }

    @Nullable
    public static AnchorCandidate findLegacyAnchor(Collection<AnchorCandidate> candidates,
                                                    @Nullable UUID ownerId, String dimension,
                                                    double x, double z, double radius) {
        if (candidates == null || ownerId == null || dimension == null
                || !Double.isFinite(radius) || radius < 0.0D) {
            return null;
        }
        double radiusSquared = radius * radius;
        AnchorCandidate match = null;
        for (AnchorCandidate candidate : candidates) {
            if (candidate == null || !ownerId.equals(candidate.ownerId())
                    || !dimension.equals(candidate.dimension())) {
                continue;
            }
            double dx = x - candidate.x();
            double dz = z - candidate.z();
            if (dx * dx + dz * dz > radiusSquared) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match;
    }

    private static String normalizeTeam(@Nullable String team) {
        return team == null ? "" : team.trim().toLowerCase(Locale.ROOT);
    }

    public record AnchorCandidate(UUID id, @Nullable UUID ownerId, String dimension,
                                  double x, double z) {
        public AnchorCandidate {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(dimension, "dimension");
        }
    }
}
