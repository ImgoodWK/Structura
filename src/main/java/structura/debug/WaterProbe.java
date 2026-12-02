package structura.debug;

import java.io.File;


import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import structura.BlockB;
import structura.Structura;
import structura.decor.DecorExtra;
import structura.decor.TileDecor;

/**
 * 自动化验收探针 —— <b>只在游戏目录下存在 {@code structura_probe.flag} 时注册</b>。
 *
 * <p>做的事：造一个超平坦测试世界 → 铺 7×7 建材方块 → 逐格写"水渍 浓度 5"
 * （服务端 + 客户端都写，绕开同步链路，纯粹验收渲染）→ 把相机移到正上方俯视
 * → 截一帧存成 {@code _probe_water.png}。
 *
 * <p>它存在的唯一理由是"不能再让玩家一轮一轮手测"。截图 + 日志里的
 * {@code 水膜 TESR 已被调用} 一起看，就能一句话区分三种失败：
 * <ul>
 *   <li>截图里没水、日志里也没有那一行 → TESR 没被调度（要换 RenderWorldLast 那条路）；</li>
 *   <li>截图里没水、日志里有"已调用" → 走到了某条 return（日志会说明是哪一条）；</li>
 *   <li>截图里有水但不透 → 渲染通了，问题只剩参数。</li>
 * </ul>
 *
 * <p>截图走原版 F2 那条路（{@code ScreenShotHelper.saveScreenshot}）。
 * 自己 {@code glReadPixels} 在这个渲染栈下读到的是纯黑帧，见 {@code shot()} 里的说明。
 */
public final class WaterProbe {

    private static final String FLAG = "structura_probe.flag";
    private static final String WORLD = "zzwater";

    private static final int PHASE_WAIT = 0;
    private static final int PHASE_WORLD = 1;
    private static final int PHASE_SETTLE = 2;
    /** 干拍：只铺地砖、不写印记。证明底材画得出来，同时是 A/B 的基准。 */
    private static final int PHASE_SHOT_DRY = 3;
    /** 写水渍，等同步包落地。 */
    private static final int PHASE_DECOR = 4;
    private static final int PHASE_SHOT_WET = 5;
    private static final int PHASE_DONE = 6;

    private int tick;
    private int phase = PHASE_WAIT;
    private int phaseTick;
    private boolean shotWanted;
    private boolean shotDone;
    /** 这一张要存成哪个文件。 */
    private String shotName = "_probe_water.png";

    private int cx;
    private int cy;
    private int cz;

    public static boolean enabled() {
        // 同 NodeProbe：flag 内容必须是 90 分钟内的写入时间戳，残留的空文件一律不启用。
        return ProbeGate.active(FLAG);
    }

    // ------------------------------------------------------------ tick

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        try {
            tick(mc());
        } catch (Throwable t) {
            logTrace("probe: tick 异常（phase=" + phase + "）", t);
            phase = PHASE_DONE;
        }
    }

    /** 单独一层，异常在上面统一兜住 —— 事件里抛出去会把整局带走，还看不到原因。 */
    private void tick(Minecraft mc) {
        // 「失焦暂停」必须关掉：窗口一旦没有焦点，单人游戏会 setGamePaused(true)，
        // 之后 ClientTickEvent 整个停摆 —— 探针会永远停在「世界已就绪，等区块」，
        // 而画面里只有一个暂停菜单。0.41.0 第一次跑就栽在这里（日志停在世界就绪，
        // latest.log 里一行 "Saving and pausing game..."）。在进入世界之前就关，
        // 因为进世界之后一旦暂停，这段代码本身也不会再被调用。
        if (mc.gameSettings != null && mc.gameSettings.pauseOnLostFocus) {
            mc.gameSettings.pauseOnLostFocus = false;
            log("probe: 关掉「失焦暂停」（否则窗口没焦点时 tick 不走，探针卡死）");
        }
        tick++;
        phaseTick++;
        switch (phase) {
            case PHASE_WAIT:
                // 开局 4 秒后才动手：让资源包/图集先登记完，否则 ready() 还是 false。
                if (tick > 80 && mc.theWorld == null) {
                    log("probe: 造世界 " + WORLD);
                    try {
                        WorldSettings ws = new WorldSettings(20261123L,
                                WorldSettings.GameType.CREATIVE, false, false,
                                WorldType.parseWorldType("flat"));
                        mc.launchIntegratedServer(WORLD, WORLD, ws);
                    } catch (Throwable t) {
                        log("probe: 造世界失败 " + t);
                    }
                    next(PHASE_WORLD);
                }
                break;
            case PHASE_WORLD:
                if (mc.theWorld != null && mc.thePlayer != null) {
                    log("probe: 世界已就绪，等区块");
                    next(PHASE_SETTLE);
                }
                break;
            case PHASE_SETTLE:
                if (phaseTick > 60) {
                    // 先只铺地砖：**不写印记**。先干拍一张，后面才有 A/B 可比 ——
                    // 单看一张全黑的图看不出"水到底画没画"，两张一减就一清二楚。
                    build(mc);
                    next(PHASE_SHOT_DRY);
                }
                break;
            case PHASE_SHOT_DRY:
                if (phaseTick == 1) {
                    aim(mc);
                }
                if (!shotDone && phaseTick > 30) {
                    want("_probe_dry.png");
                } else if (shotDone && phaseTick > 36) {
                    log("probe: 干拍完成，TESR 帧数 = "
                            + structura.decor.TileDecorRenderer.drawnFrames());
                    next(PHASE_DECOR);
                }
                break;
            case PHASE_DECOR:
                if (phaseTick == 1) {
                    decorate(mc);
                }
                if (phaseTick > 40) {
                    clientReport(mc);
                    log("probe: 等待期内 TESR 绘制帧数 = "
                            + structura.decor.TileDecorRenderer.drawnFrames());
                    next(PHASE_SHOT_WET);
                }
                break;
            case PHASE_SHOT_WET:
                if (!shotDone && phaseTick > 20) {
                    want("_probe_water.png");
                } else if (shotDone && phaseTick > 26) {
                    log("probe: 结束，TESR 绘制帧数 = "
                            + structura.decor.TileDecorRenderer.drawnFrames()
                            + "，网格里让路的水渍格数 = "
                            + structura.ctm.WearIcons.skippedByTesr);
                    next(PHASE_DONE);
                }
                break;
            default:
                break;
        }
    }

    /** 在 {@code RenderTickEvent} 的 END 里读后缓冲 —— 这一帧已经画完了。 */
    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        // 兜底：万一已经被暂停了（tick 停了，这段还跑），从渲染这边把菜单关掉。
        Minecraft mc = mc();
        if (phase != PHASE_DONE && mc.currentScreen instanceof net.minecraft.client.gui.GuiIngameMenu) {
            mc.displayGuiScreen(null);
            log("probe: 检测到暂停菜单，已关掉");
        }
        if (!shotWanted || shotDone) {
            return;
        }
        shotDone = true;
        shot(shotName);
    }

    // ------------------------------------------------------------ 铺地

    private void build(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        cx = (int) Math.floor(p.posX);
        // 必须摆在**地面之上**：第一次摆到 posY-3 直接埋进了超平坦的土里，
        // 截图里只有草地，白测一轮。
        cy = (int) Math.floor(p.posY);
        cz = (int) Math.floor(p.posZ);
        BlockB block = pickBlock();
        if (block == null) {
            log("probe: 找不到 BlockB");
            return;
        }
        // 服务端放方块（客户端 setBlock 只是本地预测，不会落到存档里）
        World sw = serverWorld();
        if (sw == null) {
            log("probe: 拿不到服务端世界");
            return;
        }
        // 正午。超平坦世界没有光源，时间一跑到夜里截图就是全黑 ——
        // 0.41.0 的一次跑就拿到一张纯黑图，白等两分钟。客户端那份也要设（见 aim）。
        sw.setWorldTime(6000L);
        int placed = 0;
        int madeTe = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int bx = cx + dx;
                int bz = cz + dz;
                sw.setBlock(bx, cy, bz, block, 0, 3);
                if (ensureTe(sw, block, bx, cy, bz)) {
                    madeTe++;
                }
                placed++;
            }
        }
        log("probe: 已铺 " + placed + " 格（补建方块实体 " + madeTe + "，先不上印记），中心 "
                + cx + "," + cy + "," + cz + " 方块=" + block.getUnlocalizedName());
    }

    /**
     * 给 49 格写上"水渍 / 浓度 5"。
     *
     * <p><b>走生产链路</b>（{@code DecorOps.apply}）：它会写数据、并给附近玩家推
     * {@code PacketDecorSync}。以前这里手搓客户端方块实体 —— 那是错的：
     * <ol>
     *   <li>客户端 {@code setTileEntity} 造出来的实体，等真正的区块数据到了会被替换掉
     *       （{@code TileEntity.isInvalid()} 发现那格还不是这个方块就自删），数据全丢；</li>
     *   <li>就算没被替换，"测试写进去的数据"也不代表"生产链路能把数据送到"。</li>
     * </ol>
     * 0.40.0 的症状正是这样：TESR 被调用了，但每一格读出来 {@code extra=0}，
     * 于是被判成"不是水渍"直接返回。现在探针和玩家用同一支笔，测出来的就是玩家看到的。
     */
    private void decorate(Minecraft mc) {
        World sw = serverWorld();
        if (sw == null) {
            log("probe: 拿不到服务端世界（decorate）");
            return;
        }
        int extra = wearWater();
        // 0.44.0：铺的是"水渍（动态）"。要验的就是那一位能不能过去 ——
        // 静态水渍只是它少画一遍起伏，画不画得出来在第一遍那层就决定了。
        int film = structura.decor.DecorFilm.DYNAMIC;
        int ok = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (structura.decor.DecorOps.apply(sw, cx + dx, cy, cz + dz, 0, extra, film)) {
                    ok++;
                }
            }
        }
        log("probe: 写水渍（动态） " + ok + "/49 格 extra=0x" + Integer.toHexString(extra)
                + " film=" + film);
    }

    /** 排一张截图：下一次渲染 tick 的末尾读后缓冲。 */
    private void want(String name) {
        shotName = name;
        shotWanted = true;
    }

    /**
     * 保证这一格有方块实体 —— {@code DecorOps.apply} 只认 {@code IDecorHost}。
     *
     * <p>{@code World.setBlock} 正常情况下会照着 {@code Block.hasTileEntity(meta)}
     * 自己建一个，这里只在它没建的时候补。返回 true 表示"是我补的"，
     * 用来区分"方块没问题、只是这条路没建实体"和"装饰根本没写进去"。
     */
    private static boolean ensureTe(World w, Block block, int x, int y, int z) {
        if (w.getTileEntity(x, y, z) instanceof TileDecor) {
            return false;
        }
        TileEntity te = block.createTileEntity(w, 0);
        if (te == null) {
            return false;
        }
        te.xCoord = x;
        te.yCoord = y;
        te.zCoord = z;
        te.setWorldObj(w);
        w.setTileEntity(x, y, z, te);
        return true;
    }

    /** 客户端上"数据到底到没到"—— 每格读一次，和 TESR 读的是同一个字段。 */
    private void clientReport(Minecraft mc) {
        int tes = 0;
        int water = 0;
        int dyn = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                TileEntity te = mc.theWorld.getTileEntity(cx + dx, cy, cz + dz);
                if (te instanceof TileDecor) {
                    tes++;
                    int e = ((TileDecor) te).extra();
                    if (DecorExtra.wear(e) == DecorExtra.WEAR_WATER
                            && DecorExtra.wearStrength(e) > 0) {
                        water++;
                        // 第四组那一位到客户端了没有 —— 到不了就画成静态的（不崩，只是不荡漾）
                        if (structura.decor.DecorFilm.dynamic(((TileDecor) te).film())) {
                            dyn++;
                        }
                    }
                }
            }
        }
        log("probe: 客户端方块实体 = " + tes + " / 49，其中水渍 = " + water
                + "（动态 " + dyn + " 格）"
                + "（水渍 0 说明同步包没到，TESR 怎么改都画不出水；动态 0 说明第四组没跟过来）");
    }

    private static int wearWater() {
        // 只动 wear / wearStrength 那 6 位，其余状态（流动、边框线宽）保持原样。
        // 用 pack 而不是手移位：位布局改过一次（速度从 4 位收到 2 位），
        // 手写移位会在改布局时静默错位。
        return DecorExtra.pack(DecorExtra.FLOW_OFF, false, false,
                DecorExtra.WEAR_WATER, 5, 0);
    }

    private static BlockB pickBlock() {
        // **必须挑"带方块实体"的那一个**。ALL 里排第一的是 BlockCTM（几何 CTM 变体，
        // decorated() 恒 false、createTileEntity 返回 null），拿它铺出来的地砖没有
        // 方块实体 → 没有水渍数据 → TESR 一次都不会被调用。0.38.0 的探针栽过一次，
        // 这一版又栽了一次：判据只能是 hasTileEntity，不能是"instanceof BlockB"。
        for (Block b : Structura.ALL) {
            if (b instanceof BlockB && b.hasTileEntity(0)) {
                return (BlockB) b;
            }
        }
        return null;
    }

    private static World serverWorld() {
        MinecraftServer server = MinecraftServer.getServer();
        return server == null ? null : server.worldServerForDimension(0);
    }

    /** 把相机摆到正上方俯视 —— 只看几何和混合，不依赖玩家原本站在哪。 */
    private void aim(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        double x = cx + 0.5D;
        double y = cy + 3.2D;
        double z = cz + 0.5D;
        // 客户端的时间**单独设一遍**：光照贴图读的是客户端世界，服务端改了要等时间同步包，
        // 而那几 tick 里截出来的是一张全黑的图。
        mc.theWorld.setWorldTime(6000L);
        p.setPositionAndRotation(x, y, z, 0.0F, 78.0F);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
        int light = mc.theWorld.getBlockLightValue(cx, cy + 1, cz);
        int sky = mc.theWorld.getSavedLightValue(
                net.minecraft.world.EnumSkyBlock.Sky, cx, cy + 1, cz);
        log("probe: 相机 " + x + "," + y + "," + z + " pitch=" + p.rotationPitch
                + " 时间=" + mc.theWorld.getWorldTime()
                + " 光=" + light + "/天空" + sky
                + " 该位置方块=" + mc.theWorld.getBlock(cx, cy + 1, cz)
                + " 眼处方块=" + mc.theWorld.getBlock((int) Math.floor(x),
                        (int) Math.floor(y), (int) Math.floor(z)));
    }

    // ------------------------------------------------------------ 截图

    private void shot(String name) {
        // 走原版 F2 那条路（ScreenShotHelper.saveScreenshot）。
        //
        // 以前是直接 glReadPixels 读 GL_BACK，在 0.41.0 的验收里读出来的是**纯黑帧**：
        // 世界被 Iris/Angelica 画进 FBO，读默认帧缓冲只剩最后盖上去的 GUI（截图里
        // 只有准星和快捷栏）。这不是"水没画"，也不是"天黑了" —— 同一次运行里
        // 光照 15、时间 6000，窗口上肉眼能看见地砖，读出来却是黑的。
        // saveScreenshot 会把 Framebuffer 传进去，F2 能出图这条路就一定能出图。
        try {
            Minecraft mc = Minecraft.getMinecraft();
            String bare = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
            net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, bare,
                    mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            log("probe: 截图 screenshots/" + bare + ".png " + mc.displayWidth + "x"
                    + mc.displayHeight);
        } catch (Throwable t) {
            logTrace("probe: 截图失败", t);
        }
    }

    private void next(int p) {
        phase = p;
        phaseTick = 0;
        // 每段都要重新排一张图：不清掉的话，第二段会在第一段那张的 shotDone 上直接跳过。
        shotWanted = false;
        shotDone = false;
    }

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private static void log(String s) {
        FMLLog.info("[Structura] " + s);
        // 同时写一份自己的文件：调试期间发现 FMLLog 的输出在某些启动方式下
        // 不进 latest.log（也不进 gradle 的重定向），靠日志框架判断"探针跑没跑"
        // 会得出完全相反的结论。文件是唯一可信的。
        try {
            java.io.FileWriter w = new java.io.FileWriter("_probe.log", true);
            w.write(s + "\n");
            w.close();
        } catch (Throwable t) {
            // 写不了就算了
        }
    }

    private static void logTrace(String what, Throwable t) {
        log(what + ": " + t);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_probe.log", true);
            java.io.PrintWriter p = new java.io.PrintWriter(w);
            t.printStackTrace(p);
            p.flush();
            w.close();
        } catch (Throwable ignored) {
            // 同上
        }
    }
}
