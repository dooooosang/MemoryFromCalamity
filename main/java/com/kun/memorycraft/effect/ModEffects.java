package com.kun.memorycraft.effect;

import com.kun.memorycraft.MemoryCraftMod;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 状态效果的注册中心，以及本模组自己实现的效果类。
 *
 * <p>效果不多时把「注册」和「效果实现」放在同一个文件里，避免每个效果单独建一个类、
 * 到处散落。</p>
 */
public class ModEffects {

    public static final DeferredRegister<MobEffect> MOB_EFFECTS =
            DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, MemoryCraftMod.MOD_ID);

    public static final RegistryObject<MobEffect> LEG_HERO =
            MOB_EFFECTS.register("leg_hero", LegHeroEffect::new);

    public static final RegistryObject<MobEffect> ADRENALINE =
            MOB_EFFECTS.register("adrenaline", AdrenalineEffect::new);

    public static final RegistryObject<MobEffect> RAGE =
            MOB_EFFECTS.register("rage", RageEffect::new);

    public static void register(IEventBus eventBus) {
        MOB_EFFECTS.register(eventBus);
    }

    /**
     * 怒气效果：同样是「增益生效中」的标记与倒计时。
     *
     * <p>+35% 伤害由 {@code RageEvents} 在伤害结算时乘 1.35。</p>
     */
    public static class RageEffect extends MobEffect {

        /** 计时器颜色：橙红 */
        private static final int COLOR = 0xE0432A;

        public RageEffect() {
            super(MobEffectCategory.BENEFICIAL, COLOR);
        }
    }

    /**
     * 肾上腺素效果：只作为「增益生效中」的标记与倒计时。
     *
     * <p>伤害加成不写在这里的属性修饰符上，而是由
     * {@code AdrenalineEvents} 在伤害结算时乘 2.5 —— 因为需要「乘性、最后应用」，
     * 属性修饰符做不到这个语义。</p>
     */
    public static class AdrenalineEffect extends MobEffect {

        /** 计时器颜色：红橙 */
        private static final int COLOR = 0xE0452F;

        public AdrenalineEffect() {
            super(MobEffectCategory.BENEFICIAL, COLOR);
        }
    }

    /**
     * leg_hero 效果：生效期间攻击伤害 +4。
     *
     * <p>效果自带的属性修饰符由原版机制自动挂载/移除，不需要额外监听事件。
     * 数值按「点数」叠加（{@link AttributeModifier.Operation#ADDITION}），
     * 想改成百分比就把运算方式换成 {@code MULTIPLY_TOTAL}、数值写成比例。</p>
     */
    public static class LegHeroEffect extends MobEffect {

        /** 攻击伤害加成点数：+4 */
        private static final double ATTACK_DAMAGE_BONUS = 4.0D;
        /** 修饰符 UUID：同一个效果实例内部唯一即可，写成常量便于排查 */
        private static final String MODIFIER_UUID = "2f7a9c34-5b1e-4d68-9a02-7c4e1b8f6d35";

        public LegHeroEffect() {
            // 正面效果，颜色用于图标粒子/边框
            super(MobEffectCategory.BENEFICIAL, 0xE8C22A);

            addAttributeModifier(Attributes.ATTACK_DAMAGE,
                    MODIFIER_UUID,
                    ATTACK_DAMAGE_BONUS,
                    AttributeModifier.Operation.ADDITION);
        }
    }
}
