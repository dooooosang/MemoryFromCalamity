package com.kun.memorycraft.event;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.entity.BeamEntity;
import com.kun.memorycraft.item.ModItems;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 手持银锭右键：从眼睛位置射出一道光束。
 *
 * <p>命中判定、穿透、伤害、视觉实体全部在 {@link BeamEntity#fire} 里完成，
 * 这里只负责「什么时候允许射」和音效。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID)
public class BeamEvents {

    /** 最大射程（格） */
    private static final double RANGE = 24.0D;
    /** 冷却（tick），防止右键连点刷伤害 */
    private static final int COOLDOWN_TICKS = 10;

    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (!event.getItemStack().is(ModItems.SILVER_INGOT.get())) {
            return;
        }

        Player player = event.getEntity();
        // 只在服务端结算，客户端会因为同步包自己看到光束
        if (player.level().isClientSide()) {
            return;
        }
        if (player.isSpectator()) {
            return;
        }
        if (player.getCooldowns().isOnCooldown(ModItems.SILVER_INGOT.get())) {
            return;
        }
        player.getCooldowns().addCooldown(ModItems.SILVER_INGOT.get(), COOLDOWN_TICKS);

        BeamEntity.fire(player, player.getEyePosition(), player.getLookAngle(), RANGE);

        player.swing(InteractionHand.MAIN_HAND, true);
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.6F, 1.6F);
    }
}
