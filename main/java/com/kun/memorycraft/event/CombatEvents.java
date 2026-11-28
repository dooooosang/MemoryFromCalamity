package com.kun.memorycraft.event;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.entity.BeamEntity;
import com.kun.memorycraft.item.ModItems;
import com.kun.memorycraft.util.ModUtils;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 核心宝石的战斗效果集合。
 *
 * <ul>
 *   <li>蓄力完毕的左键 → 向前扇形射出三道光束（由客户端发包触发）</li>
 *   <li>佩戴者免疫中毒；自身造成的伤害会给目标挂中毒</li>
 *   <li>攻击中毒目标时本次伤害 ×1.5</li>
 * </ul>
 *
 * <p>光束本身的行为（穿透生物、不能穿墙、伤害等于攻击力）在 {@link BeamEntity#fire} 里，
 * 这里只负责「什么时候射、射几道、朝哪射」。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID)
public class CombatEvents {

    // ------------------------------------------------------------ 齐射

    /** 一次发射的光束数量 */
    private static final int BEAM_COUNT = 3;
    /** 扇形总张角（度），3 道光束时即每道相隔 10 度 */
    private static final double TOTAL_SPREAD_DEGREES = 20.0D;
    /** 齐射射程（格） */
    private static final double VOLLEY_RANGE = 20.0D;

    /** 蓄力阈值：0.9 与原版暴击判定一致，客户端和服务端共用 */
    public static final float FULL_CHARGE_THRESHOLD = 0.9F;

    /** 攻击速度为 0 时的兜底冷却；正常情况由 {@link #cooldownTicks(Player)} 按攻速算 */
    private static final int FALLBACK_COOLDOWN_TICKS = 20;

    // ------------------------------------------------------------ 中毒

    /** 攻击附加中毒的持续时间：5 秒 */
    private static final int POISON_DURATION_TICKS = 20 * 5;
    /** 中毒等级：0 即「中毒 I」 */
    private static final int POISON_AMPLIFIER = 0;
    /** 攻击中毒目标时的伤害倍率：1.5 = +50% */
    private static final float POISONED_DAMAGE_MULTIPLIER = 1.5F;

    // ============================================================ 齐射

    /**
     * 服务端入口：客户端发来「按下左键」的包后调用。
     *
     * <p>客户端说什么都不算数，装备状态、蓄力比例、冷却全部在这里重新校验。</p>
     */
    public static void tryFireBeams(Player player) {
        if (player.level().isClientSide()) {
            return;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }
        // 蓄力不足不发射
        if (player.getAttackStrengthScale(0.5F) < FULL_CHARGE_THRESHOLD) {
            return;
        }
        // 必须装备核心宝石
        if (!ModUtils.hasCoreGemEquipped(player)) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(ModItems.Core_Gem.get())) {
            return;
        }

        player.getCooldowns().addCooldown(ModItems.Core_Gem.get(), cooldownTicks(player));
        fireVolley(player);
    }

    /**
     * 冷却 tick 数 = 打满一次蓄力所需的 tick 数。
     *
     * <p>攻击速度属性表示「每秒能完成几次蓄力」，所以一次蓄力耗时 {@code 20 / 攻击速度}
     * 个 tick（20 tick = 1 秒）。用 {@code Math.ceil} 是宁可多等不到 1 tick，
     * 也不能在蓄力还差一点时放技能；{@code Math.max(1, ...)} 防止攻速极高时算出 0。</p>
     */
    private static int cooldownTicks(Player player) {
        double attackSpeed = player.getAttributeValue(Attributes.ATTACK_SPEED);
        if (attackSpeed <= 0.0D) {
            return FALLBACK_COOLDOWN_TICKS;
        }
        return Math.max(1, (int) Math.ceil(20.0D / attackSpeed));
    }

    /** 朝视线方向扇形发射 {@link #BEAM_COUNT} 道光束 */
    private static void fireVolley(Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();

        // 把 -TOTAL/2 到 +TOTAL/2 平均分成 BEAM_COUNT 份
        double step = BEAM_COUNT > 1 ? TOTAL_SPREAD_DEGREES / (BEAM_COUNT - 1) : 0.0D;
        double startAngle = -TOTAL_SPREAD_DEGREES / 2.0D;

        for (int i = 0; i < BEAM_COUNT; i++) {
            // yRot 是绕 Y 轴旋转（弧度），正好用来做水平扇形
            Vec3 direction = look.yRot((float) Math.toRadians(startAngle + step * i));
            BeamEntity.fire(player, eye, direction, VOLLEY_RANGE);
        }

        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.4F);
    }

    // ============================================================ 中毒

    /**
     * 佩戴者免疫中毒的新效果。
     *
     * <p>Forge 把这段逻辑插在 {@code LivingEntity#canBeAffected} 的最前面：
     * 只要事件结果不是 DEFAULT，就用它直接决定返回值（DENY → 返回 false），
     * 后面的原版判断和效果添加全部被跳过。已有的中毒由
     * {@code CoreGemItem#curioTick} 每 tick 清除。</p>
     */
    @SubscribeEvent
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (event.getEffectInstance().getEffect() != MobEffects.POISON) {
            return;
        }
        if (!ModUtils.hasCoreGemEquipped(event.getEntity())) {
            return;
        }
        event.setResult(Event.Result.DENY);
    }

    /**
     * 附毒 + 对中毒目标增伤。
     *
     * <p>为什么用 {@link LivingHurtEvent} 而不是 {@code AttackEntityEvent}：后者只在
     * 「近战命中实体」时触发，光束走的是 {@code hurt} 这条通用路径，不经过它。
     * 而 {@code LivingHurtEvent} 是所有伤害都必经的结算入口。</p>
     *
     * <p>Forge 把 {@code onLivingHurt} 插在 {@code actuallyHurt} 的第一行（护甲减伤之前）。
     * 护甲按比例乘算，所以放大后的伤害同样被按比例削减，最终掉血正好 1.5 倍。</p>
     *
     * <p>先上毒、再判定加成，所以「把目标打中毒的那一击」本身就能吃到 +50%。
     * 这也是「伤害增加」而不是「攻击伤害属性增加」——不碰 {@code ATTACK_DAMAGE}，
     * 物品提示里的攻击力不会变。</p>
     */
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        LivingEntity target = event.getEntity();
        // getEntity 是伤害归属者：近战/光束都是玩家本体
        if (!(event.getSource().getEntity() instanceof Player player)) {
            return;
        }
        if (target == player) {
            return;
        }
        if (!ModUtils.hasCoreGemEquipped(player)) {
            return;
        }

        // 1. 上毒。目标已有更强或更长的毒时，原版 update 会保留更强的那个
        target.addEffect(new MobEffectInstance(MobEffects.POISON,
                POISON_DURATION_TICKS, POISON_AMPLIFIER));

        // 2. 增伤。亡灵免疫毒，addEffect 会失败，hasEffect 仍是 false，自然没有加成
        if (target.hasEffect(MobEffects.POISON)) {
            event.setAmount(event.getAmount() * POISONED_DAMAGE_MULTIPLIER);
        }
    }
}
