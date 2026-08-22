package ru.liko.pjmbasemod.common.knockdown;

import net.minecraft.world.damagesource.DamageSource;

import javax.annotation.Nullable;
import java.util.UUID;

/** Одноразовый override атрибуции, пока синхронно исполняется LivingDeathEvent. */
public record FinalDeathContext(@Nullable UUID killerId, DamageSource source) {}
