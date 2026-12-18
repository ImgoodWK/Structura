package structura.carve;

import cpw.mods.fml.common.network.simpleimpl.*;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;

/** One monochrome stamp on a pen, with the normal text tint and lighting. */
public final class PacketDecal implements IMessage {
    public static final int GLYPH=4094;
    int[] rows;
    public PacketDecal() {}
    public PacketDecal(int[] rows) { this.rows=rows.clone(); }
    public static int[] read(ItemStack tool) {
        if (tool==null || tool.getTagCompound()==null) return null;
        int[] v=tool.getTagCompound().getIntArray("stencil");
        return v.length==16 || v.length==32 ? v.clone() : null;
    }
    public static void save(ItemStack pen,int[] data) {
        CarveCfg.tagOf(pen).setIntArray("stencil",data.clone());
        CarveCfg.setText(pen,"▧");
        CarveCfg.set(pen,CarveCfg.F_MODE,1);
        CarveCfg.set(pen,CarveCfg.F_TEXT_STAMP,1);
        CarveCfg.set(pen,CarveCfg.F_TEXT_LINK,0);
        CarveCfg.set(pen,FaceStyle.FLOW,0);
    }
    @Override public void fromBytes(ByteBuf b) {
        int size=b.readUnsignedByte();
        if (size!=16 && size!=32) return;
        rows=new int[size];
        for (int i=0;i<size;i++) rows[i]=b.readInt();
    }
    @Override public void toBytes(ByteBuf b) {
        b.writeByte(rows.length);
        for (int row:rows) b.writeInt(row);
    }
    public static final class Handler implements IMessageHandler<PacketDecal,IMessage> {
        @Override public IMessage onMessage(PacketDecal m,MessageContext ctx) {
            EntityPlayerMP p=ctx.getServerHandler().playerEntity;
            if (p!=null && m.rows!=null) CarveEdits.enqueue(p,pen->save(pen,m.rows));
            return null;
        }
    }
}
