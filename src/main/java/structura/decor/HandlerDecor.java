package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 服务端收包：校验之后把新状态写进方块实体。
 * <p>
 * <b>必须校验</b>：客户端发来的坐标是客户端自己填的，不校验等于给了任何人一个
 * "在任意坐标写任意数据" 的接口。这里只查三件事，够了：
 * 距离、方块存在、方块实体实现了 {@link IDecorHost}。不查权限是因为装饰本来就允许任何人改。
 * <p>
 * 认接口而不是认类：本 mod 的建材方块挂 {@link TileDecor}，建筑师工艺的构建挂
 * {@code TileShape}（由 mixin 注入实现）。只判具体类的话，构建那半边会静默丢包。
 */
public class HandlerDecor implements IMessageHandler<PacketDecor, IMessage> {

    /** 10 格。调色台是贴着方块打开的，正常就在 3 格内；再远基本就是伪造包。 */
    public static final double MAX_DIST_SQ = 100.0D;

    @Override
    public IMessage onMessage(PacketDecor msg, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player == null) {
            return null;
        }
        // 3 格内：调色台是贴着方块打开的，正常不会超过这个距离；
        // 给 10 格已经很宽松，再远基本就是伪造包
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
        DecorOps.apply(world, msg.x, msg.y, msg.z, msg.data, msg.extra, msg.film, msg.pos);
        return null;
    }
}
