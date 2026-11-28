package com.kun.memorycraft.event;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.item.ModItems;
import com.kun.memorycraft.util.ModUtils;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 冲刺相关的行为。
 *
 * <ul>
 *   <li>手持铁锭右键：原版物品没法覆写 {@code use}，所以用
 *       {@link PlayerInteractEvent.RightClickItem} 拦截</li>
 *   <li>按 V 键：客户端发包 → 服务端调用 {@link #tryDash(Player)}</li>
 * </ul>
 *
 * <p>两个入口共用 {@code ModUtils.dashForward} 的速度计算。
 * {@code @Mod.EventBusSubscriber} 不写 bus 时默认挂在游戏事件总线上。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID)
public class DashEvents {

    // ---- 铁锭右键冲刺 ----

    /** 冲刺速度：约等于每 tick 移动的格数，摩擦力会让实际距离远小于这个数 */
    private static final double INGOT_SPEED = 1.6D;
    /** 向上分量，0 表示纯水平 */
    private static final double INGOT_UPWARD = 0.25D;
    /** 冷却（tick）：20 tick = 1 秒，同时会在物品栏上显示灰色冷却遮罩 */
    private static final int INGOT_COOLDOWN_TICKS = 20;

    // ---- V 键冲刺 ----

    /** 小冲刺的水平速度 */
    private static final double KEY_SPEED = 2.0D;
    /** 小冲刺的向上分量 */
    private static final double KEY_UPWARD = 0.1D;
    /** 冷却（tick）：20 tick = 1 秒 */
    private static final int KEY_COOLDOWN_TICKS = 20;

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        // 只响应主手，避免副手也拿铁锭时触发两次
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (!event.getItemStack().is(Items.IRON_INGOT)) {
            return;
        }

        Player player = event.getEntity();

        // 只在服务端执行：客户端会在收到速度同步包后自己表现，
        // 两边都执行会导致冲刺速度翻倍。
        if (player.level().isClientSide()) {
            return;
        }
        if (!ModUtils.canDash(player)) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(Items.IRON_INGOT)) {
            return;
        }

        player.getCooldowns().addCooldown(Items.IRON_INGOT, INGOT_COOLDOWN_TICKS);
        ModUtils.dashForward(player, INGOT_SPEED, INGOT_UPWARD);

        player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.8F, 1.4F);
    }

    /**
     * 按键冲刺的服务端处理：校验能否冲刺、是否装备核心宝石、冷却是否好了。
     *
     * <p>校验全在服务端，客户端只能「请求」，所以改客户端也刷不出没装备宝石的冲刺。</p>
     */
    public static void tryDash(Player player) {
        if (!ModUtils.canDash(player)) {
            return;
        }
        if (!ModUtils.hasCoreGemEquipped(player)) {
            return;
        }
        // 借用核心宝石的物品冷却，顺便能在物品栏上看到冷却反馈
        if (player.getCooldowns().isOnCooldown(ModItems.Core_Gem.get())) {
            return;
        }

        player.getCooldowns().addCooldown(ModItems.Core_Gem.get(), KEY_COOLDOWN_TICKS);
        ModUtils.dashForward(player, KEY_SPEED, KEY_UPWARD);

        player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 0.6F, 1.6F);
    }
}
