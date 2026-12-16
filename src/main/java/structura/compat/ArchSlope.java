package structura.compat;

import com.google.gson.JsonObject;
import cpw.mods.fml.common.Loader;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;

/** Optional ArchitectureCraft 1.12.19 roof tiles. World access belongs on the server thread. */
public final class ArchSlope {
    private ArchSlope() {}

    private static final int ROOF_TILE=0, ROOF_TILE_SE=112;
    // Keep Beiling's directions 0..3. In each group of four, bit 1 selects the upper wedge.
    // RenderRoof.renderSlope fills y <= z. Matrix3 applies rotY(turn * 90) first,
    // then rotX(180) for side 1, flipping Y and Z together. Only east/west swap turns.
    private static final String[] RISE={"east","west","east","west","south","north","south","north"};
    private static final byte[] TURN={1,3,3,1,0,2,0,2};
    private static volatile Block shape;

    /** Rise is the direction in which the sloped surface gains height, for either solid half. */
    public static int direction(String rise,boolean upper) {
        for (int d=0;d<RISE.length;d++)
            if (RISE[d].equals(rise) && upper(d)==upper) return d;
        throw new IllegalArgumentException("Invalid roof rise: "+rise);
    }

    private static int checked(int d) {
        if (d<0 || d>=RISE.length) throw new IllegalArgumentException("Invalid roof direction: "+d);
        return d;
    }

    public static String rise(int d) { return RISE[checked(d)]; }
    public static boolean upper(int d) { return side(d)==1; }
    public static int side(int d) { return (checked(d)>>1)&1; }
    public static int turn(int d) { return TURN[checked(d)]; }

    public static Block block() {
        if (shape!=null) return shape;
        try {
            if (!Loader.isModLoaded("ArchitectureCraft")) return null;
            Object content=Class.forName("gcewing.architecture.ArchitectureCraft").getField("content").get(null);
            if (content==null) return null;
            Object value=content.getClass().getField("blockShape").get(content);
            if (value instanceof Block && value!=Blocks.air) shape=(Block)value;
            return shape;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private static TileEntity tile(WorldServer w,int x,int y,int z,boolean inspect) {
        Block b=block();
        if (b==null || w==null || !w.blockExists(x,y,z)) return null;
        Block actual=w.getBlock(x,y,z);
        // Both shape and shapeSE are BlockShape. Only inspect the latter, never install into it.
        if (actual!=b && !(inspect && b.getClass().isInstance(actual))) return null;
        // World.getTileEntity can create a missing tile. A survey must leave the chunk untouched.
        TileEntity te=inspect
                ? (TileEntity)w.getChunkFromBlockCoords(x,z).chunkTileEntityMap.get(new ChunkPosition(x&15,y,z&15))
                : w.getTileEntity(x,y,z);
        return te!=null && !te.isInvalid() &&
                te.getClass().getName().equals("gcewing.architecture.common.tile.TileShape")?te:null;
    }

    private static String name(Block material,int meta,int direction) {
        if (material==null || material==Blocks.air || meta<0 || meta>15 || direction<0 || direction>=RISE.length)
            return null;
        Block b=block();
        if (b==null || b.getClass().isInstance(material)) return null;
        return Block.blockRegistry.getNameForObject(material);
    }

    /** Exact plain sawbench output. No custom names, paint, secondary materials or disabled joins. */
    public static ItemStack roofItem(Block material,int meta) {
        String id=name(material,meta,0);
        if (id==null) throw new IllegalArgumentException("Invalid ArchitectureCraft material");
        ItemStack item=new ItemStack(block(),1,0);
        NBTTagCompound n=new NBTTagCompound();
        n.setInteger("Shape",ROOF_TILE);
        n.setString("BaseName",id);
        n.setInteger("BaseData",meta);
        item.setTagCompound(n);
        return item;
    }

    /** Configure an already placed shape block and verify its serialized state. */
    public static void install(WorldServer w,int x,int y,int z,Block material,int meta,int direction) {
        String id=name(material,meta,direction);
        if (id==null) throw new IllegalArgumentException("Invalid ArchitectureCraft slope");
        TileEntity te=tile(w,x,y,z,false);
        if (te==null) throw new IllegalStateException("Missing ArchitectureCraft TileShape at "+x+","+y+","+z);
        NBTTagCompound n=new NBTTagCompound();
        te.writeToNBT(n);
        n.setInteger("Shape",ROOF_TILE);
        n.setString("BaseName",id);
        n.setInteger("BaseData",meta);
        n.setByte("side",(byte)side(direction));
        n.setByte("turn",(byte)turn(direction));
        n.removeTag("offsetX");
        n.removeTag("Disconnected");
        n.removeTag("Name2");
        n.removeTag("Data2");
        te.readFromNBT(n);
        te.markDirty();
        w.markBlockForUpdate(x,y,z);
        if (!matches(w,x,y,z,material,meta,direction))
            throw new IllegalStateException("ArchitectureCraft slope did not round-trip at "+x+","+y+","+z);
    }

    public static boolean matches(WorldServer w,int x,int y,int z,Block material,int meta,int direction) {
        String id=name(material,meta,direction);
        if (id==null) return false;
        TileEntity te=tile(w,x,y,z,true);
        if (te==null || w.getBlock(x,y,z)!=block()) return false;
        NBTTagCompound n=new NBTTagCompound();
        te.writeToNBT(n);
        // TileArchitecture omits zero side and turn bytes. NBT's default of zero is intentional.
        return n.hasKey("Shape") && n.getInteger("Shape")==ROOF_TILE && id.equals(n.getString("BaseName"))
                && n.hasKey("BaseData") && n.getInteger("BaseData")==meta && n.getByte("side")==side(direction)
                && n.getByte("turn")==turn(direction) && n.getByte("offsetX")==0
                && n.getInteger("Disconnected")==0 && n.getString("Name2").isEmpty();
    }

    /** Read a loaded AC shape without changing it. Only flat-based roof wedges have a known rise. */
    public static JsonObject describe(WorldServer w,int x,int y,int z) {
        TileEntity te=tile(w,x,y,z,true);
        if (te==null) return null;
        NBTTagCompound n=new NBTTagCompound();
        te.writeToNBT(n);
        if (!n.hasKey("Shape") || !n.hasKey("BaseData") || n.getString("BaseName").isEmpty()) return null;
        int kind=n.getInteger("Shape"), side=n.getByte("side"), turn=n.getByte("turn");
        JsonObject info=new JsonObject();
        info.addProperty("shape",kind);
        info.addProperty("side",side);
        info.addProperty("turn",turn);
        info.addProperty("BaseName",n.getString("BaseName"));
        info.addProperty("BaseData",n.getInteger("BaseData"));
        if (kind==ROOF_TILE || kind==ROOF_TILE_SE) {
            for (int d=0;d<RISE.length;d++) {
                if (side(d)!=side || turn(d)!=turn) continue;
                info.addProperty("rise",rise(d));
                info.addProperty("upper",upper(d));
                break;
            }
        }
        return info;
    }
}
