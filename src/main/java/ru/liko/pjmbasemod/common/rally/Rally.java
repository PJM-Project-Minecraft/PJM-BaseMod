package ru.liko.pjmbasemod.common.rally;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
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
    /** Точная нижняя центральная точка модели; {@link #pos} остаётся для карты и совместимости. */
    private final Vec3 position;
    /** Игрок, который развернул точку. Только ему начисляются персональные КД постановки. */
    @Nullable
    private final UUID ownerId;
    /** До этого игрового тика точку можно переставить без штрафа. */
    private final long relocateUntilTick;
    /** Окно перестановки истекло и его 10-минутный КД уже записан. */
    private boolean relocationCooldownApplied;

    /** Игровой тик, начиная с которого точка снова доступна. */
    private long readyAtTick;
    /** Подрыв врагом: активный deadline либо сохранённый после остановки остаток. */
    private RallySabotageState sabotage = RallySabotageState.fresh();

    public Rally(UUID id, String teamId, int squadId, String dimension, Vec3 position,
                 @Nullable UUID ownerId, long relocateUntilTick) {
        this.id = id;
        this.teamId = Teams.normalize(teamId);
        this.squadId = squadId;
        this.dimension = dimension;
        this.position = position;
        this.pos = BlockPos.containing(position);
        this.ownerId = ownerId;
        this.relocateUntilTick = relocateUntilTick;
    }

    public UUID id() { return id; }
    public String teamId() { return teamId; }
    public int squadId() { return squadId; }
    public String dimension() { return dimension; }
    public BlockPos pos() { return pos; }
    public Vec3 position() { return position; }
    @Nullable public UUID ownerId() { return ownerId; }
    public long relocateUntilTick() { return relocateUntilTick; }
    public boolean relocationCooldownApplied() { return relocationCooldownApplied; }
    public long readyAtTick() { return readyAtTick; }
    public RallySabotageState sabotage() { return sabotage; }

    public void setRelocationCooldownApplied(boolean value) { this.relocationCooldownApplied = value; }
    public void setReadyAtTick(long value) { this.readyAtTick = value; }
    public void setSabotage(RallySabotageState value) {
        this.sabotage = value == null ? RallySabotageState.fresh() : value;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Team", teamId);
        tag.putInt("Squad", squadId);
        tag.putString("Dim", dimension);
        tag.putInt("X", pos.getX());
        tag.putInt("Y", pos.getY());
        tag.putInt("Z", pos.getZ());
        tag.putDouble("PosX", position.x);
        tag.putDouble("PosY", position.y);
        tag.putDouble("PosZ", position.z);
        if (ownerId != null) tag.putUUID("Owner", ownerId);
        tag.putLong("RelocateUntil", relocateUntilTick);
        tag.putBoolean("RelocationCooldownApplied", relocationCooldownApplied);
        tag.putLong("ReadyAt", readyAtTick);
        tag.putLong("SabotageRemaining", sabotage.remainingTicks());
        tag.putLong("SabotageEndsAt", sabotage.endsAtTick());
        if (sabotage.attackerId() != null) tag.putUUID("SabotageAttacker", sabotage.attackerId());
        return tag;
    }

    /** {@code null} — битая запись; загрузка мира от неё падать не должна. */
    public static Rally load(CompoundTag tag) {
        if (!tag.hasUUID("Id")) return null;
        String team = Teams.normalize(tag.getString("Team"));
        String dim = tag.getString("Dim");
        if (team.isBlank() || dim.isBlank()) return null;
        UUID owner = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        BlockPos legacyPos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        Vec3 position = tag.contains("PosX")
                ? new Vec3(tag.getDouble("PosX"), tag.getDouble("PosY"), tag.getDouble("PosZ"))
                : Vec3.atBottomCenterOf(legacyPos);
        Rally rally = new Rally(tag.getUUID("Id"), team, tag.getInt("Squad"), dim, position, owner,
                tag.contains("RelocateUntil") ? tag.getLong("RelocateUntil") : 0L);
        rally.setRelocationCooldownApplied(tag.getBoolean("RelocationCooldownApplied"));
        rally.setReadyAtTick(tag.getLong("ReadyAt"));
        long remaining = tag.contains("SabotageRemaining")
                ? tag.getLong("SabotageRemaining") : RallySabotageState.DURATION_TICKS;
        UUID attacker = tag.hasUUID("SabotageAttacker") ? tag.getUUID("SabotageAttacker") : null;
        rally.setSabotage(new RallySabotageState(remaining, tag.getLong("SabotageEndsAt"), attacker));
        return rally;
    }
}
