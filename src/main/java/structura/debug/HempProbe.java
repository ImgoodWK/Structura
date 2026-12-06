package structura.debug;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

import structura.HempFaceRenderer;
import structura.Structura;

/**
 * 汉麻装饰面的自动验收 —— <b>只在游戏目录下有 {@code structura_hemp_probe.flag} 时注册</b>。
 *
 * <p>为什么要有它：这一族贴图连着五版都是"我看是对的、玩家看是错的"，
 * 每一轮都靠玩家截图反馈，成本极高。这里改成<b>一次启动拿全部答案</b>：
 * <ol>
 *   <li>造超平坦世界、正午、把 7 种方块并排立成一面墙（含 {@code hemp_base} 作亮度基准）；</li>
 *   <li>按"进世界必须开关一次光影"的老规矩重载 shader；</li>
 *   <li>把 {@link HempFaceRenderer#lightmapMode} 依次切到天光-only / 真实 / 天光+方块光，
 *       每次重烘区块、等稳定、拍一张 —— 三张图直接对比就知道哪条 lightmap 是对的；</li>
 *   <li>把每格的 {@code getLightBrightnessForSkyBlocks} 原值打进日志，
 *       用来回答"0.76.3/0.76.4 为什么全黑"（真实值若是 0 就说得通）。</li>
 * </ol>
 *
 * <p>截图走原版 F2 那条路（{@code ScreenShotHelper.saveScreenshot}）——
 * 自己 {@code glReadPixels} 在 Iris 下读到的是纯黑帧，见 {@code WaterProbe#shot}。
 *
 * <p>判读（交付时必须自己算一遍，不能凭眼睛）：
 * <ul>
 *   <li>面板内部像素应当接近<b>中性</b>（R≈G≈B），亮度 ≈ albedo 中位数 ×
 *       面乘数 0.8 × 光照，与旁边 {@code hemp_base} 同档；</li>
 *   <li>偏暖（R 明显大于 B）说明 lightmap 里混进了方块光；</li>
 *   <li>「上 1/4 行 − 下 1/4 行」为正 = 凸、为负 = 凹，同一列两个朝向必须同号。</li>
 * </ul>
 */
public final class HempProbe {

    private static final String FLAG = "structura_hemp_probe.flag";
    private static final String WORLD = "zzhemp";

    private static final int PHASE_WAIT = 0;
    private static final int PHASE_WORLD = 1;
    private static final int PHASE_SETTLE = 2;
    private static final int PHASE_SHADER_RELOAD = 3;
    private static final int PHASE_SHOT_SKY = 4;
    /** 同一张贴图换回原版渲染（{@code getRenderType()==0}）—— 切开"贴图"和"ISBRH"。 */
    private static final int PHASE_SHOT_VANILLA = 5;
    private static final int PHASE_SHOT_REAL = 6;
    private static final int PHASE_SHOT_SKYBLOCK = 7;
    private static final int PHASE_DONE = 8;

    private int tick;
    private int phase = PHASE_WAIT;
    private int phaseTick;
    private boolean shotWanted;
    private boolean shotDone;
    private String shotName = "_hemp_lm0_sky.png";

    private int cx;
    private int cy;
    private int cz;

    public static boolean enabled() {
        return ProbeGate.active(FLAG);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        try {
            tick(mc());
        } catch (Throwable t) {
            logTrace("hempprobe: tick 异常（phase=" + phase + "）", t);
            phase = PHASE_DONE;
        }
    }

    private void tick(Minecraft mc) {
        // 失焦即暂停会让 tick 停摆，探针永远卡在世界就绪那一步（WaterProbe 踩过）。
        if (mc.gameSettings != null && mc.gameSettings.pauseOnLostFocus) {
            mc.gameSettings.pauseOnLostFocus = false;
            log("hempprobe: 关掉「失焦暂停」");
        }
        tick++;
        phaseTick++;
        switch (phase) {
            case PHASE_WAIT:
                if (tick > 80 && mc.theWorld == null) {
                    log("hempprobe: 造世界 " + WORLD);
                    try {
                        WorldSettings ws = new WorldSettings(20261206L,
                                WorldSettings.GameType.CREATIVE, false, false,
                                WorldType.parseWorldType("flat"));
                        mc.launchIntegratedServer(WORLD, WORLD, ws);
                    } catch (Throwable t) {
                        log("hempprobe: 造世界失败 " + t);
                    }
                    next(PHASE_WORLD);
                }
                break;
            case PHASE_WORLD:
                if (mc.theWorld != null && mc.thePlayer != null) {
                    log("hempprobe: 世界已就绪");
                    next(PHASE_SETTLE);
                }
                break;
            case PHASE_SETTLE:
                if (phaseTick > 60) {
                    buildAndReport(mc);
                    next(PHASE_SHADER_RELOAD);
                }
                break;
            case PHASE_SHADER_RELOAD:
                if (phaseTick == 1) {
                    log("hempprobe: 切光影（关）");
                    irisSwitch(mc, false);
                } else if (phaseTick == 30) {
                    log("hempprobe: 切光影（开）");
                    irisSwitch(mc, true);
                } else if (phaseTick == 330) {
                    log("hempprobe: 光影重载完成，包 = " + currentPackName());
                    next(PHASE_SHOT_SKY);
                }
                break;
            case PHASE_SHOT_SKY:
                shotPhase(mc, HempFaceRenderer.LM_SKY, false, "_hemp_lm0_sky.png",
                        PHASE_SHOT_VANILLA, "天光15/方块光0");
                break;
            case PHASE_SHOT_VANILLA:
                shotPhase(mc, HempFaceRenderer.LM_SKY, true, "_hemp_lm9_vanilla.png",
                        PHASE_SHOT_REAL, "原版渲染同一张贴图（A/B 基准）");
                break;
            case PHASE_SHOT_REAL:
                shotPhase(mc, HempFaceRenderer.LM_REAL, false, "_hemp_lm1_real.png",
                        PHASE_SHOT_SKYBLOCK, "世界真实 lightmap");
                break;
            case PHASE_SHOT_SKYBLOCK:
                shotPhase(mc, HempFaceRenderer.LM_SKY_BLOCK, false, "_hemp_lm2_skyblock.png",
                        PHASE_DONE, "天光15+方块光15（0.76.5/0.76.6 那版）");
                break;
            case PHASE_DONE:
                if (phaseTick == 40) {
                    log("hempprobe: 全部完成。截图在 screenshots/ 下，日志在 _hempprobe.log");
                    // 交付时要让游戏跑完别卡在探针上：什么都不做，交给玩家/脚本关窗口。
                }
                break;
            default:
                break;
        }
    }

    /**
     * 切一个 lightmap 模式 → 重烘区块 → 等稳定 → 拍一张。
     *
     * <p>区块网格是 Angelica 烘进去的，光改渲染器的输出<b>不会</b>自己重画，
     * 必须显式 {@code markBlockRangeForRenderUpdate}，否则三张图长得一模一样。
     */
    private void shotPhase(Minecraft mc, int mode, boolean vanilla, String file,
                           int nextPhase, String desc) {
        if (phaseTick == 1) {
            HempFaceRenderer.lightmapMode = mode;
            HempFaceRenderer.forceVanilla = vanilla;
            World w = mc.theWorld;
            w.markBlockRangeForRenderUpdate(cx - 5, cy - 1, cz - 6, cx + 5, cy + 4, cz + 1);
            aim(mc);
            log("hempprobe: 机位已设，lightmapMode=" + mode + " forceVanilla=" + vanilla
                    + "（" + desc + "）");
        }
        if (phaseTick == 45) {
            // 重烘完成后再定一次机位（玩家可能被物理推了一点）
            aim(mc);
        }
        if (!shotDone && phaseTick > 55) {
            want(file);
        } else if (shotDone && phaseTick > 61) {
            log("hempprobe: 已拍 " + file + "（mode=" + mode + " vanilla=" + vanilla + "）");
            HempFaceRenderer.forceVanilla = false;
            next(nextPhase);
        }
    }

    /** 立一面墙：7 列 × 2 行，两端是 {@code hemp_base} 作亮度基准。 */
    private void buildAndReport(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        cx = (int) Math.floor(p.posX);
        cy = (int) Math.floor(p.posY);
        cz = (int) Math.floor(p.posZ);
        World sw = serverWorld();
        if (sw == null) {
            log("hempprobe: 拿不到服务端世界");
            return;
        }
        sw.setWorldTime(6000L);
        if (mc.theWorld != null) {
            mc.theWorld.setWorldTime(6000L);
        }
        Block base = Structura.HEMP_BASE;
        // 0.76.10：玩家报的是「粗框·反色」的 out / in 在世界里长一个样（都像凸），
        // 所以墙换成 HEMP_FACES.get(3) = hemp_face_bold_inv，两个变体各放两列（含换朝向）。
        Block boldInv = Structura.HEMP_FACES.get(3);
        BlockHempPick[] cols = new BlockHempPick[] {
                new BlockHempPick(base, 0),
                new BlockHempPick(boldInv, 0),   // out facing0
                new BlockHempPick(boldInv, 4),   // in  facing0
                new BlockHempPick(boldInv, 8),   // mix facing0
                new BlockHempPick(boldInv, 5),   // in  facing1
                new BlockHempPick(boldInv, 1),   // out facing1
                new BlockHempPick(base, 0),
        };
        int wallZ = cz - 3;
        for (int i = 0; i < cols.length; i++) {
            for (int dy = 0; dy < 2; dy++) {
                sw.setBlock(cx - 3 + i, cy + dy, wallZ, cols[i].block, cols[i].meta, 3);
            }
        }
        if (mc.theWorld != null) {
            mc.theWorld.markBlockRangeForRenderUpdate(cx - 5, cy - 1, wallZ - 1,
                    cx + 5, cy + 4, cz + 1);
            mc.theWorld.setWorldTime(6000L);
        }
        log("hempprobe: 墙已立 z=" + wallZ + "（7 列 × 2 行，两端 hemp_base 作基准）");
        // 每列打一行：真实 lightmap 原始值 + 分档。0.76.3/0.76.4 全黑如果是因为这里读 0，
        // 这一行就是判决书。
        for (int i = 0; i < cols.length; i++) {
            int bx = cx - 3 + i;
            int by = cy;
            int packed = sw.getLightBrightnessForSkyBlocks(bx, by, wallZ, 0);
            int sky = sw.getSavedLightValue(EnumSkyBlock.Sky, bx, by, wallZ);
            int blk = sw.getSavedLightValue(EnumSkyBlock.Block, bx, by, wallZ);
            log(String.format("hempprobe: [服务端] 列%d (%d,%d,%d) %s meta=%d lightmap=0x%08X sky=%d block=%d",
                    i, bx, by, wallZ, cols[i].block.getUnlocalizedName(), cols[i].meta,
                    packed, sky, blk));
        }
        // 渲染读的是**客户端**世界，服务端那份只能当参考 —— 两边都打，别再靠猜。
        World cw = mc.theWorld;
        if (cw != null) {
            for (int i = 0; i < cols.length; i++) {
                int bx = cx - 3 + i;
                int cp = cw.getLightBrightnessForSkyBlocks(bx, cy, wallZ, 0);
                int csky = cw.getSavedLightValue(EnumSkyBlock.Sky, bx, cy, wallZ);
                int cblk = cw.getSavedLightValue(EnumSkyBlock.Block, bx, cy, wallZ);
                // 前后那格空气的读法（原版给 slab/草这类 useNeighborBrightness 方块用的）
                int air = cw.getLightBrightnessForSkyBlocks(bx, cy, wallZ + 1, 0);
                log(String.format("hempprobe: [客户端] 列%d 自身 lightmap=0x%08X sky=%d block=%d"
                                + " | 前面空气 lightmap=0x%08X | getBlockLightValue=%d",
                        i, cp, csky, cblk, air, cw.getBlockLightValue(bx, cy, wallZ)));
            }
        }
    }

    private static final class BlockHempPick {
        final Block block;
        final int meta;

        BlockHempPick(Block block, int meta) {
            this.block = block;
            this.meta = meta;
        }
    }

    /** 相机：站在墙前面 3.5 格、眼高、正对 -z（yaw 180），看得见 7 列全宽。 */
    private void aim(Minecraft mc) {
        EntityPlayer p = mc.thePlayer;
        double x = cx + 0.5D;
        double y = cy + 1.4D;
        double z = cz + 0.5D;
        if (mc.theWorld != null) {
            mc.theWorld.setWorldTime(6000L);
        }
        p.setPositionAndRotation(x, y, z, 180.0F, 0.0F);
        p.motionX = p.motionY = p.motionZ = 0.0D;
        p.lastTickPosX = p.prevPosX = p.posX;
        p.lastTickPosY = p.prevPosY = p.posY;
        p.lastTickPosZ = p.prevPosZ = p.posZ;
        p.rotationYawHead = p.rotationYaw;
        p.prevRotationYaw = p.rotationYaw;
        p.prevRotationPitch = p.rotationPitch;
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = mc();
        if (phase != PHASE_DONE
                && mc.currentScreen instanceof net.minecraft.client.gui.GuiIngameMenu) {
            mc.displayGuiScreen(null);
            log("hempprobe: 检测到暂停菜单，已关掉");
        }
        if (!shotWanted || shotDone) {
            return;
        }
        shotDone = true;
        shot(shotName);
    }

    private void shot(String name) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            String bare = name.endsWith(".png") ? name.substring(0, name.length() - 4) : name;
            net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, bare,
                    mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            log("hempprobe: 截图 screenshots/" + bare + ".png " + mc.displayWidth + "x"
                    + mc.displayHeight);
        } catch (Throwable t) {
            logTrace("hempprobe: 截图失败", t);
        }
    }

    /** 反射调 {@code Iris.toggleShaders} —— 编译期不依赖 Angelica。 */
    private void irisSwitch(Minecraft mc, boolean on) {
        try {
            Class<?> c = Class.forName("net.coderbot.iris.Iris");
            java.lang.reflect.Method m = c.getMethod("toggleShaders", Minecraft.class, boolean.class);
            m.invoke(null, mc, Boolean.valueOf(on));
        } catch (Throwable t) {
            log("hempprobe: 切光影失败 on=" + on + " " + t);
        }
    }

    private String currentPackName() {
        try {
            Class<?> c = Class.forName("net.coderbot.iris.Iris");
            return String.valueOf(c.getMethod("getCurrentPackName").invoke(null));
        } catch (Throwable t) {
            return "(读取失败 " + t + ")";
        }
    }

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

    private static World serverWorld() {
        MinecraftServer server = MinecraftServer.getServer();
        return server == null ? null : server.worldServerForDimension(0);
    }

    private static Minecraft mc() {
        return Minecraft.getMinecraft();
    }

    private static void log(String s) {
        FMLLog.info("[Structura] " + s);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_hempprobe.log", true);
            w.write(s + "\n");
            w.close();
        } catch (Throwable ignored) {
            // 写不了就算了
        }
    }

    private static void logTrace(String what, Throwable t) {
        log(what + ": " + t);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_hempprobe.log", true);
            java.io.PrintWriter p = new java.io.PrintWriter(w);
            t.printStackTrace(p);
            p.flush();
            w.close();
        } catch (Throwable ignored) {
            // 同上
        }
    }
}
