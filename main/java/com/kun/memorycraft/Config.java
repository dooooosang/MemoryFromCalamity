package com.kun.memorycraft;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

// An example config class. This is not required, but it's a good idea to have one to keep your config organized.
// Demonstrates how to use Forge's config APIs
@Mod.EventBusSubscriber(modid = com.kun.memorycraft.MemoryCraftMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class Config
{
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    private static final ForgeConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("Whether to log the dirt block on common setup")
            .define("logDirtBlock", true);

    private static final ForgeConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("A magic number")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ForgeConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("What you want the introduction message to be for the magic number")
            .define("magicNumberIntroduction", "The magic number is... ");

    // a list of strings that are treated as resource locations for items
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("A list of items to log on common setup.")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), Config::validateItemName);

    private static final ForgeConfigSpec.IntValue ADRENALINE_BAR_X = BUILDER
            .comment("肾上腺素条在屏幕上的 X 坐标（左上角为原点，单位是 GUI 像素）")
            .defineInRange("adrenalineBarX", 10, 0, 10000);

    private static final ForgeConfigSpec.IntValue ADRENALINE_BAR_Y = BUILDER
            .comment("肾上腺素条在屏幕上的 Y 坐标")
            .defineInRange("adrenalineBarY", 12, 0, 10000);

    private static final ForgeConfigSpec.DoubleValue ADRENALINE_BAR_SCALE = BUILDER
            .comment("肾上腺素条的缩放比例：1.0 为原始大小，0.5 为一半")
            .defineInRange("adrenalineBarScale", 0.5D, 0.1D, 3.0D);

    private static final ForgeConfigSpec.DoubleValue ADRENALINE_DEBUG_MULTIPLIER = BUILDER
            .comment("调试用：玩家装备或手持核心宝石时的充能速度倍率（1.0 = 关闭加速）")
            .defineInRange("adrenalineCoreGemChargeMultiplier", 20.0D, 1.0D, 1000.0D);

    private static final ForgeConfigSpec.BooleanValue ADRENALINE_DEBUG_ALWAYS_CHARGE = BUILDER
            .comment("调试用：为 true 时无视「附近有 Boss」的条件，随时都能充能")
            .define("adrenalineDebugAlwaysCharge", false);

    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ADRENALINE_BOSS_ENTITIES = BUILDER
            .comment("额外的 Boss 实体列表（实体 ID，例如 minecraft:ender_dragon）。",
                    "列表里的生物一律视为 Boss，即使血量很低或不是敌对生物；",
                    "它们被加载时会写入 ForgeData 标记：memory_from_calamity:boss = true")
            .defineListAllowEmpty("adrenalineBossEntities", List.of(), Config::validateEntityName);

    // ---------------------------------------------------------------- 怒气条

    private static final ForgeConfigSpec.IntValue RAGE_BAR_X = BUILDER
            .comment("怒气条在屏幕上的 X 坐标")
            .defineInRange("rageBarX", 10, 0, 10000);

    private static final ForgeConfigSpec.IntValue RAGE_BAR_Y = BUILDER
            .comment("怒气条在屏幕上的 Y 坐标")
            .defineInRange("rageBarY", 34, 0, 10000);

    private static final ForgeConfigSpec.DoubleValue RAGE_BAR_SCALE = BUILDER
            .comment("怒气条的缩放比例")
            .defineInRange("rageBarScale", 0.5D, 0.1D, 3.0D);

    private static final ForgeConfigSpec.DoubleValue RAGE_FILL_RANGE = BUILDER
            .comment("怒气条感应的最大距离（格）：超出这个距离的敌人不提供充能")
            .defineInRange("rageFillRange", 32.0D, 4.0D, 128.0D);

    private static final ForgeConfigSpec.DoubleValue RAGE_FILL_PER_SECOND = BUILDER
            .comment("贴着敌人（距离 0）时每秒的充能量，上限 10000；按距离线性衰减到 0")
            .defineInRange("rageFillPerSecond", 1000.0D, 1.0D, 10000.0D);

    private static final ForgeConfigSpec.DoubleValue RAGE_BOSS_MULTIPLIER = BUILDER
            .comment("Boss 战中的充能倍率")
            .defineInRange("rageBossMultiplier", 3.0D, 1.0D, 20.0D);

    private static final ForgeConfigSpec.DoubleValue RAGE_DRAIN_PERCENT = BUILDER
            .comment("脱战时每秒流失的百分比（3.33 表示 30 秒从满到空）")
            .defineInRange("rageDrainPercentPerSecond", 3.33D, 0.1D, 100.0D);

    private static final ForgeConfigSpec.IntValue RAGE_OUT_OF_COMBAT_SECONDS = BUILDER
            .comment("多久没有敌人且没有造成伤害算脱战（秒）")
            .defineInRange("rageOutOfCombatSeconds", 10, 1, 600);

    private static final ForgeConfigSpec.DoubleValue RAGE_DAMAGE_BONUS = BUILDER
            .comment("怒气激活时的伤害加成百分比（35 表示 +35%）")
            .defineInRange("rageDamageBonusPercent", 35.0D, 0.0D, 1000.0D);

    private static final ForgeConfigSpec.IntValue RAGE_DURATION_SECONDS = BUILDER
            .comment("怒气增益持续时间（秒）")
            .defineInRange("rageDurationSeconds", 10, 1, 600);

    private static final ForgeConfigSpec.BooleanValue RAGE_DEBUG_INSTANT = BUILDER
            .comment("调试用：为 true 时怒气条始终保持满格")
            .define("rageDebugInstantFill", false);

    static final ForgeConfigSpec SPEC = BUILDER.build();

    public static boolean logDirtBlock;
    public static int magicNumber;
    public static String magicNumberIntroduction;
    public static Set<Item> items;
    /** 肾上腺素条 HUD 的位置与缩放 */
    public static int adrenalineBarX;
    public static int adrenalineBarY;
    public static double adrenalineBarScale;
    public static double adrenalineCoreGemChargeMultiplier;
    public static boolean adrenalineDebugAlwaysCharge;
    /** 配置里额外指定的 Boss 实体 ID */
    public static Set<ResourceLocation> adrenalineBossEntities;

    // 怒气条
    public static int rageBarX;
    public static int rageBarY;
    public static double rageBarScale;
    public static double rageFillRange;
    public static double rageFillPerSecond;
    public static double rageBossMultiplier;
    public static double rageDrainPercentPerSecond;
    public static int rageOutOfCombatSeconds;
    public static double rageDamageBonusPercent;
    public static int rageDurationSeconds;
    public static boolean rageDebugInstantFill;

    private static boolean validateItemName(final Object obj)
    {
        return obj instanceof final String itemName && ForgeRegistries.ITEMS.containsKey(ResourceLocation.tryParse(itemName));
    }

    private static boolean validateEntityName(final Object obj)
    {
        return obj instanceof final String entityName && ForgeRegistries.ENTITY_TYPES.containsKey(ResourceLocation.tryParse(entityName));
    }

    @SubscribeEvent
    static void onLoad(final ModConfigEvent event)
    {
        logDirtBlock = LOG_DIRT_BLOCK.get();
        magicNumber = MAGIC_NUMBER.get();
        magicNumberIntroduction = MAGIC_NUMBER_INTRODUCTION.get();
        adrenalineBarX = ADRENALINE_BAR_X.get();
        adrenalineBarY = ADRENALINE_BAR_Y.get();
        adrenalineBarScale = ADRENALINE_BAR_SCALE.get();
        adrenalineCoreGemChargeMultiplier = ADRENALINE_DEBUG_MULTIPLIER.get();
        adrenalineDebugAlwaysCharge = ADRENALINE_DEBUG_ALWAYS_CHARGE.get();
        adrenalineBossEntities = ADRENALINE_BOSS_ENTITIES.get().stream()
                .map(ResourceLocation::tryParse)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        rageBarX = RAGE_BAR_X.get();
        rageBarY = RAGE_BAR_Y.get();
        rageBarScale = RAGE_BAR_SCALE.get();
        rageFillRange = RAGE_FILL_RANGE.get();
        rageFillPerSecond = RAGE_FILL_PER_SECOND.get();
        rageBossMultiplier = RAGE_BOSS_MULTIPLIER.get();
        rageDrainPercentPerSecond = RAGE_DRAIN_PERCENT.get();
        rageOutOfCombatSeconds = RAGE_OUT_OF_COMBAT_SECONDS.get();
        rageDamageBonusPercent = RAGE_DAMAGE_BONUS.get();
        rageDurationSeconds = RAGE_DURATION_SECONDS.get();
        rageDebugInstantFill = RAGE_DEBUG_INSTANT.get();

        // convert the list of strings into a set of items
        items = ITEM_STRINGS.get().stream()
                .map(itemName -> ForgeRegistries.ITEMS.getValue(ResourceLocation.tryParse(itemName)))
                .collect(Collectors.toSet());
    }
}
