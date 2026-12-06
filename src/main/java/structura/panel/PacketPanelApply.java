package structura.panel;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

/**
 * 客户端 → 服务端：写入 / 清空一块定制板（0.76.0）。
 *
 * <p>只发"两个勾选的位"，材质本体让服务端从方块实体自己的两个槽里读 ——
 * 客户端就算伪造了这个包，也只能拿到自己槽里真实存在的两种方块，改不出别的花样。
 * 这是比"客户端把方块 id 发上来"更稳的形状。
 */
public class PacketPanelApply implements IMessage {

    public static final int ACTION_APPLY = 0;
    public static final int ACTION_CLEAR = 1;

    public int x;
    public int y;
    public int z;
    /** 第 0 位 = 格 0 发光，第 1 位 = 格 1 发光。 */
    public int mask;
    public int action;

    public PacketPanelApply() {
    }

    public PacketPanelApply(int x, int y, int z, int mask, int action) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.mask = mask;
        this.action = action;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        mask = buf.readByte();
        action = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(mask);
        buf.writeByte(action);
    }

    public static class Handler implements IMessageHandler<PacketPanelApply, IMessage> {

        /** 10 格，和装饰面板一致：GUI 是贴着方块开的，再远基本就是伪造包。 */
        private static final double MAX_DIST_SQ = 100.0D;

        @Override
        public IMessage onMessage(PacketPanelApply msg, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            if (player.getDistanceSq(msg.x + 0.5D, msg.y + 0.5D, msg.z + 0.5D) > MAX_DIST_SQ) {
                return null;
            }
            World world = player.worldObj;
            if (world == null || !world.blockExists(msg.x, msg.y, msg.z)) {
                return null;
            }
            TileEntity te = world.getTileEntity(msg.x, msg.y, msg.z);
            if (!(te instanceof TileCustomPanel)) {
                return null;
            }
            TileCustomPanel tp = (TileCustomPanel) te;
            if (msg.action == ACTION_CLEAR) {
                tp.clearCells(player);
                return null;
            }
            if (!tp.apply((msg.mask & 1) != 0, (msg.mask & 2) != 0)) {
                // 槽位空 / 里面不是方块 —— 说一句，不然玩家会以为按钮坏了
                player.addChatMessage(new ChatComponentText(
                        "§e[定制装饰板]§r 两个槽里各放一个方块才能写入"));
            }
            return null;
        }
    }
}
