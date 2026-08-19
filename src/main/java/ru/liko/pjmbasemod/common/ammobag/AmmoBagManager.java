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
import net.minecraft.world.phys.Vec3;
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

    public static boolean throwBag(ServerPlayer player, int remainingUses) {
        if (player == null || remainingUses <= 0) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        String team = Teams.resolvePlayerTeamId(player);
        if (team == null || team.isBlank()) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.no_team")
                    .withStyle(ChatFormatting.RED), true);
            return false;
        }

        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        long nowTick = server.overworld().getGameTime();
        removeExpired(server, data, nowTick);
        removeStaleOwnerRecords(server, data, player.getUUID());
        if (!AmmoBagRules.canDeploy(data.countByOwner(player.getUUID()))) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.deployment_limit",
                            AmmoBagRules.MAX_DEPLOYED_BAGS)
                    .withStyle(ChatFormatting.YELLOW), true);
            return false;
        }

        ServerLevel level = player.serverLevel();
        AmmoBagEntity entity = PjmEntities.AMMO_BAG.get().create(level);
        if (entity == null) return false;
        Vec3 look = player.getLookAngle();
        Vec3 origin = player.getEyePosition().add(look.scale(0.35D)).add(0.0D, -0.25D, 0.0D);
        entity.moveTo(origin.x, origin.y, origin.z, player.getYRot(), 0.0F);

        AmmoBag bag = new AmmoBag(entity.getUUID(), player.getUUID(), team,
                level.dimension().location().toString(), entity.blockPosition(), remainingUses, nowTick);
        entity.applyState(bag);
        entity.beginThrow(player);
        data.put(bag);
        if (!level.addFreshEntity(entity)) {
            data.remove(bag.id());
            return false;
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS, 0.75F, 0.7F + level.getRandom().nextFloat() * 0.15F);
        return true;
    }

    /** Фиксирует фактическую точку приземления после физического броска. */
    public static void settle(AmmoBagEntity entity) {
        if (entity == null || !(entity.level() instanceof ServerLevel level)) return;
        MinecraftServer server = level.getServer();
        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        AmmoBag bag = data.byId(entity.getUUID());
        if (bag == null) {
            entity.discard();
            return;
        }
        BlockPos pos = entity.blockPosition();
        data.put(bag.withPosition(pos));
        level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 0.9F, 0.9F);
    }

    public static void interact(ServerPlayer player, UUID bagId, boolean pickupRequested) {
        MinecraftServer server = player == null ? null : player.getServer();
        if (server == null || bagId == null) return;
        AmmoBagSavedData data = AmmoBagSavedData.get(server);
        AmmoBag bag = data.byId(bagId);
        if (bag == null) return;
        long nowTick = server.overworld().getGameTime();
        if (AmmoBagRules.hasTimedOut(bag.lastInteractionTick(), nowTick)) {
            remove(server, data, bag, true);
            return;
        }

        if (pickupRequested) {
            pickup(player, data, bag);
            return;
        }
        if (!AmmoBagRules.sameTeam(Teams.resolvePlayerTeamId(player), bag.teamId())) {
            player.displayClientMessage(Component.translatable("message.pjmbasemod.ammo_bag.allies_only")
                    .withStyle(ChatFormatting.RED), true);
            return;
        }

        // Даже если боезапас уже полон, допустимое нажатие на F считается
        // взаимодействием: живая сумка не должна исчезнуть под игроком.
        bag = bag.withLastInteractionTick(nowTick);
        data.put(bag);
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

    /** Удаляет неиспользуемые сумки раз в секунду, включая записи из выгруженных чанков. */
    public static void onServerTick(MinecraftServer server) {
        if (server == null) return;
        long nowTick = server.overworld().getGameTime();
        if (nowTick % 20L != 0L) return;
        removeExpired(server, AmmoBagSavedData.get(server), nowTick);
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

    private static void removeExpired(MinecraftServer server, AmmoBagSavedData data, long nowTick) {
        for (AmmoBag bag : new ArrayList<>(data.all())) {
            if (bag.lastInteractionTick() < 0L) {
                // Миграция сохранений без таймера: даём полные три минуты после обновления.
                data.put(bag.withLastInteractionTick(nowTick));
            } else if (AmmoBagRules.hasTimedOut(bag.lastInteractionTick(), nowTick)) {
                remove(server, data, bag, true);
            }
        }
    }

    private static void removeStaleOwnerRecords(MinecraftServer server, AmmoBagSavedData data, UUID ownerId) {
        for (AmmoBag bag : new ArrayList<>(data.all())) {
            if (bag.ownerId().equals(ownerId) && staleLoadedRecord(server, bag)) data.remove(bag.id());
        }
    }

    @Nullable
    private static ServerLevel levelOf(MinecraftServer server, AmmoBag bag) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.dimension().location().toString().equals(bag.dimension())) return level;
        }
        return null;
    }
}
