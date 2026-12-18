package structura.works;

import java.util.List;
import java.util.Random;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;

public final class WorksBlock extends BlockContainer {
    public static int renderId=-1;
    public WorksBlock() {
        super(Material.iron);
        setBlockName("structura.works");
        setBlockTextureName("iron_block");
        setHardness(2.5F);
        setResistance(8);
        setLightOpacity(0);
        setStepSound(soundTypeMetal);
    }
    @Override public TileEntity createNewTileEntity(World world,int meta) { return new WorksTile(); }
    @Override public boolean renderAsNormalBlock() { return false; }
    @Override public boolean isOpaqueCube() { return false; }
    @Override public int getRenderType() { return renderId; }
    @Override public int quantityDropped(Random random) { return 0; }

    private static AxisAlignedBB[] boxes(World world,int x,int y,int z) {
        TileEntity te=world.getTileEntity(x,y,z);
        return te instanceof WorksTile?((WorksTile)te).boxes():null;
    }
    @Override public AxisAlignedBB getCollisionBoundingBoxFromPool(World world,int x,int y,int z) {
        AxisAlignedBB[] boxes=boxes(world,x,y,z);
        if (boxes==null || boxes.length==0) return null;
        double x0=1,y0=1,z0=1,x1=0,y1=0,z1=0;
        for(AxisAlignedBB b:boxes) {
            x0=Math.min(x0,b.minX); x1=Math.max(x1,b.maxX);
            y0=Math.min(y0,b.minY); y1=Math.max(y1,b.maxY);
            z0=Math.min(z0,b.minZ); z1=Math.max(z1,b.maxZ);
        }
        return AxisAlignedBB.getBoundingBox(x+x0,y+y0,z+z0,x+x1,y+y1,z+z1);
    }
    @Override public AxisAlignedBB getSelectedBoundingBoxFromPool(World world,int x,int y,int z) {
        AxisAlignedBB bound=getCollisionBoundingBoxFromPool(world,x,y,z);
        return bound==null?super.getSelectedBoundingBoxFromPool(world,x,y,z):bound;
    }
    @Override @SuppressWarnings({"rawtypes","unchecked"})
    public void addCollisionBoxesToList(World world,int x,int y,int z,AxisAlignedBB mask,List list,Entity entity) {
        AxisAlignedBB[] boxes=boxes(world,x,y,z);
        if (boxes==null) return;
        for(AxisAlignedBB b:boxes) {
            if (mask.maxX>x+b.minX && mask.minX<x+b.maxX && mask.maxY>y+b.minY &&
                    mask.minY<y+b.maxY && mask.maxZ>z+b.minZ && mask.minZ<z+b.maxZ)
                list.add(b.getOffsetBoundingBox(x,y,z));
        }
    }
    @Override public MovingObjectPosition collisionRayTrace(World world,int x,int y,int z,Vec3 from,Vec3 to) {
        AxisAlignedBB[] boxes=boxes(world,x,y,z);
        if (boxes==null) return null;
        Vec3 start=from.addVector(-x,-y,-z),end=to.addVector(-x,-y,-z);
        MovingObjectPosition nearest=null;
        double distance=Double.MAX_VALUE;
        for(AxisAlignedBB b:boxes) {
            MovingObjectPosition hit=b.calculateIntercept(start,end);
            if (hit==null) continue;
            double d=start.squareDistanceTo(hit.hitVec);
            if (d<distance) { nearest=hit; distance=d; }
        }
        return nearest==null?null:new MovingObjectPosition(x,y,z,nearest.sideHit,nearest.hitVec.addVector(x,y,z));
    }
}
