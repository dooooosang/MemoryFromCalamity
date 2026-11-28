package com.kun.memorycraft.entity;

import com.kun.memorycraft.MemoryCraftMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 一条短暂存在的光束。
 *
 * <p>实体本身不移动、不碰撞，只负责两件事：</p>
 * <ul>
 *   <li>把「方向 + 长度」同步给客户端（用 {@link SynchedEntityData}）</li>
 *   <li>存活 {@link #LIFE_TICKS} tick 后自行消失</li>
 * </ul>
 *
 * <p>命中判定与伤害在 {@link #fire} 里一次算完（hitscan）：光束是「瞬间到达」的，
 * 不做飞行投射物。</p>
 */
public class BeamEntity extends Entity {

    /** 光束存在时间（tick） */
    public static final int LIFE_TICKS = 10;

    /** 命中判定的碰撞箱膨胀量：擦边也算中 */
    private static final double HITBOX_INFLATE = 0.3D;
    /** 视觉上发射点比视线低多少格（胸口高度） */
    private static final double MUZZLE_DROP = 0.25D;
    /** 搜索实体时放宽的范围，避免贴边目标被漏掉 */
    private static final double SEARCH_INFLATE = 1.0D;

    /** 实体类型注册表 */
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, MemoryCraftMod.MOD_ID);

    public static final RegistryObject<EntityType<BeamEntity>> BEAM =
            ENTITY_TYPES.register("beam", () -> EntityType.Builder
                    .<BeamEntity>of(BeamEntity::new, MobCategory.MISC)
                    // 碰撞箱不重要，但太小会被客户端按包围盒剔除，给个够用的值
                    .sized(0.5F, 0.5F)
                    .clientTrackingRange(64)
                    .updateInterval(1)
                    .build("beam"));

    // 方向向量与长度都走同步数据：服务端 spawn 时写入，客户端渲染时读取
    private static final EntityDataAccessor<Float> DATA_DIR_X =
            SynchedEntityData.defineId(BeamEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_DIR_Y =
            SynchedEntityData.defineId(BeamEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_DIR_Z =
            SynchedEntityData.defineId(BeamEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_LENGTH =
            SynchedEntityData.defineId(BeamEntity.class, EntityDataSerializers.FLOAT);

    public BeamEntity(EntityType<? extends BeamEntity> type, Level level) {
        super(type, level);
        // 光束的视觉体积远大于碰撞箱，别让客户端按包围盒把它剔掉
        this.noCulling = true;
        // 不受重力/碰撞影响
        this.noPhysics = true;
    }

    /** 服务端用的构造器：位置取眼睛，方向取视线，长度取射线检测结果 */
    public BeamEntity(Level level, Vec3 position, Vec3 direction, float length) {
        this(BEAM.get(), level);
        setPos(position.x, position.y, position.z);
        setDirection(direction);
        setBeamLength(length);
    }

    // ============================================================ 发射

    /**
     * 从玩家身上射出一道光束：结算伤害 + 生成视觉实体。
     *
     * <p>规则：</p>
     * <ul>
     *   <li><b>穿透生物</b>：路径上的每个生物都会被命中，光束不会停在第一个目标身上</li>
     *   <li><b>不能穿墙</b>：撞到方块就截断</li>
     *   <li>伤害 = 玩家当前的攻击伤害属性（含武器、核心宝石等所有修饰符）</li>
     * </ul>
     *
     * <p>只在服务端调用；客户端通过同步包看到光束。</p>
     */
    public static void fire(Player player, Vec3 origin, Vec3 direction, double range) {
        Level level = player.level();
        if (level.isClientSide()) {
            return;
        }

        // 攻击伤害属性：和近战同一套数值，所以武器、力量、核心宝石加成都算进去
        float damage = (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE);

        // 1) 方块命中：光束不能穿墙
        Vec3 rawEnd = origin.add(direction.scale(range));
        BlockHitResult blockHit = level.clip(new ClipContext(origin, rawEnd,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        double blockDistance = blockHit.getType() == HitResult.Type.MISS
                ? range
                : origin.distanceTo(blockHit.getLocation());
        Vec3 blockEnd = origin.add(direction.scale(blockDistance));

        // 2) 穿透伤害：路径上所有生物各打一次
        int hitCount = 0;
        Vec3 firstHitPos = null;
        for (Entity candidate : level.getEntities(player,
                new AABB(origin, blockEnd).inflate(SEARCH_INFLATE),
                entity -> entity instanceof LivingEntity && entity.isAlive() && entity.isPickable())) {

            if (candidate.getBoundingBox().inflate(HITBOX_INFLATE).clip(origin, blockEnd).isEmpty()) {
                continue;
            }

            LivingEntity target = (LivingEntity) candidate;
            // 临时清零受击无敌：否则同一 tick 的第二、三道光束会被原版「同伤害直接拒绝」吞掉。
            // 打完必须恢复原来的值——光束是在近战结算之前生效的，
            // 如果不恢复，紧接着的同一次左键近战会因为「无敌帧内同伤害」被拒，
            // hurt() 返回 false，原版就不会进入横扫分支（横扫条件依赖命中成功）。
            int previousInvulnerableTime = target.invulnerableTime;
            target.invulnerableTime = 0;
            target.hurt(level.damageSources().playerAttack(player), damage);
            target.invulnerableTime = previousInvulnerableTime;

            hitCount++;
            if (firstHitPos == null) {
                firstHitPos = target.position();
            }
        }

        if (hitCount > 0 && firstHitPos != null) {
            level.playSound(null, firstHitPos.x, firstHitPos.y, firstHitPos.z,
                    SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 0.6F, 1.2F);
        }

        // 3) 生成视觉实体。发射点下移，但终点不变，所以光束仍指向准星命中点
        Vec3 muzzle = origin.add(0.0D, -MUZZLE_DROP, 0.0D);
        Vec3 visualDirection = blockEnd.subtract(muzzle);
        float visualLength = (float) visualDirection.length();
        if (visualLength < 1.0E-3F) {
            // 贴脸的极端情况：方向退化，用视线方向兜底，避免归一化出 NaN
            visualDirection = direction;
            visualLength = 0.1F;
        } else {
            visualDirection = visualDirection.scale(1.0D / visualLength);
        }

        level.addFreshEntity(new BeamEntity(level, muzzle, visualDirection, visualLength));
    }

    // ============================================================ 同步 / 生命周期

    @Override
    protected void defineSynchedData() {
        this.entityData.define(DATA_DIR_X, 0.0F);
        this.entityData.define(DATA_DIR_Y, 0.0F);
        this.entityData.define(DATA_DIR_Z, 0.0F);
        this.entityData.define(DATA_LENGTH, 0.0F);
    }

    @Override
    public void tick() {
        super.tick();
        // 只在服务端判定销毁，客户端跟着收到的移除包走
        if (!this.level().isClientSide && this.tickCount >= LIFE_TICKS) {
            this.discard();
        }
    }

    public void setDirection(Vec3 direction) {
        Vec3 normalized = direction.normalize();
        this.entityData.set(DATA_DIR_X, (float) normalized.x);
        this.entityData.set(DATA_DIR_Y, (float) normalized.y);
        this.entityData.set(DATA_DIR_Z, (float) normalized.z);
    }

    public Vec3 getBeamDirection() {
        return new Vec3(
                this.entityData.get(DATA_DIR_X),
                this.entityData.get(DATA_DIR_Y),
                this.entityData.get(DATA_DIR_Z));
    }

    public void setBeamLength(float length) {
        this.entityData.set(DATA_LENGTH, length);
    }

    public float getBeamLength() {
        return this.entityData.get(DATA_LENGTH);
    }

    /** 自定义实体必须自己提供生成包，否则客户端收不到这个实体 */
    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    // 不存档：光束是纯视觉效果，重进世界不需要恢复
    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }
}
