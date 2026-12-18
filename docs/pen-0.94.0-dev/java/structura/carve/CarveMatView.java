package structura.carve;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * 给耗材的 {@code getIcon(world, …)} 看的假世界。
 *
 * <p>雕刻层画在<b>宿主</b>这一格上，耗材只存在 {@link CarveData} 里。
 * 接缝板、凿子一类的连接图都是问「邻居是不是我、meta 是不是一样」。
 * 直接把真世界递进去，四邻全是宿主，于是每格都拿到「四边都有缝」那一张，
 * 2×2 中间就是一个十字。
 *
 * <p>这里只改一件事：本格，以及同一面上「也雕了、没开独立、耗材方块和 meta 都相同」
 * 的那几格，回答成耗材自己。其余格子原样转发。几何上的轮廓合并仍然不看耗材
 * （{@link CarveLink}），两种料贴在一起时轮廓可以连、纹理各算各的。
 *
 * <p>碳纤维（{@link BlockCTM}）不走这条：它的两态写在<b>世界 meta</b> 里，
 * 假邻居改不了它已经存好的状态，见 {@link CarveMesh}。
 */
final class CarveMatView implements IBlockAccess {

    private final IBlockAccess world;
    private final int x;
    private final int y;
    private final int z;
    private final int side;
    private final Block mat;
    private final int meta;

    CarveMatView(IBlockAccess world, int x, int y, int z, int side, Block mat, int meta) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.mat = mat;
        this.meta = meta;
    }

    @Override
    public Block getBlock(int bx, int by, int bz) {
        return spoof(bx, by, bz) ? mat : world.getBlock(bx, by, bz);
    }

    @Override
    public int getBlockMetadata(int bx, int by, int bz) {
        return spoof(bx, by, bz) ? meta : world.getBlockMetadata(bx, by, bz);
    }

    @Override
    public boolean isAirBlock(int bx, int by, int bz) {
        return spoof(bx, by, bz) ? false : world.isAirBlock(bx, by, bz);
    }

    @Override
    public TileEntity getTileEntity(int bx, int by, int bz) {
        return world.getTileEntity(bx, by, bz);
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int bx, int by, int bz, int lightValue) {
        return world.getLightBrightnessForSkyBlocks(bx, by, bz, lightValue);
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int bx, int bz) {
        return world.getBiomeGenForCoords(bx, bz);
    }

    @Override
    public int getHeight() {
        return world.getHeight();
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return world.extendedLevelsInChunkCache();
    }

    @Override
    public int isBlockProvidingPowerTo(int bx, int by, int bz, int dir) {
        return world.isBlockProvidingPowerTo(bx, by, bz, dir);
    }

    @Override
    public boolean isSideSolid(int bx, int by, int bz, ForgeDirection face, boolean _default) {
        if (spoof(bx, by, bz) && mat != null) {
            return mat.isSideSolid(world, bx, by, bz, face);
        }
        return world.isSideSolid(bx, by, bz, face, _default);
    }

    /**
     * 本格，或同一面上同料、两边都没开独立的雕刻邻居（含对角）。
     * 对角要一起冒充：凿子的内角图会看斜向那一格，漏了就会在 2×2 中间补一截缝。
     */
    private boolean spoof(int bx, int by, int bz) {
        if (mat == null || side < 0 || side > 5) {
            return false;
        }
        int dx = bx - x;
        int dy = by - y;
        int dz = bz - z;
        if (dx == 0 && dy == 0 && dz == 0) {
            return true;
        }
        int[] a = CarveLink.axisA(side);
        int[] b = CarveLink.axisB(side);
        int sa = dx * a[0] + dy * a[1] + dz * a[2];
        int sb = dx * b[0] + dy * b[1] + dz * b[2];
        int man = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
        if (man != Math.abs(sa) + Math.abs(sb)) {
            return false;
        }
        if (Math.abs(sa) > 1 || Math.abs(sb) > 1) {
            return false;
        }
        if (!open(x, y, z)) {
            return false;
        }
        return openSame(bx, by, bz);
    }

    /** 这一格这一面雕过，而且没有要求独立。 */
    private boolean open(int bx, int by, int bz) {
        TileEntity te = world.getTileEntity(bx, by, bz);
        if (!(te instanceof ICarveHost)) {
            return false;
        }
        CarveData n = ((ICarveHost) te).carveData();
        return n != null && n.face(side) != 0 && !n.separate(side);
    }

    /** 邻居还得是同一块耗材、同一个 meta。变体不同（凿子的另一花色）不连。 */
    private boolean openSame(int bx, int by, int bz) {
        TileEntity te = world.getTileEntity(bx, by, bz);
        if (!(te instanceof ICarveHost)) {
            return false;
        }
        CarveData n = ((ICarveHost) te).carveData();
        return n != null && n.face(side) != 0 && !n.separate(side)
                && n.matBlock(side) == mat && n.matMeta(side) == meta;
    }
}
