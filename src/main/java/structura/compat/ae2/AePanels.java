package structura.compat.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 给共享的 {@code GuiHandler} 用的两个静态口子（0.76.0）。
 *
 * <p>它自己就在 {@code compat.ae2} 包里，所以可以直接 {@code new} 那两个客户端类 ——
 * 反正这个类只在装了 AE2 的时候才会被加载到。共享的 {@code GuiHandler} 只写一句
 * {@code AePanels.server(...)}，没有 AE 时那句永远不会执行，类也不会被解析。
 */
public final class AePanels {

    private AePanels() {
    }

    public static Object server(EntityPlayer player, World world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        return te instanceof TilePanelPatterns
                ? new ContainerPanelPatterns(player.inventory, (TilePanelPatterns) te) : null;
    }

    public static Object client(EntityPlayer player, World world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        return te instanceof TilePanelPatterns
                ? new GuiPanelPatterns(new ContainerPanelPatterns(player.inventory,
                        (TilePanelPatterns) te)) : null;
    }
}
