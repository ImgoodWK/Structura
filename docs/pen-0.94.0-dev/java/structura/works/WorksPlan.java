package structura.works;

import java.util.Arrays;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;

/** Logical drawing. Wire data only contains indices. Tile saves also retain resolved materials. */
public final class WorksPlan {
    public int kind=1,w=2,h=6,turn,mode,left=5,right=5,diag=4,bar=3,depth=4,bevel=1,radius=3,segments;
    public boolean flip;
    public final int[] paint=new int[36];
    private final Block[] custom=new Block[4];
    private final int[] metadata=new int[4];
    static final int BYTES=50;
    private static final String[] names={"","lab_tile","brushed_steel","concrete","anodized","carbon_panel",
            "perforated_steel","vent","light_panel","neon_accent","blue","yellow","orange"};
    private static final int[] colors={0,0xe1e7e9,0xa2acb2,0x83878a,0x414852,0x20242a,0x6a7378,
            0x364048,0xfffcee,0x35ced6,0x354f9d,0xeac543,0xde7635,0xdc819a,0x99be86,0xac95d1,0xc8a280};

    public WorksPlan() {
        Arrays.fill(paint,4,36,-1);
        paint[0]=1; paint[1]=2; paint[2]=2;
    }
    public int count(){return segments==0?Math.max(1,Math.round((float)h/w)):segments;}
    public int width(){return (turn&1)==0?w:h;}
    public int height(){return (turn&1)==0?h:w;}
    public int material(int part){return paint[part]<0?paint[3]:paint[part];}
    public int color(int part){return colors[material(part)];}
    public int meta(int part){
        int i=material(part);
        return i>=13?metadata[i-13]:i==10?11:i==11?4:i==12?1:0;
    }
    public void bind(int slot,Block block,int meta){custom[slot]=block; metadata[slot]=meta;}
    public Block block(int part){
        int i=material(part);
        if(i==0) return null;
        if(i>=13) return custom[i-13];
        if(i>=10) return Blocks.wool;
        return Block.getBlockFromName("structura:structura_"+names[i]);
    }
    public static String label(int i){return StatCollector.translateToLocal("structura.works.mat"+i);}
    public double[] inverse(double a,double b){
        double x=turn==0?a:turn==1?b:turn==2?w-a:w-b;
        double y=turn==0?b:turn==1?h-a:turn==2?h-b:a;
        return new double[]{flip?w-x:x,y};
    }
    public boolean valid(){
        if(kind<0||kind>21||w<1||w>8||h<1||h>16||w*h>64||turn<0||turn>3||mode<0||mode>2
                ||left<1||left>16||right<1||right>16||diag<1||diag>16||bar<1||bar>16
                ||depth<1||depth>8||bevel<0||bevel>4||radius<0||radius>8||segments<0||segments>16) return false;
        for(int i=0;i<paint.length;i++) if(paint[i]<(i<4?0:-1)||paint[i]>16) return false;
        if(kind<3){
            double span=w-(left+right)/32., pitch=(double)h/count();
            if(span<=0 || pitch-(kind==2?0:bar/32.) <= diag/64.*Math.hypot(1,pitch/span)) return false;
            if(paint[0]+paint[1]>0 || kind!=2 && paint[2]>0) return true;
            for(int i=0;i<(kind==2?count()+1:2*count());i++) if(material(4+i)>0) return true;
            return false;
        }
        return paint[0]+paint[1]+paint[2]+paint[3]>0;
    }
    byte[] encode(){
        byte[] data=new byte[BYTES];
        int[] fields={kind,w,h,turn,mode,left,right,diag,bar,depth,bevel,radius,segments,flip?1:0};
        for(int i=0;i<fields.length;i++) data[i]=(byte)fields[i];
        for(int i=0;i<paint.length;i++) data[14+i]=(byte)paint[i];
        return data;
    }
    static WorksPlan decode(byte[] d){
        if(d.length!=BYTES || (d[13]&~1)!=0) return null;
        WorksPlan p=new WorksPlan();
        p.kind=d[0]; p.w=d[1]; p.h=d[2]; p.turn=d[3]; p.mode=d[4]; p.left=d[5]; p.right=d[6];
        p.diag=d[7]; p.bar=d[8]; p.depth=d[9]; p.bevel=d[10]; p.radius=d[11]; p.segments=d[12]; p.flip=d[13]!=0;
        for(int i=0;i<p.paint.length;i++) p.paint[i]=d[14+i];
        return p.valid()?p:null;
    }
    public NBTTagCompound save(){
        NBTTagCompound n=new NBTTagCompound();
        n.setByteArray("drawing",encode());
        for(int i=0;i<4;i++) if(custom[i]!=null){
            n.setString("id"+i,Block.blockRegistry.getNameForObject(custom[i]));
            n.setByte("meta"+i,(byte)metadata[i]);
        }
        return n;
    }
    public static WorksPlan load(NBTTagCompound n){
        if(n==null) return null;
        WorksPlan p=decode(n.getByteArray("drawing"));
        if(p!=null) for(int i=0;i<4;i++) if(n.hasKey("id"+i)){
            Block b=Block.getBlockFromName(n.getString("id"+i));
            p.bind(i,b==null||b==Blocks.air?Blocks.iron_block:b,n.getByte("meta"+i)&15);
        }
        return p;
    }
}
