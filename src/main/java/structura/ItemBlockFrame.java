package structura;

import java.util.List;

import cpw.mods.fml.common.Loader;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import structura.frame.PacketFramePlace;

/**
 * 框架方块的物品形态。用法的全部就是 {@link #onItemUse}：
 * <b>右键任意一个方块，就在它被点的那一面外侧放一个装着它的框架。</b>
 *
 * <p>自己存一份 {@link BlockFrame} 而不是走 {@code ItemBlock} 的 block 字段：
 * 那个字段在开发 stub 里是 mcp 名、运行期要重映射成 srg 名，直接读它在
 * 某些映射表不全的环境里会 NoSuchFieldError。这里只用到 {@code getUnlocalizedName()}，
 * 从方块那边问，绕开字段本身。
 */
public class ItemBlockFrame extends ItemBlock {

    private final BlockFrame frame;

    public ItemBlockFrame(Block block) {
        super(block);
        this.frame = (BlockFrame) block;
    }

    public BlockFrame frameBlock() {
        return frame;
    }

    @Override
    public String getUnlocalizedName() {
        return frame.getUnlocalizedName();
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return frame.getUnlocalizedName();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.frame.embed"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.frame.decor"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.frame.limit"));
    }

    /**
     * 什么样的方块能被装进框架。
     * <p>只排掉三类：空气、液体、以及框架自己（框架套框架会把"里面是什么"这条链断掉，
     * 而且渲染上也没有意义）。带朝向、带方块实体的方块都允许 —— 装饰用途里
     * 那些恰恰是最常见的（机器外壳、管道接口、带面板的机器）。
     * <p>判断用 {@code instanceof} 而不是实例相等：框架有"普通 / 点亮"两个 Block 实例，
     * 拿实例比会让"手里拿着点亮版、去点一个普通框架"绕过这条限制。
     */
    public static boolean canHost(Block target) {
        if (target == null || target instanceof BlockFrame) {
            return false;
        }
        // 建筑师工艺的构建不能塞进框架：它的外观是方块实体驱动的模型/手写顶点，
        // 没有"六个面的图标"可取，装进去只会显示成一个空框。
        // 想给构建加灯条改用光笔 —— 那条路是直接改它的渲染，不需要容器。
        //
        // ArchitectureCraft 是可选依赖：没装时绝不能触碰它的类，否则玩家一放框架
        // 就是 NoClassDefFoundError。所以先查模组，再走单独的方法做 instanceof。
        if (Loader.isModLoaded("ArchitectureCraft") && isArchitectureCraftBlock(target)) {
            return false;
        }
        Material m = target.getMaterial();
        return m != Material.air && !m.isLiquid();
    }

    /** 只有确认装了 ArchitectureCraft 才会执行到这里，类解析因此是安全的。 */
    private static boolean isArchitectureCraftBlock(Block target) {
        return target instanceof gcewing.architecture.common.block.BlockArchitecture;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        Block target = world.getBlock(x, y, z);
        if (!canHost(target)) {
            return false;
        }
        if (!world.isRemote) {
            // 服务端不自己动手：真正的放置由 PacketFramePlace 触发，只走一条路径。
            return false;
        }
        Structura.NET.sendToServer(new PacketFramePlace(x, y, z, side));
        return true;
    }
}
