package com.kun.memorycraft.item;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.block.ModBlocks;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 物品与创造模式标签页的注册中心。
 *
 * <p>物品的属性（堆叠数、食物、提示文字等）都在各自的物品类里设置，
 * 这里只负责「注册」和「放进哪个创造页」。</p>
 */
public class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, MemoryCraftMod.MOD_ID);

    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MemoryCraftMod.MOD_ID);

    // ---------------------------------------------------------------- 物品

    public static final RegistryObject<Item> SILVER_INGOT =
            ITEMS.register("silver_ingot", () -> new Item(new Item.Properties()));

    public static final RegistryObject<Item> Raw_Silver =
            ITEMS.register("raw_silver", () -> new Item(new Item.Properties()));

    public static final RegistryObject<Item> Core_Gem =
            ITEMS.register("material/core_gem", () -> new CoreGemItem(new Item.Properties()));

    public static final RegistryObject<Item> LEG_HERO =
            ITEMS.register("leg_hero", () -> new LegHeroItem(new Item.Properties()));

    // ---------------------------------------------------------------- 创造页

    public static final RegistryObject<CreativeModeTab> MemoryCraft_Tab =
            CREATIVE_MODE_TABS.register("memory_from_calamity_tab", () -> CreativeModeTab.builder()
                    .icon(() -> new ItemStack(ModBlocks.SILVER_ORE.get()))
                    .title(Component.translatable("itemGroup.memory_from_calamity_tab"))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.Raw_Silver.get());
                        output.accept(ModItems.SILVER_INGOT.get());
                        output.accept(ModBlocks.SILVER_ORE.get());
                        output.accept(ModItems.LEG_HERO.get());
                        output.accept(ModItems.Core_Gem.get());
                    }).build());

    public static final RegistryObject<CreativeModeTab> MATERIAL =
            CREATIVE_MODE_TABS.register("material", () -> CreativeModeTab.builder()
                    .icon(() -> new ItemStack(ModItems.Raw_Silver.get()))
                    .title(Component.translatable("itemGroup.material"))
                    .displayItems((parameters, output) -> {
                        output.accept(Items.DIAMOND);
                        output.accept(Items.IRON_INGOT);
                        output.accept(Items.NETHERITE_INGOT);
                    }).withTabsBefore(MemoryCraft_Tab.getKey()).build());

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
        CREATIVE_MODE_TABS.register(eventBus);
    }
}
