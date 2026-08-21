package ru.liko.pjmbasemod.client.role;

import java.util.Map;

import javax.annotation.Nullable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.role.CombatRole;

/** Единый клиентский реестр пиктограмм боевых ролей для меню и тактической карты. */
public final class CombatRoleIcons {

    private static final Map<CombatRole, RoleIcon> ICONS = Map.ofEntries(
            Map.entry(CombatRole.SQUAD_LEADER, icon("special_force", 16)),
            Map.entry(CombatRole.ASSAULT, icon("assault", 16)),
            Map.entry(CombatRole.RECON, icon("sniper", 16)),
            Map.entry(CombatRole.SUPPORT, icon("machine_gunner_icon", 16)),
            Map.entry(CombatRole.MEDIC, icon("medic", 16)),
            Map.entry(CombatRole.PILOT, icon("pilot_icon", 16)),
            Map.entry(CombatRole.CREW, icon("crew_icon", 16)),
            Map.entry(CombatRole.ENGINEER, icon("electronic_warfare_icon", 16)));

    private CombatRoleIcons() {}

    /** Рисует пиктограмму по центру квадрата и возвращает false, если для роли нет ресурса. */
    public static boolean draw(GuiGraphics graphics, @Nullable CombatRole role,
                               int x, int y, int boxSize) {
        RoleIcon icon = role == null ? null : ICONS.get(role);
        if (icon == null) return false;
        int drawSize = Math.min(boxSize, icon.sourceSize());
        int drawX = x + (boxSize - drawSize) / 2;
        int drawY = y + (boxSize - drawSize) / 2;
        graphics.blit(icon.texture(), drawX, drawY, 0, 0, drawSize, drawSize,
                icon.sourceSize(), icon.sourceSize());
        return true;
    }

    private static RoleIcon icon(String file, int sourceSize) {
        return new RoleIcon(ResourceLocation.fromNamespaceAndPath(Pjmbasemod.MODID,
                "textures/icon/" + file + ".png"), sourceSize);
    }

    private record RoleIcon(ResourceLocation texture, int sourceSize) {}
}
