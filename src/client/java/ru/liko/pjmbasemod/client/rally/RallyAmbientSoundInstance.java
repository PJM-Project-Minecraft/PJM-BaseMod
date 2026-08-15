package ru.liko.pjmbasemod.client.rally;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import ru.liko.pjmbasemod.common.entity.RallyEntity;
import ru.liko.pjmbasemod.common.init.PjmSounds;

/** Зацикленный радиошум, следующий за сущностью точки сбора и умирающий вместе с ней. */
public final class RallyAmbientSoundInstance extends AbstractTickableSoundInstance {

    private final RallyEntity rally;

    public RallyAmbientSoundInstance(RallyEntity rally) {
        super(PjmSounds.RALLY_AMBIENT.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.rally = rally;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.volume = 0.3F;
        this.pitch = 1.0F;
        updatePosition();
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (rally.isRemoved() || minecraft.level == null || rally.level() != minecraft.level) {
            stop();
            return;
        }
        updatePosition();
    }

    private void updatePosition() {
        this.x = rally.getX();
        this.y = rally.getY();
        this.z = rally.getZ();
    }
}
