package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import structura.ctm.MarkIcons;

/**
 * 服务端收包：把标线笔的操作落到方块实体上。
 *
 * <p>校验与 {@link HandlerDecor} 同一套（距离 / 方块存在 / 宿主接口），
 * 区别只有两处：
 *
 * <ol>
 *   <li><b>带的是操作，不是结果值</b>。手动模式的"翻转这条边"必须在服务端算，
 *       否则两个人同时点会丢一次（各自算的基准都是旧值）。</li>
 *   <li><b>改完要重绘 3×3×3</b>。CTM 模式的轮廓是<b>邻居参与</b>出来的：
 *       给一格加上标线，它四个邻居的那条边就从"画"变成"接续"，
 *       只重绘自己会留下一圈对不上的旧线。红石灯条也有类似问题，但那是
 *       邻居更新（{@code onNeighborBlockChange}）自己触发的；标线不改方块本身，
 *       没有邻居更新，必须手动圈范围。</li>
 * </ol>
 */
public class HandlerMark implements IMessageHandler<PacketMark, IMessage> {

    /** 与调色台同一档：10 格。笔是点着方块用的，正常不超过 3 格。 */
    public static final double MAX_DIST_SQ = 100.0D;

    @Override
    public IMessage onMessage(PacketMark msg, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player == null) {
            return null;
        }
        if (player.getDistanceSq(msg.x + 0.5D, msg.y + 0.5D, msg.z + 0.5D) > MAX_DIST_SQ) {
            return null;
        }
        World world = player.worldObj;
        if (!world.blockExists(msg.x, msg.y, msg.z)) {
            return null;
        }
        TileEntity te = world.getTileEntity(msg.x, msg.y, msg.z);
        if (!(te instanceof IDecorHost)) {
            return null;
        }
        IDecorHost host = (IDecorHost) te;

        int cur = host.markData();
        int next;
        switch (msg.op) {
            case PacketMark.OP_APPLY: {
                int mode = msg.arg & 0x3;
                next = DecorMark.withMode(cur, mode);
                if (mode != DecorMark.MODE_OFF) {
                    // 预设的颜色/线宽一起落，避免"设了模式但线是黑的"这种半截状态
                    if (msg.rgb >= 0) {
                        next = DecorMark.withRgb(next, msg.rgb & 0xFFFFFF);
                    } else if (DecorMark.rgb(next) == 0) {
                        next = DecorMark.withRgb(next, DEFAULT_RGB);
                    }
                    if (msg.width >= 0) {
                        next = DecorMark.withWidth(next, msg.width % DecorMark.WIDTH_COUNT);
                    }
                }
                // 进手动模式时给一圈满框作起点：空着手点单条边，玩家会看不出
                // "这格已经有标线了"，而且从零开始点四条太慢
                if (mode == DecorMark.MODE_MANUAL && DecorMark.edges(next) == 0) {
                    next = DecorMark.withEdges(next, DecorMark.EDGES_ALL);
                }
                break;
            }
            case PacketMark.OP_SET_MODE: {
                int mode = msg.arg & 0x3;
                next = DecorMark.withMode(cur, mode);
                // 从"关"切到某个模式时，如果颜色还是 0（纯黑，等于看不见），
                // 补成默认白 —— 不然玩家点一下右键什么都没发生，会以为坏了
                if (mode != DecorMark.MODE_OFF && DecorMark.rgb(next) == 0) {
                    next = DecorMark.withRgb(next, DEFAULT_RGB);
                }
                // 进手动模式时给一圈满框作起点：空着手点单条边，玩家会看不出
                // "这格已经有标线了"，而且从零开始点四条太慢
                if (mode == DecorMark.MODE_MANUAL && DecorMark.edges(next) == 0) {
                    next = DecorMark.withEdges(next, DecorMark.EDGES_ALL);
                }
                break;
            }
            case PacketMark.OP_TOGGLE_EDGE:
                next = DecorMark.toggleEdge(cur, msg.arg);
                break;
            case PacketMark.OP_ALL_EDGES:
                next = DecorMark.withEdges(cur, (msg.arg != 0) ? DecorMark.EDGES_ALL : 0);
                break;
            case PacketMark.OP_CYCLE_WIDTH:
                next = DecorMark.withWidth(cur, (DecorMark.width(cur) + 1) % DecorMark.WIDTH_COUNT);
                break;
            case PacketMark.OP_SET_RGB:
                next = DecorMark.withRgb(cur, msg.arg & 0xFFFFFF);
                break;
            case PacketMark.OP_CLEAR:
            default:
                next = 0;
                break;
        }

        host.setMarkData(next);

        // 邻居也要重画：CTM 轮廓是跨格算出来的（见类注释第 2 条）。
        // 范围比 1 格大一圈就够 —— 掩码只看直接相邻的六个方向。
        world.markBlockRangeForRenderUpdate(msg.x - 1, msg.y - 1, msg.z - 1,
                msg.x + 1, msg.y + 1, msg.z + 1);
        // 缓存是按坐标存的，这一格的数据换了但坐标没换 —— 不失效就会拿旧掩码画
        MarkIcons.invalidate();
        return null;
    }

    /** 默认标线颜色：纯白。参考图里就是白色涂装，贴在任何材质上都清楚。 */
    public static final int DEFAULT_RGB = 0xFFFFFF;
}
