package structura;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/**
 * 本模组自带的转向扳手（0.74.0）。
 *
 * <h3>为什么还要自己做一把</h3>
 * GTNH 里玩家手边全是 GT 扳手，{@link BlockHempFace#getValidRotations} +
 * {@code rotateBlock} 已经覆盖了它们。但本模组也想在<b>没有 GT</b> 的环境里能用
 * （普通 Chisel 整合包、或者只装这个 Mod 的空整合），所以自带一把。
 *
 * <p>走的和 GT 扳手是同一套方法（{@code Block#rotateBlock}），没有第二套旋转逻辑，
 * 以后加可转方块只要覆写那两个方法，这里一行都不用改。
 *
 * <p>矿辞登记 {@code craftingToolWrench}，别的 Mod 认矿辞的扳手也会顺带能用；
 * 反过来，只认自己物品的扳手我们管不着 —— 那是它们不肯走 Forge 的通用接口。
 */
public class ItemWrench extends Item {

    public ItemWrench() {
        setUnlocalizedName("structura.wrench");
        setTextureName("structura:wrench");
        setMaxStackSize(1);
        setFull3D();
        setCreativeTab(Structura.TAB);
    }

    /**
     * 右键方块转向。
     *
     * <p>只在服务端真转，客户端返回 {@code true} 让手臂有摆动、同时**吃掉这次右键**，
     * 免得玩家想转一下结果在旁边摆了个方块出来。
     */
    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        Block block = world.getBlock(x, y, z);
        // 只转"声明了可转"的方块；别的一律放过去，不抢右键
        if (!(block instanceof BlockHempFace)) {
            return false;
        }
        if (world.isRemote) {
            return true;
        }
        boolean turned = block.rotateBlock(world, x, y, z,
                ForgeDirection.getOrientation(side));
        if (turned) {
            world.playSoundEffect(x + 0.5D, y + 0.5D, z + 0.5D,
                    "random.click", 0.35F, 1.7F);
        }
        return turned;
    }
}
