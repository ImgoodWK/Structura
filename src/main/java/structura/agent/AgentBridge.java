package structura.agent;

import java.io.IOException;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** Local integrated-server host only. No listener, command interpreter or client-supplied world identity. */
public final class AgentBridge {
    private AgentMailbox mailbox;
    private EntityPlayerMP owner;
    private WorldServer world;
    private Plot plot;
    private Construction construction;
    private int ticks, failures;
    private boolean refresh;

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
        if (event.player == owner) close();
    }

    @SubscribeEvent public void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.player == owner) close();
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || mailbox == null || ++ticks % 5 != 0) return;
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
