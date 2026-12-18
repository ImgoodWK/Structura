package structura.works;

import java.util.ArrayList;
import java.util.UUID;
import java.util.WeakHashMap;

import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;
import structura.Structura;
import structura.carve.CarveEdits;
import structura.carve.InventoryCarve;

/** Server-thread only. The pen carries a receipt number, never a client-supplied refund. */
public final class WorksBuild {
    private static final String RECEIPT="worksReceipt";
    private static final WeakHashMap<EntityPlayerMP,WorksBuild> LAST=new WeakHashMap<>();
    private final long id=UUID.randomUUID().getLeastSignificantBits();
    private final int dimension,x,y,z,side;
    private final ArrayList<Cell> cells=new ArrayList<>();
    private final ItemStack[] paid=new ItemStack[4];
    private NBTTagCompound drawing;

    private WorksBuild(World w,int x,int y,int z,int side) {
        dimension=w.provider.dimensionId;
        this.x=x; this.y=y; this.z=z; this.side=side;
    }

    private static final class Cell {
        final int x,y,z,u,v;
        Cell(int x,int y,int z,int u,int v) {
            this.x=x; this.y=y; this.z=z; this.u=u; this.v=v;
        }
        WorksTile tile(World w) {
            TileEntity t=w.getTileEntity(x,y,z);
            return t instanceof WorksTile && !t.isInvalid() ? (WorksTile)t : null;
        }
    }

    private static boolean fail(EntityPlayer p,String key,Object... args) {
        p.addChatMessage(new ChatComponentTranslation("structura.works.build."+key,args));
        return false;
    }

    private static boolean editable(EntityPlayer p,ItemStack pen,int x,int y,int z,int side) {
        World w=p.worldObj;
        return y>=0 && y<w.getActualHeight() && w.blockExists(x,y,z)
                && p.canPlayerEdit(x,y,z,side,pen) && w.canMineBlock(p,x,y,z);
    }

    // Same sample centres as the collision mask. Bit zero denotes any visible part.
    private static int mask(WorksPlan plan,int u,int v) {
        int n=WorksGeometry.samples(plan), bits=0;
        for(int j=0;j<n;j++) for(int i=0;i<n;i++) {
            double[] q=plan.inverse(u+(i+.5)/n,v+(j+.5)/n);
            int material=plan.material(WorksGeometry.part(plan,q[0],q[1]));
            if(material!=0) bits|=1;
            if(material>=13) bits|=2<<(material-13);
        }
        return bits;
    }

    public static boolean place(EntityPlayer player,ItemStack pen,WorksPlan plan,int x,int y,int z,int side) {
        if(!(player instanceof EntityPlayerMP) || player.worldObj.isRemote || pen==null ||
                InventoryCarve.tool(player)!=pen || pen.stackSize!=1) return false;
        if(side<0 || side>5 || plan==null || !plan.valid()) return fail(player,"invalid");
        if(player.getDistanceSq(x+.5,y+.5,z+.5)>64) return fail(player,"distance");
        if(!editable(player,pen,x,y,z,side)) return fail(player,"denied");
        if(player.worldObj.isAirBlock(x,y,z) || player.worldObj.getBlock(x,y,z).getMaterial().isLiquid())
            return fail(player,"support");
        WorksBuild job=new WorksBuild(player.worldObj,x,y,z,side);
        // Only copy drawing indices. Bindings from a picked tile are never trusted.
        return job.place((EntityPlayerMP)player,pen,WorksPlan.decode(plan.encode()));
    }

    private boolean place(EntityPlayerMP p,ItemStack pen,WorksPlan plan) {
        World w=p.worldObj;
        ForgeDirection dir=ForgeDirection.getOrientation(side);
        int used=0;
        for(int v=0;v<plan.height();v++) for(int u=0;u<plan.width();u++) {
            int bits=mask(plan,u,v);
            if(bits==0) continue;
            used|=bits;
            int[] o=WorksTile.offset(side,u,v);
            int a=x+o[0], b=y+o[1], d=z+o[2];
            if(plan.kind>=3) {
                if(!editable(p,pen,a,b,d,side)) return fail(p,"denied");
                if(w.isAirBlock(a,b,d) || w.getBlock(a,b,d).getMaterial().isLiquid())
                    return fail(p,"support");
            }
            Cell c=new Cell(a+dir.offsetX,b+dir.offsetY,d+dir.offsetZ,u,v);
            if(!editable(p,pen,c.x,c.y,c.z,side)) return fail(p,"denied");
            if(w.getBlock(c.x,c.y,c.z)!=Blocks.air) return fail(p,"occupied",c.x,c.y,c.z);
            cells.add(c);
        }
        if(cells.isEmpty()) return fail(p,"empty");
        InventoryCarve bag=new InventoryCarve(p);
        for(int i=0;i<4;i++) if((used & (2<<i))!=0) {
            ItemStack s=bag.getStackInSlot(i);
            if(s==null || s.stackSize<1 || !bag.isItemValidForSlot(i,s)) return fail(p,"slot",i+1);
            Block b=Block.getBlockFromItem(s.getItem());
            int meta=s.getItem().getMetadata(s.getItemDamage());
            if(b==Blocks.air || b==Structura.worksBlock || meta<0 || meta>15) return fail(p,"slot",i+1);
            plan.bind(i,b,meta);
            if(!p.capabilities.isCreativeMode) {
                paid[i]=s.copy();
                paid[i].stackSize=1;
            }
        }
        drawing=plan.save();
        // Avoid trapping players, while allowing them to stand in truss openings.
        WorksTile preview=new WorksTile();
        preview.plan=plan; preview.side=side;
        for(Cell c:cells) {
            if(w.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(c.x,c.y,c.z,c.x+1,c.y+1,c.z+1)))
                continue;
            preview.u=c.u; preview.v=c.v;
            for(AxisAlignedBB box:preview.boxes())
                if(!w.checkNoEntityCollision(box.getOffsetBoundingBox(c.x,c.y,c.z)))
                    return fail(p,"occupied",c.x,c.y,c.z);
        }
        return apply(p,pen,false);
    }

    private boolean matches(World w,Cell c) {
        if(!w.blockExists(c.x,c.y,c.z) || w.getBlock(c.x,c.y,c.z)!=Structura.worksBlock
                || w.getBlockMetadata(c.x,c.y,c.z)!=0) return false;
        WorksTile t=c.tile(w);
        return t!=null && t.group==id && t.u==c.u && t.v==c.v && t.side==side
                && t.plan!=null && drawing.equals(t.plan.save());
    }

    public static boolean undo(EntityPlayerMP p,ItemStack pen) {
        if(p==null || p.worldObj.isRemote || pen==null || InventoryCarve.tool(p)!=pen || pen.stackSize!=1)
            return false;
        WorksBuild job=LAST.get(p);
        if(job==null || !pen.hasTagCompound() || pen.getTagCompound().getLong(RECEIPT)!=job.id)
            return fail(p,"none");
        World w=p.worldObj;
        if(w.provider.dimensionId!=job.dimension || p.getDistanceSq(job.x+.5,job.y+.5,job.z+.5)>64)
            return fail(p,"distance");
        for(Cell c:job.cells) {
            if(!job.matches(w,c)) return fail(p,"changed");
            if(!editable(p,pen,c.x,c.y,c.z,job.side) || MinecraftForge.EVENT_BUS.post(
                    new BlockEvent.BreakEvent(c.x,c.y,c.z,w,Structura.worksBlock,0,p)))
                return fail(p,"denied");
        }
        return job.apply(p,pen,true);
    }

    private boolean materials(EntityPlayerMP p,InventoryCarve bag,boolean undo) {
        for(int i=0;i<4;i++) if(paid[i]!=null) {
            ItemStack s=bag.getStackInSlot(i);
            if(s==null && undo) continue;
            if(s==null || s.stackSize<1 || !s.isItemEqual(paid[i]) || !ItemStack.areItemStackTagsEqual(s,paid[i])
                    || undo && s.stackSize>=Math.min(bag.getInventoryStackLimit(),s.getMaxStackSize()))
                return fail(p,undo?"refund":"slot",i+1);
        }
        return true;
    }

    private boolean apply(EntityPlayerMP p,ItemStack pen,boolean undo) {
        World w=p.worldObj;
        if(InventoryCarve.tool(p)!=pen || undo && LAST.get(p)!=this) return fail(p,"changed");
        InventoryCarve bag=new InventoryCarve(p);
        if(!materials(p,bag,undo)) return false;
        ItemStack before=pen.copy();
        WorksBuild previous=LAST.get(p);
        ArrayList<BlockSnapshot> old=new ArrayList<>();
        int snapshotStart=w.capturedBlockSnapshots.size();
        boolean outer=w.captureBlockSnapshots, committed=false, writing=false;
        try {
            for(Cell c:cells) {
                if(undo ? !matches(w,c) : w.getBlock(c.x,c.y,c.z)!=Blocks.air) return fail(p,"changed");
                old.add(BlockSnapshot.getBlockSnapshot(w,c.x,c.y,c.z));
                if(!w.setBlock(c.x,c.y,c.z,undo?Blocks.air:Structura.worksBlock,0,2))
                    return fail(p,"failed");
                if(!undo) {
                    WorksTile t=c.tile(w);
                    if(t==null) return fail(p,"failed");
                    t.group=id; t.side=side; t.u=c.u; t.v=c.v; t.plan=WorksPlan.load(drawing);
                    t.markDirty();
                }
            }
            // Item.onItemUse is already wrapped by ForgeHooks, including cancellation
            // and stack restoration. Only direct server callers need their own event.
            if(!undo && !outer) {
                ForgeDirection dir=ForgeDirection.getOrientation(side);
                BlockEvent.PlaceEvent event=old.size()==1 ? ForgeEventFactory.onPlayerBlockPlace(p,old.get(0),dir)
                        : ForgeEventFactory.onPlayerMultiBlockPlace(p,old,dir);
                if(event.isCanceled()) return fail(p,"denied");
            }
            if(InventoryCarve.tool(p)!=pen || !ItemStack.areItemStacksEqual(before,pen)) return fail(p,"changed");
            for(Cell c:cells) if(undo ? w.getBlock(c.x,c.y,c.z)!=Blocks.air : !matches(w,c))
                return fail(p,"changed");
            writing=true;
            for(int i=0;i<4;i++) if(paid[i]!=null) {
                if(!undo) bag.decrStackSize(i,1);
                else {
                    ItemStack s=bag.getStackInSlot(i);
                    if(s==null) s=paid[i].copy();
                    else s.stackSize++;
                    bag.setInventorySlotContents(i,s);
                }
            }
            if(undo) {
                LAST.remove(p);
                pen.getTagCompound().removeTag(RECEIPT);
            } else {
                if(!pen.hasTagCompound()) pen.setTagCompound(new NBTTagCompound());
                pen.getTagCompound().setLong(RECEIPT,id);
                LAST.put(p,this);
            }
            committed=true;
        } catch(RuntimeException e) {
            FMLLog.severe("[Structura] Works transaction %s failed: %s",id,e);
            return fail(p,"failed");
        } finally {
            if(!committed) {
                if(writing) pen.setTagCompound(before.getTagCompound());
                boolean restoring=w.restoringBlockSnapshots;
                try {
                    w.restoringBlockSnapshots=true;
                    w.captureBlockSnapshots=false;
                    for(int i=old.size()-1;i>=0;i--) {
                        if(!old.get(i).restore(true,false)) FMLLog.severe("[Structura] Works rollback %s cell %s",id,i);
                        Cell c=cells.get(i);
                        w.markBlockForUpdate(c.x,c.y,c.z);
                    }
                } finally {
                    w.restoringBlockSnapshots=restoring;
                    w.captureBlockSnapshots=outer;
                    if(outer) while(w.capturedBlockSnapshots.size()>snapshotStart)
                        w.capturedBlockSnapshots.remove(w.capturedBlockSnapshots.size()-1);
                }
            }
        }
        p.inventory.markDirty();
        for(Cell c:cells) {
            w.markBlockForUpdate(c.x,c.y,c.z);
            if(!undo && !outer) WorksSync.push(c.tile(w));
        }
        // Forge fires its placement event after Item.onItemUse returns. Defer
        // the extra tile packets until canceled snapshots have been restored.
        if(!undo && outer) CarveEdits.enqueue(p,held->{
            if(p.worldObj!=w) return;
            if(LAST.get(p)==this && held.hasTagCompound() && previous!=null
                    && held.getTagCompound().getLong(RECEIPT)==previous.id
                    && !matches(w,cells.get(0))) LAST.put(p,previous);
            for(Cell c:cells) if(matches(w,c)) WorksSync.push(c.tile(w));
        });
        if(undo) p.addChatMessage(new ChatComponentTranslation("structura.works.build.undone",cells.size()));
        return true;
    }
}
