package com.kun.memorycraft.item;

import com.kun.memorycraft.effect.ModEffects;
import com.kun.memorycraft.util.ModUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * leg_hero 食物：吃下后获得 1 级、持续 10 分钟的 leg_hero 效果（攻击伤害 +4）。
 *
 * <p>食物属性写在这个类的构造器里，{@link ModItems} 只负责注册，
 * 与 CoreGemItem 的做法保持一致。</p>
 */
public class LegHeroItem extends Item {

    /** 效果持续时间：10 分钟 = 600 秒 = 12000 tick */
    private static final int EFFECT_DURATION_TICKS = 20 * 60 * 10;
    /** 效果等级：amplifier 0 即游戏内显示的「I」 */
    private static final int EFFECT_AMPLIFIER = 0;

    public LegHeroItem(Properties properties) {
        super(properties.food(createFoodProperties()));
    }

    private static FoodProperties createFoodProperties() {
        return new FoodProperties.Builder()
                .nutrition(4)
                .alwaysEat()
                .saturationMod(0.4F)
                .effect(() -> new MobEffectInstance(ModEffects.LEG_HERO.get(),
                        EFFECT_DURATION_TICKS, EFFECT_AMPLIFIER), 1.0F)
                .build();
    }

    /**
     * 物品提示框（tooltip）里的描述文字。
     *
     * <p>每一行对应一次 {@code tooltip.add(...)}，用 {@code translatable} 而不是
     * {@code literal}，这样 lang 文件里可以翻译，切换语言时会跟着变。</p>
     */
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        if (ModUtils.isShiftDown(level)) {
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.leg_hero.1").withStyle(ChatFormatting.WHITE));
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.leg_hero.2").withStyle(ChatFormatting.BLUE));
        } else {
            ModUtils.addShiftHint(tooltip);
        }
    }
}
