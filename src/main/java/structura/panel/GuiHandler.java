package structura.panel;

import java.lang.reflect.Constructor;

import cpw.mods.fml.common.network.IGuiHandler;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import structura.Structura;

/**
 * 三个新面板的 GUI 分发（0.76.0）。
 *
 * <h3>为什么客户端那半边用反射拿</h3>
 * 这个类是共享代码，专用服务端也会加载它；{@code GuiCustomPanel} 之类是纯客户端类，
 * 直接写 {@code new GuiCustomPanel(...)} 在服务端会多一条"能不能解析到类"的悬念。
 * 反射把这条悬念彻底去掉：客户端分支压根不会在服务端执行，构造器也只在执行时找。
 * （本 mod 其它面板是客户端直接 {@code displayGuiScreen}，不经过这里 —— 它们没有物品槽。）
 */
public class GuiHandler implements IGuiHandler {

    @Override
    public Object getServerGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == Structura.GUI_CUSTOM_PANEL) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileCustomPanel) {
                return new ContainerCustomPanel(player.inventory, (TileCustomPanel) te);
            }
            return null;
        }
        if (id == Structura.GUI_FABRICATOR) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof structura.auto.TilePanelFabricator) {
                return new structura.auto.ContainerPanelFabricator(player.inventory,
                        (structura.auto.TilePanelFabricator) te);
            }
            return null;
        }
        if (id == Structura.GUI_AE_PATTERNS) {
            // AE 那个方块只在装了 AE2 时才注册；这句也只在那种情况下才被走到
            return structura.compat.ae2.AePanels.server(player, world, x, y, z);
        }
        return null;
    }

    @Override
    public Object getClientGuiElement(int id, EntityPlayer player, World world, int x, int y, int z) {
        if (id == Structura.GUI_CUSTOM_PANEL) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileCustomPanel) {
                return construct("structura.panel.GuiCustomPanel",
                        new ContainerCustomPanel(player.inventory, (TileCustomPanel) te), x, y, z);
            }
            return null;
        }
        if (id == Structura.GUI_FABRICATOR) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof structura.auto.TilePanelFabricator) {
                return construct("structura.auto.GuiPanelFabricator",
                        new structura.auto.ContainerPanelFabricator(player.inventory,
                                (structura.auto.TilePanelFabricator) te));
            }
            return null;
        }
        if (id == Structura.GUI_AE_PATTERNS) {
            return structura.compat.ae2.AePanels.client(player, world, x, y, z);
        }
        return null;
    }

    /** 按参数类型找一个能用的构造器。找不到返回 null（GUI 开不出来，但不会崩）。 */
    static Object construct(String className, Object... args) {
        try {
            Class<?> c = Class.forName(className);
            for (Constructor<?> k : c.getConstructors()) {
                Class<?>[] pt = k.getParameterTypes();
                if (pt.length != args.length) {
                    continue;
                }
                boolean ok = true;
                for (int i = 0; i < pt.length; i++) {
                    if (args[i] != null && !pt[i].isInstance(args[i])) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    return k.newInstance(args);
                }
            }
        } catch (Throwable ignored) {
            // 客户端类不存在 / 构造失败：让上层当"没有 GUI"处理
        }
        return null;
    }
}
