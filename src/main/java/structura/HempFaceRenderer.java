package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * 汉麻装饰面的六个面手写渲染。
 *
 * <h3>为什么不能继续走 {@code getRenderType() == 0}</h3>
 * 两条独立的毛病，都会让"凹"看成"凸"，而且只有<b>方块形态</b>中招：
 *
 * <h3>一、四个侧面的 UV 里有两个是镜像的</h3>
 * 原版 {@code RenderBlocks.renderFaceZNeg} / {@code renderFaceXPos} 里，纹理 u 一律
 * 沿世界 <b>+x / +z</b> 递增。站在方块外面看的时候：
 * <pre>
 *   SOUTH (+z) 朝外      屏幕右 = +x   u 沿 +x  -> 正
 *   WEST  (-x) 朝外      屏幕右 = +z   u 沿 +z  -> 正
 *   NORTH (-z) 朝外      屏幕右 = -x   u 沿 +x  -> <b>镜像</b>
 *   EAST  (+x) 朝外      屏幕右 = -z   u 沿 +z  -> <b>镜像</b>
 * </pre>
 * 贴图本身没有方向性时看不出，但我们的明暗是<b>烘死在 albedo 里</b>的，
 * 镜像之后凹凸方向就反了。这也正好解释"物品栏里对、放下来就不对"——
 * 物品栏里那面恰好没镜像。
 *
 * <h3>二、{@code renderStandardBlock} 带顶点 AO</h3>
 * 每格方块四周的角都被压暗，这一圈暗边本身就是"这是一块凸出来的石头"的强线索，
 * 会把面板内部的凹凸彻底盖住。物品渲染那条路没有 AO，所以物品栏里干净、世界里发鼓。
 *
 * <p>这里自己发顶点，两个问题一起没：UV 统一成"从外面看 u 向右、v 向下"，
 * 不做 AO。
 *
 * <h3>光照（0.76.7 定稿）</h3>
 * 两件事分得很清楚，别再混起来：
 * <ul>
 *   <li><b>lightmap 只负责"这一格有没有光"</b>，取值见 {@link #lightmapMode}。默认
 *       {@link #LM_SKY} = 天光 15 / 方块光 0，也就是白昼露天普通方块的坐标。
 *       曾经写成 {@code 0xF000F0}（天光 15 <b>+ 方块光 15</b>），实拍是暗褐色：
 *       光影包把方块光当火把色乘上去，白底变 (93,76,66)。</li>
 *   <li><b>面明暗压在顶点色里</b>：{@code skyLight - skylightSubtracted} 与 {@code blockLight}
 *       取大者线性压进 [0.2, 1]（{@link #lightAt}），再乘原版六面乘数
 *       （顶 1.0 / 底 0.5 / 南北 0.8 / 东西 0.6）。</li>
 * </ul>
 *
 * <h3>顶点绕序</h3>
 * 每面按"左上 -> 左下 -> 右下 -> 右上"发四个顶点，配 (R=屏幕右, U=屏幕上) 两个切向。
 * 这个顺序在右手系下正好给出朝外的逆时针环，背面剔除才不会把贴墙面剔掉。
 * 别改成别的顺序 —— 换个起点都得整套重推。
 */
public class HempFaceRenderer implements ISimpleBlockRenderingHandler {

    /** 六个面的面亮度乘数，抄原版 {@code renderStandardBlock}。 */
    private static final float B_TOP = 1.0F;
    private static final float B_BOTTOM = 0.5F;
    private static final float B_NS = 0.8F;
    private static final float B_EW = 0.6F;

    /** 光照下限：光照 0（洞穴最深处）也别压到纯黑，否则玩家没法判断"是没渲染还是真黑"。 */
    private static final float L_FLOOR = 0.20F;

    /**
     * 世界路径的 lightmap 取值方式。三种都留着，探针会在<b>一次运行</b>里依次切过去各拍一张，
     * 用实拍决定哪条对 —— 这条路上已经猜错四版了，不再靠推理。
     */
    public static final int LM_SKY = 0;
    public static final int LM_REAL = 1;
    public static final int LM_SKY_BLOCK = 2;

    /**
     * 默认：只给天光 15、方块光 0 —— 这就是"白昼露天的普通方块"。
     *
     * <p>0.76.5 / 0.76.6 给的是 {@code 0xF000F0}（天光 15 <b>+ 方块光 15</b>），
     * 实拍出来是<b>暗褐色</b>：光影包把方块光那一档当火把色（暖橙）来处理，
     * 白色 albedo 被乘成 (93,76,66)，亮度只剩应有的四成 —— 玩家说的"暗暗的"就是它。
     */
    public static int lightmapMode = LM_SKY;

    /**
     * 探针用：{@code true} 时 {@link BlockHempFace#getRenderType()} 退回 0（原版渲染）。
     * <p>这是唯一能一刀切开"贴图/顶点色的问题"和"ISBRH 的问题"的开关 ——
     * 同一张贴图、同一格坐标，只换渲染路径。默认 false，探针拍完会自己复位。
     */
    public static boolean forceVanilla;

    /** 诊断用：上一次打过的 (方块,meta) 键，只在变化时打日志。 */
    private static String lastDiagKey;
    private static int diagCount;

    /** 诊断只打一次，别在渲染循环里刷日志。 */
    private static boolean logged;

    /**
     * 发一个面。
     *
     * @param shade 面亮度乘数（已含光照）
     * @param world {@code true} = 区块渲染；{@code false} = 物品栏
     *              （顶点色纯白 + 法线，交给 GL 标准物品光照）
     */
    private static void quad(Tessellator t, IIcon icon,
                             double cx, double cy, double cz,
                             float nx, float ny, float nz,
                             float rx, float ry, float rz,
                             float ux, float uy, float uz,
                             float shade, boolean world) {
        if (world) {
            t.setColorOpaque_F(shade, shade, shade);
        } else {
            // 物品栏：顶点色纯白、带法线，让 GL 的标准物品光照自己算明暗。
            // 不写死颜色的话 Tessellator 会沿用上一批顶点留下的颜色。
            t.setColorOpaque_F(1.0F, 1.0F, 1.0F);
        }
        // 两条路都发法线：原版 renderStandardBlock 六个面各发一次，
        // 顶点属性集合必须和它一致，否则 Angelica 烘网格会整批错位。
        t.setNormal(nx, ny, nz);
        double u1 = icon.getMinU();
        double u2 = icon.getMaxU();
        double v1 = icon.getMinV();
        double v2 = icon.getMaxV();
        double hr = 0.5D;
        // 左上
        t.addVertexWithUV(cx - rx * hr + ux * hr, cy - ry * hr + uy * hr,
                cz - rz * hr + uz * hr, u1, v1);
        // 左下
        t.addVertexWithUV(cx - rx * hr - ux * hr, cy - ry * hr - uy * hr,
                cz - rz * hr - uz * hr, u1, v2);
        // 右下
        t.addVertexWithUV(cx + rx * hr - ux * hr, cy + ry * hr - uy * hr,
                cz + rz * hr - uz * hr, u2, v2);
        // 右上
        t.addVertexWithUV(cx + rx * hr + ux * hr, cy + ry * hr + uy * hr,
                cz + rz * hr + uz * hr, u2, v1);
    }

    /** 一整格六个面。{@code world == false} 时按物品栏画（纯白顶点色 + 法线）。 */
    private static void cube(Tessellator t, IIcon icon,
                             double x, double y, double z, float lb, boolean world) {
        float top = world ? B_TOP * lb : 1.0F;
        float bottom = world ? B_BOTTOM * lb : 1.0F;
        float ns = world ? B_NS * lb : 1.0F;
        float ew = world ? B_EW * lb : 1.0F;
        // 顶：屏幕上 = -z（北在天上），屏幕右 = +x
        quad(t, icon, x + 0.5D, y + 1.0D, z + 0.5D,
                0, 1, 0, 1, 0, 0, 0, 0, -1, top, world);
        // 底：屏幕上 = +z，屏幕右 = +x
        quad(t, icon, x + 0.5D, y, z + 0.5D,
                0, -1, 0, 1, 0, 0, 0, 0, 1, bottom, world);
        // 北（-z）：屏幕右 = -x
        quad(t, icon, x + 0.5D, y + 0.5D, z,
                0, 0, -1, -1, 0, 0, 0, 1, 0, ns, world);
        // 南（+z）：屏幕右 = +x
        quad(t, icon, x + 0.5D, y + 0.5D, z + 1.0D,
                0, 0, 1, 1, 0, 0, 0, 1, 0, ns, world);
        // 西（-x）：屏幕右 = +z
        quad(t, icon, x, y + 0.5D, z + 0.5D,
                -1, 0, 0, 0, 0, 1, 0, 1, 0, ew, world);
        // 东（+x）：屏幕右 = -z
        quad(t, icon, x + 1.0D, y + 0.5D, z + 0.5D,
                1, 0, 0, 0, 0, -1, 0, 1, 0, ew, world);
    }

    /**
     * 自己算这一格的环境亮度（0..1）。
     *
     * <p>取 {@code skyLight - skylightSubtracted} 与 {@code blockLight} 的较大者，
     * 线性压到 [L_FLOOR, 1]。不走向 Play 的 lightmap，纯粹是为了绕开
     * "lightmap 属性在自定义 ISBRH 上失效"那个坑（0.76.3 / 0.76.4 的全黑）。
     */
    private static float lightAt(IBlockAccess world, int x, int y, int z) {
        int packed = packedAround(world, x, y, z);
        int sky = (packed >> 20) & 15;
        int blk = (packed >> 4) & 15;
        int sub = world instanceof World ? ((World) world).skylightSubtracted : 0;
        int eff = Math.max(sky - sub, blk);
        if (eff < 0) {
            eff = 0;
        }
        return L_FLOOR + (1.0F - L_FLOOR) * (eff / 15.0F);
    }

    /**
     * 取"自己和六个邻居里最亮的那一个"的打包 lightmap。
     *
     * <p><b>为什么不能只看自己那格</b>（0.76.8 实拍结论）：方块一旦被占用，
     * 它自己格子里的 skyLight / blockLight 恒为 0 —— 光传播到实体方块就停住了。
     * 探针实测：墙上一排方块自身 {@code lightmap=0x00000000}，
     * 而它们<b>前面那格空气</b>是 {@code 0x00F00000}。照自身取值永远拿到 0，
     * 顶点色就被压在地板值 0.2 上，乘上侧面 0.8 只剩 0.16，比旁边原版方块暗五倍
     * —— 玩家说的"还是黑色的、颜色不对"就是这个。
     *
     * <p>原版对这种情况的处理就是 {@code Block#getUseNeighborBrightness()} 那一套：
     * 取自己与上下左右前后的最大值。这里照抄。
     */
    private static int packedAround(IBlockAccess world, int x, int y, int z) {
        int best = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x, y + 1, z, 0));
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x, y - 1, z, 0));
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x + 1, y, z, 0));
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x - 1, y, z, 0));
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x, y, z + 1, 0));
        best = Math.max(best, world.getLightBrightnessForSkyBlocks(x, y, z - 1, 0));
        return best;
    }

    /** 按 {@link #lightmapMode} 取这一格的 lightmap 坐标（打包格式 sky&lt;&lt;20 | block&lt;&lt;4）。 */
    private static int lightmapFor(IBlockAccess world, int x, int y, int z) {
        switch (lightmapMode) {
            case LM_REAL:
                return world.getLightBrightnessForSkyBlocks(x, y, z, 0);
            case LM_SKY_BLOCK:
                return 0x00F000F0;
            default:
                return 0x00F00000;
        }
    }

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        if (!(block instanceof BlockHempFace)) {
            return;
        }
        IIcon icon = block.getIcon(0, meta);
        if (icon == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        // 物品渲染的坐标原点在方块中心，六面几何按 0..1 写，整体挪回去
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        cube(t, icon, 0.0D, 0.0D, 0.0D, 1.0F, false);
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockHempFace)) {
            return false;
        }
        IIcon icon = block.getIcon(0, world.getBlockMetadata(x, y, z));
        if (icon == null) {
            return false;
        }
        // 诊断：每个 (方块, meta) 组合第一次被世界渲染时打一条，记录它到底取到了哪张图。
        // 0.76.10 排查"物品栏里凹凸分明、世界里两个变体长得一样"用；限量 40 条，
        // 玩家转一圈就能从日志里看出世界路径是不是取错了图标。
        if (diagCount < 40) {
            int m = world.getBlockMetadata(x, y, z);
            String key = block.getUnlocalizedName() + "#" + m;
            if (!key.equals(lastDiagKey)) {
                lastDiagKey = key;
                diagCount++;
                FMLLog.info("[Structura] 汉麻面变体：%s meta=%d -> icon=%s (U[%.5f..%.5f] V[%.5f..%.5f])",
                        block.getUnlocalizedName(), m,
                        icon.getIconName() == null ? "null" : icon.getIconName(),
                        icon.getMinU(), icon.getMaxU(), icon.getMinV(), icon.getMaxV());
            }
        }
        Tessellator t = Tessellator.instance;
        // lightmap 走 lightmapFor()：明暗细节仍全在顶点色里（见 lightAt）。
        t.setBrightness(lightmapFor(world, x, y, z));
        float lb = lightAt(world, x, y, z);
        if (!logged) {
            logged = true;
            int packed = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
            FMLLog.info("[Structura] 汉麻 ISBRH 首帧：renderType=%d icon=%s "
                            + "U[%.5f..%.5f] V[%.5f..%.5f] lb=%.3f meta=%d pos=(%d,%d,%d) "
                            + "lightmapMode=%d 真实lightmap=0x%08X（sky=%d block=%d）",
                    block.getRenderType(),
                    icon.getIconName() == null ? "null" : icon.getIconName(),
                    icon.getMinU(), icon.getMaxU(), icon.getMinV(), icon.getMaxV(),
                    lb, world.getBlockMetadata(x, y, z), x, y, z,
                    lightmapMode, packed, (packed >> 20) & 15, (packed >> 4) & 15);
        }
        // 这里千万不能 startDrawingQuads / draw：区块渲染全程共用一个 Tessellator，
        // 一 draw 就会把同一区块里别人已经发出去的一批顶点提前刷掉。
        cube(t, icon, x, y, z, lb, true);
        return true;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.HEMP;
    }
}
