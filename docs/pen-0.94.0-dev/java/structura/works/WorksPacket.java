package structura.works;

import cpw.mods.fml.common.network.simpleimpl.*;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import structura.Structura;
import structura.carve.CarveEdits;

public final class WorksPacket implements IMessage {
    private int op=-1;
    private WorksPlan drawing;
    private static final String KEY="worksDraft", ACTIVE="worksActive";
    public static WorksPlan draft(ItemStack pen){
        WorksPlan p=pen.hasTagCompound()?WorksPlan.load(pen.getTagCompound().getCompoundTag(KEY)):null;
        return p==null?new WorksPlan():p;
    }
    public static boolean active(ItemStack pen){
        return pen.hasTagCompound() && pen.getTagCompound().getBoolean(ACTIVE);
    }
    public static void carve(ItemStack pen){ save(pen,null); }
    private static void save(ItemStack pen, WorksPlan p){
        if(!pen.hasTagCompound()) pen.setTagCompound(new NBTTagCompound());
        pen.getTagCompound().removeTag("penAction");
        if(p!=null) pen.getTagCompound().setTag(KEY,p.save());
        pen.getTagCompound().setBoolean(ACTIVE,p!=null);
    }
    public static boolean use(EntityPlayer player,ItemStack pen,int x,int y,int z,int side){
        if(player.worldObj.isRemote) return true;
        TileEntity te=player.worldObj.getTileEntity(x,y,z);
        if(player.isSneaking() && te instanceof WorksTile){
            WorksPlan p=((WorksTile)te).plan;
            if(p!=null && p.valid()){
                save(pen,WorksPlan.decode(p.encode()));
                player.addChatMessage(new ChatComponentTranslation("structura.works.pick"));
            }
        }else if(side>=0 && side<6) WorksBuild.place(player,pen,draft(pen),x,y,z,side);
        return true;
    }
    public static void send(WorksPlan p,int op){
        WorksPacket msg=new WorksPacket();
        msg.op=op; msg.drawing=p;
        Structura.NET.sendToServer(msg);
    }
    public void fromBytes(ByteBuf b){
        if(b.readableBytes()!=WorksPlan.BYTES+1) return;
        op=b.readUnsignedByte();
        byte[] d=new byte[WorksPlan.BYTES];
        b.readBytes(d); drawing=WorksPlan.decode(d);
    }
    public void toBytes(ByteBuf b){b.writeByte(op); b.writeBytes(drawing.encode());}
    public static final class Handler implements IMessageHandler<WorksPacket,IMessage> {
        public IMessage onMessage(WorksPacket m,MessageContext ctx){
            if(m.op<0 || m.op>2 || (m.op==0 && m.drawing==null)) return null;
            net.minecraft.entity.player.EntityPlayerMP player=ctx.getServerHandler().playerEntity;
            CarveEdits.enqueue(player,pen->{
                if(m.op==1) WorksBuild.undo(player,pen);
                else {
                    save(pen,m.op==0?m.drawing:null);
                    player.addChatMessage(new ChatComponentTranslation("structura.works."+(m.op==0?"on":"off")));
                }
            });
            return null;
        }
    }
}
