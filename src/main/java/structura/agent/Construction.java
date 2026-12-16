package structura.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.world.BlockEvent;
import structura.BlockB;
import structura.BlockBlend;
import structura.BlockCTM;
import structura.BlockFacade;
import structura.BlockHempFace;
import structura.BlockPanel;
import structura.BlockTrim;
import structura.Structura;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** One bounded transaction per request. The only possible replacement is air restored by undo. */
final class Construction {
    private final EntityPlayerMP owner;
    private final WorldServer world;
    private final Plot plot;
    private final Map<String,Integer> palette = new LinkedHashMap<>();
    private final ArrayDeque<List<Cell>> history = new ArrayDeque<>();

    Construction(EntityPlayerMP owner, Plot plot) {
        this.owner = owner;
        this.world = owner.getServerForPlayer();
        this.plot = plot;
        for (String id : new String[]{"stone","cobblestone","brick_block","iron_block","glass",
                "clay","hardened_clay","glowstone","nether_brick","obsidian","bookshelf"})
            allow("minecraft:" + id, 0);
        allow("minecraft:sandstone", 2);
        allow("minecraft:stonebrick", 3);
        allow("minecraft:planks", 5);
        allow("minecraft:quartz_block", 4);
        allow("minecraft:wool", 15);
        allow("minecraft:stained_glass", 15);
        allow("minecraft:stained_hardened_clay", 15);
        allow("chisel:hempcrete", 15);
        allow("chisel:neonite", 0);
        // CTM recomputes adjacent blocks outside the selection. Only admit stable material variants.
        for (Block block : Structura.ALL) {
            if (!(block instanceof BlockB) || block instanceof BlockCTM || block instanceof BlockTrim
                    || block instanceof BlockFacade) continue;
            int variants = block instanceof BlockBlend ? BlockBlend.STEPS :
                    block instanceof BlockPanel ? 1 : ((BlockB)block).itemVariants();
            allow(Block.blockRegistry.getNameForObject(block), Math.min(15,variants - 1));
        }
    }

    private void allow(String id, int maxMeta) {
        Block b = Block.getBlockFromName(id);
        if (b != null && b != Blocks.air && maxMeta >= 0) palette.put(id, maxMeta);
    }

    JsonObject palette() {
        JsonObject out = new JsonObject(), materials = new JsonObject();
        for (Map.Entry<String,Integer> e : palette.entrySet()) materials.addProperty(e.getKey(), e.getValue());
        out.add("maxMeta", materials);
        out.addProperty("architectureCraft", ArchSlope.block() != null);
        return out;
    }

    boolean canBuild() {
        return owner.capabilities.allowEdit;
    }

    int undoDepth() { return history.size(); }

    private static final class Cell {
        final Pos pos;
        final Block block, base;
        final int meta, baseMeta, direction;
        NBTTagCompound placed;
        ItemStack paid;

        Cell(Pos pos, Plan.Material m, Block base) {
            this.pos = pos;
            this.base = base;
            baseMeta = m.meta;
            direction = m.direction;
            block = direction < 0 ? base : ArchSlope.block();
            meta = direction < 0 ? baseMeta : 0;
            if (block == null) throw new IllegalArgumentException("ArchitectureCraft required for slope or beam");
        }

        NBTTagCompound tile(WorldServer w) {
            TileEntity te = w.getChunkFromBlockCoords(pos.x,pos.z).chunkTileEntityMap.get(
                    new ChunkPosition(pos.x & 15, pos.y, pos.z & 15));
            if (te == null || te.isInvalid()) return null;
            NBTTagCompound data = new NBTTagCompound();
            te.writeToNBT(data);
            return data;
        }

        boolean matches(WorldServer w) {
            return w.getBlock(pos.x,pos.y,pos.z) == block && w.getBlockMetadata(pos.x,pos.y,pos.z) == meta
                    && (direction < 0 || ArchSlope.matches(w,pos.x,pos.y,pos.z,base,baseMeta,direction));
        }
    }

    private IllegalArgumentException at(String problem, Pos p) {
        return new IllegalArgumentException(problem + " at offset " + p.offset(plot.a));
    }

    private void check(Cell c, boolean undo) {
        Pos p = c.pos;
        if (!world.blockExists(p.x,p.y,p.z)) throw at("Unloaded chunk",p);
        if (!owner.canPlayerEdit(p.x,p.y,p.z,1,null) || !world.canMineBlock(owner,p.x,p.y,p.z))
            throw at("Edit denied",p);
        if (undo) {
            if (!c.matches(world) || !java.util.Objects.equals(c.placed,c.tile(world))) throw at("Block changed",p);
        } else {
            if (world.getBlock(p.x,p.y,p.z) != Blocks.air || c.tile(world) != null) throw at("Occupied",p);
            if (!world.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(p.x,p.y,p.z,p.x+1,p.y+1,p.z+1)))
                throw at("Entity in the way",p);
        }
    }

    JsonObject plan(JsonObject request, boolean commit) {
        if (commit && !canBuild()) throw new IllegalArgumentException("Edit denied");
        Plan plan = new Plan(plot,request);
        List<Cell> cells = new ArrayList<>();
        Materials inventory = owner.capabilities.isCreativeMode ? null : new Materials(owner.inventory);
        JsonObject counts = new JsonObject(), missing = new JsonObject();
        Pos lo = null, hi = null;
        for (Map.Entry<Pos,Plan.Material> entry : plan.cells.entrySet()) {
            Pos p = entry.getKey();
            Plan.Material m = entry.getValue();
            if (!palette.containsKey(m.id) || m.meta > palette.get(m.id))
                throw new IllegalArgumentException("Unavailable material " + m.label() + " (see palette)");
            Cell c = new Cell(p,m,Block.getBlockFromName(m.id));
            check(c,false);
            cells.add(c);
            String key = m.label();
            counts.addProperty(key, counts.has(key) ? counts.get(key).getAsInt()+1 : 1);
            if (inventory != null) {
                // World-facing bits aren't item variants. A rotated pillar or face uses a plain stack.
                int damage = c.block instanceof BlockHempFace || c.block == Blocks.quartz_block
                        ? c.block.damageDropped(c.meta) : c.meta;
                c.paid = c.direction < 0 ? new ItemStack(c.block,1,damage) : ArchSlope.roofItem(c.base,c.baseMeta);
                if (!inventory.reserve(c.paid)) {
                    String need = c.direction < 0 ? m.id + "@" + damage : "RoofTile/" + m.id + "@" + m.meta;
                    missing.addProperty(need, missing.has(need) ? missing.get(need).getAsInt()+1 : 1);
                }
            }
            lo = lo == null ? p : lo.min(p);
            hi = hi == null ? p : hi.max(p);
        }
        if (commit) {
            if (!missing.entrySet().isEmpty()) throw new IllegalArgumentException("Missing items " + missing);
            apply(cells,false,inventory);
            history.push(cells);
            if (history.size() > 16) history.removeLast();
        }
        JsonObject result = new JsonObject();
        result.addProperty("placed",commit ? cells.size() : 0);
        result.addProperty("planned",cells.size());
        result.addProperty("canBuild",canBuild());
        result.addProperty("creative",inventory == null);
        result.add("missing",missing);
        result.addProperty("undoDepth",history.size());
        result.add("from",lo.offset(plot.a).json());
        result.add("to",hi.offset(plot.a).json());
        result.add("materials",counts);
        return result;
    }

    JsonObject undo() {
        if (!canBuild()) throw new IllegalArgumentException("Edit denied");
        List<Cell> cells = history.peek();
        if (cells == null) throw new IllegalArgumentException("No build in this session");
        Materials inventory = cells.get(0).paid == null ? null : new Materials(owner.inventory);
        for (Cell c : cells) {
            check(c,true);
            if (inventory != null) inventory.refund(c.paid);
        }
        for (Cell c : cells) {
            Pos p = c.pos;
            if (MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(p.x,p.y,p.z,world,c.block,c.meta,owner)))
                throw at("Break canceled",p);
        }
        apply(cells,true,inventory);
        history.pop();
        JsonObject result = new JsonObject();
        result.addProperty("removed",cells.size());
        result.addProperty("refunded",inventory == null ? 0 : cells.size());
        result.addProperty("undoDepth",history.size());
        return result;
    }

    private void apply(List<Cell> cells, boolean undo, Materials inventory) {
        if (world.captureBlockSnapshots || world.restoringBlockSnapshots) throw new IllegalStateException("World busy");
        List<BlockSnapshot> old = new ArrayList<>();
        boolean committed = false;
        try {
            for (Cell c : cells) {
                check(c,undo);
                Pos p = c.pos;
                old.add(BlockSnapshot.getBlockSnapshot(world,p.x,p.y,p.z));
                // Like WorksBuild, sync clients but don't cascade neighbor physics beyond the plot.
                if (!world.setBlock(p.x,p.y,p.z,undo ? Blocks.air : c.block,undo ? 0 : c.meta,2))
                    throw at("Write failed",p);
                if (!undo && c.direction >= 0)
                    ArchSlope.install(world,p.x,p.y,p.z,c.base,c.baseMeta,c.direction);
            }
            if (!undo) {
                BlockEvent.PlaceEvent event = old.size() == 1
                        ? ForgeEventFactory.onPlayerBlockPlace(owner,old.get(0),ForgeDirection.UP)
                        : ForgeEventFactory.onPlayerMultiBlockPlace(owner,old,ForgeDirection.UP);
                if (event.isCanceled()) throw new IllegalArgumentException("Placement canceled");
            }
            for (Cell c : cells) {
                Pos p = c.pos;
                if (undo ? world.getBlock(p.x,p.y,p.z) != Blocks.air : !c.matches(world))
                    throw at("Readback failed",p);
                if (!undo) {
                    c.placed = c.tile(world);
                    if (c.block.hasTileEntity(c.meta) && c.placed == null) throw at("Missing tile",p);
                }
            }
            if (!undo && (inventory == null) != owner.capabilities.isCreativeMode)
                throw new IllegalStateException("Game mode changed");
            if (inventory != null) inventory.commit();
            committed = true;
        } finally {
            if (!committed) rollback(old);
        }
    }

    private void rollback(List<BlockSnapshot> old) {
        boolean failed = false;
        world.restoringBlockSnapshots = true;
        try {
            for (int i = old.size()-1; i >= 0; i--) {
                BlockSnapshot s = old.get(i);
                try {
                    if (!s.restore(true,false) || s.getCurrentBlock() != s.getReplacedBlock()) failed = true;
                } catch (RuntimeException error) {
                    failed = true;
                    FMLLog.severe("[Structura] Anchor rollback at %d,%d,%d failed: %s",s.x,s.y,s.z,error);
                }
            }
        } finally {
            world.restoringBlockSnapshots = false;
        }
        if (failed) throw new IllegalStateException("Incomplete rollback. Inspect the area before continuing");
    }
}
