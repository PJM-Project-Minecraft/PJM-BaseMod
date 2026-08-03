package ru.liko.pjmbasemod.common.compat;

import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.inventory.AttachmentLockService;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Actual TACZ calls. Only touch this class after confirming the TACZ mod is loaded. */
final class TaczIntegration {

    private static final Map<ResourceLocation, ResourceLocation> LEGACY_GUN_ALIASES = Map.of(
            ResourceLocation.fromNamespaceAndPath("superbwarfare", "ak_47"),
            ResourceLocation.fromNamespaceAndPath("tacz", "ak47")
    );

    private TaczIntegration() {}

    static boolean canResolve(ResourceLocation configuredId) {
        return resolveTaczId(configuredId) != null;
    }

    static ItemStack createStack(ResourceLocation configuredId, int count) {
        ResourceLocation taczId = resolveTaczId(configuredId);
        if (taczId == null) return ItemStack.EMPTY;

        int safeCount = Math.max(1, count);
        if (TimelessAPI.getCommonGunIndex(taczId).isPresent()) {
            ItemStack gun = new ItemStack(ModItems.MODERN_KINETIC_GUN.get(), safeCount);
            if (gun.getItem() instanceof IGun iGun) {
                iGun.setGunId(gun, taczId);
            }
            return gun;
        }

        var ammoIndex = TimelessAPI.getCommonAmmoIndex(taczId);
        if (ammoIndex.isPresent()) {
            ItemStack ammo = AmmoItemBuilder.create().setId(taczId).setCount(safeCount).build();
            ammo.set(DataComponents.MAX_STACK_SIZE, ammoIndex.get().getStackSize());
            return ammo;
        }

        if (TimelessAPI.getCommonAttachmentIndex(taczId).isPresent()) {
            return AttachmentItemBuilder.create().setId(taczId).setCount(safeCount).build();
        }

        return ItemStack.EMPTY;
    }

    /** Декларативная сборка ствола: id, патроны, режим огня, дослан ли патрон, обвесы по слотам. */
    static ItemStack createGun(HolderLookup.Provider lookup, String gunIdStr, int ammo, String fireMode,
                               @Nullable Boolean ammoInBarrel, Map<String, String> attachments, int count) {
        ResourceLocation parsed = ResourceLocation.tryParse(gunIdStr);
        if (parsed == null) return ItemStack.EMPTY;
        ResourceLocation gunId = resolveTaczId(parsed);
        if (gunId == null || TimelessAPI.getCommonGunIndex(gunId).isEmpty()) {
            Pjmbasemod.LOGGER.warn("Warehouse: TACZ-ствол '{}' не найден.", gunIdStr);
            return ItemStack.EMPTY;
        }

        GunItemBuilder builder = GunItemBuilder.create()
                .setId(gunId)
                .setCount(Math.max(1, count))
                .setAmmoCount(Math.max(0, ammo));

        FireMode fm = parseFireMode(fireMode);
        if (fm != null) builder.setFireMode(fm);
        builder.setAmmoInBarrel(ammoInBarrel != null ? ammoInBarrel : ammo > 0);

        List<String> lockedSlots = new ArrayList<>();
        if (attachments != null) {
            for (Map.Entry<String, String> entry : attachments.entrySet()) {
                AttachmentType type = parseAttachmentType(entry.getKey());
                ResourceLocation attachmentId = ResourceLocation.tryParse(entry.getValue());
                if (type == null || type == AttachmentType.NONE || attachmentId == null) {
                    Pjmbasemod.LOGGER.warn("Warehouse: обвес '{}'='{}' для ствола '{}' пропущен (неизвестный слот или id).",
                            entry.getKey(), entry.getValue(), gunIdStr);
                    continue;
                }
                builder.putAttachment(type, attachmentId);
                lockedSlots.add(type.name());
            }
        }
        ItemStack gun = builder.build(lookup);
        // Обвесы, которые поставил мод, снять нельзя — см. AttachmentLockService.
        AttachmentLockService.lock(gun, lockedSlots);
        return gun;
    }

    /**
     * Считывает данные TACZ-ствола из стека в декларативную форму (для записи в конфиг командой additem).
     * Возвращает {@code null}, если стек — не ствол или GunId пустой/неизвестный.
     * Зеркально {@link #createGun}: читает gunId, патроны, режим огня, патрон в стволе и обвесы по слотам.
     */
    @Nullable
    static TaczCompat.CapturedGun captureGun(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IGun iGun)) return null;
        ResourceLocation gunId = iGun.getGunId(stack);
        if (gunId == null || gunId.equals(DefaultAssets.EMPTY_GUN_ID) || gunId.getPath().isBlank()) {
            return null;
        }

        int ammo = Math.max(0, iGun.getCurrentAmmoCount(stack));
        FireMode fm = iGun.getFireMode(stack);
        String fireMode = (fm == null || fm == FireMode.UNKNOWN) ? "" : fm.name();
        boolean ammoInBarrel = iGun.hasBulletInBarrel(stack);

        Map<String, String> attachments = new LinkedHashMap<>();
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            ResourceLocation attId = iGun.getAttachmentId(stack, type);
            if (attId == null || DefaultAssets.isEmptyAttachmentId(attId) || attId.getPath().isBlank()) continue;
            attachments.put(type.name().toLowerCase(Locale.ROOT), attId.toString());
        }

        return new TaczCompat.CapturedGun(gunId.toString(), ammo, fireMode, ammoInBarrel, attachments);
    }

    @Nullable
    private static FireMode parseFireMode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return FireMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private static AttachmentType parseAttachmentType(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return AttachmentType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean matches(ItemStack stack, ResourceLocation configuredId) {
        if (stack.isEmpty()) return false;
        ResourceLocation taczId = resolveTaczId(configuredId);
        if (taczId == null) return false;

        if (stack.getItem() instanceof IGun iGun && TimelessAPI.getCommonGunIndex(taczId).isPresent()) {
            return taczId.equals(iGun.getGunId(stack));
        }
        if (stack.getItem() instanceof IAmmo iAmmo && TimelessAPI.getCommonAmmoIndex(taczId).isPresent()) {
            return taczId.equals(iAmmo.getAmmoId(stack));
        }
        if (stack.getItem() instanceof IAttachment attachment && TimelessAPI.getCommonAttachmentIndex(taczId).isPresent()) {
            return taczId.equals(attachment.getAttachmentId(stack));
        }
        return false;
    }

    static boolean isGun(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof IGun;
    }

    /**
     * Тип ствола из индекса ганпака ({@code CommonGunIndex.getType()}): {@code pistol}, {@code smg},
     * {@code rifle}, {@code sniper}, {@code shotgun}, {@code rpg}, {@code mg}. Это произвольная
     * строка из JSON ганпака, а не enum: {@code GunTabType} задаёт лишь набор ванильных вкладок и
     * сопоставляется с этой строкой по имени ({@code AbstractGunItem.fillItemCategory}), поэтому
     * сторонний пак может объявить свой тип. Возвращает {@code null}, если стек — не ствол или
     * ганпак не загружен (индекса ещё нет).
     */
    @Nullable
    static String gunType(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IGun iGun)) return null;
        ResourceLocation gunId = iGun.getGunId(stack);
        if (gunId == null) return null;
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getType())
                .filter(type -> type != null && !type.isBlank())
                .map(type -> type.toLowerCase(Locale.ROOT))
                .orElse(null);
    }

    /**
     * Считывает реальный TACZ-id «простого» предмета — патрона ({@link IAmmo}) или обвеса ({@link IAttachment}).
     * Это предметы, у которых один базовый Item на все варианты, а конкретика хранится в NBT (как GunId у стволов).
     * Возвращает {@code null}, если стек — не патрон и не обвес, либо id пустой. Стволы тут не обрабатываются
     * (у них отдельный богатый захват {@link #captureGun}).
     */
    @Nullable
    static String captureSimpleTaczId(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.getItem() instanceof IAttachment iAttachment) {
            ResourceLocation id = iAttachment.getAttachmentId(stack);
            if (id != null && !DefaultAssets.isEmptyAttachmentId(id) && !id.getPath().isBlank()) {
                return id.toString();
            }
        }
        if (stack.getItem() instanceof IAmmo iAmmo) {
            ResourceLocation id = iAmmo.getAmmoId(stack);
            if (id != null && !DefaultAssets.EMPTY_AMMO_ID.equals(id) && !id.getPath().isBlank()) {
                return id.toString();
            }
        }
        return null;
    }

    @Nullable
    private static ResourceLocation resolveTaczId(ResourceLocation configuredId) {
        for (ResourceLocation candidate : candidates(configuredId)) {
            if (TimelessAPI.getCommonGunIndex(candidate).isPresent()
                    || TimelessAPI.getCommonAmmoIndex(candidate).isPresent()
                    || TimelessAPI.getCommonAttachmentIndex(candidate).isPresent()) {
                return candidate;
            }
        }
        return null;
    }

    private static List<ResourceLocation> candidates(ResourceLocation configuredId) {
        ResourceLocation alias = LEGACY_GUN_ALIASES.get(configuredId);
        ResourceLocation taczWithoutUnderscores = ResourceLocation.fromNamespaceAndPath(
                "tacz", configuredId.getPath().replace("_", ""));
        return alias == null
                ? List.of(configuredId, taczWithoutUnderscores)
                : List.of(configuredId, alias, taczWithoutUnderscores);
    }

    static List<String> allGunIds() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<ResourceLocation, CommonGunIndex> entry : TimelessAPI.getAllCommonGunIndex()) {
            result.add(entry.getKey().toString());
        }
        result.sort(String::compareTo);
        return result;
    }

    static List<String> allAttachmentIds() {
        List<String> result = new ArrayList<>();
        for (var entry : TimelessAPI.getAllCommonAttachmentIndex()) {
            result.add(entry.getKey().toString());
        }
        result.sort(String::compareTo);
        return result;
    }

    /** Слоты обвесов, которые ствол вообще принимает (нижний регистр имён {@link AttachmentType}). */
    static List<String> attachmentSlots(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return List.of();
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            List<AttachmentType> allowed = index.getGunData().getAllowAttachments();
            if (allowed == null) return List.<String>of();
            List<String> slots = new ArrayList<>();
            for (AttachmentType type : allowed) {
                if (type == AttachmentType.NONE) continue;
                slots.add(type.name().toLowerCase(Locale.ROOT));
            }
            return slots;
        }).orElse(List.of());
    }

    /**
     * Слот, в который ставится сам обвес (нижний регистр имени {@link AttachmentType} — та же
     * запись, что у {@link #attachmentSlots}); пусто — обвес ганпаку неизвестен.
     */
    static String attachmentType(String attachmentIdStr) {
        ResourceLocation attachmentId = ResourceLocation.tryParse(attachmentIdStr);
        if (attachmentId == null) return "";
        return TimelessAPI.getCommonAttachmentIndex(attachmentId)
                .map(index -> {
                    AttachmentType type = index.getType();
                    return type == null || type == AttachmentType.NONE
                            ? "" : type.name().toLowerCase(Locale.ROOT);
                }).orElse("");
    }

    static boolean attachmentFits(String gunIdStr, String attachmentIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        ResourceLocation attachmentId = ResourceLocation.tryParse(attachmentIdStr);
        if (gunId == null || attachmentId == null) return false;
        return AllowAttachmentTagMatcher.match(gunId, attachmentId);
    }

    /** Ёмкость магазина ствола; 0 — ствол неизвестен. */
    static int magazineSize(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return 0;
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getGunData().getAmmoAmount()).orElse(0);
    }

    /** TACZ-id патрона этого ствола; пусто — ствол неизвестен. */
    static String ammoId(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return "";
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> {
                    ResourceLocation ammo = index.getGunData().getAmmoId();
                    return ammo == null ? "" : ammo.toString();
                }).orElse("");
    }

    /** Режимы огня ствола в верхнем регистре (AUTO/SEMI/BURST). */
    static List<String> fireModes(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return List.of();
        return TimelessAPI.getCommonGunIndex(gunId).map(index -> {
            List<String> modes = new ArrayList<>();
            for (FireMode mode : index.getGunData().getFireModeSet()) {
                if (mode == null || mode == FireMode.UNKNOWN) continue;
                modes.add(mode.name());
            }
            return modes;
        }).orElse(List.of());
    }

    /** Тип ствола из ганпака (rifle/pistol/smg/...); пусто — неизвестен. */
    static String gunTypeById(String gunIdStr) {
        ResourceLocation gunId = ResourceLocation.tryParse(gunIdStr);
        if (gunId == null) return "";
        return TimelessAPI.getCommonGunIndex(gunId)
                .map(index -> index.getType() == null ? "" : index.getType().toLowerCase(Locale.ROOT))
                .orElse("");
    }
}
