package ru.liko.pjmbasemod.mixin;

import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Строка поиска в ванильном экране «Управление → Назначение клавиш»: у мода много
 * своих биндов, и листать общий список неудобно.
 *
 * <p>Поле кладётся в правую часть шапки экрана ({@code layout.addToHeader}), поэтому
 * заголовок остаётся по центру, а регистрацию виджета делает сам {@code OptionsSubScreen.init}.
 * Фильтр правит живой список строк {@code keyBindsList.children()}: заголовок категории
 * остаётся, если совпал он сам либо хоть одна его клавиша. Полный список строк снимается
 * при построении экрана, так что сброс поиска возвращает всё как было.</p>
 */
@Mixin(KeyBindsScreen.class)
public abstract class KeyBindsScreenSearchMixin {

    @Shadow private KeyBindsList keyBindsList;

    /** Все строки списка до фильтрации (в исходном порядке, с заголовками категорий). */
    @Unique private List<KeyBindsList.Entry> pjm$allEntries = List.of();
    /** Запрос переживает re-init экрана при ресайзе окна. */
    @Unique private String pjm$query = "";

    @Inject(method = "addContents", at = @At("TAIL"))
    private void pjm$addSearchBox(CallbackInfo ci) {
        KeyBindsScreen self = (KeyBindsScreen) (Object) this;
        this.pjm$allEntries = List.copyOf(this.keyBindsList.children());

        EditBox box = new EditBox(Minecraft.getInstance().font, 0, 0, 120, 18,
                Component.translatable("gui.pjmbasemod.keybinds.search"));
        box.setMaxLength(64);
        box.setHint(Component.translatable("gui.pjmbasemod.keybinds.search"));
        box.setResponder(this::pjm$applyFilter);
        self.layout.addToHeader(box, s -> s.alignHorizontallyRight().paddingRight(10));
        box.setValue(this.pjm$query);
    }

    @Unique
    private void pjm$applyFilter(String query) {
        this.pjm$query = query;
        String needle = query.trim().toLowerCase(Locale.ROOT);

        List<KeyBindsList.Entry> live = this.keyBindsList.children();
        live.clear();
        if (needle.isEmpty()) {
            live.addAll(this.pjm$allEntries);
        } else {
            KeyBindsList.Entry category = null;
            boolean categoryMatched = false;
            for (KeyBindsList.Entry entry : this.pjm$allEntries) {
                if (entry instanceof KeyBindsList.CategoryEntry) {
                    category = entry;
                    categoryMatched = pjm$matches(entry, needle);
                    continue;
                }
                if (!categoryMatched && !pjm$matches(entry, needle)) continue;
                if (category != null) {
                    live.add(category);
                    category = null;
                }
                live.add(entry);
            }
        }
        this.keyBindsList.setScrollAmount(0.0);
    }

    @Unique
    private static boolean pjm$matches(KeyBindsList.Entry entry, String needle) {
        return entry instanceof KeyBindsEntryNameAccessor named
                && named.pjm$name().getString().toLowerCase(Locale.ROOT).contains(needle);
    }
}
