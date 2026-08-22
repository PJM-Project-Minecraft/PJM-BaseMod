package ru.liko.pjmbasemod.trauma.bloodybits.utils;

import ru.liko.pjmbasemod.trauma.bloodybits.entity.BloodSprayEntity;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

public class BloodyBitsUtils {
    public static ConcurrentLinkedDeque<BloodSprayEntity> BLOOD_SPRAY_ENTITIES = new ConcurrentLinkedDeque<>();
    public static ConcurrentHashMap<Integer, BloodSprayEntity> CLIENT_SIDE_BLOOD_SPRAYS = new ConcurrentHashMap<>();

    public static SoundEvent getRandomSound(int randomNumber) {
        return switch (randomNumber) {
            case 1 -> SoundEvents.MUD_HIT;
            case 2 -> SoundEvents.WET_GRASS_HIT;
            default -> SoundEvents.MUD_STEP;
        };
    }
}
