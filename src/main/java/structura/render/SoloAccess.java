package structura.render;

import net.minecraft.block.Block;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * 一个只回答"这一格是某个方块、满亮度"的假 {@link IBlockAccess}。
 *
 * <h3>为什么背包图标需要它</h3>
 * 物品栏里的方块没有坐标，{@code RenderBlocks.blockAccess} 是 {@code null}。
 * 想走原版那条"六面 + 正确的 UV + 每面固定明暗（1.0 / 0.8 / 0.6）"的
 * {@code renderStandardBlockWithColorMultiplier}，就必须有人回答两个问题：
 *
 * <pre>
 *   getBlockMetadata(x,y,z)                  → 变种序号（决定用哪张贴图）
 *   getLightBrightnessForSkyBlocks(...)      → 亮度（决定画出来多亮）
 * </pre>
 *
 * 前者给 {@code null} 直接 NPE；后者给 0 就是**纯黑** —— 这正是
 * 0.14.x 以来背包/NEI 图标发黑的两个来源（另一个是直接调
 * {@code renderFaceXxx} 时 {@code enableAO} 为真，见 {@link AoGuard}）。
 *
 * <p>所以这里返回固定的满亮度 {@code 0xF000F0}（天空 15 + 方块光 15），
 * 背包图标恒亮，和原版物品栏里的方块观感一致 —— 物品栏本来也不该有阴影。
 *
 * <h3>为什么不用 AoGuard</h3>
 * {@code AoGuard} 靠调一次退化体积的 {@code renderStandardBlockWithColorMultiplier}
 * 来借它的 {@code putfield enableAO, 0} 副作用，那条路同样要读这个访问器，
 * 而背包里它恰好是 {@code null}。
 */
public final class SoloAccess implements IBlockAccess {

    /** 天空光 15 + 方块光 15，最高亮度。 */
    private static final int FULL_BRIGHT = 0xF000F0;

    private final Block block;
    private final int meta;

    public SoloAccess(Block block, int meta) {
        this.block = block;
        this.meta = meta;
    }

    @Override
    public Block getBlock(int x, int y, int z) {
        // 不能返回 null：Block.getMixedBrightnessForBlock 会立刻对它调 getLightValue()
        return block;
    }

    @Override
    public TileEntity getTileEntity(int x, int y, int z) {
        return null;
    }

    @Override
    public int getLightBrightnessForSkyBlocks(int x, int y, int z, int lightValue) {
        return FULL_BRIGHT;
    }

    @Override
    public int getBlockMetadata(int x, int y, int z) {
        return meta;
    }

    @Override
    public boolean isAirBlock(int x, int y, int z) {
        return false;
    }

    @Override
    public BiomeGenBase getBiomeGenForCoords(int x, int z) {
        return null;
    }

    @Override
    public int getHeight() {
        return 0;
    }

    @Override
    public boolean extendedLevelsInChunkCache() {
        return false;
    }

    @Override
    public int isBlockProvidingPowerTo(int x, int y, int z, int side) {
        return 0;
    }

    /**
     * 背包里的假世界没有任何"实心的面"，一律 false。
     * 1.7.10 的 {@code IBlockAccess} 把这个方法算进接口（带默认值参数的那个重载），
     * 不实现就编不过 —— 它不是新需求，只是接口形状。
     */
    @Override
    public boolean isSideSolid(int x, int y, int z, ForgeDirection side, boolean _default) {
        return false;
    }
}
