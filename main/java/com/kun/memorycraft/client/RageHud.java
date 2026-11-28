package com.kun.memorycraft.client;

import com.kun.memorycraft.Config;
import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.effect.ModEffects;
import com.kun.memorycraft.event.RageEvents;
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
 * 怒气条的 HUD（与肾上腺素条相互独立，位置/缩放各自有 config）。
 *
 * <p>三张贴图：</p>
 * <ul>
 *   <li>{@code gui/rage_bar.png}（104×36）：外框与空槽</li>
 *   <li>{@code gui/rage_fill.png}（80×8）：从「充满」素材裁出的橙红渐变填充</li>
 *   <li>{@code gui/rage_full_anim.png}（138×360）：10 帧充满动画</li>
 * </ul>
 *
 * <p>状态：充能中按比例裁剪填充；充满播一遍动画后停在满格；激活期间按效果剩余时间排空。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID, value = Dist.CLIENT)
public class RageHud {

    private static final ResourceLocation BAR_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/rage_bar.png");
    private static final ResourceLocation FILL_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/rage_fill.png");
    private static final ResourceLocation FULL_ANIM_TEXTURE =
            new ResourceLocation(MemoryCraftMod.MOD_ID, "textures/gui/rage_full_anim.png");

    /** 底图尺寸 */
    private static final int TEX_WIDTH = 104;
    private static final int TEX_HEIGHT = 36;
    /** 填充段在底图里的位置与自身尺寸 */
    private static final int FILL_OFFSET_X = 12;
    private static final int FILL_OFFSET_Y = 18;
    private static final int FILL_WIDTH = 80;
    private static final int FILL_HEIGHT = 8;

    /** 动画帧尺寸与数量 */
    private static final int ANIM_FRAME_WIDTH = 138;
    private static final int ANIM_FRAME_HEIGHT = 36;
    private static final int ANIM_FRAME_COUNT = 10;
    /** 条在动画帧画布中的原点 */
    private static final int ANIM_ORIGIN_X = 24;
    private static final int ANIM_ORIGIN_Y = 0;
    /** 每帧停留 tick：2 tick = 100ms，一圈 1 秒 */
    private static final int ANIM_FRAME_TICKS = 2;
    private static final long ANIM_FRAME_MILLIS = ANIM_FRAME_TICKS * 50L;

    private static final float DEFAULT_BAR_SCALE = 0.5F;
    /** 激活时的抖动幅度（像素） */
    private static final float JITTER = 0.35F;
    /** 抖动的角频率（弧度/秒），两轴不同避免变成规整圆周运动 */
    private static final float JITTER_SPEED_X = 90.0F;
    private static final float JITTER_SPEED_Y = 70.0F;

    /** 充满锁存与动画起点 */
    private static boolean fullLatch = false;
    private static long fullAnimStart = 0L;

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        MobEffectInstance effect = minecraft.player.getEffect(ModEffects.RAGE.get());
        boolean active = effect != null;
        int durationTicks = Math.max(1, Config.rageDurationSeconds * 20);

        float ratio = active
                ? Mth.clamp(effect.getDuration() / (float) durationTicks, 0.0F, 1.0F)
                : RageEvents.getChargeRatio();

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
        int x = Config.rageBarX;
        int y = Config.rageBarY;
        float barScale = Config.rageBarScale > 0.0D
                ? (float) Config.rageBarScale
                : DEFAULT_BAR_SCALE;

        PoseStack pose = graphics.pose();
        pose.pushPose();

        // 激活时和肾上腺素条一样轻微抖动
        float offsetX = 0.0F;
        float offsetY = 0.0F;
        if (active) {
            float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
            offsetX = Mth.sin(time * JITTER_SPEED_X) * JITTER;
            offsetY = Mth.cos(time * JITTER_SPEED_Y) * JITTER;
        }

        pose.translate(x + offsetX, y + offsetY, 0.0F);
        pose.scale(barScale, barScale, 1.0F);

        if (full) {
            long elapsed = System.currentTimeMillis() - fullAnimStart;
            int frame = (int) (elapsed / ANIM_FRAME_MILLIS);
            if (frame < ANIM_FRAME_COUNT) {
                graphics.blit(FULL_ANIM_TEXTURE,
                        -ANIM_ORIGIN_X, -ANIM_ORIGIN_Y,
                        0.0F, (float) (frame * ANIM_FRAME_HEIGHT),
                        ANIM_FRAME_WIDTH, ANIM_FRAME_HEIGHT,
                        ANIM_FRAME_WIDTH, ANIM_FRAME_COUNT * ANIM_FRAME_HEIGHT);
            } else {
                drawStaticBar(graphics, 1.0F);
            }
        } else {
            drawStaticBar(graphics, ratio);
        }

        pose.popPose();
    }

    /** 外框 + 按比例从左侧裁剪的填充 */
    private static void drawStaticBar(GuiGraphics graphics, float ratio) {
        graphics.blit(BAR_TEXTURE, 0, 0, 0.0F, 0.0F, TEX_WIDTH, TEX_HEIGHT, TEX_WIDTH, TEX_HEIGHT);

        int filled = Math.round(FILL_WIDTH * ratio);
        if (filled > 0) {
            graphics.blit(FILL_TEXTURE, FILL_OFFSET_X, FILL_OFFSET_Y,
                    0.0F, 0.0F, filled, FILL_HEIGHT, FILL_WIDTH, FILL_HEIGHT);
        }
    }
}
