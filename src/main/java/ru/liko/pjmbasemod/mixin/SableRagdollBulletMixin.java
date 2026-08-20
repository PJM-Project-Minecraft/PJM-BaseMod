package ru.liko.pjmbasemod.mixin;

import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Spawns blood impact particles when a TaCZ kinetic bullet hits a ragdoll corpse.
 * Uses block-break particles from Netherrack (red texture, no dirt look) as the base
 * impact puff, plus crimson spores flying back toward the shooter.
 */
@Mixin(value = EntityKineticBullet.class, remap = false)
public abstract class SableRagdollBulletMixin {
    private static final ResourceLocation SABLE_RAGDOLL_PART =
            ResourceLocation.fromNamespaceAndPath("sable_player_ragdoll", "ragdoll_part");

    @Inject(method = "onHitBlock", at = @At("HEAD"))
    private void pjmbasemod$spawnCorpseBlood(BlockHitResult result, Vec3 startVec, Vec3 endVec, CallbackInfo ci) {
        EntityKineticBullet bullet = (EntityKineticBullet) (Object) this;
        if (!(bullet.level() instanceof ServerLevel level) || !pjmbasemod$isCorpse(level, result)) {
            return;
        }

        Vec3 hit = result.getLocation();
        Direction face = result.getDirection();
        BlockPos blockPos = result.getBlockPos();
        // Direction from hit point back toward where the bullet came from (shooter).
        Vec3 backDir = startVec.subtract(endVec).normalize();

        // Velocity for crimson spores: fly back toward the shooter with slight spread.
        double sporeX = backDir.x * 0.12;
        double sporeY = backDir.y * 0.12 + 0.03;
        double sporeZ = backDir.z * 0.12;

        // Block-break particles from Netherrack — gives red texture fragments like a real
        // impact on a block, but the texture is blood-red netherrack, not dirt.
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
        BlockParticleOption bloodPuff = new BlockParticleOption(ParticleTypes.BLOCK, netherrack);

        // Small red dust cloud — dark blood colour, large scale for a brief mist.
        DustParticleOptions bloodMist = new DustParticleOptions(
                new Vector3f(0.45F, 0.01F, 0.01F), 1.5F);

        for (var player : level.players()) {
            // Blood fragments — like block-break but red (netherrack texture), projected from hit surface
            level.sendParticles(player, bloodPuff, true,
                    hit.x, hit.y, hit.z, 6,
                    0.1, 0.1, 0.1, 0.04);

            // Fine red mist — crimson spores flying back toward the shooter
            level.sendParticles(player, ParticleTypes.CRIMSON_SPORE, true,
                    hit.x, hit.y, hit.z, 14,
                    sporeX, sporeY, sporeZ, 0.04);

            // Short-lived blood cloud — fewer particles, darker red, smaller scale
            level.sendParticles(player, bloodMist, true,
                    hit.x + face.getStepX() * 0.03, hit.y + face.getStepY() * 0.03, hit.z + face.getStepZ() * 0.03,
                    2, 0.01, 0.01, 0.01, 0.005);
        }
    }

    private static boolean pjmbasemod$isRagdollPart(Level level, BlockHitResult result) {
        return result.getType() != HitResult.Type.MISS
                && SABLE_RAGDOLL_PART.equals(BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(result.getBlockPos()).getBlock()));
    }

    private static boolean pjmbasemod$isCorpse(Level level, BlockHitResult result) {
        if (!pjmbasemod$isRagdollPart(level, result)) {
            return false;
        }
        BlockEntity blockEntity = level.getBlockEntity(result.getBlockPos());
        if (blockEntity == null || !"dev.leo.sableplayerragdoll.block.entity.RagdollPartBlockEntity"
                .equals(blockEntity.getClass().getName())) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(blockEntity.getClass().getMethod("isCorpse").invoke(blockEntity));
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}