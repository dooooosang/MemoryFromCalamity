package com.kun.memorycraft.event;

import com.kun.memorycraft.Config;
import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.effect.ModEffects;
import com.kun.memorycraft.item.ModItems;
import com.kun.memorycraft.network.ModNetwork;
import com.kun.memorycraft.util.ModUtils;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 「肾上腺素」机制。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>与 Boss 交战且没有受伤时充能，上限 {@link #MAX_CHARGE}，每秒 1000/3 点（30 秒充满）</li>
 *   <li>不在 Boss 战范围内时快速流失：5 秒掉光</li>
 *   <li>充满后按快捷键释放：获得 5 秒的「肾上腺素」效果，槽归零</li>
 *   <li>效果期间造成的伤害 ×2.5（+150%），乘性</li>
 *   <li><b>受到任何伤害都会直接清空充能</b>（不是暂停）；若受击时是满槽，该次伤害还会减半</li>
 * </ul>
 *
 * <p>「增益生效中」用真正的状态效果表示（{@code memory_from_calamity:adrenaline}），
 * 客户端能直接读到剩余时间，HUD 不需要额外的倒计时同步。</p>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID)
public class AdrenalineEvents {

    // ------------------------------------------------------------ 数值配置

    /** 充能上限 */
    public static final int MAX_CHARGE = 10000;
    /** 每 tick 充能量：1000/3 每秒 ÷ 20 tick */
    private static final float CHARGE_PER_TICK = (1000.0F / 3.0F) / 20.0F;
    /** 每 tick 流失量：5 秒掉光 → 10000 / 100 tick */
    private static final float DECAY_PER_TICK = MAX_CHARGE / (2.5F * 20.0F);
    /** 增益持续时间：5 秒 */
    public static final int BUFF_DURATION_TICKS = 20 * 5;
    /** 客户端同步间隔（tick）：每 tick 同步一次，HUD 的充能条才不会一跳一跳 */
    private static final int SYNC_INTERVAL_TICKS = 1;
    /** 增益期间的伤害倍率：2.5 = +150% */
    private static final float DAMAGE_MULTIPLIER = 2.5F;
    /** 满槽受击时保留的伤害比例：0.5 = 减半 */
    private static final float FULL_CHARGE_DAMAGE_FACTOR = 0.5F;
    /** Boss 判定范围（格） */
    private static final double BOSS_RANGE = 64.0D;
    /** 血量达到这个值的敌对生物算 Boss */
    private static final float BOSS_MIN_HEALTH = 100.0F;

    // ------------------------------------------------------------ NBT 键

    private static final String NBT_CHARGE = "adrenaline_charge";
    /** Boss 标记：任何被判定为 Boss 的生物都会被打上 */
    public static final String NBT_BOSS = "memory_from_calamity:boss";
    /** 来自配置列表的 Boss 额外标记 */
    public static final String NBT_BOSS_CONFIGURED = "memory_from_calamity:boss_configured";

    // ------------------------------------------------------------ 音效

    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MemoryCraftMod.MOD_ID);

    /** 充满：adrenaline_full.ogg */
    public static final RegistryObject<SoundEvent> SOUND_FULL = registerSound("adrenaline.full");
    /** 激活：adrenaline_activate.ogg */
    public static final RegistryObject<SoundEvent> SOUND_RELEASE = registerSound("adrenaline.activate");
    /** 满槽受击损失：adrenaline_loss.ogg */
    public static final RegistryObject<SoundEvent> SOUND_LOSS = registerSound("adrenaline.loss");

    private static RegistryObject<SoundEvent> registerSound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(
                new ResourceLocation(MemoryCraftMod.MOD_ID, name)));
    }

    /** 在 mod 构造器里调用一次：注册音效 */
    public static void register(IEventBus eventBus) {
        SOUNDS.register(eventBus);
    }

    // ------------------------------------------------------------ 客户端显示值

    /** 客户端 HUD 用的充能值，由同步包写入 */
    private static int displayCharge = 0;

    private AdrenalineEvents() {
    }

    // ============================================================ 每 tick 状态机

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()) {
            return;
        }
        if (!(event.player instanceof ServerPlayer player)) {
            return;
        }

        CompoundTag data = player.getPersistentData();
        float charge = data.getFloat(NBT_CHARGE);
        boolean active = player.hasEffect(ModEffects.ADRENALINE.get());
        boolean inBossFight = Config.adrenalineDebugAlwaysCharge || isFightingBoss(player);

        if (active) {
            // 增益期间不充能；条由效果的剩余时间驱动显示
        } else if (!inBossFight) {
            // 不在 Boss 战范围内：只流失，绝不充能（否则会在 0 附近来回抖动）
            if (charge > 0.0F) {
                charge = Math.max(0.0F, charge - DECAY_PER_TICK);
                data.putFloat(NBT_CHARGE, charge);
            }
        } else if (charge < MAX_CHARGE) {
            // 与 Boss 交战：充能。装备/手持核心宝石时按 config 的倍率加速（调试用）
            float rate = CHARGE_PER_TICK * chargeMultiplier(player);
            charge = Math.min(MAX_CHARGE, charge + rate);
            data.putFloat(NBT_CHARGE, charge);
            if (charge >= MAX_CHARGE) {
                playSound(player, SOUND_FULL.get(), 1.0F);
            }
        }

        if (player.tickCount % SYNC_INTERVAL_TICKS == 0) {
            sendSync(player, charge);
        }
    }

    // ============================================================ 受伤：清空 / 减伤

    /**
     * 玩家受到伤害时。
     *
     * <p>无论当前有多少充能，一律清零；如果受击时恰好是满槽，额外把这次伤害减半。</p>
     *
     * <p>{@code LivingHurtEvent} 在护甲结算<b>之前</b>，所以减半的是原始伤害，
     * 后面护甲按比例削减后，最终掉血同样是原来的一半。它是一个独立乘数，
     * 不读取也不合并其他模组的减伤。</p>
     */
    @SubscribeEvent
    public static void onPlayerDamaged(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }

        CompoundTag data = player.getPersistentData();
        float charge = data.getFloat(NBT_CHARGE);
        if (charge <= 0.0F) {
            return;
        }

        // 满槽受击：这次伤害减半，并播放"损失"音效
        if (charge >= MAX_CHARGE) {
            event.setAmount(event.getAmount() * FULL_CHARGE_DAMAGE_FACTOR);
            playSound(player, SOUND_LOSS.get(), 1.0F);
        }

        // 不管多少，受伤就清空（未满时清零但没有音效）
        data.putFloat(NBT_CHARGE, 0.0F);

        if (player instanceof ServerPlayer serverPlayer) {
            sendSync(serverPlayer, 0.0F);
        }
    }

    // ============================================================ 造成伤害：+150%

    /**
     * 玩家造成伤害时，肾上腺素生效则乘 2.5。
     *
     * <p>乘性叠加：和其他倍率（中毒 +50% 等）相乘。写在 {@code LivingHurtEvent} 里，
     * 作用在「已经算好的那次伤害」上，所以是最后应用的倍率之一。</p>
     */
    @SubscribeEvent
    public static void onPlayerDealsDamage(LivingHurtEvent event) {
        if (!(event.getSource().getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        if (!player.hasEffect(ModEffects.ADRENALINE.get())) {
            return;
        }
        event.setAmount(event.getAmount() * DAMAGE_MULTIPLIER);
    }

    // ============================================================ 释放

    /** 客户端按下快捷键后，服务端校验并激活（挂 5 秒效果） */
    public static void tryActivate(ServerPlayer player) {
        CompoundTag data = player.getPersistentData();

        // 效果已经在身上
        if (player.hasEffect(ModEffects.ADRENALINE.get())) {
            return;
        }
        // 没充满不能放
        if (data.getFloat(NBT_CHARGE) < MAX_CHARGE) {
            return;
        }

        data.putFloat(NBT_CHARGE, 0.0F);
        // 5 秒效果：只当计时器用，不触发 applyEffectTick
        player.addEffect(new MobEffectInstance(ModEffects.ADRENALINE.get(),
                BUFF_DURATION_TICKS, 0, false, false, true));

        spawnActivationParticles(player);
        playSound(player, SOUND_RELEASE.get(), 1.0F);
        sendSync(player, 0.0F);
    }

    /**
     * 激活时从玩家身上向外迸发的青蓝色粒子。
     *
     * <p>{@code sendParticles} 的 {@code speed} 参数会让每颗粒子获得随机的初速度，
     * 所以只要把扩散范围给小、速度给大，看起来就是从身体中心向四周炸开。
     * 再补一圈贴地的环，观感更像「气场爆开」。</p>
     */
    private static void spawnActivationParticles(Player player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        double x = player.getX();
        double y = player.getY() + 1.0D;
        double z = player.getZ();

        // 主爆发：青蓝色灵魂火 + 电火花
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, x, y, z, 60, 0.25D, 0.55D, 0.25D, 0.35D);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 40, 0.2D, 0.5D, 0.2D, 0.6D);

        // 贴地扩散环：沿圆周各放一簇，看起来像冲击波
        for (int i = 0; i < 16; i++) {
            double angle = Math.PI * 2.0D * i / 16.0D;
            double offsetX = Math.cos(angle) * 0.9D;
            double offsetZ = Math.sin(angle) * 0.9D;
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                    x + offsetX, player.getY() + 0.15D, z + offsetZ,
                    3, 0.05D, 0.05D, 0.05D, 0.05D);
        }
    }

    // ============================================================ 工具

    /**
     * 调试辅助：装备或手持核心宝石时的充能倍率。
     *
     * <p>倍率由 config 的 {@code adrenalineCoreGemChargeMultiplier} 控制，
     * 设成 1.0 就等同于关闭这个加速。</p>
     */
    private static float chargeMultiplier(Player player) {
        boolean hasGem = ModUtils.hasCoreGemEquipped(player)
                || player.getMainHandItem().is(ModItems.Core_Gem.get())
                || player.getOffhandItem().is(ModItems.Core_Gem.get());
        return hasGem ? (float) Config.adrenalineCoreGemChargeMultiplier : 1.0F;
    }

    /** 「正在和 Boss 交战」：附近有血量够高的敌对生物 */
    public static boolean isFightingBoss(Player player) {
        AABB area = player.getBoundingBox().inflate(BOSS_RANGE);
        for (Entity entity : player.level().getEntities(player, area, AdrenalineEvents::isBoss)) {
            if (entity.isAlive()) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBoss(Entity entity) {
        if (!(entity instanceof LivingEntity living)) {
            return false;
        }
        // 1) 已经打过标记的（配置列表或外部系统打的都算）
        if (entity.getPersistentData().getBoolean(NBT_BOSS)) {
            return true;
        }
        // 2) 配置列表
        if (isConfiguredBoss(entity)) {
            return true;
        }
        // 3) 血量 + 敌对规则
        if (living.getMaxHealth() < BOSS_MIN_HEALTH) {
            return false;
        }
        // 原版两种 Boss 不实现 Enemy 接口，单独判断
        return living instanceof Enemy
                || living instanceof EnderDragon
                || living instanceof WitherBoss;
    }

    /** 实体 ID 是否在 config 的 {@code adrenalineBossEntities} 列表里 */
    public static boolean isConfiguredBoss(Entity entity) {
        ResourceLocation id = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return id != null
                && Config.adrenalineBossEntities != null
                && Config.adrenalineBossEntities.contains(id);
    }

    /**
     * 实体进入世界时，给所有被判定为 Boss 的生物打上 persistentData 标记，
     * 方便别的系统（命令、其他模组、调试）识别：
     *
     * <ul>
     *   <li>{@code memory_from_calamity:boss = true}：任何被判定为 Boss 的</li>
     *   <li>{@code memory_from_calamity:boss_configured = true}：来自配置列表的</li>
     * </ul>
     *
     * <p>标记会随实体存档保存，所以只需要在加载时写一次。</p>
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) {
            return;
        }
        if (!isBoss(living)) {
            return;
        }

        CompoundTag data = living.getPersistentData();
        data.putBoolean(NBT_BOSS, true);
        if (isConfiguredBoss(living)) {
            data.putBoolean(NBT_BOSS_CONFIGURED, true);
        }
    }

    private static void playSound(Player player, SoundEvent sound, float volume) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                sound, SoundSource.PLAYERS, volume, 1.0F);
    }

    private static void sendSync(ServerPlayer player, float charge) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new ModNetwork.AdrenalineSyncPacket(Math.round(charge)));
    }

    // ------------------------------------------------------------ 客户端读取

    /** 同步包在客户端调用 */
    public static void applySync(int charge) {
        displayCharge = charge;
    }

    public static int getDisplayCharge() {
        return displayCharge;
    }

    public static float getChargeRatio() {
        return Math.min(1.0F, displayCharge / (float) MAX_CHARGE);
    }
}
