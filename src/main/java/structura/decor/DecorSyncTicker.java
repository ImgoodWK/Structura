package structura.decor;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 客户端每 10 tick 重试一次"还没落地的装饰同步包"（0.38.0）。
 *
 * <p>包是服务端在玩家开始看区块时立刻推的，而客户端的方块实体要等区块填完才建。
 * 两者差几 tick 是常态，所以拿不到实体就先压着，等实体出现再写。
 * 换世界时清空 —— 两个世界的同坐标是两格不同的方块，串了就很难查。
 *
 * <p>0.41.0 起还多一件事：水膜改由 TESR 每帧画之后，把<b>已经烘进网格</b>的那层
 * 实心水清掉（见 {@link #remarkWater}）。
 */
public class DecorSyncTicker {

    /**
     * 还要连续标记多少 tick。
     *
     * <p>不能只标一次：区块网格是分批建的，标记那一刻还没建完的区块，
     * 建的时候照样会把水烘进去（那时 {@code filmByTesr} 已经是 true 了 —— 但如果
     * 它的构建在置位之前就开始，就没救了）。连着标 40 tick 覆盖这段窗口，
     * 代价是这 40 tick 里相关区块各重算一次网格，肉眼看不出来。
     */
    private int remark;

    private int ticks;
    private World lastWorld;

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            HandlerDecorSync.clear();
            remark = 0;
        }
        // 水膜改成 TESR 现画之后，已经加载的区块里那层**烘进网格的实心水**还在，
        // 不重建就是"网格一层实心 + TESR 一层半透明"叠着画：既丢掉了透明度，
        // 又因为两层同深度互相抢 z（用户看到的闪烁）。
        //
        // 这里**不用** renderGlobal.loadRenderers()：它会让所有区块一起重算，
        // 而且在 Angelica 接管之后能不能真的重建是另一回事。逐格 mark 是装饰
        // 数据变更一直在用的那条路，肯定生效。
        if (TileDecorRenderer.consumeReload()) {
            remark = 40;
            DecorDiag.log("CLT 水膜改由 TESR 绘制，开始重建含水区块");
        }
        if (remark > 0) {
            remark--;
            remarkWater(mc.theWorld);
        }
        if (++ticks % 10 != 0) {
            return;
        }
        int left = HandlerDecorSync.retry(mc.theWorld);
        if (left > 0 && ticks % 200 == 0) {
            DecorDiag.log("CLT pending sync " + left);
        }
    }

    /**
     * 标记"这一格 + 六个邻居"需要重建网格 —— <b>0.54.0 起装饰数据一变就必须这么做</b>。
     *
     * <h3>为什么不能只标自己</h3>
     * 印记的形状现在由<b>四邻掩码</b>决定（见 {@code WearCut}）：一格刷上水渍，
     * 它旁边那格的"这一侧有邻居"这一位就变了，那格的水<b>应该接着漫过来</b>。
     * 只标自己的话，旁边那格还留着旧网格 —— 表现为"新刷的这格边上多了一刀"，
     * 只有等你走远再回来（区块重算）才连上。这种"要逛一圈才对"的毛病在实机上
     * 极难定位，所以标记范围必须一次到位。
     *
     * <p>3×3×3 是六个邻居的最小包围盒，代价是每次改动多重建最多 26 格 ——
     * 刷子一次改一格，这点开销无所谓，而漏标是不可接受的。
     */
    public static void markAround(World world, int x, int y, int z) {
        if (world == null) {
            return;
        }
        world.markBlockRangeForRenderUpdate(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1);
    }

    /** 把所有"带水渍"的方块实体所在格标记为需要重绘。返回标记了多少格。 */
    private static int remarkWater(World world) {
        if (world == null || world.loadedTileEntityList == null) {
            return 0;
        }
        int n = 0;
        // 复制一份再遍历：markBlockRangeForRenderUpdate 只是置脏标记，正常不会改这个表，
        // 但这是渲染线程也会读的集合，别在别人的迭代里动手。
        Object[] all = world.loadedTileEntityList.toArray();
        for (Object o : all) {
            if (!(o instanceof TileDecor)) {
                continue;
            }
            TileDecor t = (TileDecor) o;
            if (t.isInvalid()) {
                continue;
            }
            int e = t.extra();
            // 有效类型（水渍在页 0，这里只是别让将来的改动把它读漏）
            if (DecorExtra.effTypeOf(e, t.film()) == DecorExtra.WEAR_WATER
                    && DecorExtra.wearStrength(e) > 0) {
                world.markBlockRangeForRenderUpdate(t.xCoord, t.yCoord, t.zCoord,
                        t.xCoord, t.yCoord, t.zCoord);
                n++;
            }
        }
        return n;
    }
}
