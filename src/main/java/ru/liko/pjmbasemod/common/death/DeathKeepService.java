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
 * возвращаются игроку на респавне.
 */
@EventBusSubscriber(modid = Pjmbasemod.MODID)
public final class DeathKeepService {

    private DeathKeepService() {}

    /** Предметы, изъятые при смерти, ожидающие возврата на респавне. Ключ — UUID игрока. */
    private static final Map<UUID, List<ItemStack>> STASH = new HashMap<>();

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!Config.isDeathKeepEnabled()) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;

        Set<ResourceLocation> ids = new HashSet<>();
        List<TagKey<Item>> tags = new ArrayList<>();
        resolvePool(ids, tags);
        if (ids.isEmpty() && tags.isEmpty()) return;

        Inventory inv = player.getInventory();
        List<ItemStack> kept = new ArrayList<>();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack.isEmpty() || !matches(stack, ids, tags)) continue;
            kept.add(stack.copy());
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
        restore(player);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        // Страховка: если игрок вышел между смертью и респавном — вернём при входе.
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        restore(player);
    }

    private static void restore(ServerPlayer player) {
        List<ItemStack> kept = STASH.remove(player.getUUID());
        if (kept == null || kept.isEmpty()) return;
        Inventory inv = player.getInventory();
        for (ItemStack stack : kept) {
            if (stack.isEmpty()) continue;
            // Инвентарь на респавне пуст, поэтому add почти всегда вмещает всё;
            // остаток (теоретический) роняем рядом как страховку.
            if (!inv.add(stack) && !stack.isEmpty()) {
                player.drop(stack, false);
            }
        }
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
