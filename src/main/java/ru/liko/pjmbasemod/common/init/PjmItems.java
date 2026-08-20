package ru.liko.pjmbasemod.common.init;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import ru.liko.pjmbasemod.Pjmbasemod;
import ru.liko.pjmbasemod.common.garage.GarageType;
import ru.liko.pjmbasemod.common.item.AmmoBagItem;
import ru.liko.pjmbasemod.common.item.MedkitItem;
import ru.liko.pjmbasemod.common.item.NotebookItem;
import ru.liko.pjmbasemod.common.item.RemkaItem;

public final class PjmItems {

    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, Pjmbasemod.MODID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Pjmbasemod.MODID);

    // Ноутбук-терминал наземного гаража.
    public static final DeferredHolder<Item, Item> NOTEBOOK =
            ITEMS.register("notebook", () -> new NotebookItem(new Item.Properties().stacksTo(16), GarageType.GROUND));
    // Ноутбук-терминал авиационного гаража.
    public static final DeferredHolder<Item, Item> NOTEBOOK_AIR =
            ITEMS.register("notebook_air", () -> new NotebookItem(new Item.Properties().stacksTo(16), GarageType.AVIATION));

    // Ремонтная станция «Ремка» — чинит технику своей фракции в радиусе.
    public static final DeferredHolder<Item, Item> REMKA =
            ITEMS.register("remka", () -> new RemkaItem(new Item.Properties().stacksTo(16)));

    /** Переносимая точка снабжения на пять успешных пополнений. */
    public static final DeferredHolder<Item, AmmoBagItem> AMMO_BAG =
            ITEMS.register("ammo_bag", () -> new AmmoBagItem(new Item.Properties()));

    /** Аптечка роли медика для непрерывного лечения себя и союзников. */
    public static final DeferredHolder<Item, MedkitItem> MEDKIT =
            ITEMS.register("medkit", () -> new MedkitItem(new Item.Properties()));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB =
            TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.pjmbasemod"))
                    .icon(() -> NOTEBOOK.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(NOTEBOOK.get());
                        output.accept(NOTEBOOK_AIR.get());
                        output.accept(REMKA.get());
                        output.accept(AMMO_BAG.get());
                        output.accept(MEDKIT.get());
                    })
                    .build());

    private PjmItems() {}

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        TABS.register(modBus);
    }
}
