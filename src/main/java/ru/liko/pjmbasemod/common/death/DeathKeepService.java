package ru.liko.pjmbasemod.common.death;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import ru.liko.pjmbasemod.Config;
import ru.liko.pjmbasemod.Pjmbasemod;

/**
 * Локальный «keepInventory» только для предметов из пула {@code deathKeep} в конфиге.
 * При смерти совпавшие предметы изымаются из инвентаря (до ванильного дропа) и
 * возвращаются игроку на респавне — по возможности на тот же слот.
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class DeathKeepService {

    private DeathKeepService() {}

    /** Изъятый при смерти предмет вместе с его исходным слотом инвентаря. */
    private record StashedStack(int slot, ItemStack stack) {}

    /** Предметы, изъятые при смерти, ожидающие возврата на респавне. Ключ — UUID игрока. */
    private static final Map<UUID, List<StashedStack>> STASH = new HashMap<>();

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!Config.isDeathKeepEnabled()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        Set<ResourceLocation> ids = new HashSet<>();
        List<TagKey<Item>> tags = new ArrayList<>();
        resolvePool(ids, tags);
        if (ids.isEmpty() && tags.isEmpty()) return;

        Inventory inv = player.getInventory();
        List<StashedStack> kept = new ArrayList<>();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty() || !matches(stack, ids, tags)) continue;
            kept.add(new StashedStack(slot, stack.copy()));
            inv.setItem(slot, ItemStack.EMPTY);
        }
        if (!kept.isEmpty()) {
            STASH.put(player.getUUID(), kept);
            if (Config.isDebug()) {
                Pjmbasemod.LOGGER.info("DeathKeep: сохранено {} стек(ов) для {}", kept.size(), player.getGameProfile().getName());
            }
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Clone срабатывает ПОСЛЕ ванильного копирования инвентаря, поэтому возвращаем
        // изъятые предметы поверх. Игрок ещё не добавлен в мир — дроп здесь запрещён.
        restore(player, false);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        // Страховка: если игрок вышел между смертью и респавном — вернём при входе.
        // Здесь игрок уже в мире, поэтому излишек можно безопасно уронить.
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        restore(player, true);
    }

    private static void restore(ServerPlayer player, boolean canDrop) {
        List<StashedStack> kept = STASH.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) return;
        Inventory inv = player.getInventory();
        List<StashedStack> overflow = new ArrayList<>();
        for (StashedStack entry : kept) {
            ItemStack stack = entry.stack();
            if (stack.isEmpty()) continue;
            int slot = entry.slot();
            if (slot >= 0 && slot < inv.getContainerSize() && inv.getItem(slot).isEmpty()) {
                // Исходный слот свободен (типичный случай на респавне) — возвращаем точно на место.
                inv.setItem(slot, stack);
            } else if (!inv.add(stack) && !stack.isEmpty()) {
                if (canDrop) {
                    player.drop(stack, false);
                } else {
                    // На clone-пути дроп небезопасен — откладываем излишек до следующего входа.
                    overflow.add(new StashedStack(slot, stack));
                }
            }
        }
        if (!overflow.isEmpty()) {
            STASH.put(player.getUUID(), overflow);
        }
    }

    /**
     * Входит ли предмет в пул {@code deathKeep} — единственная реализация правила.
     * Кроме самой подсистемы смерти этим пользуется {@code KitManager}: очистка инвентаря
     * при выдаче кита обязана щадить ровно те же предметы, что вернул {@code onClone},
     * иначе кит стёр бы их сразу после возврата.
     */
    public static boolean isInPool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (!Config.isDeathKeepEnabled()) return false;
        Set<ResourceLocation> ids = new HashSet<>();
        List<TagKey<Item>> tags = new ArrayList<>();
        resolvePool(ids, tags);
        return matches(stack, ids, tags);
    }

    /**
     * Сбрасывает временно отложенные предметы всех игроков. Нужен на границе раунда:
     * иначе игрок, вышедший между смертью и респавном, получил бы старый боевой предмет
     * уже в следующем раунде при входе на сервер.
     */
    public static void clearAll() {
        STASH.clear();
    }

    /** Не возвращает отложенные deathKeep-предметы конкретному игроку после границы раунда. */
    public static void clear(UUID playerId) {
        if (playerId != null) STASH.remove(playerId);
    }

    private static void resolvePool(Set<ResourceLocation> ids, List<TagKey<Item>> tags) {
        for (String raw : Config.getDeathKeepItems()) {
            if (raw == null) continue;
            String entry = raw.trim();
            if (entry.isEmpty()) continue;
            if (entry.startsWith("#")) {
                ResourceLocation tagId = ResourceLocation.tryParse(entry.substring(1));
                if (tagId != null) tags.add(TagKey.create(Registries.ITEM, tagId));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(entry);
                if (id != null) ids.add(id);
            }
        }
    }

    private static boolean matches(ItemStack stack, Set<ResourceLocation> ids, List<TagKey<Item>> tags) {
        if (stack.isEmpty()) return false;
        if (!ids.isEmpty()) {
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (ids.contains(key)) return true;
        }
        for (TagKey<Item> tag : tags) {
            if (stack.is(tag)) return true;
        }
        return false;
    }
}
