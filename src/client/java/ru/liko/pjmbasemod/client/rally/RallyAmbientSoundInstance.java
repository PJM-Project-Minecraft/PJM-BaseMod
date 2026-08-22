package ru.liko.pjmbasemod.client.rally;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmSounds;
import ru.liko.pjmbasemod.common.rally.RallyAudioRules;

/** Зацикленный радиошум, следующий за сущностью точки сбора и умирающий вместе с ней. */
public final class RallyAmbientSoundInstance extends AbstractTickableSoundInstance {

    private final RallyEntity rally;

    public RallyAmbientSoundInstance(RallyEntity rally) {
        super(PjmSounds.RALLY_AMBIENT.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.rally = rally;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        // Ручное затухание даёт предсказуемый радиус, а не стандартные 16 блоков.
        this.attenuation = Attenuation.NONE;
        // Spawn-данные отдельного поддона могут прийти сразу после самой сущности.
        // Стартуем беззвучно и даём SoundEngine дождаться первого tick(), где уже
        // проверяется синхронизированный тип сущности.
        this.volume = 0.0F;
        this.pitch = 1.0F;
        updatePosition();
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (rally.isRemoved() || minecraft.level == null || rally.level() != minecraft.level
                || !RallyAudioRules.hasAmbientSound(rally.isStandaloneAmmoPallet())) {
            stop();
            return;
        }
        updatePosition();
        if (minecraft.player == null) {
            volume = 0.0F;
            return;
        }
        double distance = minecraft.player.getEyePosition().distanceTo(rally.position());
        volume = 0.46F * (1.0F - smoothstep(38.0D, 56.0D, distance));
    }

    private void updatePosition() {
        this.x = rally.getX();
        this.y = rally.getY();
        this.z = rally.getZ();
    }

    private static float smoothstep(double edge0, double edge1, double value) {
        double t = Math.max(0.0D, Math.min(1.0D, (value - edge0) / (edge1 - edge0)));
        return (float) (t * t * (3.0D - 2.0D * t));
    }
}
