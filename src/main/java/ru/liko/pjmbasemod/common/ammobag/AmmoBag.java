package ru.liko.pjmbasemod.common.ammobag;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.UUID;

/** Сохраняемое серверное состояние одной развёрнутой сумки. */
public record AmmoBag(UUID id, UUID ownerId, String teamId, String dimension,
                      BlockPos pos, int remainingUses) {

    public AmmoBag {
        teamId = Teams.normalize(teamId);
        remainingUses = AmmoBagRules.clampUses(remainingUses);
    }

    public AmmoBag withRemainingUses(int uses) {
        return new AmmoBag(id, ownerId, teamId, dimension, pos, uses);
    }

    public AmmoBag withPosition(BlockPos position) {
        return new AmmoBag(id, ownerId, teamId, dimension, position, remainingUses);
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
        return tag;
    }

    @Nullable
    public static AmmoBag load(CompoundTag tag) {
        if (!tag.hasUUID("Id") || !tag.hasUUID("Owner")) return null;
        String team = Teams.normalize(tag.getString("Team"));
        String dimension = tag.getString("Dim");
        if (team.isBlank() || dimension.isBlank()) return null;
        return new AmmoBag(tag.getUUID("Id"), tag.getUUID("Owner"), team, dimension,
                new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z")),
                tag.getInt("Uses"));
    }
}
