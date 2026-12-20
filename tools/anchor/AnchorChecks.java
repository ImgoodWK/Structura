package structura.agent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** Headless checks. The transport round trip uses the actual CLI, mailbox and plan parser, no Minecraft process. */
public final class AnchorChecks {
    private static int checks;

    private static void expect(boolean test, String message) {
        if (!test) throw new AssertionError(message);
        checks++;
    }

    private static JsonObject parse(String json) {
        return new JsonParser().parse(json.replace('\'', '"')).getAsJsonObject();
    }

    private static Plan plan(Plot p,String body) {
        return new Plan(p,parse("{'ops':[{'block':'minecraft:stone','from':[0,1,0]," + body + "}]}"));
    }

    private static void reject(Runnable test) {
        try {
            test.run();
            throw new AssertionError("Expected rejection");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    private static void teleportConsent() {
        Pos a = new Pos(280,148,-320), b = new Pos(423,66,-190);
        TeleportPrompt first = new TeleportPrompt(a,b,0,5000L);
        expect(first.x == 351 && first.z == -255 && first.dimension == 0, "midpoint matches displayed destination");
        expect(first.expiresAt == 185000L && first.waiting(5001L), "three minute prompt");
        expect(first.poll(5010L) == TeleportPrompt.Decision.WAITING, "no implicit acceptance");
        first.answer(true,5011L);
        first.answer(false,5012L); // onGuiClosed
        first.answer(true,5013L);
        expect(first.poll(5014L) == TeleportPrompt.Decision.ACCEPT, "first decision wins");
        expect(first.poll(5015L) == TeleportPrompt.Decision.CLOSED, "single consumption");
        TeleportPrompt next = new TeleportPrompt(b,a,0,6000L);
        first.answer(true,6010L);
        expect(next.waiting(6011L), "old screen cannot answer new request");
        next.answer(false,6012L);
        next.answer(true,6013L);
        expect(next.poll(6014L) == TeleportPrompt.Decision.CANCEL, "dismissal is final");
        TeleportPrompt late = new TeleportPrompt(a,b,0,0L);
        late.answer(true,late.expiresAt);
        expect(late.poll(late.expiresAt) == TeleportPrompt.Decision.EXPIRED, "reject at deadline");
        TeleportPrompt paused = new TeleportPrompt(a,b,0,0L);
        paused.answer(true,1L);
        expect(paused.poll(paused.expiresAt) == TeleportPrompt.Decision.EXPIRED, "paused server rechecks time");
        TeleportPrompt stale = new TeleportPrompt(a,b,0,0L);
        stale.invalidate();
        stale.answer(true,1L);
        expect(stale.poll(2L) == TeleportPrompt.Decision.CLOSED, "session ended before answer");
    }

    public static void main(String[] args) throws Exception {
        teleportConsent();
        Pos a = new Pos(-17,64,-33);
        Plot point = new Plot(a,null,256);
        Plot reverse = new Plot(a,new Pos(-25,60,-20),256);
        expect(reverse.size().equals(new Pos(9,5,14)), "closed bounds");
        expect(reverse.position(parse("{'from':[-8,-4,13]}"),"from").equals(reverse.b),"relative to A");
        expect(reverse.scan(new JsonObject())[0].equals(new Pos(-25,60,-33)),"reverse scan");
        expect(new Plot(a,a.add(3,0,0),256).size().equals(new Pos(4,1,1)),"one-dimensional selection");
        expect(point.size().equals(new Pos(33,33,33)), "single anchor");
        Pos[] scan = point.scan(new JsonObject());
        expect(Plot.volume(scan[0],scan[1]) == 2197, "default survey");
        expect(new Plot(new Pos(1,254,1),null,256).max.y==255,"ceiling");
        expect(new Plot(new Pos(1,2,1),null,256).min.y==0,"floor");
        reject(() -> reverse.position(parse("{'from':[1,0,0]}"),"from"));
        reject(() -> point.position(parse("{'from':[1.2,0,0]}"),"from"));
        reject(() -> point.position(parse("{'from':[2147483648,0,0]}"),"from"));
        reject(() -> point.scan(parse("{'from':[-16,-16,-16],'to':[16,16,16]}")));
        reject(() -> point.scan(parse("{'from':[1,0,0]}")));
        expect(plan(point,"'op':'fill','to':[7,8,7]").cells.size()==512,"512 cells");
        reject(() -> plan(point,"'op':'fill','to':[7,8,8]"));
        reject(() -> plan(point,"'op':'place','meta':16"));
        reject(() -> plan(point,"'op':'line','to':[0,-1,0]"));
        reject(() -> plan(point,"'op':'place','command':'invalid'"));
        reject(() -> plan(point,"'op':'place'},{'op':'place','block':'minecraft:glass','from':[0,1,0]"));
        reject(() -> plan(point,"'op':'slope','length':18,'rise':'north'"));
        reject(() -> plan(point,"'op':'slope','length':3,'rise':'up'"));
        reject(() -> plan(point,"'op':'beam','length':1,'upper':true,'rise':'south'"));
        reject(() -> plan(point,"'op':'slope','length':1,'upper':'true','rise':'south'"));
        reject(() -> plan(new Plot(a,a.add(0,1,0),256),"'op':'place'"));
        Plan sample = new Plan(point,parse(Files.readString(Paths.get("tools/anchor/beam.json"))));
        expect(sample.cells.size()==12 && sample.cells.get(a.add(5,7,0)).direction==0,"beam.json");
        Plot site = new Plot(a,a.add(8,7,8),256);
        Plan roof = new Plan(site,parse(Files.readString(Paths.get("tools/anchor/pavilion.json"))));
        expect(roof.cells.size()==127 && roof.cells.values().stream().filter(m -> m.direction >= 0).count()==72,
                "pavilion.json");
        expect(roof.cells.get(a.add(0,4,0)).direction==0 && roof.cells.get(a.add(8,4,8)).direction==1,
                "gable orientation");
        expect(!roof.cells.containsKey(site.a) && !roof.cells.containsKey(site.b),"anchors intact");
        expect(plan(point,"'op':'line','to':[0,1,0]").cells.size()==1,"one-cell line");
        Plan line = plan(point,"'op':'line','to':[-8,5,-4]");
        expect(line.cells.size()==9 && line.cells.containsKey(a.add(-8,5,-4)),"3D line");
        String[] rise = {"east","west","south","north"};
        int[] turns = {1,3,3,1,0,2,0,2};
        int[] dx = {1,-1,0,0}, dz = {0,0,1,-1};
        for (int n=0; n<4; n++) {
            String suffix = "'rise':'"+rise[n]+"','length':6";
            Plan beam = plan(point,"'op':'beam',"+suffix);
            expect(beam.cells.size()==12,"continuous beam");
            for (int flip=0; flip<2; flip++) {
                int d = ArchSlope.direction(rise[n],flip==1);
                expect(d==(n/2)*4+n%2+flip*2 && ArchSlope.side(d)==flip && ArchSlope.turn(d)==turns[d]
                        && ArchSlope.rise(d).equals(rise[n]),"native direction " + d);
                Plan slope = plan(point,"'op':'slope','upper':"+(flip==1)+","+suffix);
                for (int i=0;i<6;i++) {
                    Pos p=a.add(i*dx[n],1+i,i*dz[n]);
                    expect(slope.cells.get(p).direction==d,"slope direction at " + p);
                    expect(beam.cells.get(p.add(0,1-flip,0)).direction==d,"beam direction at " + p);
                }
            }
        }
        mailbox(point,args);
        System.out.println("PASS " + checks + " anchor checks (geometry, directions, validation, mailbox and CLI)");
    }

    private static void mailbox(Plot plot, String[] args) throws Exception {
        Path dir = Files.createTempDirectory("structura-定位-");
        Path io = dir.resolve("structura-agent");
        AgentMailbox box = new AgentMailbox(dir);
        long now = System.currentTimeMillis();
        JsonObject input = new JsonObject();
        input.addProperty("session",box.session);
        input.addProperty("id",UUID.randomUUID().toString());
        input.addProperty("expiresAt",now+20000);
        AtomicInteger calls = new AtomicInteger();
        Function<JsonObject,JsonObject> execute = request -> {
            calls.incrementAndGet();
            return new JsonObject();
        };
        try {
            expect(box.reply(input,execute,now).get("ok").getAsBoolean(),"valid");
            expect(!box.reply(input,execute,now).get("ok").getAsBoolean(),"duplicate");
            input.addProperty("id",UUID.randomUUID().toString());
            expect(!box.reply(input,execute,now+20000).get("ok").getAsBoolean(),"expired");
            expect(!box.reply(input,execute,now-11000).get("ok").getAsBoolean(),"far future");
            input.addProperty("session",UUID.randomUUID().toString());
            expect(!box.reply(input,execute,now).get("ok").getAsBoolean(),"stale");
            for (byte[] data : new byte[][]{new byte[65537],"{".getBytes(StandardCharsets.UTF_8)}) {
                Files.write(io.resolve("request.json"),data);
                box.poll(execute);
                expect(!Files.exists(io.resolve("request.json")),"bad request removed");
            }
            expect(calls.get()==1,"no unexpected execution");
            // Simulate a blocked Windows rename. The callback may only run once across retries.
            Path locked=io.resolve("result.json");
            Files.delete(locked);
            Files.createDirectory(locked);
            input.addProperty("session",box.session);
            input.addProperty("expiresAt",System.currentTimeMillis()+20000);
            Files.writeString(io.resolve("request.json"),input.toString());
            try {
                box.poll(execute);
                throw new AssertionError("Expected blocked result file");
            } catch (java.io.IOException expected) {
                expect(calls.get()==2,"action completed before lock");
            } finally {
                Files.delete(locked);
            }
            box.poll(execute);
            expect(calls.get()==2 && parse(Files.readString(locked)).get("ok").getAsBoolean(),"retry without replay");
            JsonObject live = new JsonObject();
            live.addProperty("canBuild",true);
            live.add("a",plot.a.json());
            box.publish(live,true);
            Process cli = new ProcessBuilder(args[0],"-B",Paths.get("tools/anchor/agent.py").toAbsolutePath().toString(),
                    dir.toString(),"slope","--beam","--rise","north","--length","6","--session",box.session)
                    .redirectErrorStream(true).start();
            long deadline=System.nanoTime()+10_000_000_000L;
            while (cli.isAlive() && System.nanoTime()<deadline) {
                box.poll(request -> {
                    expect("preview".equals(Plot.text(request,"action")),"preview by default");
                    Plan p = new Plan(plot,request);
                    expect(p.cells.get(plot.a.add(0,6,-5)).direction==7,"north beam via CLI");
                    JsonObject result=new JsonObject();
                    result.addProperty("planned",p.cells.size());
                    return result;
                });
                Thread.sleep(20);
            }
            if (cli.isAlive()) { cli.destroyForcibly(); throw new AssertionError("CLI timeout"); }
            String output=new String(cli.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            expect(cli.exitValue()==0,output);
            expect(parse(output).get("planned").getAsInt()==12,"Java to Python reply");
            box.publish(new JsonObject(),false);
            expect(!parse(Files.readString(io.resolve("session.json"))).get("active").getAsBoolean(),"closed");
        } finally {
            for (String name : new String[]{"session.json","request.json","result.json"}) Files.deleteIfExists(io.resolve(name));
            Files.deleteIfExists(io);
            Files.deleteIfExists(dir);
        }
    }
}
