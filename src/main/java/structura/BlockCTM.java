package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

/**
 * 连续面纹理方块：自己维护两态 metadata。
 * <p>
 * 0 = 面板态，四面都有收边，孤立摆放时读成一块独立的板<br>
 * 1 = 无缝态，与同材质方块相连时整片连续
 * <p>
 * <b>判定必须是三维的。</b>早先只查 x / z 两个水平方向，于是竖着砌的墙（x-y 平面）
 * 里每块都只"左右相连"，落到带上下缝的那套图上 —— 整面墙每隔一格横一条暗线，
 * 而同一批方块铺成地板却是好的（地板 x、z 都连上了）。这就是"只有侧面有线条"的来源。
 * <p>
 * 现在把 y 也算进来，并且规则是：<b>任何方向有同材质邻居就按无缝处理。</b>
 * 一个立方体的贴图边同时属于相邻两个面，用一张图没法只给"真实外沿"描边，
 * 所以宁可整块不描，也不要在连续面上画错线 —— 面板态只留给真正孤立的方块。
 */
public class BlockCTM extends BlockB {

    /** 面板态在 texNames 里的下标 */
    private static final int ICON_PANEL = 0;
    /** 无缝态在 texNames 里的下标 */
    private static final int ICON_FLAT = 1;

    public BlockCTM(String unlocalizedName, String[] texNames, Material material,
                    float hardness, float resistance, boolean metalSound) {
        super(unlocalizedName, texNames, material, hardness, resistance, metalSound, false);
    }

    /** meta 是连接状态而不是变种，创造栏只暴露一个 */
    @Override
    public String[] variantNames() {
        return new String[]{"ctm"};
    }

    /** 连接状态占满了 metadata，这方块也不参与染色 —— 不挂方块实体、不注册边框层 */
    @Override
    protected boolean decorated() {
        return false;
    }

    /** 走原版标准渲染：它的图标本来就按 metadata 现算，不需要自定义渲染器 */
    @Override
    public int getRenderType() {
        return 0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        list.add(new ItemStack(item, 1, 0));
    }

    /** 物品只有 0 档：其余 metadata 是连接状态，取不到也不该进凿子清单。 */
    @Override
    public int itemVariants() {
        return 1;
    }

    @Override
    public int damageDropped(int meta) {
        return 0;
    }

    /**
     * 老存档里的 metadata 是四态 0..3。这里只认 "0 = 面板"，其余一律无缝，
     * 所以升级后不必遍历世界重写 meta：旧墙上残留的 1 / 2 / 3 会立刻变成无缝。
     * （若走父类的越界收敛，3 会被夹到 0，反而把整面墙变成格子。）
     */
    @Override
    public IIcon getIcon(int side, int meta) {
        return super.getIcon(side, meta == 0 ? ICON_PANEL : ICON_FLAT);
    }

    private boolean same(World w, int x, int y, int z) {
        return w.getBlock(x, y, z) == this;
    }

    private void refresh(World w, int x, int y, int z) {
        boolean joined = same(w, x - 1, y, z) || same(w, x + 1, y, z)
                || same(w, x, y - 1, z) || same(w, x, y + 1, z)
                || same(w, x, y, z - 1) || same(w, x, y, z + 1);
        int state = joined ? 1 : 0;
        if (w.getBlockMetadata(x, y, z) != state) {
            w.setBlockMetadataWithNotify(x, y, z, state, 2);
        }
    }

    /** 六个方向都要刷：状态依赖 y 之后，放/拆上下方的方块同样会改变本块的状态 */
    private void refreshAround(World w, int x, int y, int z) {
        int[][] off = {{0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {0, -1, 0}, {0, 1, 0}};
        for (int[] o : off) {
            int nx = x + o[0];
            int ny = y + o[1];
            int nz = z + o[2];
            if (w.getBlock(nx, ny, nz) == this) {
                refresh(w, nx, ny, nz);
            }
        }
    }

    @Override
    public void onBlockAdded(World w, int x, int y, int z) {
        super.onBlockAdded(w, x, y, z);
        if (!w.isRemote) {
            refresh(w, x, y, z);
            refreshAround(w, x, y, z);
        }
    }

    @Override
    public void onNeighborBlockChange(World w, int x, int y, int z, Block neighbor) {
        if (!w.isRemote) {
            refresh(w, x, y, z);
            refreshAround(w, x, y, z);
        }
    }
}
