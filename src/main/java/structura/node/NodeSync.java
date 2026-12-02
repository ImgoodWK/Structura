package structura.node;

import cpw.mods.fml.common.network.NetworkRegistry;
import structura.Structura;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 把组记录刷回方块实体并发给附近玩家。
 *
 * <p>只在"放置 / 拆除 / 改属性 / 区块开始被观察"四个时机调用，不做每 tick 同步。
 */
public final class NodeSync {

    private NodeSync() {
    }

    public static void pushGroup(World world, NodeStore.Rec rec) {
        if (world == null || world.isRemote || rec == null) {
            return;
        }
        for (int i = 0; i < rec.n; i++) {
            int x = rec.px[i];
            int y = rec.py[i];
            int z = rec.pz[i];
            if (!world.blockExists(x, y, z)) {
                continue;
            }
            TileEntity te = world.getTileEntity(x, y, z);
            if (!(te instanceof TileNode)) {
                continue;
            }
            TileNode node = (TileNode) te;
            apply(rec, i, node);
            node.markDirty();
            broadcast(world, node);
        }
    }

    /** 区块开始被观察时用：先从组记录把这一格的序号/属性校正回来，再补发。 */
    public static void rebind(World world, TileNode node) {
        if (world == null || world.isRemote || node == null || node.gid == 0) {
            return;
        }
        NodeStore store = NodeStore.get(world);
        NodeStore.Rec rec = store.get(node.gid);
        if (rec == null) {
            return;
        }
        int idx = store.indexOf(rec, node.xCoord, node.yCoord, node.zCoord);
        if (idx < 0) {
            return;
        }
        apply(rec, idx, node);
        node.markDirty();
    }

    private static void apply(NodeStore.Rec rec, int i, TileNode node) {
        int n = rec.next[i];
        node.gid = rec.gid;
        node.seq = i + 1;
        node.cfg = rec.cfg;
        node.colA = rec.colA;
        node.colB = rec.colB;
        node.alphaA = rec.alphaA;
        node.alphaB = rec.alphaB;
        node.cfg2 = rec.cfg2;
        node.colNode = rec.colNode;
        node.colGlow = rec.colGlow;
        node.colText = rec.colText;
        node.text = rec.text == null ? "" : rec.text;
        node.err = rec.err[i];
        node.nextX = n >= 0 ? rec.px[n] : -1;
        node.nextY = n >= 0 ? rec.py[n] : -1;
        node.nextZ = n >= 0 ? rec.pz[n] : -1;
        // 下标 n 才是权威判据；坐标可以是负数，不能拿坐标当"有没有下一个"
        node.hasNext = n >= 0;
        node.synced = true;
    }

    public static void broadcast(World world, TileNode node) {
        if (world == null || world.isRemote || node == null) {
            return;
        }
        IMessage p = new PacketNodeSync(node.xCoord, node.yCoord, node.zCoord,
                node.gid, node.seq, node.cfg, node.colA, node.colB,
                node.alphaA, node.alphaB, node.cfg2,
                node.colNode, node.colGlow, node.colText, node.text,
                node.nextX, node.nextY, node.nextZ, node.err);
        Structura.NET.sendToAllAround(p, new NetworkRegistry.TargetPoint(
                world.provider.dimensionId,
                node.xCoord + 0.5D, node.yCoord + 0.5D, node.zCoord + 0.5D, 96.0D));
    }

    /** 单个玩家补发（区块开始被观察时用）。 */
    public static void sendTo(World world, TileNode node, EntityPlayerMP player) {
        if (world == null || node == null || player == null) {
            return;
        }
        IMessage p = new PacketNodeSync(node.xCoord, node.yCoord, node.zCoord,
                node.gid, node.seq, node.cfg, node.colA, node.colB,
                node.alphaA, node.alphaB, node.cfg2,
                node.colNode, node.colGlow, node.colText, node.text,
                node.nextX, node.nextY, node.nextZ, node.err);
        Structura.NET.sendTo(p, player);
    }
}
