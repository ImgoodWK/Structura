package structura.works;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import java.util.ArrayList;

public final class WorksTile extends TileEntity {
    public WorksPlan plan;
    public int side=3, u, v;
    public long group;
    private AxisAlignedBB[] collision;
    private WorksPlan cachedPlan;
    private int cachedSide, cachedU, cachedV;

    @Override public boolean canUpdate() { return false; }
    public static int[] offset(int side,int u,int v) {
        switch(side) {
            case 0: return new int[]{u,0,-v};
            case 1: return new int[]{u,0,v};
            case 2: return new int[]{-u,-v,0};
            case 4: return new int[]{0,-v,u};
            case 5: return new int[]{0,-v,-u};
            default:return new int[]{u,-v,0};
        }
    }
    public double[] local(double a,double b) {
        if (plan.flip) a=plan.w-a;
        switch(plan.turn&3) {
            case 1: return new double[]{plan.h-b-u,a-v};
            case 2: return new double[]{plan.w-a-u,plan.h-b-v};
            case 3: return new double[]{b-u,plan.w-a-v};
            default:return new double[]{a-u,b-v};
        }
    }
    public double[] point(double a,double b,double d) {
        double[] q=local(a,b);
        double[] xyz=position(q[0],q[1],d);
        xyz[0]+=xCoord; xyz[1]+=yCoord; xyz[2]+=zCoord;
        return xyz;
    }
    private double[] position(double x,double y,double z) {
        switch(side) {
            case 0: return new double[]{x,1-z,1-y};
            case 1: return new double[]{x,z,y};
            case 2: return new double[]{1-x,1-y,1-z};
            case 4: return new double[]{1-z,1-y,x};
            case 5: return new double[]{z,1-y,1-x};
            default:return new double[]{x,1-y,z};
        }
    }
    public NBTTagCompound state() {
        NBTTagCompound n=new NBTTagCompound();
        n.setInteger("side",side);
        n.setInteger("u",u);
        n.setInteger("v",v);
        n.setLong("group",group);
        if (plan!=null) n.setTag("plan",plan.save());
        return n;
    }
    public void readState(NBTTagCompound n) {
        collision=null;
        side=n.getInteger("side");
        if (side<0 || side>5) side=3;
        group=n.getLong("group");
        plan=n.hasKey("plan",10)?WorksPlan.load(n.getCompoundTag("plan")):null;
        u=n.getInteger("u");
        v=n.getInteger("v");
        if (plan!=null && (u<0 || v<0 || u>=plan.width() || v>=plan.height())) plan=null;
        if (worldObj!=null && worldObj.isRemote)
            worldObj.markBlockRangeForRenderUpdate(xCoord,yCoord,zCoord,xCoord,yCoord,zCoord);
    }
    @Override public void readFromNBT(NBTTagCompound n) {
        super.readFromNBT(n);
        readState(n.getCompoundTag("works"));
    }
    @Override public void writeToNBT(NBTTagCompound n) {
        super.writeToNBT(n);
        n.setTag("works",state());
    }
    @Override public Packet getDescriptionPacket() {
        return new S35PacketUpdateTileEntity(xCoord,yCoord,zCoord,1,state());
    }
    @Override public void onDataPacket(NetworkManager network,S35PacketUpdateTileEntity packet) {
        readState(packet.func_148857_g());
    }
    @Override public void markDirty() {
        collision=null;
        super.markDirty();
    }
    private AxisAlignedBB box(double x0,double y0,double x1,double y1,double back,double front) {
        double[] a=position(x0,y0,back), b=position(x1,y1,front);
        return AxisAlignedBB.getBoundingBox(Math.min(a[0],b[0]),Math.min(a[1],b[1]),Math.min(a[2],b[2]),
                Math.max(a[0],b[0]),Math.max(a[1],b[1]),Math.max(a[2],b[2]));
    }
    // Cached local boxes. Both ray selection and movement see the same voids.
    AxisAlignedBB[] boxes() {
        if (collision!=null && cachedPlan==plan && cachedSide==side && cachedU==u && cachedV==v)
            return collision;
        cachedSide=side; cachedU=u; cachedV=v; cachedPlan=plan;
        if (plan==null) return collision=new AxisAlignedBB[0];
        int n=WorksGeometry.samples(plan);
        int[] cells=new int[n*n], solids=new int[36];
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) {
            double[] ab=plan.inverse(u+(x+.5)/n,v+(y+.5)/n);
            int part=WorksGeometry.part(plan,ab[0],ab[1]);
            if (solids[part]==0) solids[part]=plan.block(part)==null?-1:1;
            if (solids[part]>0) cells[y*n+x]=plan.mode==2?1:WorksGeometry.height(plan,part);
        }
        ArrayList<AxisAlignedBB> out=new ArrayList<AxisAlignedBB>();
        double back=plan.mode==0?.5-plan.depth/32.:0, scale=1./n;
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) {
            int i=y*n+x, height=cells[i];
            if (height==0) continue;
            int w=1,h=1;
            while(x+w<n && cells[i+w]==height) w++;
            next: while(y+h<n) {
                for(int c=0;c<w;c++) if (cells[i+h*n+c]!=height) break next;
                h++;
            }
            for(int row=0;row<h;row++) java.util.Arrays.fill(cells,i+row*n,i+row*n+w,0);
            double front=plan.mode==2?1./64:back+plan.depth/16.*height/100.;
            out.add(box(x*scale,y*scale,(x+w)*scale,(y+h)*scale,back,front));
        }
        return collision=out.toArray(new AxisAlignedBB[out.size()]);
    }
}
