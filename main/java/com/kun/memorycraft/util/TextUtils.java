package com.kun.memorycraft.util;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;

/**
 * 文本渲染相关的小工具。
 */
public final class TextUtils {

    /** 色相循环一整圈的时间（毫秒）：越小闪得越快 */
    private static final long CYCLE_MILLIS = 3000L;
    /** 相邻两个字符之间的色相差，0.08 ≈ 29°，形成彩虹渐变 */
    private static final float HUE_STEP_PER_CHAR = 0.08F;
    /** 饱和度与亮度：1.0/1.0 会偏粉，0.85 看起来更"彩" */
    private static final float SATURATION = 0.85F;
    private static final float BRIGHTNESS = 1.0F;

    private TextUtils() {
    }

    /**
     * 把一段文本变成会随时间流动的彩虹色。
     *
     * <p>原理：原版 {@link Component} 的颜色是「每个组件一个颜色」，
     * 没有渐变 API，所以把字符串拆成单个字符，每个字符套一个 HSB 色环上的颜色，
     * 再让整个色环随时间缓慢偏移，就得到了流动效果。</p>
     *
     * <p>动画能出现的前提是调用方每次都重新构造组件——物品提示框在原版界面里
     * 每帧都会重新取一次名字，所以直接返回这个组件就够了。</p>
     */
    public static Component rainbow(String text) {
        long now = System.currentTimeMillis();
        // 全局色相偏移：随时间在 0~1 之间循环
        float baseHue = (float) (now % CYCLE_MILLIS) / (float) CYCLE_MILLIS;

        MutableComponent result = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            String character = String.valueOf(text.charAt(i));

            // 空格加颜色没有意义，保持原样，免得某些字体下宽度出问题
            if (" ".equals(character)) {
                result.append(Component.literal(character));
                continue;
            }

            float hue = (baseHue + i * HUE_STEP_PER_CHAR) % 1.0F;
            int rgb = Mth.hsvToRgb(hue, SATURATION, BRIGHTNESS);
            result.append(Component.literal(character).withStyle(Style.EMPTY.withColor(rgb)));
        }
        return result;
    }

    /**
     * 两色渐变（静态，不随时间变化）。
     *
     * <p>逐字符插值，字符越多越平滑。适合固定配色的武器/装备名。</p>
     */
    public static Component gradient(String text, int startColor, int endColor) {
        MutableComponent result = Component.empty();
        int length = Math.max(text.length() - 1, 1);

        for (int i = 0; i < text.length(); i++) {
            float ratio = (float) i / length;
            int rgb = lerpColor(startColor, endColor, ratio);
            result.append(Component.literal(String.valueOf(text.charAt(i)))
                    .withStyle(Style.EMPTY.withColor(rgb)));
        }
        return result;
    }

    private static int lerpColor(int from, int to, float ratio) {
        int r = Mth.lerpInt(ratio, (from >> 16) & 0xFF, (to >> 16) & 0xFF);
        int g = Mth.lerpInt(ratio, (from >> 8) & 0xFF, (to >> 8) & 0xFF);
        int b = Mth.lerpInt(ratio, from & 0xFF, to & 0xFF);
        return (r << 16) | (g << 8) | b;
    }
}
