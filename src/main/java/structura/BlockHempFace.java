package structura;

import java.util.List;

import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * 白色汉麻混凝土装饰面（0.74.0）。
 *
 * <h3>为什么不用汉麻混凝土本身当原料</h3>
 * 汉麻混凝土是 Chisel 自带的方块，它的 {@code block+meta} 已经归在 Chisel 的
 * {@code hempcrete} 组里。凿子的 lookup 是"一个 {@code block+meta} 只属于一个组"，
 * 把它塞进我们的组会把它从原组抢走 —— Chisel 自带那 16 色就废了。所以中间隔一层
 * {@link BlockBase 汉麻料坯}：玩家用它换到料坯，料坯才是新组的 order 0。
 *
 * <h3>metadata 的编法：变体 × 朝向</h3>
 * <pre>
 *   meta = 变体 * 4 + 朝向        变体 0..2，朝向 0..3（0/90/180/270）
 * </pre>
 * 朝向不进方块实体，而是直接吃 metadata，好处是<b>没有方块实体</b>：
 * 凿子在世界里左键循环靠的就是"目标方块没有 {@code TileEntity}"这个前提
 * （{@code ChiselController#onInteract} 见到方块实体直接 return）。
 *
 * <p>代价是凿子组里只能登记 {@code 变体*4}（朝向 0）这几档 —— 凿子的变体匹配
 * 是精确 {@code block+meta}，朝向 1/2/3 的方块在世界里左键会"查不到组"。
 * 这没关系：{@link #damageDropped(int)} 会把朝向位抹掉，挖下来就是朝向 0 的物品，
 * 放进凿子照常能凿。
 *
 * <h3>为什么是"两张贴图 + 四个朝向"而不是转 UV</h3>
 * 明暗是烘进贴图的。UV 转 90° 后凹槽的亮边会跑到错误的一侧，凹槽会读成凸条。
 * 所以真正的横竖两态必须各画一张；这里的三档（双凸 / 双凹 / 一凸一凹）本身
 * 就带方向感，转 90° 时换一张同形态的贴图做不到（只有三张），因此
 * 朝向只改方块朝向、不改贴图 —— 现在这一档是"中心对称形态"，四个朝向视觉一致。
 * 真要做"竖肋 / 横肋"那种，再给变体表加成对的两档。
 *
 * <h3>造型 × 配色 = 一个方块一样（0.75.0 / 0.75.1）</h3>
 * 现在有 6 个实例，都走 {@link Structura#HEMP_FACE_KEYS} 那张表：
 * <pre>
 *   hemp_face          标准 · 三角白 / 边框灰
 *   hemp_face_inv      标准 · 三角灰 / 边框白
 *   hemp_face_bold     粗框 · 边框与倒角翻倍（4px，仍是 45°）
 *   hemp_face_bold_inv 粗框 · 反色
 *   hemp_face_round    圆角 · 每块三角面板三个角都倒圆
 *   hemp_face_round_inv 圆角 · 反色
 * </pre>
 * 两套配色的白色部位都走抛光 {@code _s}（R/平滑度高、G/f0 4.4%），灰色部位哑光。
 *
 * <p><b>为什么每样都是独立方块</b>：meta 只有 4 位（0..15），
 * 3 形态 × 4 朝向已经用掉 12 档，再塞第二种造型就是 24 档，装不下。
 */
public class BlockHempFace extends BlockB {

    /** 变体数（贴图张数）。 */
    public static final int VARIANTS = 3;
    /** 每个变体占 4 个 meta（朝向 0..3）。 */
    public static final int FACINGS = 4;

    /** 变体对外显示用的短名，和贴图名尾缀一致。 */
    public static final String[] VARIANT_KEYS = {"out", "in", "mix"};

    /**
     * 语言键前缀，形如 {@code tile.structura.hemp_face.}。
     * <p>两套配色是两个方块（meta 只有 0..15，3 形态 × 4 朝向已经吃掉 12 档，
     * 再翻一倍就爆了），所以前缀必须跟着实例走，不能写死在物品类里。
     */
    public final String langKey;

    public BlockHempFace(String unlocalizedName, String texRoot, String langRoot) {
        super(unlocalizedName, textureNames(texRoot),
                Material.rock, 2.5F, 8.0F, false, false);
        this.langKey = "tile.structura." + langRoot + ".";
    }

    /** {@code hemp_face} -> {hemp_face_out, hemp_face_in, hemp_face_mix}。 */
    private static String[] textureNames(String texRoot) {
        String[] out = new String[VARIANTS];
        for (int i = 0; i < VARIANTS; i++) {
            out[i] = texRoot + "_" + VARIANT_KEYS[i];
        }
        return out;
    }

    // ------------------------------------------------------------ 形态
    public static int variantOfMeta(int meta) {
        int v = (meta >> 2) % VARIANTS;
        return v < 0 ? 0 : v;
    }

    public static int facingOfMeta(int meta) {
        return meta & 3;
    }

    public static int metaOf(int variant, int facing) {
        return (variant % VARIANTS) * FACINGS + (facing & 3);
    }

    /** 原料块不背装饰数据 —— 也因此能被凿子在世界里直接循环。 */
    @Override
    protected boolean decorated() {
        return false;
    }

    /** 没有 {@code edge/hemp_face_*}{@code /*} 这套图，绝不能去登记。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }

    /**
     * 走 {@link HempFaceRenderer}，不再用原版标准渲染（0.76.3）。
     *
     * <p>原来的 0 有两个致命问题，都只在<b>方块形态</b>出现，物品形态完全正常：
     * <ol>
     *   <li>原版四个侧面的纹理 u 一律沿世界 +x / +z 递增，于是 NORTH 和 EAST
     *       两面从外面看是<b>水平镜像</b>的 —— 烘在 albedo 里的"左上亮右下暗"
     *       在这两面变成"右上亮左下暗"，凹槽读成凸条。</li>
     *   <li>标准渲染带顶点 AO，每格四周压出的一圈暗边本身就是"凸出来的块"的线索，
     *       会把 2px 宽的倒角明暗整个盖掉。</li>
     * </ol>
     * 服务端拿到的是 0（{@code StructuraRender.HEMP} 的初值），不会去碰客户端类。
     */
    @Override
    public int getRenderType() {
        // forceVanilla 只给自动验收探针用（同一张贴图换回原版渲染做 A/B），默认 false。
        return HempFaceRenderer.forceVanilla ? 0 : StructuraRender.HEMP;
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return variantIcons()[variantOfMeta(meta)];
    }

    /** 挖下来只保留变体位，朝向归零 —— 凿子组里认的就是朝向 0。 */
    @Override
    public int damageDropped(int meta) {
        return meta & ~3;
    }

    @Override
    public int itemVariants() {
        return VARIANTS * FACINGS;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        // 只列朝向 0：四个朝向是同一个外观，创造栏里列四遍没有意义。
        for (int v = 0; v < VARIANTS; v++) {
            list.add(new ItemStack(item, 1, metaOf(v, 0)));
        }
    }

    // ------------------------------------------------------------ 扳手
    /**
     * GT / IC2 系扳手的落点。
     *
     * <p>{@code BehaviourWrench.WrenchHandler} 的顺序是 AE2 → IC2 {@code IWrenchable}
     * → 最后一步"点到的面在 {@code getValidRotations()} 里就调 {@code rotateBlock()}"。
     * 所以覆写这两个方法就能吃下 GTNH 里全部材质扳手，不用反射、不用 IC2 依赖。
     */
    @Override
    public boolean rotateBlock(World world, int x, int y, int z, ForgeDirection axis) {
        if (world.isRemote) {
            return true;
        }
        int meta = world.getBlockMetadata(x, y, z);
        int next = (meta & ~3) | ((meta + 1) & 3);
        world.setBlockMetadataWithNotify(x, y, z, next, 3);
        world.markBlockRangeForRenderUpdate(x, y, z, x, y, z);
        return true;
    }

    /**
     * <b>必须返回非 null 数组。</b>默认实现返回 {@code null}，而 GT 那边直接
     * {@code Arrays.asList(getValidRotations(...))} —— 对 null 会抛 NPE，再被外层
     * {@code catch (Throwable)} 静默吞掉，玩家看到的就是"扳手完全不响"。
     */
    @Override
    public ForgeDirection[] getValidRotations(World world, int x, int y, int z) {
        return ForgeDirection.VALID_DIRECTIONS.clone();
    }
}
