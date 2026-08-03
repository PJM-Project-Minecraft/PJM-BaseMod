package ru.liko.pjmbasemod.common.rank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class RankConfig {

    private boolean enabled = true;
    private int enemyKillXp = 100;
    private int enemyVehicleDestroyXp = 250;
    private int teamKillXp = -300;
    private int sectorCaptureXp = 250;
    /** Носителю рации — за каждого возродившегося на ней сокомандника. 0 — не награждать. */
    private int radioSpawnXp = 50;
    /** Медику — за подъём сокомандника из нока (Trauma). 0 — не награждать. */
    private int revivePlayerXp = 75;
    private boolean allowDemotion = true;
    private boolean showRankHud = true;
    private boolean showXpPopups = true;
    private boolean showTabPrefix = true;
    private boolean showChatRank = true;
    private List<RankDefinition> ranks = new ArrayList<>();

    public RankConfig() {
    }

    public static RankConfig defaults() {
        RankConfig config = new RankConfig();
        // Выносливость тоже растёт: шкала и скорость восстановления (null → значения из config.json).
        config.ranks = new ArrayList<>(List.of(
                new RankDefinition("private", "Рядовой", "PVT", 0, "textures/rangs/private.png", "#d8b15f").stamina(100.0, 10.0),
                new RankDefinition("corporal", "Ефрейтор", "CPL", 500, "textures/rangs/corporal.png", "#d8b15f").stamina(110.0, 10.5),
                new RankDefinition("sergeant", "Сержант", "SGT", 1500, "textures/rangs/sergeant.png", "#d8b15f").stamina(120.0, 11.0),
                new RankDefinition("lieutenant", "Лейтенант", "LT", 3500, "textures/rangs/lieutenant.png", "#e8d06a").stamina(130.0, 11.5),
                new RankDefinition("captain", "Капитан", "CPT", 7000, "textures/rangs/captain.png", "#d7d7d7").stamina(140.0, 12.0),
                new RankDefinition("major", "Майор", "MAJ", 12000, "textures/rangs/major.png", "#f0b43a").stamina(150.0, 13.0)
        ));
        config.normalize();
        return config;
    }

    void normalize() {
        if (ranks == null) ranks = new ArrayList<>();
        ranks.removeIf(rank -> rank == null);
        for (RankDefinition rank : ranks) {
            rank.normalize();
        }
        ranks.sort(Comparator.comparingInt(RankDefinition::minXp).thenComparing(RankDefinition::id));
        if (ranks.isEmpty()) {
            ranks.add(new RankDefinition("private", "Рядовой", "PVT", 0, "textures/rangs/private.png", "#d8b15f"));
        }
        if (ranks.getFirst().minXp() > 0) {
            ranks.add(new RankDefinition("private", "Рядовой", "PVT", 0, "textures/rangs/private.png", "#d8b15f"));
            ranks.sort(Comparator.comparingInt(RankDefinition::minXp).thenComparing(RankDefinition::id));
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public int enemyKillXp() {
        return enemyKillXp;
    }

    /** Награда за уничтожение техники вражеской команды. */
    public int enemyVehicleDestroyXp() {
        return enemyVehicleDestroyXp;
    }

    public int teamKillXp() {
        return teamKillXp;
    }

    public int sectorCaptureXp() {
        return sectorCaptureXp;
    }

    /** Награда носителю рации за каждое возрождение на ней. */
    public int radioSpawnXp() {
        return radioSpawnXp;
    }

    /** Награда медику за подъём сокомандника из нока. */
    public int revivePlayerXp() {
        return revivePlayerXp;
    }

    public boolean allowDemotion() {
        return allowDemotion;
    }

    public boolean showRankHud() {
        return showRankHud;
    }

    public boolean showXpPopups() {
        return showXpPopups;
    }

    public boolean showTabPrefix() {
        return showTabPrefix;
    }

    public boolean showChatRank() {
        return showChatRank;
    }

    public List<RankDefinition> ranks() {
        return List.copyOf(ranks);
    }
}
