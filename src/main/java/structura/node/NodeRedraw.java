package structura.node;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.world.World;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import net.minecraftforge.client.event.RenderWorldLastEvent;

/**
 * 把「被引擎剔掉的节点」按<b>距离</b>补回来，而不是按<b>屏幕</b>剔。
 *
 * <h3>问题</h3>
 * 方块实体在 1.7.10 里是逐格交给 TESR 的，而渲染之前有一层视锥剔除
 * （原版的 {@code Frustum}、Angelica 的区块可见性、以及各种优化 mod 的
 * "方块实体剔除"）。它的判据是"这一格在不在屏幕里"，于是：节点本身刚滑出屏幕、
 * 连线还有一大截横在画面中间 —— 整条线跟着那个被剔掉的方块实体一起消失。
 * 玩家看到的就是"视角一转，图案少一块"，而且它跟距离完全无关，很反直觉。
 *
 * <h3>做法</h3>
 * {@link NodeTesr#render} 每画一个节点就把 {@code node.seenFrame} 写成
 * {@link NodeTesr#frame}。这一帧的 {@code RenderWorldLast}（一定在 TESR 之后）
 * 把 {@code seenFrame} 还停在上一帧、又在 {@link NodeTesr#RENDER} 格以内的节点
 * 用同一套几何补画一遍 —— 因为走的是同一个入口，补出来的和正常画的一模一样，
 * 不会出现"补画的那份颜色不对"这种割裂。
 *
 * <p>剔除规则因此就只剩一条：<b>超过 128 格不画</b>。<b>绝不重复绘制</b>：
 * 引擎画过的节点 {@code seenFrame} 已经等于当前帧号，这里一个顶点都不会发。
 *
 * <h3>为什么遍历整个方块实体表</h3>
 * 节点桩是玩家自己摆的，数量有上限；而 {@code loadedTileEntityList} 只有加载中的
 * 区块里那一些。每帧几千次 {@code instanceof} 在这个量级上比维护一套
 * "节点坐标缓存 + 区块监听"便宜得多，也不会出现缓存和世界不同步的隐蔽 bug。
 */
@SideOnly(Side.CLIENT)
public final class NodeRedraw {

    private static boolean said;

    /** 关掉补画的开关：{@code -Dstructura.node.redraw=false}。 */
    private static boolean enabled() {
        return !"false".equalsIgnoreCase(System.getProperty("structura.node.redraw", "true"));
    }

    @SubscribeEvent
    public void onWorldLast(RenderWorldLastEvent e) {
        if (!enabled()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.theWorld;
        if (world == null || mc.renderViewEntity == null) {
            return;
        }
        int f = NodeTesr.frame;
        int missed = 0;
        try {
            RenderManager rm = RenderManager.instance;
            double px = rm.renderPosX;
            double py = rm.renderPosY;
            double pz = rm.renderPosZ;
            double reach = NodeTesr.RENDER * NodeTesr.RENDER;
            List list = world.loadedTileEntityList;
            for (int i = 0, n = list.size(); i < n; i++) {
                Object o = list.get(i);
                if (!(o instanceof TileNode)) {
                    continue;
                }
                TileNode node = (TileNode) o;
                if (node.seenFrame == f) {
                    continue;   // 这一帧引擎画过了，绝不重复
                }
                double dx = node.xCoord - px;
                double dy = node.yCoord - py;
                double dz = node.zCoord - pz;
                if (!(dx * dx + dy * dy + dz * dz <= reach)) {
                    continue;   // 超出 128 格：按距离消失，这才是我们想要的规则
                }
                missed++;
                try {
                    NodeTesr.render(node, dx, dy, dz, e.partialTicks);
                } catch (Throwable ignored) {
                    // 单个节点画失败不能带走整帧（NodeTesr 自己也会兜一层）
                }
            }
        } catch (Throwable t) {
            if (!said) {
                said = true;
                note("节点补画遍历抛异常：" + t);
            }
        } finally {
            // 必须在补画之后自增：TESR 与本方法必须用同一个帧号比对
            NodeTesr.frame = f + 1;
        }
        if (missed > 0 && !said) {
            said = true;
            note("补画已生效：本帧有 " + missed + " 个节点被引擎剔除，已按距离补回");
        }
    }

    private static void note(String msg) {
        cpw.mods.fml.common.FMLLog.info("[Structura] " + msg);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_node.log", true);
            w.write(msg + "\n");
            w.close();
        } catch (Throwable ignored) {
            // 写不了就算了
        }
    }
}
