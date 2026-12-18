package structura.carve;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/**
 * 客户端 → 服务端：把文字面板里那串字写进笔的 NBT（0.90.0）。
 *
 * <h3>为什么一次发整串，不是逐键发</h3>
 * 键盘事件本来就在客户端，服务端不需要知道"玩家按了哪个键"；它只需要在落字时
 * 按光标取字符。逐键发会把一个简单的字符串变成一串有时序的包，还得处理丢包。
 *
 * <p>真正的权威在服务端：面板关闭 / 回车 / 切走时把整串推过去，服务端覆写 NBT
 * 并把光标归零（换了内容还接着上一个位置，落字会莫名其妙 —— 见 {@link CarveCfg#setText}）。
 */
public class PacketCarveText implements IMessage {

    /** 一串字最多这么长。够写一整句，也不至于让 NBT 无上限地涨。 */
    public static final int MAX = 64;

    public String text = "";

    public PacketCarveText() {
    }

    public PacketCarveText(String text) {
        this.text = text == null ? "" : text;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        text = ByteBufUtils.readUTF8String(buf);
        if (text.length() > MAX) {
            text = text.substring(0, MAX);
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        String s = text == null ? "" : text;
        ByteBufUtils.writeUTF8String(buf, s.length() > MAX ? s.substring(0, MAX) : s);
    }

    public static class Handler implements IMessageHandler<PacketCarveText, IMessage> {
        @Override
        public IMessage onMessage(PacketCarveText m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            ItemStack tool = InventoryCarve.tool(player);
            if (tool == null) {
                return null;
            }
            // 服务端不认字表、也不校验字符集：字表只在客户端（渲染那一侧）用得上，
            // 而"玩家能不能打出这个字"是客户端输入法的事。这里只做长度与类型校验。
            String s = m.text == null ? "" : m.text;
            if (s.length() > MAX) {
                s = s.substring(0, MAX);
            }
            final String label=s;
            CarveEdits.enqueue(player, pen -> CarveCfg.setText(pen,label));
            player.inventory.markDirty();
            return null;
        }
    }
}
