package structura.carve;

/**
 * "这一格能背一份雕刻数据"的统一说法（0.79.0）。
 *
 * <h3>为什么不并进 {@link structura.decor.IDecorHost}</h3>
 * {@code IDecorHost} 的实现者有两个：本模组的 {@code TileDecor}，和
 * 建筑师工艺的 {@code TileShape}（靠 mixin 注入字段）。往里加方法就意味着
 * <b>必须同时改那个 mixin</b>，而 AC 那半边第一轮不参与雕刻 ——
 * 为一个用不上的能力去动一条已经跑通的注入，风险和收益完全不成比例。
 *
 * <p>所以单开一个接口，只让 {@code TileDecor} 实现。渲染器、工具、网络包
 * 一律 {@code instanceof ICarveHost}，以后要让 AC 形状块也支持雕刻，实现这个接口即可。
 */
public interface ICarveHost {

    /** 当前雕刻数据。永远非 null（没雕过的方块也给一份空的，省得每处判空）。 */
    CarveData carveData();

    /** 写入雕刻数据。宿主自己负责标脏、发同步包、通知客户端重画。 */
    void setCarveData(CarveData d);
}
