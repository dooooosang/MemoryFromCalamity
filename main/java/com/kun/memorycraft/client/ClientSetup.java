package com.kun.memorycraft.client;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.event.CombatEvents;
import com.kun.memorycraft.network.ModNetwork;
import com.kun.memorycraft.util.ModUtils;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端的按键与输入处理。
 *
 * <ul>
 *   <li>注册 V 键（可在「选项 → 控制」里改）</li>
 *   <li>按 V → 发冲刺包</li>
 *   <li>按下左键 → 发齐射包</li>
 * </ul>
 *
 * <p>客户端只负责「识别输入并发包」，所有效果判定都在服务端。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID, value = Dist.CLIENT)
public class ClientSetup {

    /**
     * 冲刺键，默认 V。
     *
     * <p>参数依次是：翻译键、输入类型、默认键码、分类翻译键。
     * 玩家可以改键，所以代码里永远不要假设它就是 V。</p>
     */
    public static final KeyMapping DASH_KEY = new KeyMapping(
            "key.memory_from_calamity.dash",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V,
            "key.categories.memory_from_calamity");

    /** 释放怒气的快捷键，默认 G */
    public static final KeyMapping RAGE_KEY = new KeyMapping(
            "key.memory_from_calamity.rage",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.memory_from_calamity");

    /** 释放肾上腺素的快捷键，默认 C */
    public static final KeyMapping ADRENALINE_KEY = new KeyMapping(
            "key.memory_from_calamity.adrenaline",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_C,
            "key.categories.memory_from_calamity");

    /**
     * 上一 tick 左键是否处于按下状态。
     *
     * <p>用来识别「按下的那一瞬间」：按住左键挖方块时这个值一直是 true，
     * 只有从 false 变 true 的那一 tick 才算一次点击。</p>
     */
    private static boolean lastAttackDown = false;

    /**
     * 冲刺键当前的显示名（原版会渲染成 {@code [V]} 这样的形式），
     * 每次调用都读取当前绑定，所以玩家改键后提示文字跟着变。
     *
     * <p>只能在客户端调用；提示框本身就是在客户端构建的，所以安全。</p>
     */
    public static Component getDashKeyName() {
        return DASH_KEY.getTranslatedKeyMessage();
    }

    /**
     * tick 开始：处理左键。
     *
     * <p><b>必须是 START 阶段。</b> 原版在 {@code Minecraft#tick} 的后半段才处理按键
     * （{@code handleKeybinds} → {@code startAttack}），而空挥和命中都会在那里调用
     * {@code resetAttackStrengthTicker()} 把蓄力条清零。等到 END 阶段再读
     * {@code getAttackStrengthScale}，读到的永远是 0，箭就永远射不出来。</p>
     */
    @SubscribeEvent
    public static void onClientTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            lastAttackDown = false;
            return;
        }

        boolean down = minecraft.options.keyAttack.isDown();
        boolean justPressed = down && !lastAttackDown;
        lastAttackDown = down;

        if (justPressed && canReleaseArrows(minecraft)) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.VolleyPacket());
        }
    }

    /** tick 结束：处理 V 键冲刺 */
    @SubscribeEvent
    public static void onClientTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        // 必须每 tick 把按键点击队列清空，否则没处理掉的点击会一直堆着。
        // 放在界面判断之前，避免在 GUI 里点出来的点击留到返回游戏后突然触发。
        boolean dashPressed = false;
        while (DASH_KEY.consumeClick()) {
            dashPressed = true;
        }
        boolean adrenalinePressed = false;
        while (ADRENALINE_KEY.consumeClick()) {
            adrenalinePressed = true;
        }
        boolean ragePressed = false;
        while (RAGE_KEY.consumeClick()) {
            ragePressed = true;
        }
        if (!dashPressed && !adrenalinePressed && !ragePressed) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            return;
        }

        if (dashPressed) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.DashPacket());
        }
        if (adrenalinePressed) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActivateAdrenalinePacket());
        }
        if (ragePressed) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActivateRagePacket());
        }
    }

    /**
     * 客户端先做一次廉价过滤，减少无用包。
     *
     * <p>真正的判定在服务端，所以这里判断错了最多是「该放的没放」或「多发一个包」，
     * 不会产生作弊漏洞。</p>
     */
    private static boolean canReleaseArrows(Minecraft minecraft) {
        if (minecraft.player.getAttackStrengthScale(0.5F) < CombatEvents.FULL_CHARGE_THRESHOLD) {
            return false;
        }
        return ModUtils.hasCoreGemEquipped(minecraft.player);
    }

    /** MOD 总线：注册按键 */
    @Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID,
            bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class KeyRegistration {

        @SubscribeEvent
        public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
            event.register(DASH_KEY);
            event.register(ADRENALINE_KEY);
            event.register(RAGE_KEY);
        }
    }
}
