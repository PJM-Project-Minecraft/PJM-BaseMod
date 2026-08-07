package ru.liko.pjmbasemod.common.rally;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import ru.liko.pjmbasemod.common.teams.Teams;

import java.util.UUID;

/**
 * Точка сбора отряда. Источник истины — эта запись, а не сущность в мире:
 * сущность живёт вместе с чанком, и ралли в выгруженном чанке пропало бы
 * из экрана развёртывания и из подсчёта «одна на отряд».
 *
 * <p>{@code id} — это UUID сущности {@code RallyEntity}, а не отдельный ключ. Так связь
 * держится в одну сторону и без лишнего поля: сущность находится точечно через
 * {@code ServerLevel.getEntity(id)}, а не перебором всех сущностей мира.</p>
 */
public final class Rally {

    /** Равен UUID сущности-визуализации: см. javadoc класса. */
    private final UUID id;
    private final String teamId;
    private final int squadId;
    private final String dimension;
    private final BlockPos pos;

    private int remainingSpawns;
    /** Секунд непрерывного присутствия врага рядом; сбрасывается, как только враг ушёл. */
    private int enemySeconds;
    /** Игровой тик, начиная с которого точка снова доступна. */
    private long readyAtTick;

    public Rally(UUID id, String teamId, int squadId, String dimension, BlockPos pos, int remainingSpawns) {
        this.id = id;
        this.teamId = Teams.normalize(teamId);
        this.squadId = squadId;
        this.dimension = dimension;
        this.pos = pos;
        this.remainingSpawns = remainingSpawns;
    }

    public UUID id() { return id; }
    public String teamId() { return teamId; }
    public int squadId() { return squadId; }
    public String dimension() { return dimension; }
    public BlockPos pos() { return pos; }
    public int remainingSpawns() { return remainingSpawns; }
    public int enemySeconds() { return enemySeconds; }
    public long readyAtTick() { return readyAtTick; }

    public void setRemainingSpawns(int value) { this.remainingSpawns = Math.max(0, value); }
    public void setEnemySeconds(int value) { this.enemySeconds = Math.max(0, value); }
    public void setReadyAtTick(long value) { this.readyAtTick = value; }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Team", teamId);
        tag.putInt("Squad", squadId);
        tag.putString("Dim", dimension);
        tag.putInt("X", pos.getX());
        tag.putInt("Y", pos.getY());
        tag.putInt("Z", pos.getZ());
        tag.putInt("Spawns", remainingSpawns);
        tag.putLong("ReadyAt", readyAtTick);
        // enemySeconds не сохраняется: счётчик непрерывного присутствия врага
        // теряет смысл через перезагрузку — там перерыв по определению.
        return tag;
    }

    /** {@code null} — битая запись; загрузка мира от неё падать не должна. */
    public static Rally load(CompoundTag tag) {
        if (!tag.hasUUID("Id")) return null;
        String team = Teams.normalize(tag.getString("Team"));
        String dim = tag.getString("Dim");
        if (team.isBlank() || dim.isBlank()) return null;
        Rally rally = new Rally(tag.getUUID("Id"), team, tag.getInt("Squad"), dim,
                new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z")),
                tag.getInt("Spawns"));
        rally.setReadyAtTick(tag.getLong("ReadyAt"));
        return rally;
    }
}
