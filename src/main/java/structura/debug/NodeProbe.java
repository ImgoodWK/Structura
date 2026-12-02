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

import structura.Structura;
import structura.node.BlockNode;
import structura.node.NodeData;
import structura.node.NodeStore;
import structura.node.NodeSync;
import structura.node.NodeTesr;
import structura.node.TileNode;

/**
 * 节点桩的自动化验收探针 —— <b>只在游戏目录下存在 {@code structura_node_probe.flag} 时注册</b>。
 *
 * <p>为什么要有它：节点桩"放了四个，一个像素都没有"已经来回三轮，靠"改一版 → 让人重启客户端
 * → 人眼看一眼"完全跑不动。这里把整条链路自动化：
 * <ol>
 *   <li>造一个超平坦测试世界（不需要碰玩家存档）；</li>
 *   <li><b>先把上一次测试摆的节点全拆掉</b> —— 否则越测越多，几十个节点的 TESR 会拖帧；</li>
 *   <li>走真实链路摆 4 个同组节点（{@code setBlock} → {@code NodeStore.append} →
 *       {@code recompute} → {@code NodeSync.pushGroup}），和玩家手放出来的一模一样；</li>
 *   <li>把相机固定到侧面，先拍一张"正常本体"；</li>
 *   <li>打开 {@code NodeTesr.probeFill} 再拍一张"整格纯品红实心块"当对照；</li>
 *   <li>拆干净、收工。</li>
 * </ol>
 *
 * <p>两张图合起来能一句话定位：
 * <ul>
 *   <li>两张都空 → 顶点根本没到屏幕（坐标 / 深度 / 剔除 / Tessellator 被接管）；</li>
 *   <li>品红有、本体没有 → 通道是通的，问题在贴图 / UV / 顶点色 / 法线；</li>
 *   <li>两张都有 → 已修好，接着调外观。</li>
 * </ul>
 *
 * <p>截图走原版 F2 那条路（{@code ScreenShotHelper.saveScreenshot}）—— 自己
 * {@code glReadPixels} 在这个渲染栈下读到的是纯黑帧，见 {@code WaterProbe} 里的说明。
 */
public final class NodeProbe {

    private static final String FLAG = "structura_node_probe.flag";
    private static final String WORLD = "zznode";

    private static final int PHASE_WAIT = 0;
    private static final int PHASE_WORLD = 1;
    private static final int PHASE_SETTLE = 2;
    /** 清旧 + 摆新。 */
    private static final int PHASE_PLACE = 3;
    /** 等同步包落到客户端。 */
    private static final int PHASE_SYNC = 4;
    /** 拍"正常本体"。 */
    private static final int PHASE_SHOT_BODY = 5;
    /** 拍"实心品红对照块"。 */
    private static final int PHASE_SHOT_FILL = 6;
    private static final int PHASE_CLEAN = 7;
    private static final int PHASE_DONE = 8;
    /**
     * 正俯视：只看顶面（灯帽上的居中印记）。
     *
     * <p>侧视那张的俯角只有 12°，顶面永远是亚像素 —— 顶面图案改了也看不出来，
     * 所以单开一张。用 89° 而不是 90°，避免正上方的相机退化。
     */
    private static final int PHASE_SHOT_TOP = 9;
    /** 近距离特写：看灯环边界、柱身、文字牌。 */
    private static final int PHASE_SHOT_CLOSE = 12;
    /**
     * 光影切换。首次加载 shader pack 时 Iris 的 render target 没有重建，画面整体全黑；
     * 玩家实测"进游戏后切换一下光影"就正常。这里等价地关一次再开一次，等编译完再拍。
     */
    private static final int PHASE_SHADER_RELOAD = 13;
    /** 夜拍：同一个机位、时间 18000。验"图案/文字不看世界亮度"。 */
    private static final int PHASE_SHOT_NIGHT = 10;
    /** 夜拍 + 关掉「线恒亮」。同一机位，作为恒亮的 A/B 对照。 */
    private static final int PHASE_SHOT_DIM = 11;

    /** 测试组号：固定值，便于日志对照。 */
    private static final int GID = 0x5A5A7001;

    private int tick;
    private int phase = PHASE_WAIT;
    private int phaseTick;
    private boolean shotWanted;
    private boolean shotDone;
    private String shotName = "_node_1_body";

    private int cx;
    private int cy;
    private int cz;

    /** 本组实际摆下的坐标（清理用）。 */
    private final int[][] placed = new int[8][3];
    private int placedN;

    public static boolean enabled() {
        // 光有 flag 文件不算数：内容必须是 90 分钟内的写入时间戳（见 ProbeGate）。
        // 2026-11-30 之前这里是 `new File(FLAG).exists()`，一个忘了删的空文件就让
        // 玩家手动启动也挂上探针 → 每帧关暂停菜单、日志刷屏。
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
            logTrace("nodeprobe: tick 异常（phase=" + phase + "）", t);
            phase = PHASE_DONE;
        }
    }

    private void tick(Minecraft mc) {
        // 失焦暂停必须关：窗口一没焦点单人游戏就暂停，ClientTickEvent 整个停摆，
        // 探针会永远停在"世界已就绪，等区块"，画面里只剩一个暂停菜单。
        if (mc.gameSettings != null && mc.gameSettings.pauseOnLostFocus) {
            mc.gameSettings.pauseOnLostFocus = false;
            log("nodeprobe: 关掉「失焦暂停」");
        }
        tick++;
        phaseTick++;
        switch (phase) {
            case PHASE_WAIT:
                if (tick > 80 && mc.theWorld == null) {
                    log("nodeprobe: 造世界 " + WORLD);
                    try {
                        WorldSettings ws = new WorldSettings(20261129L,
                                WorldSettings.GameType.CREATIVE, false, false,
                                WorldType.parseWorldType("flat"));
                        mc.launchIntegratedServer(WORLD, WORLD, ws);
                    } catch (Throwable t) {
                        log("nodeprobe: 造世界失败 " + t);
                    }
                    next(PHASE_WORLD);
                }
                break;
            case PHASE_WORLD:
                if (mc.theWorld != null && mc.thePlayer != null) {
                    log("nodeprobe: 世界已就绪");
                    next(PHASE_SETTLE);
                }
                break;
            case PHASE_SETTLE:
                if (phaseTick > 60) {
                    next(PHASE_PLACE);
                }
                break;
            case PHASE_PLACE:
                if (phaseTick == 1) {
                    NodeTesr.resetCounters();
                    place(mc);
                }
                if (phaseTick > 4) {
                    next(PHASE_SYNC);
                }
                break;
            case PHASE_SYNC:
                if (phaseTick > 40) {
                    clientReport(mc);
                    next(PHASE_SHADER_RELOAD);
                }
                break;
            case PHASE_SHADER_RELOAD:
                if (phaseTick == 1) {
                    log("nodeprobe: 切光影（关）");
                    irisSwitch(mc, false);
                } else if (phaseTick == 30) {
                    log("nodeprobe: 切光影（开）");
                    irisSwitch(mc, true);
                } else if (phaseTick == 330) {
                    log("nodeprobe: 光影重载完成，当前包 = " + currentPackName());
                    next(PHASE_SHOT_BODY);
                }
                break;
            case PHASE_SHOT_BODY:
                if (phaseTick == 1) {
                    aim(mc);
                }
                if (!shotDone && phaseTick > 25) {
                    want("_node_1_body");
                } else if (shotDone && phaseTick > 31) {
                    log("nodeprobe: 全景截图完成，TESR 帧数 = " + NodeTesr.drawnFrames()
                            + " 本体异常 = " + NodeTesr.bodyFails
                            + " drawLink 进入 = " + NodeTesr.linkCalls
                            + " 连线画出 = " + NodeTesr.linkDrawn);
                    next(PHASE_SHOT_CLOSE);
                }
                break;
            case PHASE_SHOT_CLOSE:
                if (phaseTick % 5 == 1) {
                    aimClose(mc);
                }
                if (!shotDone && phaseTick > 25) {
                    want("_node_1b_close");
                } else if (shotDone && phaseTick > 31) {
                    log("nodeprobe: 特写截图完成");
                    next(PHASE_SHOT_TOP);
                }
                break;
            case PHASE_SHOT_TOP:
                // 每 5 tick 重新钉一次：玩家悬空会掉，掉下去构图就变了
                if (phaseTick % 5 == 1) {
                    aimTop(mc);
                }
                if (!shotDone && phaseTick > 25) {
                    want("_node_3_top");
                } else if (shotDone && phaseTick > 31) {
                    log("nodeprobe: 俯视截图完成");
                    next(PHASE_SHOT_NIGHT);
                }
                break;
            case PHASE_SHOT_NIGHT:
                // 每 5 tick 重钉一次：玩家悬空会掉，掉了构图就变
                if (phaseTick % 5 == 1) {
                    aim(mc, 18000L);
                }
                if (!shotDone && phaseTick > 25) {
                    want("_node_4_night");
                } else if (shotDone && phaseTick > 31) {
                    log("nodeprobe: 夜景截图完成（time=18000，同一机位）");
                    next(PHASE_SHOT_DIM);
                }
                break;
            case PHASE_SHOT_DIM:
                if (phaseTick == 1) {
                    setSelfLit(mc, false);
                } else if (phaseTick % 5 == 1) {
                    aim(mc, 18000L);
                }
                if (!shotDone && phaseTick > 30) {
                    want("_node_5_dim");
                } else if (shotDone && phaseTick > 36) {
                    log("nodeprobe: 对照截图完成（关恒亮，time=18000）");
                    setSelfLit(mc, true);
                    next(PHASE_SHOT_FILL);
                }
                break;
            case PHASE_SHOT_FILL:
                if (phaseTick == 1) {
                    NodeTesr.probeFill = true;
                    log("nodeprobe: 打开对照实心块");
                }
                if (!shotDone && phaseTick > 20) {
                    want("_node_2_fill");
                } else if (shotDone && phaseTick > 26) {
                    log("nodeprobe: 对照截图完成");
                    next(PHASE_CLEAN);
                }
                break;
            case PHASE_CLEAN:
                if (phaseTick == 1) {
                    NodeTesr.probeFill = false;
                    EntityPlayer p = mc.thePlayer;
                    int n = sweep(mc, (int) Math.floor(p.posX),
                            (int) Math.floor(p.posY), (int) Math.floor(p.posZ));
                    log("nodeprobe: 拆掉测试节点 " + n + " 个（本次摆了 " + placedN + " 个）");
                }
                if (phaseTick > 10) {
                    log("nodeprobe: 结束");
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
        Minecraft mc = mc();
        // 自动跑的时候才踢菜单，而且一秒最多踢一次、只记一条日志。
        // 2026-11-30 之前这里没有节流，玩家按 ESC 想暂停时被每帧关掉、日志刷屏。
        if (phase != PHASE_DONE
                && mc.currentScreen instanceof net.minecraft.client.gui.GuiIngameMenu) {
            long now = System.currentTimeMillis();
            mc.displayGuiScreen(null);
            if (now - lastMenuKick > 1000L) {
                lastMenuKick = now;
                log("nodeprobe: 自动流程中踢掉暂停菜单（1 条/秒）");
            }
        }
        if (!shotWanted || shotDone) {
            return;
        }
        shotDone = true;
        shot(shotName);
    }

    /** 踢菜单日志的节流时间戳（毫秒）。 */
    private long lastMenuKick;

    // ------------------------------------------------------------ 摆节点

    private void place(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        cx = (int) Math.floor(p.posX);
        cy = (int) Math.floor(p.posY);
        cz = (int) Math.floor(p.posZ);

        World sw = serverWorld();
        if (sw == null) {
            log("nodeprobe: 拿不到服务端世界");
            return;
        }
        sw.setWorldTime(6000L);
        // 关雨：雨丝会把连线糊成一片，而且雨天亮度本来就低，A/B 不好比
        sw.getWorldInfo().setRaining(false);
        sw.getWorldInfo().setThundering(false);
        sw.getWorldInfo().setRainTime(1000000);

        // 先把上一轮留下的全拆了 —— 用户要求：每轮测试都清掉前面的节点，否则越堆越卡。
        int old = sweep(mc, cx, cy, cz);
        if (old > 0) {
            log("nodeprobe: 清掉上一轮遗留节点 " + old + " 个");
        }

        int cfg = NodeData.HEIGHT_ADAPT;
        cfg = NodeData.withStyle(cfg, NodeData.STYLE_HAZARD);
        cfg = NodeData.withRoute(cfg, NodeData.ROUTE_STRAIGHT);
        cfg = NodeData.withPos(cfg, NodeData.POS_MID);
        cfg = NodeData.withWidth(cfg, NodeData.WIDTH_STD);
        cfg = NodeData.withGlow(cfg, NodeData.GLOW_ON);
        cfg = NodeData.withNum(cfg, true);

        NodeStore store = NodeStore.get(sw);
        NodeStore.Rec rec = store.getOrCreate(GID, cfg, NodeData.COLOR_A, NodeData.COLOR_B);
        rec.cfg = cfg;
        rec.n = 0;
        // 给一段文字：3 段连线就有 3 块文字牌，夜拍时能直接看"字亮不亮"。
        rec.text = "GTNH 节点桩 · 恒亮 0.72.17";
        // 文字牌必须显式打开（cfg2 的 textOn 位），否则 TEXT 字段有内容也不画
        rec.cfg2 = NodeData.withTextOn(rec.cfg2, true);

        placedN = 0;
        for (int i = 0; i < 4; i++) {
            int bx = cx + i * 2;
            // meta = 1 → 朝上（地面立起来）
            sw.setBlock(bx, cy, cz, Structura.NODE, 1, 3);
            store.append(rec, bx, cy, cz, 1);
            placed[placedN][0] = bx;
            placed[placedN][1] = cy;
            placed[placedN][2] = cz;
            placedN++;
        }
        store.recompute(rec);
        NodeSync.pushGroup(sw, rec);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rec.n; i++) {
            sb.append(i == 0 ? "" : " ").append("(").append(rec.px[i]).append(",")
                    .append(rec.py[i]).append(",").append(rec.pz[i]).append(")");
        }
        log("nodeprobe: 已摆 4 个节点 @ " + sb + " cfg=0x" + Integer.toHexString(cfg)
                + " 有效=" + store.countValid(rec) + "/" + rec.n
                + " next0=" + rec.next[0] + " next1=" + rec.next[1]
                + " next2=" + rec.next[2] + " next3=" + rec.next[3]);
    }

    /**
     * 扫一片区域，把节点桩全部拆掉。
     *
     * <p>用 {@code setBlockToAir} 而不是 {@code setBlock(air)}：前者会走
     * {@code breakBlock}，组记录才能同步摘掉；否则留下来的 Rec 会让下一轮
     * 的 {@code append} 越界。
     */
    private int sweep(Minecraft mc, int px, int py, int pz) {
        World sw = serverWorld();
        if (sw == null) {
            return 0;
        }
        int n = 0;
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                for (int dy = -6; dy <= 8; dy++) {
                    int bx = px + dx;
                    int by = py + dy;
                    int bz = pz + dz;
                    Block b = sw.getBlock(bx, by, bz);
                    if (b instanceof BlockNode) {
                        sw.setBlockToAir(bx, by, bz);
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** 客户端上"数据到底到没到"—— 每格读一次，和 TESR 读的是同一批字段。 */
    private void clientReport(Minecraft mc) {
        int ok = 0;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < placedN; i++) {
            TileEntity te = mc.theWorld.getTileEntity(placed[i][0], placed[i][1], placed[i][2]);
            if (te instanceof TileNode) {
                TileNode nd = (TileNode) te;
                ok++;
                sb.append(" [").append(nd.seq).append("] 实例=")
                        .append(System.identityHashCode(nd)).append(" gid=")
                        .append(String.format("%08X", nd.gid))
                        .append(" next=").append(nd.nextX).append(",").append(nd.nextY)
                        .append(",").append(nd.nextZ)
                        .append(" err=").append(nd.err)
                        .append(" orient=").append(nd.orient())
                        .append(" cfg=0x").append(Integer.toHexString(nd.cfg));
            } else {
                sb.append(" [").append(i + 1).append("] 没有方块实体(").append(te).append(")");
            }
        }
        log("nodeprobe: 客户端 " + ok + "/" + placedN + " 格有数据：" + sb);
    }

    /** 把相机摆到侧面看这一排 —— 只看几何，不依赖玩家原本站在哪。 */
    private void aim(Minecraft mc) {
        aim(mc, 6000L);
    }

    /** 同一个机位，只换世界时间（夜拍要跟白天那张严格同构图才有可比性）。 */
    private void aim(Minecraft mc, long time) {
        EntityPlayer p = mc.thePlayer;
        double x = cx + 3.0D;
        double y = cy + 1.45D;
        double z = cz - 5.2D;
        mc.theWorld.setWorldTime(time);
        p.setPositionAndRotation(x, y, z, 0.0F, 9.0F);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
        log("nodeprobe: 相机 " + x + "," + y + "," + z + " yaw=" + p.rotationYaw
                + " pitch=" + p.rotationPitch
                + " 光=" + mc.theWorld.getBlockLightValue((int) x, (int) y, (int) z));
    }

    /** 贴着第二个节点看：灯环边界、柱身分件、中点文字牌。 */
    private void aimClose(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        double x = cx + 2.0D;
        double y = cy + 1.15D;
        double z = cz - 2.3D;
        mc.theWorld.setWorldTime(6000L);
        p.setPositionAndRotation(x, y, z, 0.0F, 5.0F);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.fallDistance = 0.0F;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
    }

    /** 把相机摆到正上方俯视 —— 专门用来看顶面印记。 */
    private void aimTop(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        double x = cx + 3.0D;
        double y = cy + 9.0D;
        double z = cz + 0.5D;
        mc.theWorld.setWorldTime(6000L);
        p.setPositionAndRotation(x, y, z, 0.0F, 89.0F);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.fallDistance = 0.0F;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
    }

    /**
     * 只翻「线恒亮」这一位（cfg bit17 反向），走真实链路下发。
     *
     * <p>为什么不直接改客户端 TileNode：TESR 读的是客户端那份，但探针要证明的是
     * "玩家在面板上点一下就能看到差别"，所以必须走 服务端 Rec → 同步包 这条路。
     */
    private void setSelfLit(Minecraft mc, boolean on) {
        World sw = serverWorld();
        if (sw == null) {
            log("nodeprobe: 拿不到服务端世界（线恒亮）");
            return;
        }
        NodeStore store = NodeStore.get(sw);
        NodeStore.Rec rec = store.get(GID);
        if (rec == null) {
            log("nodeprobe: 组记录不存在（线恒亮）");
            return;
        }
        rec.cfg = NodeData.withHazFlat(rec.cfg, !on);
        store.markDirty();
        store.recompute(rec);
        NodeSync.pushGroup(sw, rec);
        log("nodeprobe: 线恒亮=" + on + " cfg=0x" + Integer.toHexString(rec.cfg));
    }

    // ------------------------------------------------------------ 截图
    private void want(String name) {
        shotName = name;
        shotWanted = true;
    }

    private void shot(String name) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            String bare = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
            net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, bare,
                    mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            log("nodeprobe: 截图 screenshots/" + bare + " " + mc.displayWidth + "x"
                    + mc.displayHeight);
        } catch (Throwable t) {
            logTrace("nodeprobe: 截图失败", t);
        }
    }

    /**
     * 反射调用 {@code Iris.toggleShaders(Minecraft, boolean)}。
     *
     * <p>语义（反编译确认）：写 {@code irisConfig.setShadersEnabled(on)} → {@code save()} →
     * {@code reload()}。也就是玩家在菜单里关掉再打开光影的等价操作。
     *
     * <p>为什么不直接 import：项目编译期不依赖 Angelica，加了 import 会编译不过。
     */
    private void irisSwitch(Minecraft mc, boolean on) {
        try {
            Class<?> c = Class.forName("net.coderbot.iris.Iris");
            java.lang.reflect.Method m = c.getMethod("toggleShaders", Minecraft.class, boolean.class);
            m.invoke(null, mc, Boolean.valueOf(on));
        } catch (Throwable t) {
            log("nodeprobe: 切光影失败 on=" + on + " " + t);
        }
    }

    private String currentPackName() {
        try {
            Class<?> c = Class.forName("net.coderbot.iris.Iris");
            Object v = c.getMethod("getCurrentPackName").invoke(null);
            return String.valueOf(v);
        } catch (Throwable t) {
            return "(读取失败 " + t + ")";
        }
    }

    private void next(int p) {
        phase = p;
        phaseTick = 0;
        shotWanted = false;
        shotDone = false;
    }

    // ------------------------------------------------------------ 杂

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private static World serverWorld() {
        MinecraftServer server = MinecraftServer.getServer();
        return server == null ? null : server.worldServerForDimension(0);
    }

    private static void log(String s) {
        FMLLog.info("[Structura] " + s);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_nodeprobe.log", true);
            w.write(s + "\n");
            w.close();
        } catch (Throwable t) {
            // 写不了就算了
        }
    }

    private static void logTrace(String what, Throwable t) {
        log(what + ": " + t);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_nodeprobe.log", true);
            java.io.PrintWriter p = new java.io.PrintWriter(w);
            t.printStackTrace(p);
            p.flush();
            w.close();
        } catch (Throwable ignored) {
            // 同上
        }
    }
}
