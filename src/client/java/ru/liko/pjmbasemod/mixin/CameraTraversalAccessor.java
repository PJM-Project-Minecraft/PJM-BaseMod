package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Camera.class)
public interface CameraTraversalAccessor {

    @Invoker("setPosition")
    void pjm$setTraversalPosition(double x, double y, double z);

    @Invoker("setRotation")
    void pjm$setTraversalRotation(float yaw, float pitch);
}
