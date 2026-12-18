package structura.carve;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 客户端 → 服务端：改一项工具设置（0.80.0）。
 *
 * <h3>为什么改设置也要过服务端</h3>
 * 四项里有两项是<b>服务端要用的</b>：料槽号决定雕的时候扣哪一格料；
 * 形状 / 过渡 / 环来源虽然是发包时带过去的，但工具换了手、退出重进之后
 * 得有个权威的存储。全放服务端 NBT 是唯一不用处理"两边各有一份"的写法，
 * 代价就是点一下按钮多一个来回（一 tick 量级，看不出来）。
 */
public class PacketCarveCfg implements IMessage {

    public int field;
    public int value;

    public PacketCarveCfg() {
    }

    public PacketCarveCfg(int field, int value) {
        this.field = field;
        this.value = value;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        field = buf.readByte();
        value = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(field);
        buf.writeByte(value);
    }

    public static class Handler implements IMessageHandler<PacketCarveCfg, IMessage> {
        @Override
        public IMessage onMessage(PacketCarveCfg m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            ItemStack tool = InventoryCarve.tool(player);
            if (tool == null) {
                // 面板关掉的同一 tick 里点最后一下，属于正常竞争，静默丢弃
                return null;
            }
            if (m.field < CarveCfg.F_SHAPE || m.field > CarveCfg.F_MAX) {
                // F_MAX 是 0.85.0 才有的：0.83/0.84 写的是 "> F_SEL"，而半径是 4 号，
                // 于是"弧度"按钮的包全部被丢在这里，服务端 NBT 从头到尾没变过。
                return null;
            }
            CarveEdits.enqueue(player, pen -> CarveCfg.set(pen,m.field,m.value));
            // 手持那格在玩家自带的 inventoryContainer 里也有影子；标记一下，
            // 让它在下一 tick 的比对里必定被推到客户端。
            player.inventory.markDirty();
            return null;
        }
    }
}
