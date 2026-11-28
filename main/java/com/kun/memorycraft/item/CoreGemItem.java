package com.kun.memorycraft.item;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import com.kun.memorycraft.client.ClientSetup;
import com.kun.memorycraft.util.ModUtils;
import com.kun.memorycraft.util.TextUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * 核心宝石：装备到饰品栏时提供属性加成。
 *
 * <ul>
 *   <li>攻击伤害 +25%（基于总值的百分比加成）</li>
 *   <li>护甲 +10</li>
 *   <li>护甲韧性 +5</li>
 *   <li>佩戴期间免疫中毒（新中毒在应用阶段被拒绝，已有的每 tick 清除）</li>
 * </ul>
 *
 * <p>加成只在装备时生效，取下后自动移除。Curios 传入的 {@code uuid} 是「该槽位实例」唯一的，
 * 因此同一个物品装在两个槽位不会互相冲突；三个属性复用同一个 UUID 是安全的，
 * 因为 UUID 的唯一性只在单个属性内部校验。</p>
 */
public class CoreGemItem extends Item implements ICurioItem {

    /** 攻击伤害加成比例：0.25 = +25% */
    private static final double ATTACK_DAMAGE_BONUS = 0.25D;
    /** 护甲加成点数 */
    private static final double ARMOR_BONUS = 10.0D;
    /** 护甲韧性加成点数 */
    private static final double ARMOR_TOUGHNESS_BONUS = 5.0D;

    public CoreGemItem(Properties properties) {
        // 所有核心宝石专属的属性集中在这里：不可堆叠
        super(properties.stacksTo(1));
    }

    /**
     * 允许手持右键直接装备到第一个可用槽位。
     * 默认实现返回 false，只能从饰品界面拖进去。
     *
     * <p>以前这是一个单独基类 {@code CurioItem} 的职责，因为只有这一个饰品，
     * 直接写进物品类里，少一个文件。</p>
     */
    @Override
    public boolean canEquipFromUse(SlotContext slotContext, ItemStack stack) {
        return true;
    }

    /**
     * 物品名称改成炫彩动态文本。
     *
     * <p>提示框里的名字来自 {@code ItemStack#getHoverName()}：玩家没有用铁砧改过名时
     * 它会调用这里，所以覆写 {@code getName} 之后，提示框、物品展示框、聊天栏里的名字都会变。</p>
     *
     * <p>先取「正常翻译后的字符串」再逐字上色，这样名字仍然受语言文件控制；
     * 如果直接返回 {@code Component.translatable(...)} 就没法逐字改颜色。</p>
     */
    @Override
    public Component getName(ItemStack stack) {
        String name = Component.translatable(this.getDescriptionId(stack)).getString();
        return TextUtils.rainbow(name);
    }

    /**
     * 在提示框里追加描述行。
     *
     * <p>写法和 LegHeroItem 保持一致：一行一次 {@code tooltip.add}，
     * 各自指定颜色，内容由语言文件里的 {@code tooltip.memory_from_calamity.core_gem.N} 决定。</p>
     */
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        if (ModUtils.isShiftDown(level)) {
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.core_gem.1").withStyle(ChatFormatting.LIGHT_PURPLE));
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.core_gem.2",
                    ClientSetup.getDashKeyName()).withStyle(ChatFormatting.LIGHT_PURPLE));
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.core_gem.3").withStyle(ChatFormatting.LIGHT_PURPLE));
            tooltip.add(Component.translatable("tooltip.memory_from_calamity.core_gem.5").withStyle(ChatFormatting.LIGHT_PURPLE));
        } else {
            String FirstTooltip = Component.translatable("tooltip.memory_from_calamity.core_gem.4").getString();
            tooltip.add(TextUtils.rainbow(FirstTooltip));
            ModUtils.addShiftHint(tooltip);
        }
    }

    @Override
    public Multimap<Attribute, AttributeModifier> getAttributeModifiers(SlotContext slotContext,
                                                                       UUID uuid,
                                                                       ItemStack stack) {
        ImmutableMultimap.Builder<Attribute, AttributeModifier> builder = ImmutableMultimap.builder();

        // MULTIPLY_TOTAL：在最终值上乘算，即 +25%
        builder.put(Attributes.ATTACK_DAMAGE, new AttributeModifier(
                uuid, "memory_from_calamity:core_gem_attack_damage",
                ATTACK_DAMAGE_BONUS, AttributeModifier.Operation.MULTIPLY_TOTAL));

        // ADDITION：直接加点数
        builder.put(Attributes.ARMOR, new AttributeModifier(
                uuid, "memory_from_calamity:core_gem_armor",
                ARMOR_BONUS, AttributeModifier.Operation.ADDITION));

        builder.put(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(
                uuid, "memory_from_calamity:core_gem_armor_toughness",
                ARMOR_TOUGHNESS_BONUS, AttributeModifier.Operation.ADDITION));

        return builder.build();
    }

    /**
     * 装备期间每 tick 调用（Curios 的 {@code LivingEvent.LivingTickEvent} 里逐个槽位触发，
     * 客户端和服务端都会调用）。
     *
     * <p>这里只做「清除已有中毒」。新的中毒由
     * {@code CombatEvents} 在 {@code MobEffectEvent.Applicable} 阶段直接拒绝，不会加到身上。</p>
     *
     * <p>为什么不监听装备事件一次性清除：{@code curioTick} 能同时覆盖
     * 「装备前就已经中毒」和「其他模组强制加毒（forceAddEffect）绕过拒绝」两种情况。</p>
     */
    @Override
    public void curioTick(SlotContext slotContext, ItemStack stack) {
        LivingEntity entity = slotContext.entity();
        if (entity == null || entity.level().isClientSide()) {
            return;
        }
        // hasEffect 只是一次哈希查找，没中毒时开销可以忽略
        if (entity.hasEffect(MobEffects.POISON)) {
            entity.removeEffect(MobEffects.POISON);
        }
    }
}
