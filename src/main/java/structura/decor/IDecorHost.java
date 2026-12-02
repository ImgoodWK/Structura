package structura.decor;

/**
 * "这一格能背一份装饰数据"的统一说法。
 * <p>
 * 目前有两个宿主：
 * <ul>
 *   <li>{@link TileDecor} —— 本 mod 自己的建材方块；</li>
 *   <li>建筑师工艺的 {@code TileShape} —— 由 {@code structura.mixin.TileShapeMixin}
 *       注入一个私有字段来实现，<b>AC 的 jar 一行没动</b>。</li>
 * </ul>
 * 工具、网络包、调色台都只认这个接口，不再判断具体类 —— 否则每加一种宿主
 * 就要在四五个地方各补一个 {@code instanceof}，漏一处就是"某个形状能调色、某个不能"。
 */
public interface IDecorHost {

    /** 当前装饰数据；0 表示没有任何装饰。 */
    int decorData();

    /** 写入装饰数据。宿主自己负责标脏、通知客户端重画。 */
    void setDecorData(int data);

    /**
     * 第二组状态（流动 / 红石 / 印记），见 {@link DecorExtra}。
     * <p>单独一条而不是塞进 {@link #decorData()}：那边 32 位已经用满，
     * 而旧存档读不到这个键时正好是 0 —— 含义就是"什么都不加"，向后兼容。
     */
    int extraData();

    void setExtraData(int extra);

    /**
     * 第三组状态：标线（线框），见 {@link DecorMark}。
     * <p>又是一个独立的 int，理由和前两组一样 —— 前两个都已经 32 位排满了。
     * 旧存档读不到这个键时是 0，含义是"没有标线"。
     */
    int markData();

    void setMarkData(int mark);

    /**
     * 第四组状态：水膜的表现形式，见 {@link DecorFilm}。
     * <p>前三个 int 加起来已经 96 位、每一段都排满（印记类型只有 3 位，0..7 全占），
     * 而"水渍（动态）"要的只是<b>一位</b> —— 与其去别的字段里借一个空值
     * （那些字段每次 {@code withXxx} 都整组重打包，会把这借来的一位静默抹掉），
     * 不如按同一套规矩再开一个 int。旧存档读不到这个键时是 0 = 静态水渍，
     * 与 0.43.0 的画法逐像素一致。
     */
    int filmData();

    void setFilmData(int film);

    /**
     * 第五组状态：线画在哪一侧（外侧 / 居中 / 内侧），见 {@link DecorPos}。
     * <p>和前四组一样另开一个 int：前四组 32 位全满，且旧存档读不到这个键时是 0，
     * 含义正好是"外侧"——与 0.63 的画法逐像素一致。
     */
    int posData();

    void setPosData(int pos);
}
