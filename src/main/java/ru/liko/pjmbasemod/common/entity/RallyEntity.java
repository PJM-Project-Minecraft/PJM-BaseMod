package ru.liko.pjmbasemod.common.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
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
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import ru.liko.pjmbasemod.common.construction.ConstructionEntityGeometry;
import ru.liko.pjmbasemod.common.construction.ConstructionPlacementGeometry;
import ru.liko.pjmbasemod.common.rally.RallyManager;
import ru.liko.pjmbasemod.common.rally.RallySavedData;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Визуализация точки сбора или отдельной дочерней постройки. Для точки источник истины —
 * {@code RallySavedData}; отдельная постройка хранит UUID родительской записи в NBT.
 * Синхронные поля дают клиентскому Interaction Manager тот же прогноз прав, который
 * сервер повторно вычисляет по авторитетному состоянию.
 */
public class RallyEntity extends Entity {
    /** Высота, на которую старые точки были подняты низкой деталью рюкзака. */
    private static final double LEGACY_STRAP_FLOOR_LIFT = 0.097949D;

    private static final EntityDataAccessor<Integer> SQUAD_ID =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> TEAM_ID =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Optional<UUID>> OWNER_ID =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    /** Конкретное ралли, которому принадлежит отдельная постройка. */
    private static final EntityDataAccessor<Optional<UUID>> ANCHOR_RALLY_ID =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Long> SABOTAGE_ENDS_AT =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> SABOTAGE_REMAINING =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> HAS_AMMO_PALLET =
            SynchedEntityData.defineId(RallyEntity.class, EntityDataSerializers.BOOLEAN);
    /** Same compact entity type, but rendered and collided as a standalone ammo pallet. */
    private static final EntityDataAccessor<Boolean> STANDALONE_AMMO_PALLET =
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
    /** Новые точки уже привязаны к низу ящика; старые мигрируются при первом тике. */
    private boolean boxFloorAligned;
    /** Ралли уже перенесено в общий origin рендера и OBB. */
    private boolean modelTransformAligned;

    public RallyEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.blocksBuilding = false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(SQUAD_ID, -1);
        builder.define(TEAM_ID, "");
        builder.define(OWNER_ID, Optional.empty());
        builder.define(ANCHOR_RALLY_ID, Optional.empty());
        builder.define(SABOTAGE_ENDS_AT, 0L);
        builder.define(SABOTAGE_REMAINING,
                ru.liko.pjmbasemod.common.rally.RallySabotageState.DURATION_TICKS);
        builder.define(HAS_AMMO_PALLET, false);
        builder.define(STANDALONE_AMMO_PALLET, false);
        builder.define(AMMO_PALLET_X, 0.0F);
        builder.define(AMMO_PALLET_Y, 0.0F);
        builder.define(AMMO_PALLET_Z, 0.0F);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (STANDALONE_AMMO_PALLET.equals(key)) {
            // Spawn packet сначала создаёт entity как ралли и только потом
            // синхронизирует тип поддона. Сразу пересобираем broad-phase AABB
            // вокруг тех же OBB, которые рисуются и участвуют в interaction.
            reapplyPosition();
        }
    }

    @Override
    public void tick() {
        if (!level().isClientSide() && !isStandaloneAmmoPallet() && !boxFloorAligned) {
            migrateLegacyStrapAlignment();
        }
        if (!level().isClientSide() && !isStandaloneAmmoPallet() && !modelTransformAligned) {
            migrateModelTransformAlignment();
        }
        // Осиротевшая сущность убирает себя сама: запись могли снести, пока чанк был выгружен,
        // а сущность выгруженного чанка не существует в памяти и снаружи её не достать.
        // Раз в секунду, а не каждый тик: это страховка, а не горячий путь.
        if (!level().isClientSide() && (tickCount == 1 || tickCount % 20 == 0)
                && level().getServer() != null) {
            if (isStandaloneAmmoPallet()) {
                RallyManager.maintainStandaloneConstruction(this);
                if (isRemoved()) return;
            } else {
                ru.liko.pjmbasemod.common.rally.Rally rally =
                        RallySavedData.get(level().getServer()).byId(getUUID());
                if (rally == null) {
                    discard();
                    return;
                }
                syncFromRally(rally);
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
        setOwnerId(tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null);
        health = tag.contains("Health") ? Math.max(0.0F, tag.getFloat("Health")) : 45.0F;
        boxFloorAligned = tag.getBoolean("BoxFloorAligned");
        modelTransformAligned = tag.getBoolean("ModelTransformAligned");
        entityData.set(STANDALONE_AMMO_PALLET, tag.getBoolean("StandaloneAmmoPallet"));
        entityData.set(ANCHOR_RALLY_ID, tag.hasUUID("AnchorRallyId")
                ? Optional.of(tag.getUUID("AnchorRallyId")) : Optional.empty());
        if (tag.contains("ConstructionTeam")) {
            entityData.set(TEAM_ID, tag.getString("ConstructionTeam"));
        }
        if (tag.contains("ConstructionSquad")) {
            entityData.set(SQUAD_ID, tag.getInt("ConstructionSquad"));
        }
        if (tag.getBoolean("HasAmmoPallet")) {
            setAmmoPalletOffset(new Vec3(tag.getFloat("AmmoPalletX"),
                    tag.getFloat("AmmoPalletY"), tag.getFloat("AmmoPalletZ")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putFloat("FacingYaw", this.getYRot());
        tag.putFloat("Health", health);
        tag.putBoolean("BoxFloorAligned", boxFloorAligned);
        tag.putBoolean("ModelTransformAligned", modelTransformAligned);
        if (isStandaloneAmmoPallet()) {
            tag.putBoolean("StandaloneAmmoPallet", true);
            anchorRallyId().ifPresent(id -> tag.putUUID("AnchorRallyId", id));
            tag.putString("ConstructionTeam", teamId());
            tag.putInt("ConstructionSquad", squadId());
        }
        ownerId().ifPresent(owner -> tag.putUUID("OwnerId", owner));
        if (hasAmmoPallet()) {
            tag.putBoolean("HasAmmoPallet", true);
            tag.putFloat("AmmoPalletX", entityData.get(AMMO_PALLET_X));
            tag.putFloat("AmmoPalletY", entityData.get(AMMO_PALLET_Y));
            tag.putFloat("AmmoPalletZ", entityData.get(AMMO_PALLET_Z));
        }
    }

    public int squadId() { return entityData.get(SQUAD_ID); }

    public String teamId() { return entityData.get(TEAM_ID); }

    public boolean sabotageActive() { return entityData.get(SABOTAGE_ENDS_AT) > 0L; }

    public long sabotageRemainingTicks() {
        long endsAt = entityData.get(SABOTAGE_ENDS_AT);
        return endsAt > 0L
                ? Math.max(0L, endsAt - level().getGameTime())
                : entityData.get(SABOTAGE_REMAINING);
    }

    public int sabotageSecondsLeft() {
        long ticks = sabotageRemainingTicks();
        return ticks <= 0L ? 0 : (int) Math.ceil(ticks / 20.0D);
    }

    /** Единая синхронизация клиентского interaction-state из авторитетной записи. */
    public void syncFromRally(ru.liko.pjmbasemod.common.rally.Rally rally) {
        if (rally == null) return;
        entityData.set(SQUAD_ID, rally.squadId());
        entityData.set(TEAM_ID, rally.teamId());
        setOwnerId(rally.ownerId());
        entityData.set(SABOTAGE_ENDS_AT, rally.sabotage().endsAtTick());
        entityData.set(SABOTAGE_REMAINING, rally.sabotage().remainingTicks());
    }

    /** Вызывается для всех новых точек до добавления сущности в мир. */
    public void markBoxFloorAligned() {
        boxFloorAligned = true;
        modelTransformAligned = true;
    }

    /** Одноразово опускает точки, созданные до привязки к нижней грани ящика. */
    private void migrateLegacyStrapAlignment() {
        BlockPos currentSupport = BlockPos.containing(getX(), getY() - 0.01D, getZ());
        if (level().getBlockState(currentSupport).isFaceSturdy(level(), currentSupport, Direction.UP)) {
            // Уже поставлено новой версией: origin совпадает с нижней гранью ящика.
            boxFloorAligned = true;
            return;
        }
        BlockPos legacySupport = BlockPos.containing(getX(), getY() - LEGACY_STRAP_FLOOR_LIFT - 0.01D, getZ());
        if (!level().getBlockState(legacySupport).isFaceSturdy(level(), legacySupport, Direction.UP)) {
            // Это не стандартная старая постановка (например, блок снесли) — не
            // передвигаем сущность наугад и завершаем миграцию.
            boxFloorAligned = true;
            return;
        }
        boxFloorAligned = true;
        Vec3 corrected = position().add(0.0D, -LEGACY_STRAP_FLOOR_LIFT, 0.0D);
        setPos(corrected.x, corrected.y, corrected.z);
        anchor = corrected;
        if (hasAmmoPallet()) {
            setAmmoPalletOffset(ammoPalletOffset().add(0.0D, LEGACY_STRAP_FLOOR_LIFT, 0.0D));
        }
        MinecraftServer server = level().getServer();
        if (server == null) return;
        ru.liko.pjmbasemod.common.rally.Rally saved = RallySavedData.get(server).byId(getUUID());
        if (saved == null) return;
        ru.liko.pjmbasemod.common.rally.Rally migrated = new ru.liko.pjmbasemod.common.rally.Rally(
                saved.id(), saved.teamId(), saved.squadId(), saved.dimension(), corrected,
                saved.ownerId(), saved.relocateUntilTick());
        migrated.setRelocationCooldownApplied(saved.relocationCooldownApplied());
        migrated.setReadyAtTick(saved.readyAtTick());
        migrated.setSabotage(saved.sabotage());
        RallySavedData.get(server).put(migrated);
    }

    /**
     * После появления общего сдвига OBB должны занимать ту же точку, что и Geo-модель.
     * Старую сущность поднимаем на величину сдвига origin, чтобы основной ящик не
     * провалился в землю; поддон оставляем на прежнем полу.
     */
    private void migrateModelTransformAlignment() {
        double visualFloor = getY() + RallyHitboxes.RALLY_RENDER_OFFSET_Y;
        BlockPos visualSupport = BlockPos.containing(getX(), visualFloor - 0.01D, getZ());
        if (level().getBlockState(visualSupport).isFaceSturdy(level(), visualSupport, Direction.UP)) {
            modelTransformAligned = true;
            return;
        }
        BlockPos oldSupport = BlockPos.containing(getX(), getY() - 0.01D, getZ());
        if (!level().getBlockState(oldSupport).isFaceSturdy(level(), oldSupport, Direction.UP)) {
            modelTransformAligned = true;
            return;
        }
        modelTransformAligned = true;
        Vec3 corrected = position().add(0.0D, -RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D);
        setPos(corrected.x, corrected.y, corrected.z);
        anchor = corrected;
        if (hasAmmoPallet()) {
            setAmmoPalletOffset(ammoPalletOffset().add(0.0D, RallyHitboxes.RALLY_RENDER_OFFSET_Y, 0.0D));
        }
        updateSavedPosition(corrected);
    }

    private void updateSavedPosition(Vec3 corrected) {
        MinecraftServer server = level().getServer();
        if (server == null) return;
        ru.liko.pjmbasemod.common.rally.Rally saved = RallySavedData.get(server).byId(getUUID());
        if (saved == null) return;
        ru.liko.pjmbasemod.common.rally.Rally migrated = new ru.liko.pjmbasemod.common.rally.Rally(
                saved.id(), saved.teamId(), saved.squadId(), saved.dimension(), corrected,
                saved.ownerId(), saved.relocateUntilTick());
        migrated.setRelocationCooldownApplied(saved.relocationCooldownApplied());
        migrated.setReadyAtTick(saved.readyAtTick());
        migrated.setSabotage(saved.sabotage());
        RallySavedData.get(server).put(migrated);
    }

    /** Владелец синхронизирован только для корректного клиентского списка действий. */
    public void setOwnerId(@Nullable UUID ownerId) {
        entityData.set(OWNER_ID, Optional.ofNullable(ownerId));
    }

    public Optional<UUID> ownerId() { return entityData.get(OWNER_ID); }

    public boolean isOwner(UUID playerId) {
        return ownerId().map(playerId::equals).orElse(false);
    }

    /** Связывает отдельную постройку с авторитетной записью родительского ралли. */
    public void attachToRally(ru.liko.pjmbasemod.common.rally.Rally rally, @Nullable UUID ownerId) {
        if (rally == null) return;
        markStandaloneAmmoPallet();
        entityData.set(ANCHOR_RALLY_ID, Optional.of(rally.id()));
        entityData.set(TEAM_ID, rally.teamId());
        entityData.set(SQUAD_ID, rally.squadId());
        setOwnerId(ownerId);
    }

    public Optional<UUID> anchorRallyId() {
        return entityData.get(ANCHOR_RALLY_ID);
    }

    public boolean belongsTo(UUID rallyId) {
        return rallyId != null && anchorRallyId().map(rallyId::equals).orElse(false);
    }

    /** Marks this persisted entity as a free-standing ammo pallet rather than a rally point. */
    public void markStandaloneAmmoPallet() {
        entityData.set(STANDALONE_AMMO_PALLET, true);
        boxFloorAligned = true;
        modelTransformAligned = true;
    }

    public boolean isStandaloneAmmoPallet() {
        return entityData.get(STANDALONE_AMMO_PALLET);
    }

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

    /** Broad-phase envelope выбирается из той же геометрии, что preview и точные OBB. */
    @Override
    protected AABB makeBoundingBox() {
        return ConstructionPlacementGeometry.bounds(
                ConstructionEntityGeometry.kind(isStandaloneAmmoPallet()), position(), getYRot());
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

}
