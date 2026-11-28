package com.kun.memorycraft.util;

import com.kun.memorycraft.item.ModItems;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import top.theillusivec4.curios.api.CuriosApi;

import javax.annotation.Nullable;
import java.util.List;

/**
 * 通用工具集合：饰品判定、冲刺、提示框。
 *
 * <p>这些方法都很短、互不依赖，单独建类只会让目录散成一片，
 * 所以合并成一个 {@code ModUtils}。</p>
 */
public final class ModUtils {

    /** 「按住 Shift」提示行的翻译键 */
    public static final String HOLD_SHIFT_KEY = "tooltip.memory_from_calamity.hold_shift";

    private ModUtils() {
    }

    // ============================================================ 饰品

    /**
     * 判断实体是否在任意一个饰品栏里装备了指定物品。
     *
     * <p>饰品数据挂在实体能力（capability）上，没装 Curios 或实体不支持时
     * {@link CuriosApi#getCuriosInventory(LivingEntity)} 返回空的 LazyOptional，
     * 所以用 {@code map(...).orElse(false)} 兜底。</p>
     */
    public static boolean isEquipped(LivingEntity entity, Item item) {
        return CuriosApi.getCuriosInventory(entity)
                .map(handler -> handler.isEquipped(item))
                .orElse(false);
    }

    /** 是否装备了核心宝石 */
    public static boolean hasCoreGemEquipped(LivingEntity entity) {
        return isEquipped(entity, ModItems.Core_Gem.get());
    }

    // ============================================================ 冲刺

    /**
     * 给玩家一个朝视线水平方向的瞬时速度。
     *
     * @param speed  水平速度，约等于每 tick 移动的格数
     * @param upward 向上分量，0 表示纯水平
     */
    public static void dashForward(Player player, double speed, double upward) {
        // getLookAngle() 是包含俯仰角的单位向量，这里只取水平分量，
        // 保证低头看地时也不会往地里冲。
        Vec3 look = player.getLookAngle();
        Vec3 forward = new Vec3(look.x, 0.0D, look.z);

        // 视线接近垂直（水平分量几乎为 0）时，normalize 会得到 NaN，
        // 这种极端情况退化成「身体朝向」
        if (forward.lengthSqr() < 1.0E-4D) {
            forward = player.getForward();
        }
        forward = forward.normalize().scale(speed);

        player.setDeltaMovement(forward.x, upward, forward.z);
        // 关键：服务端改了速度后必须标记 hurtMarked，
        // 否则客户端不会收到速度包，玩家看起来没动（下一 tick 就被自己的移动包覆盖）。
        player.hurtMarked = true;
    }

    /** 当前状态下能否冲刺（骑乘、滑翔、旁观、死亡时都不行） */
    public static boolean canDash(Player player) {
        return player.isAlive()
                && !player.isPassenger()
                && !player.isFallFlying()
                && !player.isSpectator();
    }

    // ============================================================ 提示框

    /**
     * 玩家是否按住了 Shift。
     *
     * <p>{@link Screen#hasShiftDown()} 是客户端类，所以先确认在客户端——
     * 提示框本来就只在客户端构建，这个判断只是双重保险。</p>
     */
    public static boolean isShiftDown(@Nullable Level level) {
        return level != null && level.isClientSide && Screen.hasShiftDown();
    }

    /** 追加「按住 Shift 查看详情」的提示 */
    public static void addShiftHint(List<Component> tooltip) {
        tooltip.add(Component.literal(" "));
        tooltip.add(Component.translatable(HOLD_SHIFT_KEY).withStyle(ChatFormatting.GRAY));
    }
}
