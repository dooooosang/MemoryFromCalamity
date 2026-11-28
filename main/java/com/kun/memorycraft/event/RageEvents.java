package com.kun.memorycraft.event;

import com.kun.memorycraft.Config;
import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.effect.ModEffects;
import com.kun.memorycraft.network.ModNetwork;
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
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 「怒气」机制（与肾上腺素相互独立）。
 *
 * <ul>
 *   <li><b>充能</b>：靠靠近敌人。越近越快——速率随「最近敌人距离」线性衰减，
 *       距离 0 时最快、超出 {@code rageFillRange} 为 0</li>
 *   <li>Boss 战中速率再乘 {@code rageBossMultiplier}（默认 3）</li>
 *   <li><b>脱战流失</b>：10 秒内既没有附近敌人、也没有对敌人造成伤害时，
 *       按每秒 3.33% 流失（30 秒从满到空）</li>
 *   <li><b>激活</b>：满槽后按快捷键，获得 10 秒的怒气效果，伤害 ×1.35（乘性）</li>
 *   <li>受伤<b>不会</b>流失怒气（和肾上腺素不同）</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = MemoryCraftMod.MOD_ID)
public class RageEvents {

    /** 充能上限 */
    public static final int MAX_CHARGE = 10000;
    /** 客户端同步间隔（tick） */
    private static final int SYNC_INTERVAL_TICKS = 1;

    private static final String NBT_CHARGE = "rage_charge";
    private static final String NBT_LAST_COMBAT = "rage_last_combat";
    private static final String NBT_WAS_ACTIVE = "rage_was_active";

    // ------------------------------------------------------------ 音效

    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, MemoryCraftMod.MOD_ID);

    /** 充满：rage_full.ogg */
    public static final RegistryObject<SoundEvent> SOUND_FULL = registerSound("rage.full");
    /** 激活：rage_activate.ogg */
    public static final RegistryObject<SoundEvent> SOUND_ACTIVATE = registerSound("rage.activate");
    /** 增益结束：rage_end.ogg */
    public static final RegistryObject<SoundEvent> SOUND_END = registerSound("rage.end");

    private static RegistryObject<SoundEvent> registerSound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(
                new ResourceLocation(MemoryCraftMod.MOD_ID, name)));
    }

    public static void register(IEventBus eventBus) {
        SOUNDS.register(eventBus);
    }

    // ------------------------------------------------------------ 客户端显示值

    private static int displayCharge = 0;

    private RageEvents() {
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
        boolean active = player.hasEffect(ModEffects.RAGE.get());
        boolean wasActive = data.getBoolean(NBT_WAS_ACTIVE);

        // 效果结束的那一 tick 播「结束」音效
        if (wasActive && !active) {
            data.putBoolean(NBT_WAS_ACTIVE, false);
            playSound(player, SOUND_END.get(), 1.0F);
            sendSync(player, 0.0F);
        }
        if (active && !wasActive) {
            data.putBoolean(NBT_WAS_ACTIVE, true);
        }

        float charge = data.getFloat(NBT_CHARGE);

        if (active) {
            // 生效期间：槽已经在激活时消耗掉，不做充能/流失
        } else if (Config.rageDebugInstantFill) {
            charge = MAX_CHARGE;
            data.putFloat(NBT_CHARGE, charge);
        } else {
            long now = player.level().getGameTime();
            double nearest = nearestEnemyDistance(player);
            int graceSeconds = Config.rageOutOfCombatSeconds > 0 ? Config.rageOutOfCombatSeconds : 10;
            long graceTicks = graceSeconds * 20L;

            if (nearest >= 0.0D) {
                // 敌人就在旁边：刷新战斗时间
                data.putLong(NBT_LAST_COMBAT, now);
            } else if (charge > 0.0F && data.getLong(NBT_LAST_COMBAT) == 0L) {
                // 刚登录/刚拿到充能，还没有战斗记录：先给满一次宽限期
                data.putLong(NBT_LAST_COMBAT, now);
            }

            long sinceCombat = now - data.getLong(NBT_LAST_COMBAT);
            // 脱战判定：最近一次「有敌人在附近」或「对敌人造成伤害」距今超过宽限期
            boolean inCombat = nearest >= 0.0D || sinceCombat <= graceTicks;

            if (inCombat) {
                // 还在战斗中：只在确实有敌人时充能，绝不流失
                if (nearest >= 0.0D) {
                    // 距离越近越快：0 距离 = 全速，达到最大感应距离 = 0
                    double factor = 1.0D - Math.min(1.0D, nearest / Math.max(1.0D, Config.rageFillRange));
                    double perSecond = Config.rageFillPerSecond * factor;
                    if (AdrenalineEvents.isFightingBoss(player)) {
                        perSecond *= Config.rageBossMultiplier;
                    }

                    float before = charge;
                    charge = Math.min(MAX_CHARGE, charge + (float) (perSecond / 20.0D));
                    data.putFloat(NBT_CHARGE, charge);
                    if (before < MAX_CHARGE && charge >= MAX_CHARGE) {
                        playSound(player, SOUND_FULL.get(), 1.0F);
                    }
                }
                // 宽限期内即使身边没怪，也只是「不充能」，不会开始流失
            } else if (charge > 0.0F) {
                // 真正脱战：每秒流失配置的百分比
                float drain = (float) (MAX_CHARGE * (Config.rageDrainPercentPerSecond / 100.0D) / 20.0D);
                charge = Math.max(0.0F, charge - drain);
                data.putFloat(NBT_CHARGE, charge);
            }
        }

        if (player.tickCount % SYNC_INTERVAL_TICKS == 0) {
            sendSync(player, charge);
        }
    }

    // ============================================================ 伤害：记录战斗 / 加成

    /**
     * 两个作用：
     * <ol>
     *   <li>记录「最近一次对敌人造成伤害」的时间，用于脱战判定</li>
     *   <li>怒气生效时把这次伤害乘 (1 + 配置百分比)，乘性叠加</li>
     * </ol>
     */
    @SubscribeEvent
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getSource().getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }

        // LivingHurtEvent#getEntity() 本身就是 LivingEntity
        if (isEnemy(event.getEntity())) {
            player.getPersistentData().putLong(NBT_LAST_COMBAT, player.level().getGameTime());
        }

        if (player.hasEffect(ModEffects.RAGE.get())) {
            float multiplier = 1.0F + (float) (Config.rageDamageBonusPercent / 100.0D);
            event.setAmount(event.getAmount() * multiplier);
        }
    }

    // ============================================================ 激活

    public static void tryActivate(ServerPlayer player) {
        if (player.hasEffect(ModEffects.RAGE.get())) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        if (data.getFloat(NBT_CHARGE) < MAX_CHARGE) {
            return;
        }

        data.putFloat(NBT_CHARGE, 0.0F);
        player.addEffect(new MobEffectInstance(ModEffects.RAGE.get(),
                Config.rageDurationSeconds * 20, 0, false, false, true));

        spawnActivationParticles(player);
        playSound(player, SOUND_ACTIVATE.get(), 1.0F);
        sendSync(player, 0.0F);
    }

    /**
     * 激活时从玩家身上向外迸发的暖色粒子（橙黄火苗 + 熔岩火星），
     * 再补一圈贴地的火环。
     */
    private static void spawnActivationParticles(Player player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }

        double x = player.getX();
        double y = player.getY() + 1.0D;
        double z = player.getZ();

        // 主爆发：火焰 + 熔岩火星
        level.sendParticles(ParticleTypes.FLAME, x, y, z, 60, 0.25D, 0.55D, 0.25D, 0.35D);
        level.sendParticles(ParticleTypes.LAVA, x, y, z, 25, 0.2D, 0.5D, 0.2D, 0.6D);

        // 贴地火环
        for (int i = 0; i < 16; i++) {
            double angle = Math.PI * 2.0D * i / 16.0D;
            level.sendParticles(ParticleTypes.FLAME,
                    x + Math.cos(angle) * 0.9D, player.getY() + 0.15D, z + Math.sin(angle) * 0.9D,
                    3, 0.05D, 0.05D, 0.05D, 0.05D);
        }
    }

    // ============================================================ 工具

    /** 最近的敌人生成距离；没有则返回 -1 */
    private static double nearestEnemyDistance(Player player) {
        double range = Math.max(1.0D, Config.rageFillRange);
        AABB area = player.getBoundingBox().inflate(range);

        double best = -1.0D;
        for (Entity entity : player.level().getEntities(player, area, RageEvents::isEnemy)) {
            double distance = player.distanceTo(entity);
            if (distance <= range && (best < 0.0D || distance < best)) {
                best = distance;
            }
        }
        return best;
    }

    private static boolean isEnemy(Entity entity) {
        return entity instanceof LivingEntity living
                && living.isAlive()
                && (entity instanceof Enemy || AdrenalineEvents.isBoss(entity));
    }

    private static void playSound(Player player, SoundEvent sound, float volume) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                sound, SoundSource.PLAYERS, volume, 1.0F);
    }

    private static void sendSync(ServerPlayer player, float charge) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new ModNetwork.RageSyncPacket(Math.round(charge)));
    }

    // ------------------------------------------------------------ 客户端读取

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
