package ru.liko.pjmbasemod.common.ammobag;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.UUID;

/** Сохраняемое серверное состояние одной развёрнутой сумки. */
public record AmmoBag(UUID id, UUID ownerId, String teamId, String dimension,
                      BlockPos pos, int remainingUses, long lastInteractionTick) {

    public AmmoBag {
        teamId = Teams.normalize(teamId);
        remainingUses = AmmoBagRules.clampUses(remainingUses);
    }

    public AmmoBag withRemainingUses(int uses) {
        return new AmmoBag(id, ownerId, teamId, dimension, pos, uses, lastInteractionTick);
    }

    public AmmoBag withPosition(BlockPos position) {
        return new AmmoBag(id, ownerId, teamId, dimension, position, remainingUses, lastInteractionTick);
    }

    public AmmoBag withLastInteractionTick(long tick) {
        return new AmmoBag(id, ownerId, teamId, dimension, pos, remainingUses, tick);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putUUID("Owner", ownerId);
        tag.putString("Team", teamId);
        tag.putString("Dim", dimension);
        tag.putInt("X", pos.getX());
        tag.putInt("Y", pos.getY());
        tag.putInt("Z", pos.getZ());
        tag.putInt("Uses", remainingUses);
        tag.putLong("LastInteractionTick", lastInteractionTick);
        return tag;
    }

    @Nullable
    public static AmmoBag load(CompoundTag tag) {
        if (!tag.hasUUID("Id") || !tag.hasUUID("Owner")) return null;
        String team = Teams.normalize(tag.getString("Team"));
        String dimension = tag.getString("Dim");
        if (team.isBlank() || dimension.isBlank()) return null;
        long lastInteractionTick = tag.contains("LastInteractionTick", Tag.TAG_LONG)
                ? tag.getLong("LastInteractionTick") : -1L;
        return new AmmoBag(tag.getUUID("Id"), tag.getUUID("Owner"), team, dimension,
                new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z")),
                tag.getInt("Uses"), lastInteractionTick);
    }
}
