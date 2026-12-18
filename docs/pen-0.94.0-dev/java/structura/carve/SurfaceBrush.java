package structura.carve;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import structura.decor.DecorExtra;
import structura.decor.DecorMark;
import structura.decor.IDecorHost;

/** Brush options live in the previously unused high bits of the film field. */
public final class SurfaceBrush {
    public static final int AGE=1<<12, EDGE=1<<13, PATCH=1<<14;
    public static int secondary(int film) { return (film>>5)&7; }
    public static int material(Block b) {
        if (b.getMaterial()==Material.iron) return 1;
        if (b.getMaterial()==Material.wood) return 4;
        return 6;
    }
    // Manual markings use icon UV. Select the exposed sides once, at construction time.
    public static int boundary(World w,int x,int y,int z,int side) {
        int[] a=CarveLink.axisA(side), b=CarveLink.axisB(side);
        int mask=0;
        for (int i=0;i<4;i++) {
            int[] axis=(i&1)==0?b:a;
            int sign=i==0 || i==3?-1:1;
            if ((i&1)==0 ? side>=2 : side==2 || side==5) sign=-sign;
            int u=x+axis[0]*sign,v=y+axis[1]*sign,t=z+axis[2]*sign;
            if (v<0 || v>=256) { mask|=1<<i; continue; }
            if (!w.blockExists(u,v,t)) continue;
            Block neighbor=w.getBlock(u,v,t);
            if (!neighbor.isOpaqueCube() && !(w.getTileEntity(u,v,t) instanceof IDecorHost)
                    || neighbor.getMaterial()==Material.glass || neighbor instanceof net.minecraft.block.BlockDoor)
                mask|=1<<i;
        }
        return mask;
    }
    static void paint(ItemStack pen,World w,int x,int y,int z,int side,boolean trim,int[] d) {
        int mode=CarveCfg.get(pen,trim?FaceStyle.TRIM:FaceStyle.BRUSH);
        if (trim) {
            int rgb=CarveCfg.get(pen,FaceStyle.TINT)!=0?
                    FaceStyle.rgb(FaceStyle.pack(pen,FaceStyle.RED,FaceStyle.BLUE)):0xe8b464;
            int edges=15, kind=DecorMark.MODE_MANUAL, width=DecorMark.WIDTH_STD;
            switch(mode) {
                case 0: kind=DecorMark.MODE_CTM; break;
                case 1: edges=4; width=2; break;
                case 2: edges=10; break;
                case 3: edges=5; break;
                case 4: width=1; kind=DecorMark.MODE_SINGLE; break;
                case 5: edges=1; width=2; break;
                case 6: d[2]=0; return;
                case 7:
                    edges=boundary(w,x,y,z,side);
                    if (edges==0) { d[2]=0; return; }
                    break;
            }
            d[2]=DecorMark.pack(kind,edges,width,rgb);
            return;
        }
        int previous=DecorExtra.wear(d[1]);
        if (mode==6) {
            d[1]=DecorExtra.withWearStrength(DecorExtra.withWear(d[1],0),0);
            d[3]=0;
            return;
        }
        int seed=x*73428767 ^ z*912931 ^ y*3911;
        seed^=seed>>>16;
        int type=material(w.getBlock(x,y,z));
        int strength=2+(seed&3);
        int film=0;
        switch (mode) {
            case 1: type=3; strength=3; break;
            case 2: film=EDGE; strength=5; break;
            case 3: film=(previous==0 || previous==5 || previous==type?3:previous)<<5; break;
            case 4: film=PATCH; type=6; strength=1; break;
            case 5: film=AGE; strength=1; break;
            case 7: type=1+Math.floorMod(seed,4); break;
        }
        d[1]=DecorExtra.withWearStrength(DecorExtra.withWear(d[1],type),strength);
        d[3]=film;
    }

    public static void weather(World w,int x,int y,int z,IDecorHost host) {
        if (w.isRemote || (host.filmData()&AGE)==0 || (w.getTotalWorldTime()+31L*x+17L*z+y)%12000!=0) return;
        if (!w.canBlockSeeTheSky(x,y+1,z)) return;
        int e=host.extraData(), k=DecorExtra.wearStrength(e);
        if (k<5) {
            host.setExtraData(DecorExtra.withWearStrength(e,Math.min(5,k+(w.isRaining()?2:1))));
            structura.decor.DecorOps.pushToNearby(w,(net.minecraft.tileentity.TileEntity)host);
        }
    }
    private SurfaceBrush() {}
}
