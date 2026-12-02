package structura.debug;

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
import structura.decor.DecorFilm;
import structura.decor.DecorOps;
import structura.decor.TileDecor;

/**
 * 涂鸦（0.72.21 的"每格落 2~3 朵簇"）的自动化验收探针 ——
 * <b>只在游戏目录下存在 {@code structura_graf_probe.flag} 时注册</b>。
 *
 * <p>离线预演图（{@code _wearbig/graf_atlas_preview.png}）只能证明"图集本身长什么样"，
 * 证明不了"实机发出去的顶点用的是对的那些像素、裁切按墙不按格"。这里把同一批用例
 * 摆成真实墙面对着一张张拍：
 * <ul>
 *   <li>单格 —— 一朵完整收口，四周净墙上只有零星飞沫；</li>
 *   <li>相邻两格 —— 格线两边咬成一片，且先刷的那格不该被后刷的影响；</li>
 *   <li>十字 / 3×3 / L —— 多格叠加后外轮廓是弧、拐角不是 90° 直边；</li>
 *   <li>荧光版 —— 8 号槽，颜色更亮。</li>
 * </ul>
 *
 * <p>与 {@link WaterProbe} 同一套骨架：超平坦世界 → 服务端 setBlock → 走生产链路
 * （{@code DecorOps.apply}）写数据 → 等同步包 → 定机位截帧。截图走
 * {@code ScreenShotHelper.saveScreenshot}（自己 {@code glReadPixels} 读到的是纯黑帧）。
 */
public final class GraffitiProbe {

    private static final String FLAG = "structura_graf_probe.flag";
    private static final String WORLD = "zzgraf";

    private static final int PHASE_WAIT = 0;
    private static final int PHASE_WORLD = 1;
    private static final int PHASE_SETTLE = 2;
    private static final int PHASE_BUILD = 3;
    private static final int PHASE_DECOR = 4;
    /**
     * 光影重载。首次加载 shader pack 时 Iris 的 render target 还没重建，地形整体全黑
     * （第一版三张图都只有准星和快捷栏，就是这个）。等价于菜单里关一次再开一次。
     */
    /** 强制重建全部区块网格：写涂鸦之前网格已经烘过一遍，不重建就还是旧样子。 */
    private static final int PHASE_REBUILD = 10;
    private static final int PHASE_SHADER_RELOAD = 9;
    /** 全景：22 格宽整面墙，看排布与"没被格线切断"。 */
    private static final int PHASE_SHOT_WIDE = 5;
    /** 特写：只覆盖单格 / 两格那一段。 */
    private static final int PHASE_SHOT_NEAR = 6;
    /** 特写：荧光涂鸦那一段（同一机位、关掉普通涂鸦光源干扰）。 */
    private static final int PHASE_SHOT_GLOW = 7;
    private static final int PHASE_DONE = 8;

    /** 所有用例用的浓度档（1..5）。3 是玩家默认档。 */
    private static final int STRENGTH = 3;

    /** 墙的尺寸（格）。够大才有净墙做参照，看得出漆飞到哪儿收住。 */
    private static final int WALL_W = 22;
    private static final int WALL_H = 6;

    private int tick;
    private int phase = PHASE_WAIT;
    private int phaseTick;
    private boolean shotWanted;
    private boolean shotDone;
    private String shotName = "_graf_wide.png";

    /** 墙的参照点：中心 x、底 y、贴面 z。 */
    private int cx;
    private int cy;
    private int cz;

    public static boolean enabled() {
        // 同其它探针：flag 里必须是 90 分钟内的 Unix 时间戳，残留空文件一律不启用。
        return ProbeGate.active(FLAG);
    }

    // ------------------------------------------------------------ tick

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        try {
            tick(Minecraft.getMinecraft());
        } catch (Throwable t) {
            log("probe: tick 异常（phase=" + phase + "）: " + t);
            phase = PHASE_DONE;
        }
    }

    private void tick(Minecraft mc) {
        // 窗口没焦点 → 单人世界自动暂停 → ClientTickEvent 停摆，探针永远等不到区块。
        if (mc.gameSettings != null && mc.gameSettings.pauseOnLostFocus) {
            mc.gameSettings.pauseOnLostFocus = false;
            log("probe: 关掉「失焦暂停」");
        }
        tick++;
        phaseTick++;
        switch (phase) {
            case PHASE_WAIT:
                if (tick > 80 && mc.theWorld == null) {
                    log("probe: 造世界 " + WORLD);
                    try {
                        WorldSettings ws = new WorldSettings(20261201L,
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
                    log("probe: 世界已就绪");
                    next(PHASE_SETTLE);
                }
                break;
            case PHASE_SETTLE:
                if (phaseTick > 60) {
                    build(mc);
                    next(PHASE_DECOR);
                }
                break;
            case PHASE_DECOR:
                if (phaseTick == 1) {
                    paint(mc);
                }
                if (phaseTick > 50) {
                    report(mc);
                    next(PHASE_REBUILD);
                }
                break;
            case PHASE_REBUILD:
                if (phaseTick == 1) {
                    log("probe: 全量重建区块网格");
                    mc.renderGlobal.loadRenderers();
                } else if (phaseTick == 80) {
                    diag(mc);
                    next(PHASE_SHADER_RELOAD);
                }
                break;
            case PHASE_SHADER_RELOAD:
                if (phaseTick == 1) {
                    log("probe: 切光影（关）");
                    irisSwitch(mc, false);
                } else if (phaseTick == 30) {
                    log("probe: 切光影（开）");
                    irisSwitch(mc, true);
                } else if (phaseTick == 330) {
                    log("probe: 光影重载完成，包 = " + currentPackName());
                    aimWide(mc);
                    next(PHASE_SHOT_WIDE);
                }
                break;
            case PHASE_SHOT_WIDE:
                reaim(mc);
                if (!shotDone && phaseTick > 18) {
                    want("_graf_wide.png");
                } else if (shotDone && phaseTick > 32) {
                    aimNear(mc);
                    next(PHASE_SHOT_NEAR);
                }
                break;
            case PHASE_SHOT_NEAR:
                reaim(mc);
                if (!shotDone && phaseTick > 14) {
                    want("_graf_near.png");
                } else if (shotDone && phaseTick > 27) {
                    aimGlow(mc);
                    next(PHASE_SHOT_GLOW);
                }
                break;
            case PHASE_SHOT_GLOW:
                reaim(mc);
                if (!shotDone && phaseTick > 14) {
                    want("_graf_glow.png");
                } else if (shotDone && phaseTick > 27) {
                    diag(mc);
                    log("probe: 结束");
                    next(PHASE_DONE);
                }
                break;
            default:
                break;
        }
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        // 兜底：万一已经被暂停（tick 停了，渲染这边还跑），把菜单关掉。
        if (phase != PHASE_DONE && mc.currentScreen instanceof net.minecraft.client.gui.GuiIngameMenu) {
            mc.displayGuiScreen(null);
        }
        if (!shotWanted || shotDone) {
            return;
        }
        shotDone = true;
        try {
            String bare = shotName.endsWith(".png")
                    ? shotName.substring(0, shotName.length() - 4) : shotName;
            net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, bare,
                    mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            log("probe: 截图 screenshots/" + bare + ".png " + mc.displayWidth + "x"
                    + mc.displayHeight);
        } catch (Throwable t) {
            log("probe: 截图失败 " + t);
        }
    }

    // ------------------------------------------------------------ 造墙

    /** 竖一面 {@link #WALL_W}×{@link #WALL_H} 的墙，全部补上方块实体（写印记的宿主）。 */
    private void build(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        cx = (int) Math.floor(p.posX);
        cy = (int) Math.floor(p.posY);
        cz = (int) Math.floor(p.posZ);

        World sw = serverWorld();
        if (sw == null) {
            log("probe: 拿不到服务端世界");
            return;
        }
        BlockB block = pickBlock();
        if (block == null) {
            log("probe: 找不到带方块实体的 BlockB");
            return;
        }
        sw.setWorldTime(6000L);

        int half = WALL_W / 2;
        int placed = 0;
        for (int dx = -half; dx < WALL_W - half; dx++) {
            for (int dy = 0; dy < WALL_H; dy++) {
                int bx = cx + dx;
                int by = cy + dy;
                int bz = cz;
                sw.setBlock(bx, by, bz, block, 0, 3);
                ensureTe(sw, block, bx, by, bz);
                placed++;
            }
        }
        log("probe: 已立墙 " + placed + " 格（" + WALL_W + "x" + WALL_H + "），中心 "
                + cx + "," + cy + "," + cz + " 方块=" + block.getUnlocalizedName());

        // 相机先退到墙前，免得建墙时卡在方块里
        p.setPositionAndRotation(cx + 0.5D, cy + 1.2D, cz + 6.0D, 180.0F, 0.0F);
    }

    /**
     * 按用例往墙上写涂鸦。
     *
     * <p>相对坐标（dx 相对墙中心、dy 相对墙底）：整面墙 22 格宽，用例之间留 1~2 格净墙，
     * 既能看清"漆飞过去收住"，也方便一眼分辨各块边界。
     */
    private void paint(Minecraft mc) {
        World sw = serverWorld();
        if (sw == null) {
            log("probe: 拿不到服务端世界（paint）");
            return;
        }
        int n = 0;

        // 1) 三个孤立单格（不同高度、不同列，各自的种子会给出不同的簇）
        n += cell(sw, -10, 2, 0);
        n += cell(sw, -10, 4, 0);
        n += cell(sw, -8, 3, 0);

        // 2) 相邻两格（横向）：左边先刷，右边后刷 —— 排在一起看"补格不动旧的"
        n += cell(sw, -5, 3, 0);
        n += cell(sw, -4, 3, 0);

        // 3) 十字（3×3 墙上的 5 格）
        int hx = -1;
        int hy = 3;
        int[][] cross = {{0, 0}, {-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] c : cross) {
            n += cell(sw, hx + c[0], hy + c[1], 0);
        }

        // 4) 3×3 满格
        for (int dx = 0; dx < 3; dx++) {
            for (int dy = 0; dy < 3; dy++) {
                n += cell(sw, 3 + dx, 2 + dy, 0);
            }
        }

        // 5) L 形（3 格竖 + 3 格横，拐角共用）
        int lx = 7;
        int ly = 2;
        int[][] ell = {{0, 0}, {0, 1}, {0, 2}, {1, 0}, {2, 0}};
        for (int[] c : ell) {
            n += cell(sw, lx + c[0], ly + c[1], 0);
        }

        // 6) 荧光涂鸦：相邻两格（墙的 dx 只到 +10，别再往外写）
        n += cell(sw, 3, 0, DecorFilm.GLOW);
        n += cell(sw, 4, 0, DecorFilm.GLOW);
        log("probe: 写涂鸦 " + n + " 格（含荧光 2 格）");
    }

    /**
     * 往一格写"涂鸦 / 浓度固定 / 可选荧光"。返回 1 表示写成功。
     *
     * <p>浓度不在参数里：第一版这里收了一个 {@code strength}，调用处全写成
     * {@code cell(sw, -10, 2, 0)} —— 那个 7 是**类型号**，于是每格浓度成了 7，
     * 超出 1..5 取不到图标，一格都画不出来（诊断里表现为 calls=0）。
     */
    private int cell(World sw, int dx, int dy, int film) {
        int data = DecorExtra.pack(DecorExtra.FLOW_OFF, false, false,
                DecorExtra.WEAR_GRAFFITI, STRENGTH, 0);
        boolean ok = DecorOps.apply(sw, cx + dx, cy + dy, cz, 0, data, film);
        if (!ok) {
            log("probe: 这一格没写进去 dx=" + dx + " dy=" + dy + " film=" + film);
        }
        return ok ? 1 : 0;
    }

    /** 客户端上数据到底到没到 —— 和渲染器读的是同一个字段。 */
    private void report(Minecraft mc) {
        int te = 0;
        int graf = 0;
        int glow = 0;
        int half = WALL_W / 2;
        for (int dx = -half; dx < WALL_W - half; dx++) {
            for (int dy = 0; dy < WALL_H; dy++) {
                TileEntity t = mc.theWorld.getTileEntity(cx + dx, cy + dy, cz);
                if (!(t instanceof TileDecor)) {
                    continue;
                }
                te++;
                TileDecor d = (TileDecor) t;
                if (DecorExtra.wear(d.extra()) == DecorExtra.WEAR_GRAFFITI) {
                    graf++;
                    if (DecorFilm.glow(d.film())) {
                        glow++;
                    }
                }
            }
        }
        log("probe: 客户端方块实体 " + te + " / " + (WALL_W * WALL_H)
                + "，其中涂鸦 " + graf + "（荧光 " + glow + "）"
                + " —— 涂鸦 0 说明同步包没到，怎么改渲染都画不出来");
    }

    /**
     * 渲染链路自检：区分三种"看不见"——
     * 图标没登记（ready=false）、格子没被调用（calls=0）、调了但一个四边形都没发（quads=0）。
     */
    private void diag(Minecraft mc) {
        try {
            net.minecraft.util.IIcon base = structura.ctm.WearIcons.slotBase(7, 3);
            net.minecraft.util.IIcon glow = structura.ctm.WearIcons.slotBase(8, 3);
            log("probe: 诊断 ready=" + structura.ctm.WearIcons.ready()
                    + " 涂鸦图标=" + (base == null ? "null"
                            : base.getIconName() + "[" + base.getMinU() + "," + base.getMaxU() + "]")
                    + " 荧光图标=" + (glow == null ? "null" : glow.getIconName())
                    + " | 槽=" + structura.ctm.WearIcons.slotOfActive()
                    + " eff=" + structura.ctm.WearIcons.effType());
        } catch (Throwable t) {
            log("probe: 诊断失败 " + t);
        }
        // 网格重建之后再看一眼"这一格到底有没有印记数据"（和渲染器读同一个字段）
        report(mc);
    }

    // ------------------------------------------------------------ 机位

    /** 全景：整面墙居中，距离足够把 22 格收进 1280 宽。 */
    private void aimWide(Minecraft mc) {
        // 22 格宽 / (2·tan(47.5°)) ≈ 10.1 格；放到 14 格，四周留得出净墙。
        aim(mc, cx + 0.5D, cy + 3.0D, cz + 12.0D, 180.0F, 0.0F, "wide");
    }

    /** 特写：单格（-10~-8）与两格（-5~-4）那一段，距离 6 格。 */
    private void aimNear(Minecraft mc) {
        aim(mc, cx - 7.0D, cy + 3.0D, cz + 6.5D, 180.0F, 0.0F, "near");
    }

    /** 特写：荧光那一段（10~11 列）。 */
    private void aimGlow(Minecraft mc) {
        aim(mc, cx + 3.5D, cy + 2.0D, cz + 5.0D, 180.0F, 0.0F, "glow");
    }

    /**
     * 上一次排的机位 —— 每个截图 tick 都要重新套一遍。
     *
     * <p>不重套就会掉：创造模式玩家默认不飞行，{@code motionY} 每 tick 被重力加 0.08，
     * 等 18 tick 再拍早就落到地上了（第一版就是这么白跑一次的）。
     */
    private double aimX;
    private double aimY;
    private double aimZ;
    private float aimYaw;
    private float aimPitch;
    private boolean hasAim;

    private void reaim(Minecraft mc) {
        if (hasAim) {
            apply(mc, aimX, aimY, aimZ, aimYaw, aimPitch);
        }
    }

    private void aim(Minecraft mc, double x, double y, double z, float yaw, float pitch, String tag) {
        aimX = x;
        aimY = y - 1.62D;
        aimZ = z;
        aimYaw = yaw;
        aimPitch = pitch;
        hasAim = true;
        apply(mc, aimX, aimY, aimZ, aimYaw, aimPitch);
        log("probe: 机位[" + tag + "] " + x + "," + aimY + "," + z + " yaw=" + yaw
                + " pitch=" + pitch + " 墙面方块=" + mc.theWorld.getBlock(cx, cy + 3, cz)
                + " 眼处=" + mc.theWorld.getBlock((int) Math.floor(x),
                        (int) Math.floor(aimY + 1.62D), (int) Math.floor(z)));
    }

    private void apply(Minecraft mc, double x, double y, double z, float yaw, float pitch) {
        EntityPlayer p = mc.thePlayer;
        double eye = y;
        mc.theWorld.setWorldTime(6000L);
        p.setPositionAndRotation(x, eye, z, yaw, pitch);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
        // 视野拉一点：默认 70° 在 854 宽的窗口里看 22 格要退太远
        if (Math.abs(mc.gameSettings.fovSetting - 70.0F) > 0.5F) {
            mc.gameSettings.fovSetting = 70.0F;
        }
        // 悬停：不飞就是自由落体（见 hasAim 那段）。
        p.capabilities.allowFlying = true;
        p.capabilities.isFlying = true;
        p.fallDistance = 0.0F;
    }

    // ------------------------------------------------------------ 杂项

    private void want(String name) {
        shotName = name;
        shotWanted = true;
    }

    private void next(int p) {
        phase = p;
        phaseTick = 0;
        shotWanted = false;
        shotDone = false;
    }

    private static boolean ensureTe(World w, BlockB block, int x, int y, int z) {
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

    private static BlockB pickBlock() {
        // 判据只能是 hasTileEntity：ALL 里排第一的是几何 CTM 变体，没有方块实体。
        for (net.minecraft.block.Block b : Structura.ALL) {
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

    /**
     * 反射调 {@code Iris.toggleShaders(Minecraft, boolean)} —— 编译期不依赖 Angelica，
     * 加了 import 编不过。
     */
    private void irisSwitch(Minecraft mc, boolean on) {
        try {
            Class<?> c = Class.forName("net.coderbot.iris.Iris");
            java.lang.reflect.Method m = c.getMethod("toggleShaders", Minecraft.class, boolean.class);
            m.invoke(null, mc, Boolean.valueOf(on));
        } catch (Throwable t) {
            log("probe: 切光影失败 on=" + on + " " + t);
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

    private static void log(String s) {
        FMLLog.info("[Structura] " + s);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_grafprobe.log", true);
            w.write(s + "\n");
            w.close();
        } catch (Throwable ignored) {
            // 写不了就算了
        }
    }
}
