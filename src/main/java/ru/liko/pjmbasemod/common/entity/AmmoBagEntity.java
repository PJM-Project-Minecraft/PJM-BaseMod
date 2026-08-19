package ru.liko.pjmbasemod.common.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.NotNull;
import ru.liko.pjmbasemod.common.ammobag.AmmoBag;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagManager;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagRules;
import ru.liko.pjmbasemod.common.ammobag.AmmoBagSavedData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/** Неподвижная визуализация развёрнутой сумки с синхронизированным HUD-состоянием. */
public final class AmmoBagEntity extends Entity implements GeoEntity {

    private static final EntityDataAccessor<Integer> REMAINING_USES =
            SynchedEntityData.defineId(AmmoBagEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Optional<UUID>> OWNER_ID =
            SynchedEntityData.defineId(AmmoBagEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> TEAM_ID =
            SynchedEntityData.defineId(AmmoBagEntity.class, EntityDataSerializers.STRING);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int hitPoints = AmmoBagRules.HIT_POINTS;

    public AmmoBagEntity(EntityType<?> type, Level level) {
        super(type, level);
        setNoGravity(true);
        blocksBuilding = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(REMAINING_USES, AmmoBagRules.MAX_USES);
        builder.define(OWNER_ID, Optional.empty());
        builder.define(TEAM_ID, "");
    }

    public void applyState(AmmoBag bag) {
        entityData.set(REMAINING_USES, bag.remainingUses());
        entityData.set(OWNER_ID, Optional.of(bag.ownerId()));
        entityData.set(TEAM_ID, bag.teamId());
    }

    public int remainingUses() {
        return entityData.get(REMAINING_USES);
    }

    @Nullable
    public UUID ownerId() {
        return entityData.get(OWNER_ID).orElse(null);
    }

    public String teamId() {
        return entityData.get(TEAM_ID);
    }

    @Override
    public void tick() {
        // SavedData — источник истины и для выгруженных чанков. После конца матча запись
        // удаляется даже у незагруженной сумки, поэтому при следующей загрузке entity обязана
        // самоуничтожиться, а не возвращаться в новый раунд.
        if (!level().isClientSide() && tickCount % 20 == 0 && level().getServer() != null) {
            AmmoBag bag = AmmoBagSavedData.get(level().getServer()).byId(getUUID());
            if (bag == null) {
                discard();
                return;
            }
            applyState(bag);
        }
        setDeltaMovement(0, 0, 0);
        super.tick();
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!level().isClientSide() && player instanceof ServerPlayer serverPlayer) {
            AmmoBagManager.interact(serverPlayer, getUUID());
        }
        return InteractionResult.sidedSuccess(level().isClientSide());
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        if (level().isClientSide() || amount <= 0 || !(source.getEntity() instanceof ServerPlayer attacker)) {
            return false;
        }
        if (!AmmoBagManager.damage(attacker, getUUID())) return false;
        hitPoints--;
        level().playSound(null, blockPosition(), SoundEvents.WOOL_HIT, SoundSource.PLAYERS, 0.8F, 0.9F);
        if (hitPoints <= 0 && level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            AmmoBagManager.destroy(getUUID(), serverLevel);
        }
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(REMAINING_USES, AmmoBagRules.clampUses(tag.getInt("Uses")));
        entityData.set(OWNER_ID, tag.hasUUID("Owner") ? Optional.of(tag.getUUID("Owner")) : Optional.empty());
        entityData.set(TEAM_ID, tag.getString("Team"));
        hitPoints = Math.max(1, Math.min(AmmoBagRules.HIT_POINTS, tag.getInt("Health")));
        float yaw = tag.getFloat("FacingYaw");
        setYRot(yaw);
        yRotO = yaw;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Uses", remainingUses());
        UUID owner = ownerId();
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putString("Team", teamId());
        tag.putInt("Health", hitPoints);
        tag.putFloat("FacingYaw", getYRot());
    }

    @Override public boolean isPickable() { return true; }
    @Override public boolean canBeCollidedWith() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override protected boolean canRide(Entity vehicle) { return false; }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(0.35D);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        // Статичная модель.
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
