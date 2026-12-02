package structura;

import java.util.List;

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
 * 覆板的物品形态。<b>右键任意方块，就在它被点的那一面外侧贴一张它的皮。</b>
 *
 * <p>放置走 {@link PacketFramePlace}（{@code kind = FACADE}），和框架共用整条链路 ——
 * 客户端只发意图，服务端放一次、写一次内嵌材质、扣一个，不经过原版 C08。
 */
public class ItemBlockFacade extends ItemBlock {

    private final BlockFacade facade;

    public ItemBlockFacade(Block block) {
        super(block);
        this.facade = (BlockFacade) block;
    }

    public BlockFacade facadeBlock() {
        return facade;
    }

    @Override
    public String getUnlocalizedName() {
        return facade.getUnlocalizedName();
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        return facade.getUnlocalizedName();
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.facade.embed"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.facade.limit"));
    }

    /**
     * 什么样的方块能贴覆板。
     * <p>比框架宽松：建筑师工艺的构建<b>也允许</b> —— 覆板只是挡住一面，
     * 不像框架那样需要取六个面的图标，所以不会出现"装进去变黑框"的问题。
     * 只排掉空气、液体，以及覆板自己（薄片贴薄片没有意义，还会互相遮死）。
     */
    public static boolean canHost(Block target) {
        if (target == null || target instanceof BlockFacade) {
            return false;
        }
        Material m = target.getMaterial();
        return m != Material.air && !m.isLiquid();
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        if (!canHost(world.getBlock(x, y, z))) {
            return false;
        }
        if (!world.isRemote) {
            // 服务端不自己动手：真正的放置由包触发，只走一条路径
            return false;
        }
        Structura.NET.sendToServer(new PacketFramePlace(x, y, z, side, PacketFramePlace.KIND_FACADE));
        return true;
    }
}
