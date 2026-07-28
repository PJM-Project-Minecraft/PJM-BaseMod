package ru.liko.pjmbasemod.client.missile;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.client.compat.VoxyCompat;
import ru.liko.pjmbasemod.common.entity.StrategicMissileEntity;
import ru.liko.pjmbasemod.common.init.PjmEntities;
import ru.liko.pjmbasemod.common.network.packet.MissileAudioSyncPacket;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Дальние «призраки» ракет поверх LOD-террейна Voxy. Ванильный трекинг обрывается на
 * 32 чанках, поэтому за его пределами модель рисуем сами — по позициям из
 * {@link MissileAudioSyncPacket}, который идёт мимо трекинга. Инстансы НЕ добавляются в
 * {@link ClientLevel}: только лерп + отрисовка.
 *
 * <p>Дедупликация с ванильным рендером — по сетевому id: как только сервер начал трекать
 * ракету по-настоящему, призрак замолкает, но продолжает лерпить в фоне (на передаче нет
 * разрыва позиции).
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID, value = Dist.CLIENT)
public final class DistantMissileRenderer {

    private static final int FULL_SKY_LIGHT = LightTexture.pack(0, 15);
    /** Сколько тиков призрак живёт без апдейта (потеря пакета/дисконнект). */
    private static final int STALE_TICKS = 60;
    /** Рассинхрон больше этого — не лерпим, а снапим (телепорт/переспавн трека). */
    private static final double SNAP_DISTANCE_SQ = 192.0 * 192.0;

    private static final Map<UUID, Ghost> GHOSTS = new LinkedHashMap<>();
    private static ClientLevel cachedLevel;
    private static long clientTicks;

    private DistantMissileRenderer() {}

    /** Призрак: сущность вне уровня + цель лерпа по последнему снапшоту. */
    private static final class Ghost {
        final StrategicMissileEntity entity;
        int serverId;
        double targetX, targetY, targetZ;
        int lerpSteps;
        long lastPacketTick;
        double prevSnapX = Double.NaN;
        double prevSnapY, prevSnapZ;
        long prevSnapTick;

        Ghost(StrategicMissileEntity entity, int serverId) {
            this.entity = entity;
            this.serverId = serverId;
            this.targetX = entity.getX();
            this.targetY = entity.getY();
            this.targetZ = entity.getZ();
        }
    }

    public static void handleSync(MissileAudioSyncPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (level != cachedLevel) {
            GHOSTS.clear();
            cachedLevel = level;
        }
        if (!packet.active()) {
            GHOSTS.remove(packet.missileId());
            return;
        }

        Ghost ghost = GHOSTS.get(packet.missileId());
        if (ghost == null) {
            StrategicMissileEntity entity = PjmEntities.STRATEGIC_MISSILE.get().create(level);
            if (entity == null) return;
            entity.setId(packet.entityId());
            entity.setMissileId(packet.profileId());
            entity.moveTo(packet.x(), packet.y(), packet.z(), 0.0f, 0.0f);
            ghost = new Ghost(entity, packet.entityId());
            GHOSTS.put(packet.missileId(), ghost);
        }
        ghost.serverId = packet.entityId();
        ghost.lastPacketTick = clientTicks;

        double errorX = packet.x() - ghost.entity.getX();
        double errorY = packet.y() - ghost.entity.getY();
        double errorZ = packet.z() - ghost.entity.getZ();
        if (errorX * errorX + errorY * errorY + errorZ * errorZ > SNAP_DISTANCE_SQ) {
            ghost.entity.setPos(packet.x(), packet.y(), packet.z());
            ghost.lerpSteps = 0;
        } else {
            // Снапшот отстаёт от реального времени на интервал — целимся на интервал вперёд
            // по НАБЛЮДАЕМОЙ скорости (по разнице снапшотов), иначе призрак идёт рывками.
            int interval = (int) Mth.clamp(clientTicks - ghost.prevSnapTick, 1L, 20L);
            if (!Double.isNaN(ghost.prevSnapX)) {
                ghost.targetX = packet.x() + (packet.x() - ghost.prevSnapX);
                ghost.targetY = packet.y() + (packet.y() - ghost.prevSnapY);
                ghost.targetZ = packet.z() + (packet.z() - ghost.prevSnapZ);
            } else {
                ghost.targetX = packet.x();
                ghost.targetY = packet.y();
                ghost.targetZ = packet.z();
            }
            ghost.lerpSteps = interval;
        }
        ghost.prevSnapX = packet.x();
        ghost.prevSnapY = packet.y();
        ghost.prevSnapZ = packet.z();
        ghost.prevSnapTick = clientTicks;
    }

    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || level != cachedLevel) {
            GHOSTS.clear();
            cachedLevel = level;
            return;
        }
        clientTicks++;
        boolean trails = VoxyCompat.distantEntityRenderDistance() > 0;

        Iterator<Ghost> iterator = GHOSTS.values().iterator();
        while (iterator.hasNext()) {
            Ghost ghost = iterator.next();
            if (clientTicks - ghost.lastPacketTick > STALE_TICKS) {
                iterator.remove();
                continue;
            }
            tickGhost(ghost, level, trails);
        }
    }

    public static void reset() {
        GHOSTS.clear();
        cachedLevel = null;
    }

    private static void tickGhost(Ghost ghost, ClientLevel level, boolean trails) {
        StrategicMissileEntity entity = ghost.entity;
        entity.xo = entity.getX();
        entity.yo = entity.getY();
        entity.zo = entity.getZ();
        entity.yRotO = entity.getYRot();
        entity.xRotO = entity.getXRot();
        entity.tickCount++;
        if (ghost.lerpSteps <= 0) return;

        double steps = ghost.lerpSteps;
        double dx = (ghost.targetX - entity.getX()) / steps;
        double dy = (ghost.targetY - entity.getY()) / steps;
        double dz = (ghost.targetZ - entity.getZ()) / steps;
        ghost.lerpSteps--;
        entity.setPos(entity.getX() + dx, entity.getY() + dy, entity.getZ() + dz);
        updateRotation(entity, dx, dy, dz);
        // След рисуем только когда настоящую ракету не рисует ваниль — у неё свой
        // spawnClientTrail, иначе дым удвоился бы на границе трекинга.
        if (trails && level.getEntity(ghost.serverId) == null) {
            spawnGhostTrail(level, entity, dx, dy, dz);
        }
    }

    /** Та же конвенция углов, что в {@code StrategicMissileEntity#updateRotation}. */
    private static void updateRotation(StrategicMissileEntity entity, double dx, double dy, double dz) {
        if (dx * dx + dy * dy + dz * dz < 1.0E-6) return;
        double horizontal = Math.hypot(dx, dz);
        entity.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        entity.setXRot((float) Math.toDegrees(Math.atan2(-dy, horizontal)));
    }

    /**
     * Дымный след призрака. Ванильный {@code addParticle} без force отсекается дальше
     * 32 блоков от камеры (LevelRenderer.addParticleInternal), поэтому спавним с force —
     * иначе на дистанции Voxy след не появился бы вообще.
     */
    private static void spawnGhostTrail(ClientLevel level, StrategicMissileEntity entity,
                                        double dx, double dy, double dz) {
        double speed = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (speed < 1.0E-4) return;
        Vec3 direction = new Vec3(dx, dy, dz).scale(1.0 / speed);
        // Один партикл на 2 блока пройденного пути: у быстрых ракет иначе рвётся линия.
        for (double offset = 0.0; offset < speed; offset += 2.0) {
            double x = entity.xo - direction.x * offset;
            double y = entity.yo - direction.y * offset;
            double z = entity.zo - direction.z * offset;
            level.addParticle(ParticleTypes.LARGE_SMOKE, true, x, y, z, 0.0, 0.0, 0.0);
        }
        level.addParticle(ParticleTypes.FLAME, true,
                entity.getX() - direction.x * 2.0,
                entity.getY() - direction.y * 2.0,
                entity.getZ() - direction.z * 2.0, 0.0, 0.0, 0.0);
    }

    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (GHOSTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;

        // Слайдер «SBW entity distance» в настройках Voxy; 0 — выключено/Voxy не рисует.
        int maxDistance = VoxyCompat.distantEntityRenderDistance();
        if (maxDistance <= 0) return;
        double maxDistanceSq = (double) maxDistance * maxDistance;
        Vec3 camera = event.getCamera().getPosition();

        List<StrategicMissileEntity> visible = new ArrayList<>();
        for (Ghost ghost : GHOSTS.values()) {
            // Ракета уже в ванильном трекинге — её рисует обычный рендерер.
            if (level.getEntity(ghost.serverId) != null) continue;
            StrategicMissileEntity entity = ghost.entity;
            if (entity.position().distanceToSqr(camera) > maxDistanceSq) continue;
            // Ракета мелкая и быстрая — раздуваем AABB, чтобы frustum не мерцал.
            if (event.getFrustum() != null && !event.getFrustum().isVisible(entity.getBoundingBox().inflate(5.0))) {
                continue;
            }
            visible.add(entity);
        }
        if (visible.isEmpty()) return;

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var bufferSource = mc.renderBuffers().bufferSource();
        // Сначала флашим ванильные батчи с правильным туманом, чтобы ближние объекты
        // не отрисовались без него, и только потом убираем туман для призраков.
        bufferSource.endBatch();
        float fogStart = RenderSystem.getShaderFogStart();
        float fogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(Float.MAX_VALUE);
        RenderSystem.setShaderFogEnd(Float.MAX_VALUE);

        for (StrategicMissileEntity entity : visible) {
            double x = Mth.lerp(partialTick, entity.xo, entity.getX());
            double y = Mth.lerp(partialTick, entity.yo, entity.getY());
            double z = Mth.lerp(partialTick, entity.zo, entity.getZ());
            mc.getEntityRenderDispatcher().render(entity,
                    x - camera.x, y - camera.y, z - camera.z,
                    Mth.lerp(partialTick, entity.yRotO, entity.getYRot()),
                    partialTick, event.getPoseStack(), bufferSource, FULL_SKY_LIGHT);
        }

        // Флашим призраков до восстановления тумана: draw call происходит здесь.
        bufferSource.endBatch();
        RenderSystem.setShaderFogStart(fogStart);
        RenderSystem.setShaderFogEnd(fogEnd);
    }
}
