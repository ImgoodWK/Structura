package structura.agent;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.MathHelper;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** Server-thread survey of loaded cells. All reported positions are relative to marker A. */
final class Survey {
    private static final int LIVING_LIMIT = 32, ARCH_LIMIT = 256;
    private final Pos origin, lo, hi;
    private final boolean details;
    private final Map<String, State> blocks = new LinkedHashMap<>();
    private final Map<String, Risk> risks = new LinkedHashMap<>();
    private final JsonArray living = new JsonArray(), architecture = new JsonArray(), rle = new JsonArray();
    private final int[] light = new int[16];
    private final StringBuilder levels = new StringBuilder();
    private int loadedChunks, unknownChunks, unknown, air, tiles, livingCount, architectureCount;
    private int minLight = 16, maxLight = -1, runIndex, runLength;
    private Pos minAt, maxAt;
    private State last;

    static JsonObject inspect(WorldServer w, Plot plot, JsonObject request) {
        return new Survey(plot.a, plot.scan(request), Plot.flag(request, "details")).read(w);
    }

    private Survey(Pos origin, Pos[] bounds, boolean details) {
        this.origin = origin;
        lo = bounds[0];
        hi = bounds[1];
        this.details = details;
    }

    private JsonObject read(WorldServer w) {
        int cx = lo.x >> 4, cz = lo.z >> 4;
        int columns = (hi.x >> 4) - cx + 1, rows = (hi.z >> 4) - cz + 1;
        Chunk[] chunks = new Chunk[columns * rows];
        // provideChunk may generate terrain. Fetch each chunk once from the server's loaded map.
        for (int j = 0; j < rows; j++) for (int i = 0; i < columns; i++) {
            long key = ChunkCoordIntPair.chunkXZ2Int(cx + i, cz + j);
            Chunk c = (Chunk)w.theChunkProviderServer.loadedChunkHashMap.getValueByKey(key);
            if (c == null || !c.isChunkLoaded || c instanceof EmptyChunk) {
                unknownChunks++;
                continue;
            }
            chunks[j * columns + i] = c;
            loadedChunks++;
            creatures(c);
        }

        Block shape = details ? ArchSlope.block() : null;
        for (int y = lo.y; y <= hi.y; y++) for (int z = lo.z; z <= hi.z; z++) {
            int row = ((z >> 4) - cz) * columns;
            for (int x = lo.x; x <= hi.x; x++) {
                Chunk c = chunks[row + (x >> 4) - cx];
                if (c == null) {
                    unknown++;
                    risk("unloaded", x, y, z);
                    if (details) encode(-1, '?');
                    continue;
                }
                int u = x & 15, v = z & 15;
                Block block = c.getBlock(u, y, v);
                State state = count(block, c.getBlockMetadata(u, y, v));
                if (block == Blocks.air) air++;
                if (state.risk != null) risk(state.risk, x, y, z);
                // World.getTileEntity can instantiate a missing TE. Inspect the existing map only.
                if (!c.chunkTileEntityMap.isEmpty()) {
                    TileEntity tile = c.chunkTileEntityMap.get(new ChunkPosition(u, y, v));
                    if (tile != null && !tile.isInvalid()) {
                        tiles++;
                        risk("tileEntity", x, y, z);
                    }
                }
                int value = c.getSavedLightValue(EnumSkyBlock.Block, u, y, v);
                light[value]++;
                if (value < minLight) { minLight = value; minAt = offset(x, y, z); }
                if (value > maxLight) { maxLight = value; maxAt = offset(x, y, z); }
                if (details) {
                    encode(state.index, Character.forDigit(value, 16));
                    if (shape != null && shape.getClass().isInstance(block)) shape(w, x, y, z);
                }
            }
        }
        return result();
    }

    private Pos offset(int x, int y, int z) {
        return new Pos(x - origin.x, y - origin.y, z - origin.z);
    }

    private static final class State {
        final Block block;
        final int meta, index;
        final String risk;
        int count;

        State(Block block, int meta, int index) {
            this.block = block;
            this.meta = meta;
            this.index = index;
            Material m = block.getMaterial();
            if (m == Material.lava) risk = "lava";
            else if (m == Material.water) risk = "water";
            else if (m.isLiquid()) risk = "liquid";
            else if (m == Material.fire) risk = "fire";
            else if (m == Material.cactus) risk = "cactus";
            else if (m == Material.portal) risk = "portal";
            else if (block instanceof BlockFalling) risk = "fallingBlock";
            else risk = null;
        }
    }

    private State count(Block block, int meta) {
        // Avoid registry lookups and string allocation on long runs of the same block.
        if (last == null || last.block != block || last.meta != meta) {
            String id = Block.blockRegistry.getNameForObject(block);
            String key = (id == null ? "unregistered" : id) + "@" + meta;
            last = blocks.get(key);
            if (last == null) {
                last = new State(block, meta, blocks.size());
                blocks.put(key, last);
            }
        }
        last.count++;
        return last;
    }

    private static final class Risk {
        int count;
        final JsonArray examples = new JsonArray();
    }

    private void risk(String kind, int x, int y, int z) {
        Risk risk = risks.computeIfAbsent(kind, k -> new Risk());
        if (++risk.count <= 3) risk.examples.add(offset(x, y, z).json());
    }

    private void creatures(Chunk chunk) {
        for (int i = lo.y >> 4; i <= hi.y >> 4 && i < chunk.entityLists.length; i++) {
            for (Object item : chunk.entityLists[i]) {
                if (!(item instanceof EntityLivingBase) || item instanceof EntityPlayer) continue;
                EntityLivingBase e = (EntityLivingBase)item;
                if (e.isDead || !e.isEntityAlive()) continue;
                int x = MathHelper.floor_double(e.posX), y = MathHelper.floor_double(e.posY);
                int z = MathHelper.floor_double(e.posZ);
                if (x < lo.x || x > hi.x || y < lo.y || y > hi.y || z < lo.z || z > hi.z) continue;
                if (e instanceof IMob) risk("hostile", x, y, z);
                if (++livingCount > LIVING_LIMIT) continue;
                String type = EntityList.getEntityString(e);
                JsonObject info = new JsonObject();
                info.addProperty("type", type == null ? "unregistered" : type.substring(0, Math.min(120, type.length())));
                info.add("at", offset(x, y, z).json());
                living.add(info);
            }
        }
    }

    private void shape(WorldServer w, int x, int y, int z) {
        if (++architectureCount > ARCH_LIMIT) return;
        JsonObject info = ArchSlope.describe(w, x, y, z);
        if (info == null) {
            info = new JsonObject();
            info.addProperty("unknown", true);
        }
        info.add("at", offset(x, y, z).json());
        architecture.add(info);
    }

    private void encode(int index, char level) {
        levels.append(level);
        if (index != runIndex) {
            flush();
            runIndex = index;
        }
        runLength++;
    }

    private void flush() {
        if (runLength == 0) return;
        rle.add(new JsonPrimitive(runIndex));
        rle.add(new JsonPrimitive(runLength));
        runLength = 0;
    }

    private JsonObject result() {
        JsonObject result = new JsonObject();
        result.add("from", lo.offset(origin).json());
        result.add("to", hi.offset(origin).json());
        result.add("size", hi.offset(lo).add(1, 1, 1).json());
        long cells = Plot.volume(lo, hi);
        result.addProperty("cells", cells);
        result.addProperty("known", cells - unknown);
        result.addProperty("unknown", unknown);
        result.addProperty("loadedChunks", loadedChunks);
        result.addProperty("unknownChunks", unknownChunks);
        result.addProperty("air", air);
        result.addProperty("tileEntities", tiles);
        JsonObject counts = new JsonObject();
        for (Map.Entry<String, State> e : blocks.entrySet()) counts.addProperty(e.getKey(), e.getValue().count);
        result.add("blocks", counts);
        JsonObject hazards = new JsonObject();
        for (Map.Entry<String, Risk> e : risks.entrySet()) {
            JsonObject info = new JsonObject();
            info.addProperty("count", e.getValue().count);
            info.add("examples", e.getValue().examples);
            hazards.add(e.getKey(), info);
        }
        result.add("risks", hazards);
        result.add("living", living);
        result.addProperty("livingCount", livingCount);
        result.addProperty("livingTruncated", livingCount > living.size());

        JsonObject lighting = new JsonObject();
        JsonArray histogram = new JsonArray();
        for (int count : light) histogram.add(new JsonPrimitive(count));
        lighting.add("histogram", histogram);
        if (minAt != null) {
            lighting.addProperty("min", minLight);
            lighting.addProperty("max", maxLight);
            lighting.add("minAt", minAt.json());
            lighting.add("maxAt", maxAt.json());
        }
        result.add("blockLight", lighting);
        if (details) {
            flush();
            JsonArray palette = new JsonArray();
            for (String key : blocks.keySet()) palette.add(new JsonPrimitive(key));
            result.addProperty("order", "y,z,x");
            result.add("palette", palette);
            result.add("rle", rle); // Flat [palette index, length, ...], index -1 means unloaded.
            lighting.addProperty("levels", levels.toString()); // One hex digit per cell, '?' if unloaded.
            result.add("architecture", architecture);
            result.addProperty("architectureCount", architectureCount);
            result.addProperty("architectureTruncated", architectureCount > architecture.size());
        }
        return result;
    }
}
