package structura.works;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.*;
import io.netty.buffer.ByteBuf;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import structura.Structura;

/** Chunk watch can precede the client tile. Only seed an uninitialised tile. */
public final class WorksSync implements IMessage {
    private int x,y,z,dim,ttl=30;
    private NBTTagCompound data;
    public WorksSync(){}
    public WorksSync(WorksTile tile){
        x=tile.xCoord;y=tile.yCoord;z=tile.zCoord;
        dim=tile.getWorldObj().provider.dimensionId;
        data=tile.state();
    }
    public static void push(WorksTile t){
        WorksSync m=new WorksSync(t);
        Structura.NET.sendToAllAround(m,new NetworkRegistry.TargetPoint(m.dim,m.x,m.y,m.z,192));
    }
    public void toBytes(ByteBuf b){
        b.writeInt(x).writeInt(y).writeInt(z).writeInt(dim);
        ByteBufUtils.writeTag(b,data);
    }
    public void fromBytes(ByteBuf b){
        x=b.readInt();y=b.readInt();z=b.readInt();dim=b.readInt();
        data=ByteBufUtils.readTag(b);
    }
    public static final class Handler implements IMessageHandler<WorksSync,IMessage>{
        private static final ConcurrentLinkedQueue<WorksSync> queue=new ConcurrentLinkedQueue<>();
        public IMessage onMessage(WorksSync m,MessageContext ctx){queue.offer(m);return null;}
        @SubscribeEvent public void client(TickEvent.ClientTickEvent e){
            if(e.phase!=TickEvent.Phase.END) return;
            World w=net.minecraft.client.Minecraft.getMinecraft().theWorld;
            if(w==null){queue.clear();return;}
            for(int n=Math.min(1024,queue.size());n>0;n--){
                WorksSync m=queue.poll();
                if(m==null || w.provider.dimensionId!=m.dim) continue;
                TileEntity t=w.blockExists(m.x,m.y,m.z)?w.getTileEntity(m.x,m.y,m.z):null;
                if(t instanceof WorksTile){
                    WorksTile cell=(WorksTile)t;
                    if(cell.plan==null){
                        cell.readState(m.data);
                        w.markBlockForUpdate(m.x,m.y,m.z);
                    }
                } else if(--m.ttl>0) queue.offer(m);
            }
        }
    }
}
