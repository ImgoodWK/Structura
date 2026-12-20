package structura.agent;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.init.Blocks;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.event.ForgeEventFactory;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** Local integrated-server host only. No listener, command interpreter or client-supplied world identity. */
public final class AgentBridge {
    private AgentMailbox mailbox;
    private EntityPlayerMP owner;
    private WorldServer world;
    private WorldServer teleportWorld;
    private Plot plot;
    private Construction construction;
    private int ticks, failures;
    private boolean refresh;
    private String bootstrapNonce;
    private long bootstrapExpires;
    private Path bootstrapDir;
    private EntityPlayerMP teleportPlayer;
    private String teleportId;
    private volatile TeleportPrompt teleport;
    private Path receiptDir;
    private JsonObject receipt;

    TeleportPrompt prompt() { return teleport; }

    private static void message(EntityPlayerMP p, String key, Object... args) {
        p.addChatMessage(new ChatComponentTranslation("structura.anchor." + key, args));
    }

    private static boolean local(EntityPlayerMP p) {
        return p.mcServer.isSinglePlayer() && !p.mcServer.isDedicatedServer()
                && p.playerNetServerHandler != null && p.playerNetServerHandler.netManager.isLocalChannel()
                && p.playerNetServerHandler.netManager.isChannelOpen()
                && p.getCommandSenderName().equalsIgnoreCase(p.mcServer.getServerOwner());
    }

    void select(EntityPlayerMP player, Pos hit) {
        if (!local(player)) {
            message(player,"local");
            return;
        }
        WorldServer w = player.getServerForPlayer();
        Pos a = hit, b = null;
        if (player.isSneaking()) {
            if (player != owner || world != w || !valid()) {
                message(player,"needA");
                return;
            }
            if (hit.equals(plot.a)) {
                close();
                message(player,"off");
                return;
            }
            a = plot.a;
            b = hit;
        }
        activate(player, w, a, b);
    }

    private void activate(EntityPlayerMP player, WorldServer w, Pos a, Pos b) {
        close();
        try {
            Path save = w.getSaveHandler().getWorldDirectory().toPath();
            Plot selected = new Plot(a,b,Math.min(256,w.getHeight()));
            Construction job = new Construction(player,selected);
            AgentMailbox box = new AgentMailbox(save);
            world = w;
            owner = player;
            plot = selected;
            construction = job;
            mailbox = box;
            ticks = failures = 0;
            refresh = false;
            mailbox.publish(status(), true);
            if (b == null) message(player,"point",a.toString(),w.provider.dimensionId);
            else message(player,"box",a.toString(),b.toString(),plot.size().toString());
            message(player,job.canBuild() ? (player.capabilities.isCreativeMode ? "write" : "cost") : "read",
                    save.getFileName().toString());
            // Give the local owner a copyable bootstrap command. The path and
            // session stay local to this single-player chat and do not alter
            // the protocol-1 mailbox exchange.
            message(player,"connect",save.toString(),mailbox.session);
        } catch (IOException | RuntimeException error) {
            problem(player,error);
        }
    }

    private JsonObject status() {
        JsonObject out = new JsonObject();
        out.addProperty("dimension",world.provider.dimensionId);
        out.addProperty("world",world.getWorldInfo().getWorldName());
        out.add("a",plot.a.json());
        if (plot.b != null) out.add("b",plot.b.json());
        out.add("min",plot.min.json());
        out.add("max",plot.max.json());
        out.add("size",plot.size().json());
        out.addProperty("coordinates","absolute bounds; request offsets relative to a; +X east, +Y up, +Z south");
        out.addProperty("canBuild",construction.canBuild());
        out.addProperty("creative",owner.capabilities.isCreativeMode);
        out.addProperty("undoDepth",construction.undoDepth());
        out.addProperty("architectureCraft",ArchSlope.block() != null);
        out.addProperty("maxBuild",Plot.BUILD_LIMIT);
        out.addProperty("maxInspect",Plot.READ_LIMIT);
        return out;
    }

    private boolean anchor(Pos p) {
        return world.blockExists(p.x,p.y,p.z) && world.getBlock(p.x,p.y,p.z) instanceof AnchorBlock;
    }

    private boolean valid() {
        return mailbox != null && local(owner) && owner.isEntityAlive() && owner.worldObj == world
                && world.playerEntities.contains(owner) && anchor(plot.a) && (plot.b == null || anchor(plot.b));
    }

    void removed(World w, Pos pos) {
        if (world == w && plot.marker(pos)) {
            message(owner,"off");
            close();
        }
    }

    @SubscribeEvent public void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player == teleportPlayer || event.player == owner
                || (mailbox == null && event.player instanceof EntityPlayerMP && local((EntityPlayerMP)event.player))) close();
    }

    @SubscribeEvent public void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player == teleportPlayer || event.player == owner
                || (mailbox == null && event.player instanceof EntityPlayerMP && local((EntityPlayerMP)event.player))) close();
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (receipt != null && ticks % 5 == 0) flushReceipt();
        if (mailbox == null) {
            if (++ticks % 5 == 0 && receipt == null) bootstrapTick();
            return;
        }
        if (++ticks % 5 != 0) return;
        try {
            if (!valid()) {
                close();
                return;
            }
            if (failures >= 20 && ticks % 100 != 0) return;
            if (ticks % 100 == 0 || refresh || failures != 0) {
                mailbox.publish(status(),true);
                refresh = false;
            }
            mailbox.poll(this::execute);
            failures = 0;
        } catch (IOException error) {
            if (++failures == 20) {
                FMLLog.warning("[Structura] Retrying local agent file exchange: %s",error);
                message(owner,"retry");
            }
        } catch (RuntimeException error) {
            problem(owner,error);
        }
    }

    /** Publish an offer only while the local player has no active selection. */
    private void bootstrapTick() {
        if (teleport != null) {
            pollTeleport();
            return;
        }
        EntityPlayerMP player = null;
        for (Object value : net.minecraft.server.MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            if (value instanceof EntityPlayerMP && local((EntityPlayerMP)value)) { player = (EntityPlayerMP)value; break; }
        }
        if (player == null || !player.isEntityAlive()) return;
        WorldServer w = player.getServerForPlayer();
        try {
            Path dir = w.getSaveHandler().getWorldDirectory().toPath().resolve("structura-agent");
            if (!Files.exists(dir)) Files.createDirectory(dir);
            if (!Files.isDirectory(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
            bootstrapDir = dir;
            Path request = dir.resolve("anchor-request.json");
            if (bootstrapNonce == null || System.currentTimeMillis() >= bootstrapExpires) {
                String nonce = UUID.randomUUID().toString();
                long expiry = System.currentTimeMillis() + 30000L;
                JsonObject offer = new JsonObject();
                offer.addProperty("protocol",1); offer.addProperty("active",true);
                offer.addProperty("nonce",nonce); offer.addProperty("expiresAt",expiry);
                offer.addProperty("world",w.getWorldInfo().getWorldName());
                offer.addProperty("dimension",w.provider.dimensionId);
                writeBootstrap(dir,"anchor-offer.json",offer);
                bootstrapNonce = nonce;
                bootstrapExpires = expiry;
            }
            if (!Files.isRegularFile(request, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
            if (Files.size(request) > 8192) { Files.delete(request); return; }
            String raw = new String(Files.readAllBytes(request), StandardCharsets.UTF_8);
            Files.delete(request);
            JsonObject req = new JsonParser().parse(raw).getAsJsonObject();
            String id = Plot.text(req,"id");
            try {
                if (!"placeAnchors".equals(Plot.text(req,"action")) || !bootstrapNonce.equals(Plot.text(req,"nonce")))
                    throw new IllegalArgumentException("Invalid anchor offer");
                long now = System.currentTimeMillis();
                if (!req.has("expiresAt") || req.get("expiresAt").getAsLong() <= now || now >= bootstrapExpires)
                    throw new IllegalArgumentException("Anchor offer expired");
                if (!req.has("dimension") || req.get("dimension").getAsInt() != w.provider.dimensionId)
                    throw new IllegalArgumentException("Wrong dimension");
                Pos a = absolute(req.getAsJsonArray("a")), b = absolute(req.getAsJsonArray("b"));
                if (a.equals(b)) throw new IllegalArgumentException("A/B must be different coordinates");
                bootstrapNonce = null;
                Files.deleteIfExists(dir.resolve("anchor-offer.json"));
                if (!loaded(w,a) || !loaded(w,b)) {
                    teleportWorld = w;
                    teleportPlayer = player;
                    teleportId = id;
                    teleport = new TeleportPrompt(a,b,w.provider.dimensionId,now);
                    return;
                }
                finish(id, placeAnchors(player,w,a,b));
            } catch (RuntimeException | IOException error) {
                finish(id, failure(error.getMessage()));
            }
        } catch (RuntimeException | IOException error) {
            FMLLog.warning("[Structura] Anchor bootstrap failed: %s",error);
        }
    }

    private static JsonObject failure(String error) {
        JsonObject out = new JsonObject();
        out.addProperty("action","placeAnchors");
        out.addProperty("ok",false);
        out.addProperty("error",error == null ? "Anchor placement failed" : error);
        return out;
    }

    private void finish(String id, JsonObject result) {
        result.addProperty("id",id);
        receipt = result;
        receiptDir = bootstrapDir;
        flushReceipt();
    }

    // Retry only the receipt when a reader temporarily holds the result file on Windows.
    private boolean flushReceipt() {
        if (receipt == null) return true;
        try {
            writeBootstrap(receiptDir,"anchor-result.json",receipt);
            receipt = null;
            receiptDir = null;
            return true;
        } catch (IOException | RuntimeException error) {
            FMLLog.warning("[Structura] Could not deliver anchor result: %s",error);
            return false;
        }
    }

    private static void writeBootstrap(Path dir, String name, JsonObject data) throws IOException {
        if (!Files.isDirectory(dir, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid agent directory");
        Path temp=Files.createTempFile(dir,".anchor-",".tmp");
        try { Files.write(temp,data.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temp,dir.resolve(name),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp,dir.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }

    private Block checkPlacement(EntityPlayerMP p, WorldServer w, Pos a, Pos b) {
        if (!safeAnchorPoint(p,w,a) || !safeAnchorPoint(p,w,b))
            throw new IllegalArgumentException("A/B must be loaded, empty and editable");
        Block block = Block.getBlockFromName("structura:structura_agent_anchor");
        if (block == null) throw new IllegalStateException("Anchor block is not registered");
        if (!p.capabilities.isCreativeMode && countAnchors(p,new ItemStack(block,1,0)) < 2)
            throw new IllegalArgumentException("Missing two AI anchor blocks");
        return block;
    }

    private JsonObject placeAnchors(EntityPlayerMP p, WorldServer w, Pos a, Pos b) {
        JsonObject out=new JsonObject(); out.addProperty("action","placeAnchors");
        try {
            Block block = checkPlacement(p,w,a,b);
            boolean creative=p.capabilities.isCreativeMode;
            ItemStack held=new ItemStack(block,1,0);
            List<BlockSnapshot> old=new ArrayList<>();
            old.add(BlockSnapshot.getBlockSnapshot(w,a.x,a.y,a.z)); old.add(BlockSnapshot.getBlockSnapshot(w,b.x,b.y,b.z));
            if (!w.setBlock(a.x,a.y,a.z,block,0,2) || !w.setBlock(b.x,b.y,b.z,block,0,2)) { rollbackAnchors(old); throw new IllegalArgumentException("Anchor write failed"); }
            Event event=ForgeEventFactory.onPlayerMultiBlockPlace(p,old,ForgeDirection.UP);
            if (event.isCanceled()) { rollbackAnchors(old); throw new IllegalArgumentException("Anchor placement canceled"); }
            if (!anchorAt(w,a,block) || !anchorAt(w,b,block)) { rollbackAnchors(old); throw new IllegalArgumentException("Anchor readback failed"); }
            if (!creative) consumeAnchors(p,held,2);
            bootstrapNonce=null; bootstrapExpires=0;
            activate(p,w,a,b);
            if (mailbox == null) return failure("Anchors placed but session unavailable. Check the world before retrying.");
            out.addProperty("ok",true); out.addProperty("placed",2); out.addProperty("dimension",w.provider.dimensionId);
            out.add("a",a.json()); out.add("b",b.json()); out.addProperty("active",true);
            return out;
        } catch (RuntimeException error) { out.addProperty("ok",false); out.addProperty("error",error.getMessage()==null?"anchor placement failed":error.getMessage()); return out; }
    }

    private boolean loaded(WorldServer w, Pos p) { return w.blockExists(p.x,p.y,p.z); }
    private void pollTeleport() {
        TeleportPrompt prompt = teleport;
        EntityPlayerMP player = teleportPlayer;
        WorldServer w = teleportWorld;
        if (!local(player) || !player.isEntityAlive() || player.worldObj != w
                || player.getServerForPlayer() != w || !w.playerEntities.contains(player)
                || w.provider.dimensionId != prompt.dimension) {
            cancelTeleport("Local player or dimension changed");
            return;
        }
        TeleportPrompt.Decision answer = prompt.poll(System.currentTimeMillis());
        if (answer == TeleportPrompt.Decision.WAITING) return;
        if (answer != TeleportPrompt.Decision.ACCEPT) {
            cancelTeleport(answer == TeleportPrompt.Decision.EXPIRED
                    ? "Teleport confirmation expired" : "Teleport cancelled");
            return;
        }

        // Detach before activate() closes the old session. A stale GUI can only answer its own object.
        String id = teleportId;
        clearTeleport();
        try {
            int x = prompt.x, z = prompt.z;
            w.getChunkFromChunkCoords(prompt.a.x >> 4, prompt.a.z >> 4);
            w.getChunkFromChunkCoords(prompt.b.x >> 4, prompt.b.z >> 4);
            checkPlacement(player,w,prompt.a,prompt.b);
            w.getChunkFromChunkCoords(x >> 4, z >> 4);
            int y = Math.min(w.getHeight()-2,Math.max(2,w.getTopSolidOrLiquidBlock(x,z)));
            while (y < w.getHeight()-2 && !safeLanding(player,w,x,y,z)) y++;
            if (!safeLanding(player,w,x,y,z)) throw new IllegalArgumentException("No safe landing at midpoint");
            if (System.currentTimeMillis() >= prompt.expiresAt)
                throw new IllegalArgumentException("Teleport confirmation expired");
            player.setPositionAndUpdate(x+.5,y,z+.5);
            player.fallDistance = 0;
            message(player,"teleportAccepted",x,y,z);
            JsonObject result = placeAnchors(player,w,prompt.a,prompt.b);
            finish(id,result);
            if (!result.get("ok").getAsBoolean()) message(player,"teleportFailed");
        } catch (RuntimeException error) {
            finish(id,failure(error.getMessage()));
            message(player,"teleportFailed");
        }
    }

    private void cancelTeleport(String reason) {
        if (teleport == null) return;
        String id = teleportId;
        clearTeleport();
        finish(id,failure(reason));
    }

    private void clearTeleport() {
        if (teleport != null) teleport.invalidate();
        teleport = null;
        teleportId = null;
        teleportPlayer = null;
        teleportWorld = null;
    }

    private boolean safeLanding(EntityPlayerMP p,WorldServer w,int x,int y,int z) {
        AxisAlignedBB box=AxisAlignedBB.getBoundingBox(x+.2,y,z+.2,x+.8,y+1.8,z+.8);
        return w.getBlock(x,y-1,z).getMaterial().isSolid() && w.getBlock(x,y-1,z) != Blocks.cactus
                && w.getBlock(x,y,z) != Blocks.fire && w.getBlock(x,y+1,z) != Blocks.fire
                && !w.getBlock(x,y,z).getMaterial().isLiquid()
                && !w.getBlock(x,y+1,z).getMaterial().isLiquid()
                && w.getCollidingBoundingBoxes(p,box).isEmpty()
                && w.checkNoEntityCollision(box);
    }

    private Pos absolute(JsonArray a) {
        if (a==null || a.size()!=3) throw new IllegalArgumentException("Coordinate must be [x,y,z]");
        long x=a.get(0).getAsLong(), y=a.get(1).getAsLong(), z=a.get(2).getAsLong();
        if (x < -30000000L || x >= 30000000L || z < -30000000L || z >= 30000000L || y < 0 || y > 255)
            throw new IllegalArgumentException("Coordinate outside world bounds");
        return new Pos((int)x,(int)y,(int)z);
    }
    private boolean safeAnchorPoint(EntityPlayerMP p,WorldServer w,Pos a) {
        return a.y>=0 && a.y<w.getHeight() && w.blockExists(a.x,a.y,a.z) && w.getBlock(a.x,a.y,a.z)==Blocks.air
                && w.getTileEntity(a.x,a.y,a.z)==null && p.canPlayerEdit(a.x,a.y,a.z,1,null)
                && w.canMineBlock(p,a.x,a.y,a.z)
                && w.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(a.x,a.y,a.z,a.x+1,a.y+1,a.z+1));
    }
    private boolean anchorAt(WorldServer w,Pos p,Block b){return w.getBlock(p.x,p.y,p.z)==b && w.getBlockMetadata(p.x,p.y,p.z)==0;}
    private int countAnchors(EntityPlayerMP p,ItemStack wanted){int n=0; for(int i=0;i<p.inventory.getSizeInventory();i++){ItemStack s=p.inventory.getStackInSlot(i);if(s!=null&&s.isItemEqual(wanted)&&!s.hasDisplayName())n+=s.stackSize;}return n;}
    private void consumeAnchors(EntityPlayerMP p,ItemStack wanted,int n){for(int i=0;i<p.inventory.getSizeInventory()&&n>0;i++){ItemStack s=p.inventory.getStackInSlot(i);if(s!=null&&s.isItemEqual(wanted)&&!s.hasDisplayName()){int d=Math.min(n,s.stackSize);s.stackSize-=d;n-=d;if(s.stackSize==0)p.inventory.setInventorySlotContents(i,null);}}}
    private void rollbackAnchors(List<BlockSnapshot> old){for(int i=old.size()-1;i>=0;i--)old.get(i).restore(true,false);}
    private void removeBootstrapFiles() {
        if (bootstrapDir == null || !Files.isDirectory(bootstrapDir,java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        try {
            Files.deleteIfExists(bootstrapDir.resolve("anchor-offer.json"));
            Files.deleteIfExists(bootstrapDir.resolve("anchor-request.json"));
        } catch (IOException error) {
            FMLLog.warning("[Structura] Could not retire anchor invitation: %s",error);
        }
    }

    private JsonObject execute(JsonObject request) {
        String action = Plot.text(request,"action");
        JsonObject result;
        switch (action) {
            case "inspect":
                Plot.fields(request,"session","id","expiresAt","action","from","to","details");
                result = Survey.inspect(world,plot,request);
                break;
            case "palette":
                Plot.fields(request,"session","id","expiresAt","action");
                result = construction.palette();
                break;
            case "preview":
            case "build":
                Plot.fields(request,"session","id","expiresAt","action","ops");
                boolean commit = action.equals("build");
                result = construction.plan(request,commit);
                if (commit) {
                    refresh = true;
                    message(owner,"built",result.get("placed").getAsInt());
                }
                break;
            case "undo":
                Plot.fields(request,"session","id","expiresAt","action");
                result = construction.undo();
                refresh = true;
                message(owner,"undone",result.get("removed").getAsInt());
                break;
            default: throw new IllegalArgumentException("Unknown action");
        }
        result.addProperty("action",action);
        result.addProperty("dimension",world.provider.dimensionId);
        result.add("a",plot.a.json());
        return result;
    }

    private void problem(EntityPlayerMP player, Exception error) {
        FMLLog.warning("[Structura] Local agent disabled: %s",error);
        close();
        if (player != null) message(player,"error");
    }

    public void close() {
        cancelTeleport("Teleport cancelled");
        flushReceipt();
        bootstrapNonce = null;
        bootstrapExpires = 0;
        removeBootstrapFiles();
        if (mailbox == null) return;
        try {
            mailbox.publish(new JsonObject(), false);
            mailbox.flush();
        } catch (IOException | RuntimeException error) {
            FMLLog.warning("[Structura] Failed to mark local agent inactive: %s",error);
        } finally {
            mailbox = null;
            world = null;
            owner = null;
            plot = null;
            construction = null;
        }
    }
}
