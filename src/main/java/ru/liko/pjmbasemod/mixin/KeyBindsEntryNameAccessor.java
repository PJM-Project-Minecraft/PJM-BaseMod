package ru.liko.pjmbasemod.mixin;

import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Даёт доступ к подписи строки списка клавиш — по ней фильтрует поиск
 * в {@link KeyBindsScreenSearchMixin}. У обоих типов строк поле называется
 * {@code name} и имеет тип {@link Component}, поэтому хватает одного аксессора
 * на две цели.
 */
@Mixin({KeyBindsList.CategoryEntry.class, KeyBindsList.KeyEntry.class})
public interface KeyBindsEntryNameAccessor {

    @Accessor("name")
    Component pjm$name();
}
