package structura.carve;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

import structura.Structura;

/**
 * 客户端 → 服务端："打开雕刻面板"（0.80.0）。
 *
 * <h3>为什么是服务端来开面板</h3>
 * 面板里有真物品槽，必须有服务端的 {@code Container} 才有意义（否则客户端画的槽位
 * 点下去服务端不认）。所以：客户端（右键空气）→ 这条包 → 服务端
 * {@code openGui} → FML 回一条 {@code OpenGui} 消息给客户端，客户端再建 GUI。
 * 这条回环是 FML 自带的路（{@code OpenGuiHandler} 会在客户端调 {@code openGui}
 * 并把 windowId 对齐），比"客户端自己开、再求服务端补一个容器"稳。
 *
 * <h3>为什么包是空的</h3>
 * 打开面板不需要参数：服务端自己能从玩家身上找到那把笔（{@link InventoryCarve#tool}）。
 * 带坐标反而多一条"客户端说了算"的口子 —— 手里没笔也能打开面板。
 */
public class PacketCarveGui implements IMessage {

    public PacketCarveGui() {
    }

    @Override
    public void fromBytes(ByteBuf buf) {
    }

    @Override
    public void toBytes(ByteBuf buf) {
    }

    public static class Handler implements IMessageHandler<PacketCarveGui, IMessage> {
        @Override
        public IMessage onMessage(PacketCarveGui m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null || player.worldObj == null) {
                return null;
            }
            ItemStack tool = InventoryCarve.tool(player);
            if (tool == null) {
                return null;
            }
            // 坐标传 0：这个容器不属于任何一格（见 ContainerCarve 的类注释）
            player.openGui(Structura.instance, Structura.GUI_CARVE, player.worldObj, 0, 0, 0);
            return null;
        }
    }
}
