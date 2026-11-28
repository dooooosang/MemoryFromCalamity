package com.kun.memorycraft.client;

import com.kun.memorycraft.Config;
import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.effect.ModEffects;
import com.kun.memorycraft.event.AdrenalineEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 肾上腺素槽的 HUD。
 *
 * <p>三张贴图：</p>
 * <ul>
 *   <li>{@code gui/adrenaline_bar.png}（104×32）：外框、装饰和空槽</li>
 *   <li>{@code gui/adrenaline_fill.png}（80×6）：从「充满」素材里裁出的填充段</li>
 *   <li>{@code gui/adrenaline_full_anim.png}（154×680）：10 帧充满动画</li>
 * </ul>
 *
 * <p>三种状态：</p>
 * <ul>
 *   <li>充能中：底图 + 按比例裁剪的填充</li>
 *   <li>已充满：播放一遍动画，播完停在最后一帧</li>
 *   <li>激活中：填充反向排空（5 秒），条轻微抖动，不改颜色</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID, value = Dist.CLIENT)
public class AdrenalineHud {

    private static final ResourceLocation BAR_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/adrenaline_bar.png");
    private static final ResourceLocation FILL_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/adrenaline_fill.png");
    private static final ResourceLocation FULL_ANIM_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/adrenaline_full_anim.png");

    /** 底图尺寸 */
    private static final int TEX_WIDTH = 104;
    private static final int TEX_HEIGHT = 32;
    /** 填充段在底图里的位置与自身尺寸 */
    private static final int FILL_OFFSET_X = 12;
    private static final int FILL_OFFSET_Y = 14;
    private static final int FILL_WIDTH = 80;
    private static final int FILL_HEIGHT = 6;

    /** 动画帧尺寸与数量 */
    private static final int ANIM_FRAME_WIDTH = 154;
    private static final int ANIM_FRAME_HEIGHT = 68;
    private static final int ANIM_FRAME_COUNT = 10;
    /** 条在动画帧画布中的原点（静态底图是从 34,16 裁出来的） */
    private static final int ANIM_ORIGIN_X = 34;
    private static final int ANIM_ORIGIN_Y = 16;
    /** 每帧停留的 tick 数：2 tick = 100ms，一整圈 1.0 秒（想再快改成 1，想更慢改成 3/4） */
    private static final int ANIM_FRAME_TICKS = 2;
    /** 换算成毫秒，便于和 System.currentTimeMillis() 比较 */
    private static final long ANIM_FRAME_MILLIS = ANIM_FRAME_TICKS * 50L;

    /** 整体缩放：从 config 读取，默认 0.5（原始大小的一半） */
    private static final float DEFAULT_BAR_SCALE = 0.5F;
    /** 激活时的抖动幅度（像素） */
    private static final float JITTER = 0.35F;
    /** 抖动的角频率（弧度/秒）：数字越大抖得越快，两个轴用不同值避免出现规整的圆周运动 */
    private static final float JITTER_SPEED_X = 90.0F;
    private static final float JITTER_SPEED_Y = 70.0F;

    /** 是否处于「充满」状态：用锁存避免充能值在 10000 附近抖动导致动画反复启停 */
    private static boolean fullLatch = false;
    /** 本次充满动画的起始时间（毫秒），保证每次都从第 1 帧开始播 */
    private static long fullAnimStart = 0L;

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        MobEffectInstance effect = minecraft.player.getEffect(ModEffects.ADRENALINE.get());
        boolean active = effect != null;

        // 激活时按剩余时间排空；平时按充能值
        float ratio = active
                ? Mth.clamp(effect.getDuration() / (float) AdrenalineEvents.BUFF_DURATION_TICKS, 0.0F, 1.0F)
                : AdrenalineEvents.getChargeRatio();

        // 满/不满的锁存：>=100% 进入，<95% 退出，避免边界抖动
        if (active || ratio < 0.95F) {
            fullLatch = false;
            fullAnimStart = 0L;
        } else if (ratio >= 0.999F) {
            fullLatch = true;
            if (fullAnimStart == 0L) {
                fullAnimStart = System.currentTimeMillis();
            }
        }
        boolean full = fullLatch && !active;

        GuiGraphics graphics = event.getGuiGraphics();
        int x = Config.adrenalineBarX;
        int y = Config.adrenalineBarY;
        float barScale = Config.adrenalineBarScale > 0.0D
                ? (float) Config.adrenalineBarScale
                : DEFAULT_BAR_SCALE;

        // 激活时小幅抖动：两个不同频率的正弦叠加
        float offsetX = 0.0F;
        float offsetY = 0.0F;
        if (active) {
            float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
            offsetX = Mth.sin(time * JITTER_SPEED_X) * JITTER;
            offsetY = Mth.cos(time * JITTER_SPEED_Y) * JITTER;
        }

        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x + offsetX, y + offsetY, 0.0F);
        pose.scale(barScale, barScale, 1.0F);

        if (full) {
            // 充满：动画只播一遍；播完之后停在「充满」的静态状态上
            long elapsed = System.currentTimeMillis() - fullAnimStart;
            int frame = (int) (elapsed / ANIM_FRAME_MILLIS);
            if (frame < ANIM_FRAME_COUNT) {
                graphics.blit(FULL_ANIM_TEXTURE,
                        -ANIM_ORIGIN_X, -ANIM_ORIGIN_Y,
                        0.0F, (float) (frame * ANIM_FRAME_HEIGHT),
                        ANIM_FRAME_WIDTH, ANIM_FRAME_HEIGHT,
                        ANIM_FRAME_WIDTH, ANIM_FRAME_COUNT * ANIM_FRAME_HEIGHT);
            } else {
                // 动画结束：停在充满状态的静态条（满格填充）
                drawStaticBar(graphics, 1.0F, barScale);
            }
        } else {
            drawStaticBar(graphics, ratio, barScale);
        }

        pose.popPose();
    }

    /**
     * 画静态条：外框 + 按比例从左侧裁剪的填充。
     *
     * <p>充满动画播完之后也用它收尾，所以「动画结束的样子」和「平时满格的样子」
     * 完全一致，不会停在动画里带残影的最后一帧。</p>
     *
     * <p>注意：这里只按整数像素裁剪，不做任何「亚像素补边」之类的小动作——
     * 那种补出来的亮边会和填充本身的边缘叠在一起，看起来像残影。</p>
     */
    private static void drawStaticBar(GuiGraphics graphics, float ratio, float barScale) {
        graphics.blit(BAR_TEXTURE, 0, 0, 0.0F, 0.0F, TEX_WIDTH, TEX_HEIGHT, TEX_WIDTH, TEX_HEIGHT);

        int filled = Math.round(FILL_WIDTH * ratio);
        if (filled > 0) {
            graphics.blit(FILL_TEXTURE, FILL_OFFSET_X, FILL_OFFSET_Y,
                    0.0F, 0.0F, filled, FILL_HEIGHT, FILL_WIDTH, FILL_HEIGHT);
        }
    }
}
