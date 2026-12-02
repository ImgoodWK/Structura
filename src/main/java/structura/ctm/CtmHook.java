package structura.ctm;

import net.minecraft.block.Block;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.IIcon;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.texture.TextureProxy;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.compat.BlockCompatUtils;

/**
 * 建筑师工艺 ↔ CTM 的接缝。三个入口都是被动调用，不动它的几何和模型：
 * <ol>
 *   <li>{@link #wrap} —— 建纹理时把材质换成"待定变体"（没登记就原样返回）；</li>
 *   <li>{@link #face} —— 每画一面前，按朝向 + 邻居接续算出掩码，换成具体变体；</li>
 *   <li>{@link #push}/{@link #pop} —— 把当前 {@code TileShape} 传到下游（模型渲染器拿不到它）。</li>
 * </ol>
 * 本类<b>不</b>依赖 Minecraft 的渲染状态，纯粹做一次查表 + 4 次邻居查询。
 */
public final class CtmHook {

    /**
     * 当前正在渲染的方块实体。用栈而不是单值：{@code renderShapeTE} 理论上可重入
     * （背板/次要材质各走一次），单值会被内层覆盖、外层 pop 时整块丢掉上下文。
     */
    private static final ThreadLocal<java.util.ArrayDeque<TileShape>> CTX =
            new ThreadLocal<java.util.ArrayDeque<TileShape>>();

    public static void push(TileShape te) {
        java.util.ArrayDeque<TileShape> stack = CTX.get();
        if (stack == null) {
            stack = new java.util.ArrayDeque<TileShape>(4);
            CTX.set(stack);
        }
        stack.push(te);
    }

    public static void pop() {
        java.util.ArrayDeque<TileShape> stack = CTX.get();
        if (stack == null) {
            return;
        }
        if (!stack.isEmpty()) {
            stack.pop();
        }
        if (stack.isEmpty()) {
            CTX.remove();
        }
    }

    public static TileShape currentTile() {
        java.util.ArrayDeque<TileShape> stack = CTX.get();
        return stack == null ? null : stack.peek();
    }

    private static TileShape current() {
        return currentTile();
    }

    // 贴图空间的四个侧（bit0..bit3 = v-, u+, v+, u-）对应的世界方向。
    // 投影 UV 的映射见 ArchitectureCraft 的 RenderTargetBase.addProjectedVertex：
    //   UP/DOWN  u=x v=z ；NORTH u=1-x v=1-y ；SOUTH u=x v=1-y ；WEST u=1-z v=1-y ；EAST u=z v=1-y
    private static final EnumFacing[] T_UP = {EnumFacing.NORTH, EnumFacing.EAST, EnumFacing.SOUTH,
            EnumFacing.WEST};
    private static final EnumFacing[] T_DOWN = T_UP;
    // Hodgepodge 的底面 UV 修正是把 u 换成 1-x（见 RenderTargetBase.addProjectedVertex），
    // 只影响 u 轴：bit1 与 bit3 要对调，v 轴两比特不变。
    private static final EnumFacing[] T_DOWN_FIX = {EnumFacing.NORTH, EnumFacing.WEST,
            EnumFacing.SOUTH, EnumFacing.EAST};
    private static final EnumFacing[] T_NORTH = {EnumFacing.UP, EnumFacing.WEST, EnumFacing.DOWN,
            EnumFacing.EAST};
    private static final EnumFacing[] T_SOUTH = {EnumFacing.UP, EnumFacing.EAST, EnumFacing.DOWN,
            EnumFacing.WEST};
    private static final EnumFacing[] T_WEST = {EnumFacing.UP, EnumFacing.NORTH, EnumFacing.DOWN,
            EnumFacing.SOUTH};
    private static final EnumFacing[] T_EAST = {EnumFacing.UP, EnumFacing.SOUTH, EnumFacing.DOWN,
            EnumFacing.NORTH};
    // 斜面主面：UV 是 RenderRoof 手写的 u = 1-x、v = 1-z（见 renderVariableSlope），
    // 与投影约定不同，必须单独一张表，否则边框会画在错的两条边上。
    private static final EnumFacing[] T_SLOPE = {EnumFacing.SOUTH, EnumFacing.WEST, EnumFacing.NORTH,
            EnumFacing.EAST};

    private static EnumFacing[] table(EnumFacing dir, boolean slopeUv) {
        if (slopeUv) {
            return T_SLOPE;
        }
        switch (dir) {
            case UP:
                return T_UP;
            case DOWN:
                return gcewing.architecture.ArchitectureCraftClient.enabledHodgepodgeBottomFaceUVFix
                        ? T_DOWN_FIX
                        : T_DOWN;
            case NORTH:
                return T_NORTH;
            case SOUTH:
                return T_SOUTH;
            case WEST:
                return T_WEST;
            default:
                return T_EAST;
        }
    }

    /** 建纹理时调用：登记过的材质 → 待定变体；否则原样返回（零行为变化）。 */
    public static ITexture wrap(ITexture tex) {
        if (tex == null || tex instanceof CtmSet) {
            return tex;
        }
        Block block = tex.baseBlock();
        if (block == null) {
            return tex;
        }
        IIcon[] vars = CtmRegistry.variants(block, tex.baseMeta());
        if (vars == null) {
            return tex;
        }
        return new CtmSet(vars, tex);
    }

    /**
     * 画某一面前调用。{@code slopeUv} 表示这一面的 UV 是手写斜面临时约定（u=1-x, v=1-z），
     * 只有我们知道约定成立的形状族才允许，其它形状直接放过，宁可没有 CTM 也不画错边。
     * <p>
     * 进来之前可能已经被 {@code ArchitectureTexture.colored/emissive} 包了一层
     * {@code TextureProxy}（{@code checkBlendAndEmissive} 干的），所以先剥壳再判类型，
     * 命中后按最外层的字段值重新包回去 —— 直接 {@code instanceof CtmSet} 会在这里静默丢失 CTM。
     */
    public static ITexture face(ITexture tex, EnumFacing dir, boolean slopeUv) {
        TextureProxy outer = null;
        ITexture cur = tex;
        while (cur instanceof TextureProxy) {
            if (outer == null) {
                outer = (TextureProxy) cur;   // 最外层才是最终生效的颜色/发光标志
            }
            cur = ((TextureProxy) cur).base;
        }
        if (!(cur instanceof CtmSet)) {
            return tex;
        }
        CtmSet set = (CtmSet) cur;
        TileShape te = current();
        if (te == null) {
            return tex;
        }
        Block block = set.orig.baseBlock();
        int meta = set.orig.baseMeta();
        int mask = mask(te, dir, slopeUv, block, meta);
        if (mask < 0) {
            return tex;
        }
        ITexture resolved = cached(set, mask);
        return outer == null ? resolved : proxyLike(outer, resolved);
    }

    /**
     * 这一面的 4 位接续掩码；{@code -1} 表示"这套 UV 约定在这个形状上不成立，不要画"。
     * <p>
     * 抽出来是因为灯条层要用<b>同一个</b>掩码：CTM 变体和灯条变体是两套图标，
     * 各算一次的话，只要有一处判定不同，边框就会和灯条错开一条边。
     *
     * @param block 材质方块；传 null 时从 {@code te.baseBlockState} 推（给非 CTM 材质用）
     */
    public static int mask(TileShape te, EnumFacing dir, boolean slopeUv, Block block, int meta) {
        if (te == null || dir == null || te.shape == null) {
            return -1;
        }
        if (slopeUv && !isSlopeFamily(te.shape)) {
            return -1;
        }
        if (block == null && te.baseBlockState != null) {
            block = te.baseBlockState.getBlock();
            meta = BlockCompatUtils.getMetaFromBlockState(te.baseBlockState);
        }
        if (block == null) {
            return -1;
        }
        EnumFacing[] sides = table(dir, slopeUv);
        int mask = 0;
        for (int i = 0; i < 4; i++) {
            if (connects(te, sides[i], block, meta)) {
                mask |= 1 << i;
            }
        }
        return mask;
    }

    /** 这一批纹理里有没有"待定变体"（含被 {@code TextureProxy} 包住的）。 */
    public static boolean anyCtm(ITexture... textures) {
        if (textures == null) {
            return false;
        }
        for (ITexture t : textures) {
            ITexture cur = t;
            while (cur instanceof TextureProxy) {
                cur = ((TextureProxy) cur).base;
            }
            if (cur instanceof CtmSet) {
                return true;
            }
        }
        return false;
    }

    /** 按 {@code src} 的有效字段重新包一层（TextureProxy 构造器会从 base 抄 location/block/meta）。 */
    private static ITexture proxyLike(TextureProxy src, ITexture base) {
        TextureProxy p = new TextureProxy(base);
        p.tintIndex = src.tintIndex();
        p.red = src.red();
        p.green = src.green();
        p.blue = src.blue();
        p.isEmissive = src.isEmissive();
        p.isProjected = src.isProjected();
        return p;
    }

    /**
     * 同一材质的同一变体复用同一个纹理实例。
     * <p>
     * 不只是省内存：{@code RenderTargetWorld.setTexture} 用<b>引用比较</b>判断要不要重设，
     * 每次都 new 一个的话，每一面都会触发一次光影材质覆盖（{@code setShaderMaterialOverride}）。
     * 复用之后只有真正换变体时才走那条路。
     */
    private static final java.util.Map<IIcon[], ITexture[]> CACHE =
            new java.util.IdentityHashMap<IIcon[], ITexture[]>();

    private static ITexture cached(CtmSet set, int mask) {
        int flags = (set.orig.isProjected() ? 16 : 0) | (set.orig.isEmissive() ? 32 : 0);
        ITexture[] slots = CACHE.get(set.variants);
        if (slots == null) {
            slots = new ITexture[64];
            CACHE.put(set.variants, slots);
        }
        int k = mask | flags;
        ITexture t = slots[k];
        if (t == null) {
            t = new CtmTexture(set.variants[mask & 15], set.orig);
            slots[k] = t;
        }
        return t;
    }

    /** 只有这些形状族的主面用的是 u=1-x / v=1-z 那套手写 UV。 */
    private static boolean isSlopeFamily(Object shape) {
        String n = shape.toString();
        return n.startsWith("SlopeTile") || n.startsWith("RoofTile") || "DoubleRoofTile".equals(n)
                || "AngledRoofRidge".equals(n);
    }

    private static boolean connects(TileShape te, EnumFacing dir, Block block, int meta) {
        TileShape n = te.getConnectedNeighbourGlobal(dir);
        if (n == null) {
            return false;
        }
        return matches(n.baseBlockState, block, meta) || matches(n.secondaryBlockState, block, meta);
    }

    private static boolean matches(gcewing.architecture.compat.IBlockState state, Block block, int meta) {
        return state != null && state.getBlock() == block && BlockCompatUtils.getMetaFromBlockState(state) == meta;
    }

    private CtmHook() {}
}
