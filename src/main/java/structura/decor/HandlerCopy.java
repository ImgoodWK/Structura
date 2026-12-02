package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import structura.ctm.BorderIcons;
import structura.ctm.MarkIcons;

/**
 * 服务端收包：把一份装饰配置刷到一片范围上。
 *
 * <h3>体积上限为什么必须在服务端</h3>
 * 客户端那道提示只是"提前告诉你别这么干"，改客户端就能绕过；
 * 一个 128³ 的立方体是两百万次 {@code getTileEntity}，服务端会直接卡死。
 * 所以真正的闸门在这里，超限<b>一格都不刷</b>（不是刷一半），并回一句话。
 *
 * <h3>为什么整段只发一次重绘</h3>
 * 每格都 {@code markBlockForUpdate} 会让同一个 chunk 排上千次重建 ——
 * 一次范围重绘就够，标线的 CTM 轮廓本来也要靠"周边一起重算"。
 */
public class HandlerCopy implements IMessageHandler<PacketCopy, IMessage> {

    /** 一次最多刷多少格。16×16×16 正好 4096，够铺一面墙或一块地板。 */
    public static final int MAX_VOLUME = 8192;
    /** 与调色台同一档：10 格。批量粘贴正常就在眼前。 */
    public static final double MAX_DIST_SQ = 1600.0D;

    @Override
    public IMessage onMessage(PacketCopy msg, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player == null) {
            return null;
        }
        if (player.getDistanceSq(msg.x + 0.5D, msg.y + 0.5D, msg.z + 0.5D) > MAX_DIST_SQ) {
            return null;
        }
        World world = player.worldObj;

        int x1 = msg.x;
        int y1 = msg.y;
        int z1 = msg.z;
        int x2 = msg.x2;
        int y2 = msg.y2;
        int z2 = msg.z2;
        if (msg.op == PacketCopy.OP_SINGLE) {
            x2 = x1;
            y2 = y1;
            z2 = z1;
        } else if (msg.op == PacketCopy.OP_PLANE) {
            // 平面的"厚度"归零：把固定轴那一维拉平到第一个角上
            if (msg.axis == 0) {
                x2 = x1;
            } else if (msg.axis == 1) {
                y2 = y1;
            } else {
                z2 = z1;
            }
        }

        int minX = Math.min(x1, x2);
        int minY = Math.min(y1, y2);
        int minZ = Math.min(z1, z2);
        int maxX = Math.max(x1, x2);
        int maxY = Math.max(y1, y2);
        int maxZ = Math.max(z1, z2);

        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > MAX_VOLUME) {
            player.addChatMessage(new ChatComponentText(EnumChatFormatting.RED
                    + StatCollector.translateToLocalFormatted("structura.copy.toobig",
                    String.valueOf(volume), String.valueOf(MAX_VOLUME))));
            return null;
        }

        int applied = 0;
        int skipped = 0;
        for (int px = minX; px <= maxX; px++) {
            for (int py = minY; py <= maxY; py++) {
                for (int pz = minZ; pz <= maxZ; pz++) {
                    if (!world.blockExists(px, py, pz)) {
                        skipped++;
                        continue;
                    }
                    TileEntity te = world.getTileEntity(px, py, pz);
                    if (!(te instanceof IDecorHost)) {
                        // 没有宿主（原版方块 / 没装 AC 的形状）就跳过，不硬造方块实体：
                        // 造出来的实体在区块重载时会被原版按 hasTileEntity 清掉，
                        // 玩家会看到"粘贴好了，退出再进就没了"。
                        skipped++;
                        continue;
                    }
                    IDecorHost host = (IDecorHost) te;
                    host.setDecorData(msg.d);
                    host.setExtraData(msg.e);
                    host.setMarkData(msg.m);
                    host.setFilmData(msg.f);
                    host.setPosData(msg.p);
                    applied++;
                }
            }
        }

        if (applied > 0) {
            world.markBlockRangeForRenderUpdate(minX - 1, minY - 1, minZ - 1,
                    maxX + 1, maxY + 1, maxZ + 1);
            // 两个缓存都是"按坐标存一格"，整片换过数据必须整体失效
            MarkIcons.invalidate();
            BorderIcons.invalidate();
        }
        player.addChatMessage(new ChatComponentText(EnumChatFormatting.GREEN
                + StatCollector.translateToLocalFormatted("structura.copy.applied",
                String.valueOf(applied), String.valueOf(skipped))));
        return null;
    }
}
