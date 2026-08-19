package ru.liko.pjmbasemod.common.ammobag;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.common.entity.AmmoBagEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.item.AmmoBagItem;
import ru.liko.pjmbasemod.common.kit.KitManager;
import ru.liko.pjmbasemod.common.teams.Teams;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.UUID;

/** Серверно-авторитетный жизненный цикл и использование Ammo Bag. */
public final class AmmoBagManager {

    private AmmoBagManager() {}

    public static boolean deploy(ServerPlayer player, BlockPos pos, float yaw, int remainingUses) {
        if (player == null || pos == null || remainingUses <= 0) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.no_team")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }

        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        AmmoBag active = data.byOwner(player.getUUID());
        if (active != null && staleLoadedRecord(server, active)) {
            data.remove(active.id());
            active = null;
        }
        if (active != null) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.already_deployed")
                    .withStyle(ChatFormatting.YELLOW), true);
            return false;
        }

        ServerLevel level = player.serverLevel();
        AmmoBagEntity entity = PjmEntities.AMMO_BAG.get().create(level);
        if (entity == null) return false;
        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, yaw, 0F);
        entity.yRotO = yaw;
        if (!level.noCollision(entity)) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.no_space")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }

        AmmoBag bag = new AmmoBag(entity.getUUID(), player.getUUID(), team,
                level.dimension().location().toString(), pos, remainingUses);
        entity.applyState(bag);
        data.put(bag);
        if (!level.addFreshEntity(entity)) {
            data.remove(bag.id());
            return false;
        }
        level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.9F, 0.9F);
        return true;
    }

    public static void interact(ServerPlayer player, UUID bagId, boolean pickupRequested) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || bagId == null) return;
        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        AmmoBag bag = data.byId(bagId);
        if (bag == null) return;

        if (pickupRequested) {
            pickup(player, data, bag);
            return;
        }
        if (!AmmoBagRules.sameTeam(Teams.resolvePlayerTeamId(player), bag.teamId())) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.allies_only")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        int replenished = KitManager.refillAmmo(player);
        if (replenished <= 0) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.full_or_no_space")
                    .withStyle(ChatFormatting.YELLOW), true);
            return;
        }

        int remaining = AmmoBagRules.consumeUse(bag.remainingUses(), replenished);
        player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.replenished",
                replenished, remaining).withStyle(ChatFormatting.GREEN), true);
        ServerLevel level = levelOf(server, bag);
        if (level != null) {
            level.playSound(null, bag.pos(), SoundEvents.BUNDLE_INSERT, SoundSource.PLAYERS, 0.8F, 1.05F);
        }
        if (remaining <= 0) {
            remove(server, data, bag, true);
            return;
        }
        AmmoBag updated = bag.withRemainingUses(remaining);
        data.put(updated);
        syncLoadedEntity(server, updated);
    }

    private static void pickup(ServerPlayer player, AmmoBagSavedData data, AmmoBag bag) {
        if (!AmmoBagRules.isOwner(player.getUUID(), bag.ownerId())) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.owner_only")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }
        ItemStack returned = AmmoBagItem.stackWithRemainingUses(bag.remainingUses());
        if (!player.getInventory().add(returned)) player.drop(returned, false);
        remove(player.getServer(), data, bag, false);
        player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.picked_up")
                .withStyle(ChatFormatting.GREEN), true);
    }

    public static boolean damage(ServerPlayer attacker, UUID bagId) {
        MinecraftServer server = attacker == null ? null : attacker.getServer();
        if (server == null || bagId == null) return false;
        AmmoBag bag = AmmoBagSavedData.get(server).byId(bagId);
        return bag != null && !AmmoBagRules.sameTeam(Teams.resolvePlayerTeamId(attacker), bag.teamId());
    }

    public static void destroy(UUID bagId, ServerLevel level) {
        MinecraftServer server = level == null ? null : level.getServer();
        if (server == null || bagId == null) return;
        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        AmmoBag bag = data.byId(bagId);
        if (bag == null) return;
        remove(server, data, bag, true);
    }

    public static void clearAll(MinecraftServer server) {
        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        for (AmmoBag bag : new ArrayList<>(data.all())) remove(server, data, bag, false);
        data.clearAll();
    }

    private static void remove(MinecraftServer server, AmmoBagSavedData data, AmmoBag bag, boolean effect) {
        ServerLevel level = levelOf(server, bag);
        if (level != null) {
            Entity entity = level.getEntity(bag.id());
            if (entity != null) entity.discard();
            if (effect) {
                level.sendParticles(ParticleTypes.POOF, bag.pos().getX() + 0.5D, bag.pos().getY() + 0.25D,
                        bag.pos().getZ() + 0.5D, 8, 0.25D, 0.12D, 0.25D, 0.02D);
                level.playSound(null, bag.pos(), SoundEvents.WOOL_BREAK, SoundSource.PLAYERS, 0.9F, 0.8F);
            }
        }
        data.remove(bag.id());
    }

    private static void syncLoadedEntity(MinecraftServer server, AmmoBag bag) {
        ServerLevel level = levelOf(server, bag);
        if (level != null && level.getEntity(bag.id()) instanceof AmmoBagEntity entity) entity.applyState(bag);
    }

    private static boolean staleLoadedRecord(MinecraftServer server, AmmoBag bag) {
        ServerLevel level = levelOf(server, bag);
        return level == null || (level.hasChunkAt(bag.pos()) && level.getEntity(bag.id()) == null);
    }

    @Nullable
    private static ServerLevel levelOf(MinecraftServer server, AmmoBag bag) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(bag.dimension())) return level;
        }
        return null;
    }
}
