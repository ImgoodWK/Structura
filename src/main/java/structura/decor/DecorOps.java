package structura.decor;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import structura.BlockB;
import structura.Structura;

/**
 * 把一份装饰数据落到世界里 —— 调色台的网络包和边缘光笔共用这一处，
 * 免得两条路径对"换实例改光照"的处理走样。
 */
public final class DecorOps {

    private DecorOps() {
    }

    /**
     * 服务端调用。写数据，必要时<b>换方块实例</b>来改变光照等级。
     *
     * <p>为什么换实例：1.7.10 的 {@code Block} 只有 {@code getLightValue()}（无参），
     * 带坐标的版本是 1.8 才加的。方块的光照值就是实例字段，拿不到坐标和 metadata，
     * 所以"这一格亮、那一格不亮"只能让它们是不同的 Block 实例。
     *
     * <p>换实例会连带<b>重建方块实体</b>（旧 TE 被移除、新的 data 为 0），
     * 所以换完必须把数据补回去 —— 这是最容易漏的一步，漏了就是"一开灯颜色就没了"。
     */
    public static boolean apply(World world, int x, int y, int z, int data) {
        return apply(world, x, y, z, data, 0, DecorFilm.STILL);
    }

    public static boolean apply(World world, int x, int y, int z, int data, int extra) {
        return apply(world, x, y, z, data, extra, DecorFilm.STILL);
    }

    public static boolean apply(World world, int x, int y, int z, int data, int extra, int film) {
        // 旧调用点（洪水刷、探针）只想改印记/颜色，不该把已有的线位置洗回外侧。
        // 所以先读当前宿主的值，再走带 pos 的完整入口。
        int pos = DecorPos.OUTER;
        if (world != null && !world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof IDecorHost) {
                pos = ((IDecorHost) te).posData();
            }
        }
        return apply(world, x, y, z, data, extra, film, pos);
    }

    public static boolean apply(World world, int x, int y, int z,
                                int data, int extra, int film, int pos) {
        if (world == null || world.isRemote) {
            return false;
        }
        Block block = world.getBlock(x, y, z);

        // 只有本 mod 的方块有"光照孪生体"这一说；建筑师工艺的构建不走这条，
        // 它没有孪生实例，直接写数据就行（"照亮"位对构建本来就不生效）。
        if (block instanceof BlockB) {
            BlockB bb = (BlockB) block;
            boolean wantLit = DecorData.lit(data);
            if (wantLit != bb.isLitTwin()) {
                BlockB other = bb.twin();
                if (other == null) {
                    // 这个材质本来就比 7 级亮，没有孪生体 —— 忽略照亮请求，别把图案也丢了
                    data = DecorData.withLit(data, bb.isLitTwin());
                } else {
                    int meta = world.getBlockMetadata(x, y, z);
                    // ---- 换实例前先把整份方块数据存下来 ----
                    // setBlock 会拆掉旧方块实体、建一个新的空实体。以前这里只补回装饰的 32 位，
                    // 框架块内嵌的材质（注册名 + meta）就是这么丢的 —— 一开灯框架就变空壳。
                    // 现在改成整份 NBT 搬运，以后方块实体再多字段也不会被这次交换洗掉。
                    NBTTagCompound saved = null;
                    TileEntity old = world.getTileEntity(x, y, z);
                    if (old != null) {
                        saved = new NBTTagCompound();
                        old.writeToNBT(saved);
                    }
                    world.setBlock(x, y, z, other, meta, 3);
                    world.updateLightByType(EnumSkyBlock.Block, x, y, z);
                    TileEntity fresh = world.getTileEntity(x, y, z);
                    if (fresh != null && saved != null) {
                        fresh.readFromNBT(saved);
                    }
                }
            }
        }

        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        IDecorHost host = (IDecorHost) te;
        host.setDecorData(data);
        host.setExtraData(extra);
        // 水膜形态（静态 / 动态）也要落下去：漏了这一行，调色台点"水渍（动态）"
        // 会变成"客户端在荡漾、服务端存档里是静态"，重进世界就打回原形。
        host.setFilmData(film);
        // 第五组：线画在哪一侧。调色台按了位置按钮就靠这里真正落盘；
        // 不带 pos 的旧入口已经先读回原值，所以洪水刷不会把位置冲掉。
        host.setPosData(DecorPos.of(pos));
        // 换实例之后区块要重画；没换实例时 setData 里的 markBlockForUpdate 已经够了，
        // 但这里补一次范围重绘，代价很小，能避免"图案变了但画面还是老的"。
        world.markBlockRangeForRenderUpdate(x, y, z, x, y, z);
        // 0.38.0：把结果也推给附近的玩家。原版描述包在 Angelica 接管区块后到不了客户端，
        // 所以"用笔铺一片印记""复制装饰"这类<b>只发生在服务端</b>的改动，
        // 客户端以前是看不到的（要等区块重建才偶然刷出来）。
        pushToNearby(world, te);
        return true;
    }

    private static void pushToNearby(World world, TileEntity te) {
        if (world.isRemote || !(te instanceof TileDecor)) {
            return;
        }
        PacketDecorSync pkt = null;
        for (Object o : world.playerEntities) {
            if (!(o instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP p = (EntityPlayerMP) o;
            if (p.getDistanceSq(te.xCoord + 0.5D, te.yCoord + 0.5D, te.zCoord + 0.5D) > 64.0D * 64.0D) {
                continue;
            }
            if (pkt == null) {
                pkt = new PacketDecorSync((TileDecor) te);
            }
            Structura.NET.sendTo(pkt, p);
        }
    }
}
