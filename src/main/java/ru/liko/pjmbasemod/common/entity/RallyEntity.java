package ru.liko.pjmbasemod.common.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.rally.RallyManager;
import ru.liko.pjmbasemod.common.rally.RallySavedData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

/**
 * Визуализация точки сбора. Состояния не держит вовсе: источник истины — запись в
 * {@code RallySavedData}, и её id равен UUID этой сущности, так что связь двусторонняя
 * без единого поля — запись находит сущность через {@code ServerLevel.getEntity(UUID)}.
 * Живёт и умирает вместе с серверной записью точки сбора.
 */
public class RallyEntity extends Entity implements GeoEntity {

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.rally_point.static");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private static final EntityDataAccessor<Integer> SQUAD_ID =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> HAS_AMMO_PALLET =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> AMMO_PALLET_X =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AMMO_PALLET_Y =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AMMO_PALLET_Z =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.FLOAT);

    /** Якорь: сущность возвращается сюда, если её сдвинули взрывом или крючком. */
    @Nullable
    private Vec3 anchor;
    /** Ралли уничтожается после 45 очков урона от вражеского выстрела или взрыва. */
    private float health = 45.0F;

    public RallyEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.blocksBuilding = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SQUAD_ID, -1);
        builder.define(HAS_AMMO_PALLET, false);
        builder.define(AMMO_PALLET_X, 0.0F);
        builder.define(AMMO_PALLET_Y, 0.0F);
        builder.define(AMMO_PALLET_Z, 0.0F);
    }

    @Override
    public void tick() {
        // Осиротевшая сущность убирает себя сама: запись могли снести, пока чанк был выгружен,
        // а сущность выгруженного чанка не существует в памяти и снаружи её не достать.
        // Раз в секунду, а не каждый тик: это страховка, а не горячий путь.
        if (!level().isClientSide() && tickCount % 20 == 0 && level().getServer() != null
                && RallySavedData.get(level().getServer()).byId(getUUID()) == null) {
            discard();
            return;
        }
        if (!level().isClientSide() && tickCount % 20 == 0 && level().getServer() != null) {
            ru.liko.pjmbasemod.common.rally.Rally rally =
                    RallySavedData.get(level().getServer()).byId(getUUID());
            if (rally != null) {
                entityData.set(SQUAD_ID, rally.squadId());
            }
        }
        if (anchor == null) anchor = position();
        this.setDeltaMovement(0, 0, 0);
        if (getX() != anchor.x || getY() != anchor.y || getZ() != anchor.z) {
            this.setPos(anchor.x, anchor.y, anchor.z);
        }
        super.tick();
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("FacingYaw")) {
            float yaw = tag.getFloat("FacingYaw");
            this.setYRot(yaw);
            this.yRotO = yaw;
        }
        health = tag.contains("Health") ? Math.max(0.0F, tag.getFloat("Health")) : 45.0F;
        if (tag.getBoolean("HasAmmoPallet")) {
            setAmmoPalletOffset(new Vec3(tag.getFloat("AmmoPalletX"),
                    tag.getFloat("AmmoPalletY"), tag.getFloat("AmmoPalletZ")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("FacingYaw", this.getYRot());
        tag.putFloat("Health", health);
        if (hasAmmoPallet()) {
            tag.putBoolean("HasAmmoPallet", true);
            tag.putFloat("AmmoPalletX", entityData.get(AMMO_PALLET_X));
            tag.putFloat("AmmoPalletY", entityData.get(AMMO_PALLET_Y));
            tag.putFloat("AmmoPalletZ", entityData.get(AMMO_PALLET_Z));
        }
    }

    public int squadId() { return entityData.get(SQUAD_ID); }

    /** Сервер подбирает ближайшую свободную площадку, клиент лишь рисует модель по этому смещению. */
    public void setAmmoPalletOffset(@Nullable Vec3 offset) {
        boolean hasPallet = offset != null;
        entityData.set(HAS_AMMO_PALLET, hasPallet);
        if (!hasPallet) return;
        entityData.set(AMMO_PALLET_X, (float) offset.x);
        entityData.set(AMMO_PALLET_Y, (float) offset.y);
        entityData.set(AMMO_PALLET_Z, (float) offset.z);
    }

    public boolean hasAmmoPallet() { return entityData.get(HAS_AMMO_PALLET); }

    public Vec3 ammoPalletOffset() {
        return new Vec3(entityData.get(AMMO_PALLET_X), entityData.get(AMMO_PALLET_Y),
                entityData.get(AMMO_PALLET_Z));
    }

    /** Ралли не является ящиком с боеприпасами: ПКМ не расходует и не продлевает его. */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide() || amount <= 0.0F || isInvulnerableTo(source)) return false;
        MinecraftServer server = level().getServer();
        if (server == null || !RallyManager.acceptsDamage(server, getUUID(), source)) return false;
        health -= amount;
        if (health <= 0.0F) RallyManager.destroyByDamage(server, getUUID(), source);
        return true;
    }

    /** Точка попадания по составной повернутой геометрии модели, а не по AABB сущности. */
    @Nullable
    public Vec3 raycastHitboxes(Vec3 from, Vec3 to) {
        return RallyHitboxes.raycast(this, from, to);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    /**
     * Коробка отсечения шире хитбокса: флагшток и мешки торчат за его пределы, и на
     * краю экрана модель пропадала целиком, хотя её верхушка ещё видна.
     */
    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1.0);
    }

    /**
     * Override the collision bounding box to use the full model bounds instead of the
     * tiny 0.25×0.25 entity size. This makes the rally solid to walk into — the vanilla
     * entity collision system uses this AABB to push players away.
     */
    @Override
    protected AABB makeBoundingBox() {
        return RallyHitboxes.modelBounds(position(), getYRot());
    }

    /**
     * Keep the vanilla tiny AABB — the real collision is handled by OBB hitboxes
     * registered through PJM-API (clipMovement). A large AABB here would block
     * placement checks and push players away from the rally even when the model
     * itself has gaps.
     */
    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected boolean canRide(Entity vehicle) {
        return false;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "idle", 0, state -> state.setAndContinue(IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
