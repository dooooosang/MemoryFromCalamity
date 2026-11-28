package com.kun.memorycraft.network;

import com.kun.memorycraft.MemoryCraftMod;
import com.kun.memorycraft.event.AdrenalineEvents;
import com.kun.memorycraft.event.CombatEvents;
import com.kun.memorycraft.event.DashEvents;
import com.kun.memorycraft.event.RageEvents;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

/**
 * 网络通道与所有数据包。
 *
 * <p>客户端 → 服务端的包都不放参数（只说「我按了什么键」），判定全在服务端；
 * 服务端 → 客户端的包只带显示用数据（肾上腺素槽的数值）。</p>
 *
 * <p>包体很小，所以直接作为内部类放在同一个文件里。</p>
 */
public final class ModNetwork {

    /** 协议版本：客户端和服务端不一致时直接拒绝连接，改包结构时记得加这个数字 */
    private static final String PROTOCOL_VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MemoryCraftMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private ModNetwork() {
    }

    /** 在 mod 构造器里调用一次：注册所有包 */
    public static void register() {
        int id = 0;

        CHANNEL.messageBuilder(DashPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DashPacket::encode)
                .decoder(DashPacket::new)
                // consumerMainThread：自动把处理逻辑丢回主线程，里面可以安全地操作世界和实体
                .consumerMainThread(DashPacket::handle)
                .add();

        CHANNEL.messageBuilder(VolleyPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(VolleyPacket::encode)
                .decoder(VolleyPacket::new)
                .consumerMainThread(VolleyPacket::handle)
                .add();

        CHANNEL.messageBuilder(ActivateAdrenalinePacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ActivateAdrenalinePacket::encode)
                .decoder(ActivateAdrenalinePacket::new)
                .consumerMainThread(ActivateAdrenalinePacket::handle)
                .add();

        CHANNEL.messageBuilder(AdrenalineSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AdrenalineSyncPacket::encode)
                .decoder(AdrenalineSyncPacket::new)
                .consumerMainThread(AdrenalineSyncPacket::handle)
                .add();

        CHANNEL.messageBuilder(ActivateRagePacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ActivateRagePacket::encode)
                .decoder(ActivateRagePacket::new)
                .consumerMainThread(ActivateRagePacket::handle)
                .add();

        CHANNEL.messageBuilder(RageSyncPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RageSyncPacket::encode)
                .decoder(RageSyncPacket::new)
                .consumerMainThread(RageSyncPacket::handle)
                .add();
    }

    /** 客户端 → 服务端：玩家按下了冲刺键 */
    public static class DashPacket {

        public DashPacket() {
        }

        public DashPacket(FriendlyByteBuf buf) {
            // 没有字段要读
        }

        public void encode(FriendlyByteBuf buf) {
            // 没有字段要写
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            // getSender() 是发包的玩家；null 说明包不是玩家发的（理论上不会发生）
            ServerPlayer player = context.getSender();
            if (player != null) {
                DashEvents.tryDash(player);
            }
            context.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：玩家按下了左键（攻击键） */
    public static class VolleyPacket {

        public VolleyPacket() {
        }

        public VolleyPacket(FriendlyByteBuf buf) {
            // 没有字段要读
        }

        public void encode(FriendlyByteBuf buf) {
            // 没有字段要写
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                CombatEvents.tryFireBeams(player);
            }
            context.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：玩家按下了肾上腺素快捷键 */
    public static class ActivateAdrenalinePacket {

        public ActivateAdrenalinePacket() {
        }

        public ActivateAdrenalinePacket(FriendlyByteBuf buf) {
            // 没有字段要读
        }

        public void encode(FriendlyByteBuf buf) {
            // 没有字段要写
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                AdrenalineEvents.tryActivate(player);
            }
            context.setPacketHandled(true);
        }
    }

    /** 服务端 → 客户端：同步肾上腺素槽的显示值 */
    public static class AdrenalineSyncPacket {

        private final int charge;

        public AdrenalineSyncPacket(int charge) {
            this.charge = charge;
        }

        public AdrenalineSyncPacket(FriendlyByteBuf buf) {
            this.charge = buf.readVarInt();
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.charge);
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            AdrenalineEvents.applySync(this.charge);
            context.setPacketHandled(true);
        }
    }

    /** 客户端 → 服务端：玩家按下了怒气快捷键 */
    public static class ActivateRagePacket {

        public ActivateRagePacket() {
        }

        public ActivateRagePacket(FriendlyByteBuf buf) {
            // 没有字段要读
        }

        public void encode(FriendlyByteBuf buf) {
            // 没有字段要写
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                RageEvents.tryActivate(player);
            }
            context.setPacketHandled(true);
        }
    }

    /** 服务端 → 客户端：同步怒气槽的显示值 */
    public static class RageSyncPacket {

        private final int charge;

        public RageSyncPacket(int charge) {
            this.charge = charge;
        }

        public RageSyncPacket(FriendlyByteBuf buf) {
            this.charge = buf.readVarInt();
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(this.charge);
        }

        public void handle(Supplier<NetworkEvent.Context> supplier) {
            NetworkEvent.Context context = supplier.get();
            RageEvents.applySync(this.charge);
            context.setPacketHandled(true);
        }
    }
}
