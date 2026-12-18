package structura.carve;

/**
 * 雕刻图案的几何与明暗定义 —— <b>整个雕刻区只有一张贴图，纵深全靠一层"变深色遮罩"</b>，方块本体不动。
 *
 * <h3>0.88.0：这里算的公式<b>运行时不再执行</b></h3>
 * 0.86~0.87 是"把面切成 200 多个小方片、每片一个亮度"来逼近渐变
 * （{@link #ROWS} 格栅格 + {@link #quant} 量化 + 行间合并，4px 遮罩一面 221 块）。
 * 整墙 9 格 1989 块，掉帧就是从这里来的。
 *
 * <p>现在渐变交给<b>一张 32×32 的 alpha 贴图</b>：一面只有两个四边形（材质 + 阴影），
 * 见 {@link CarveMesh} 与 {@link CarveShade}。所以本类里的
 * {@link #sdf} / {@link #dirAt} / {@link #maskShade} / {@link #floorLum} / {@link #quant}
 * 已经<b>没有任何调用方</b> —— 它们现在是<b>贴图生成公式的对照物</b>：
 * {@code gen_carve_shade.py} 逐条照抄这里的常数和曲线。
 *
 * <p><b>改这里的参数不会改变实机表现</b>，必须同步改脚本并重跑（生成 128 张 PNG），
 * 再重新打包。这就是为什么它们保留着而不是删掉：它们是唯一一份"参数 + 公式"的
 * 人读版本，脚本是它的可执行副本。
 *
 * <h3>三层</h3>
 * <ol>
 *   <li><b>原表面</b>：最外一圈 {@link #OUT_INSET}（1px），还是方块自己的面，一个像素都不改；</li>
 *   <li><b>遮罩带</b>：宽 {@link #maskWidth}，贴着洞口那一圈 —— <b>不换贴图</b>，只把颜色压深；</li>
 *   <li><b>内部区</b>：图案中央，铺玩家选的"内部材质"。</li>
 * </ol>
 *
 * <h3>为什么过渡是一层"变深色遮罩"，不是一段别的纹理（0.85.0）</h3>
 * 0.79~0.84 那条环带是<b>另一段几何</b>：拿"表面材质"或"内部材质"去填那 2~3px。
 * 两条路都被玩家否掉了，原因同一个 —— <b>那一段的图案一定是断的</b>：
 * <ul>
 *   <li>取表面材质 → 环带上是外圈那套图案，到内沿一刀切成内部材质，看着像"拼了两块料"；</li>
 *   <li>取内部材质 → 外圈的图案在离边 1px 处被切掉，看着像"纹理被人挖走了一圈"。</li>
 * </ul>
 * 玩家的定论是：<b>过渡应该是通用的、把颜色变深一点的一层遮罩</b>。所以现在这一段
 * <b>和内部区用同一张图、同一套连续 UV</b>，唯一的差别是顶点亮度 —— 图案在整片雕刻区里
 * 从头连到尾，只有明暗在变。这也是真实凹陷的样子：材质没变，变的是受光。
 *
 * <p>遮罩<b>宽度</b>做成了工具参数（1~4px，见 {@link #maskWidth}），不再由"过渡"档位决定 ——
 * 玩家要的是"宽窄可调"，而宽窄和"硬边/软边"本来就是两件事。
 *
 * <h3>0.86.0：为什么 0.85.0 "看不出来凹"</h3>
 * 0.85.0 只看"图案别被切分"，把三条深度线索一起削平了：
 * <ol>
 *   <li>遮罩深度只剩 0.20，四壁方向差 0.88~1.00 乘上去实际亮度差 0.024 —— 肉眼看不出；</li>
 *   <li>内沿升到 1.0、和洞底齐平 —— 折线消失，洞底读成"平贴的纸"；</li>
 *   <li><b>最要命的一条</b>：四壁方向系数写反了。"最暗"给了 {@code b} 小的那条壁，
 *       而 {@code b} 小是世界<b>下方</b>（{@link CarveMesh#setBounds} 里 {@code b0→yMin}，
 *       {@code renderFaceZNeg} 的顶点 y 直接取 {@code renderMinY/MaxY}）。
 *       上亮下暗 = 凸台。前三版一直在一个反了的模型上调参数。</li>
 * </ol>
 * 修法不是"调深"（那会回到 0.83 的"纹理被挖走一圈"），而是<b>分尺度</b>：
 * 深反差集中在洞口 {@link #CONTACT_DARK 1px 接触影}，内部区靠
 * {@link #FLOOR_BANDS 洞底三档}（上暗下亮）表达"坑底被自己挡住光"。
 * 一个 1px 的暗线不会读成"换了块料"，但一整条宽暗带会。
 *
 * <h3>为什么不做"真的挖进去"</h3>
 * 玩家定的是"贴一层带法线的图案盖在方块上"，不是几何凹陷。这件事必须走这条路：
 * 原版/标准渲染器已经把那个面画在 z=1，任何画在后面的槽底都会被它挡住 ——
 * 不是渲染顺序能解决的问题。而"盖在上面"这一层不受满格不透明方块的 0.012 台阶上限约束
 * （那个上限只针对"向外凸出碰邻居"），代价是纵深必须靠明暗表达。
 * <p><b>注意：这条路径上没有法线贴图。</b>{@code renderFaceXxx} 只采底图（{@code getIcon}），
 * 独立 {@code _n} 根本读不到；而且 Complementary 在默认档 {@code RP_SUPPORT==1} 里
 * {@code #undef NORMAL_MAPPING}。所以"凹"只能靠顶点亮度做，别指望开光影就有法线。
 *
 * <h3>0.82.0 换掉的算法（旧版"太粗糙"的根因）</h3>
 * 旧版用 {@code left(b, inset, r)} 按行算左右端：<b>16 行 = 每行 1px</b>，
 * 半径 3px 只跨 3 行，角上就是三级台阶。更要命的是环带为了"向外偏移"把外轮廓半径写成
 * {@code r + 偏移量}（3 → 5 / 6px），于是 14px 的方框配 6px 圆角，看起来是圆甚至椭圆。
 *
 * <p>现在改成<b>圆角矩形有符号距离场</b>（{@link #sdf}）+ {@link #ROWS}=48 格栅格：
 * 轮廓由 sdf=0 的等值线决定，半径是<b>唯一</b>的形状参数、不再随偏移膨胀，
 * 角上的台阶数从 3 级变成 9 级。这是"换实现"，不是调参数。
 *
 * <h3>轮廓怎么算</h3>
 * 面内坐标 {@code (a,b)} 都是 0..1。{@link #sdf} 返回"到轮廓的有符号距离"，
 * <b>内部为负</b>（标准 SDF 约定），所以"离轮廓多远"要取反。
 * 轮廓是内缩 {@code inset}、半径 {@code r} 的圆角矩形；{@code r = 0} 时退化成方框。
 */
public final class CarveShape {

    /** 这一面没雕。 */
    public static final int NONE = 0;
    /** 正方形（直角）。 */
    public static final int RECT = 1;
    /** 圆角正方形。 */
    public static final int ROUND = 2;

    // ------------------------------------------------------------ 形体（0.89.0）

    /**
     * <b>凹</b>：内嵌的槽 —— 洞口一圈接触影 + 坑底上暗下亮。0.86~0.88 做的就是它。
     */
    public static final int RELIEF_RECESS = 0;

    /**
     * <b>凸</b>：凸出来的垫子（0.89.0）。
     *
     * <p>做法和凹共用同一套几何，差别只有两处：
     * <ol>
     *   <li><b>材质层只铺垫子</b> —— 内缩从 1px 变成 {@code 1px + 遮罩宽度}，
     *       垫子外面那一圈还是方块自己的面；</li>
     *   <li><b>阴影画在垫子外面</b>，而且<b>只压在下方那侧</b>。</li>
     * </ol>
     *
     * <h3>为什么"只压下方"是凹和凸的唯一区分手段</h3>
     * 两者的外形都是"一圈暗边围着一块亮面"，光看形状分不出来。真正分得开的是
     * <b>暗边落在哪一侧</b>：光从上方来 ——
     * 洞口的上内壁被自己挡住（凹最暗在<b>上</b>），而凸起的垫子把影子投在<b>下</b>。
     * 所以 {@link #WALL_UP} 和 {@link #RISE_DIR_DOWN} 是这套观感里最要紧的两个数，
     * 互为镜像，<b>不能做成四边一样重</b>（那样两者就只剩"垫子大小"的区别）。
     *
     * <h3>凸为什么不能有圆角</h3>
     * 材质层是一个矩形四边形，圆角意味着"把角上那块材质挖掉"，而材质是
     * <b>任意方块的图标</b>，没法按 alpha 抠形状。所以凸恒定直角，
     * 面板上的弧度按钮对凸置灰（和直角形状同一个处理）。
     */
    public static final int RELIEF_RISE = 1;

    /**
     * 法线凹（0.92）。几何贴在表面上，凹凸写在配套 {@code _n} 里。
     * 光影按反照图的名字去找 {@code _n}，所以这一层必须用自己的图，
     * 不能借用耗材的图标。
     */
    public static final int RELIEF_NORM_RECESS = 2;

    /** 法线凸。和 {@link #RELIEF_NORM_RECESS} 共用一张反照图，法线方向相反。 */
    public static final int RELIEF_NORM_RISE = 3;

    /**
     * 凸：垫子根部（正下方那一侧）的亮度。
     * <p>垫子把影子投在自己脚下，所以根部最暗，向外升到 1.0。
     */
    public static final float RISE_DARK = 0.65F;

    /**
     * 凸：圈上四个方向的阴影强度 —— <b>b 负侧（世界下方）最重</b>。
     * <p>这三个数配 {@link #RISE_DARK} 一起用，公式见 {@code gen_carve_link.py}
     * 的 {@code rise_lum}：{@code lum = 1 - (1-RISE_DARK) * (1-t) * dirw}。
     */
    public static final float RISE_DIR_DOWN = 1.00F;
    public static final float RISE_DIR_UP = 0.25F;
    public static final float RISE_DIR_LEFT = 0.60F;
    public static final float RISE_DIR_RIGHT = 0.50F;

    /**
     * 凸：材质层比周围亮多少。
     *
     * <p>凸起的顶面比同一面墙更"朝外"，接到的天光更多 —— 而且这是
     * <b>唯一能让垫子真的更亮</b>的手段（合成只能用乘法压暗，加法混合在本包无效）。
     * 所以材质层的顶点色不取 {@code SHADE[side]}，而是 {@code min(1, SHADE*1.25)}：
     * 竖直面 +25%，东/西面从 0.6 提到 0.75，顶面本来就是 1.0 不变。
     */
    public static final float RISE_LIFT = 1.25F;

    /** 垂直凿开：遮罩沿宽度<b>线性</b>变深，洞口那条边有明确的折线。 */
    public static final int TRANS_VERT = 0;
    /** 圆角过渡：遮罩走 S 曲线，两端斜率都是 0，看不出起点和终点。 */
    public static final int TRANS_BEVEL = 1;

    /**
     * 图案外沿离方块边的距离，1px。
     * <p>必须留这一圈：图案直接顶到格线上时，相邻两格的雕刻会连成一片，
     * 而这一圈正是"每块各自一个图案"的唯一视觉依据。
     */
    public static final float OUT_INSET = 1.0F / 16.0F;

    /** 一个像素在面坐标里的长度。 */
    public static final float PX = 1.0F / 16.0F;

    // ------------------------------------------------------------ 遮罩宽度（0.85.0）

    /**
     * 遮罩带的宽度档数（0.92.0 起 8 档）。
     *
     * <p>档位是 {@code 1 / 2 / 3 / 4 / 6 / 8 / 10 / 12 px}。前四档和 0.85~0.91 的
     * 1~4px 一一对应，老存档不用重雕。后四档才看得出"一整圈坡"，而不是贴边一条线。
     *
     * <p>12px 是上限：再宽，洞底就只剩中间一小块，遮罩不再是边。
     */
    public static final int MASK_COUNT = 8;

    /** 最窄的遮罩，像素。 */
    public static final int MASK_MIN_PX = 1;

    /** 默认档：2px（下标 1）。新笔、以及拿到没有 {@code cfg2} / {@code cw} 键的老存档都用这一档。 */
    public static final int DEF_MASK = 1;

    /** 半径档数（0.92.0 起 8 档）。 */
    public static final int RADIUS_COUNT = 8;

    /** 最小半径，像素。 */
    public static final int RADIUS_MIN_PX = 1;

    /** 默认档：2px（下标 1）。新笔、以及拿到没有 {@code cfg} 键的老笔都用这一档。 */
    public static final int DEF_RADIUS = 1;

    /**
     * 半径 / 遮罩的像素表。下标 0..3 保持旧的 1/2/3/4px，
     * 4..7 是 0.92.0 加上的大档，专门让圆弧和坡面在实机里能看出来。
     */
    private static final int[] RADIUS_PX = {1, 2, 3, 4, 6, 8, 10, 12};
    private static final int[] MASK_PX = {1, 2, 3, 4, 6, 8, 10, 12};

    /**
     * 行 / 列格数 —— <b>48 格 = 每格 1/3 px</b>。
     *
     * <p>旧版是 16（= 1px），半径 3px 只跨 3 格，角上是三级台阶，实机看着像积木。
     * 48 格让 3px 半径跨 9 格，角部能拼出真正的圆弧。
     *
     * <p>为什么不更大：64 格（1/4 px）的角部改善已经看不出来，块数却再涨 60%；
     * 而这层几何是<b>每面</b>的，一面 100 块的墙就是 100 倍。
     */
    public static final int ROWS = 48;

    /**
     * 亮度量化档数。
     * <p>量化是<b>必须</b>的，不是省事：切块合并的判据要"完全相等"，
     * 浮点亮度会被 1ulp 的差异打败，相邻行永远合并不了、块数翻三倍。
     *
     * <p>0.85.0 从 12 提到 16。0.86.0 保持 16：真正的分辨率上限<b>不是</b>档数，
     * 而是"遮罩只有 {@code wPx × 3} 格"（{@link #ROWS}=48 = 每 px 3 格）——
     * 1px 遮罩只有 3 个采样格，16 档绰绰有余，再提档数只是让合并判据更挑剔。
     * 需要更细的渐变时该加的是遮罩宽度，不是 {@code QUANT}。
     */
    public static final int QUANT = 16;

    // ------------------------------------------------------------ 洞壁方向系数

    /**
     * 四面遮罩的深浅系数 —— <b>凹不凹得出来，全靠这一组</b>。
     *
     * <p>真实世界里洞口竖壁接不到垂直光：一侧背光更暗、另一侧迎光更亮。
     * 只按"离内沿多深"给同一个亮度，四条边就是一圈均匀的灰带 —— 看起来像贴了个框，
     * 不像挖了个洞。
     *
     * <p><b>0.86.0 修的是这里的"上"到底是哪一边。</b>0.83~0.85 把最暗的系数给了
     * <b>{@code b} 小的那条壁</b>，而 {@link CarveMesh#setBounds} 对南北东西四面写的是
     * {@code b0 → yMin}、{@code b1 → yMax}（{@code renderFaceZNeg} 的顶点 y 直接取
     * {@code renderMinY / renderMaxY}，已用 {@code javap} 核过），
     * 也就是说 <b>{@code b} 小 = 世界里 y 小 = 屏幕下方</b>。
     * 于是"最暗"落在了下方的壁上 —— 上亮下暗，人眼读成<b>凸台</b>。
     * 这不是"调参调浅了"，方向是反的，浅到 0.20 就彻底读成平的。
     *
     * <p>现在按<b>世界上下</b>命名：{@code b} 大 = 世界上方 = 那条壁被洞口自己挡住光 = 最暗。
     * 顶点位置 / 绕序 / UV 一个都没动 —— 只交换了两侧的系数，几何完全不变。
     *
     * <p>顶面和底面（{@code side} 0 / 1）的 {@code b} 映射到 <b>z</b>，不是 y，
     * 所以"世界上方"在那里没有意义（天空光各向同性，凹坑的遮蔽四周对称）。
     * 这两面 {@link #dirAt} 直接给 1.0，不做方向区分 —— 至少不会读反成凸。
     */
    public static final float WALL_UP = 0.58F;
    public static final float WALL_DOWN = 1.00F;
    public static final float WALL_LEFT = 0.86F;
    public static final float WALL_RIGHT = 0.76F;

    /**
     * 洞口那条 <b>1px</b> 接触影的深度 —— 直贴原表面的最外一格。
     *
     * <p>0.85.0 把整条遮罩压到 0.20（最暗 0.80），结果三条深度线索一起没了：
     * 洞壁方向差被压成 0.024、洞底和原表面齐平、也没有任何"边界"。
     * 玩家这轮的反馈就是"看不出来是凹进去的"。
     *
     * <p><b>深反差要靠"窄而深"，不靠"宽而深"。</b>真实凹坑的环境光遮蔽集中在
     * 洞口边缘一两个像素里，那一圈本来就看不清纹理 —— 但只有 1px，读作
     * "一道阴影线"，而不是 0.83 那版"宽 2~3px 的一圈暗料"（玩家说的"纹理被挖走一圈"）。
     */
    public static final float CONTACT_DARK = 0.50F;

    /**
     * 接触影 1px 处的亮度 —— 之后接软层，再升到 {@link #RIM_LIT}。
     *
     * <p>为什么要一个中间值而不是直接升到 {@link #RIM_LIT}：遮罩宽度是 1~4px 的参数，
     * 1px 时软层长度为 0（1px 内从接触影直接到内沿），4px 时软层要占 3px。
     * 中间值让两种宽度都是单调的，不会在 1px 处出现回升的折点。
     */
    public static final float CONTACT_END = 0.72F;

    /**
     * 遮罩内沿的亮度，<b>同时也是洞底最上面那一档</b>。
     *
     * <p>两者取同一个值不是巧合：坑壁投下来的阴影压在坑底上缘，
     * 内沿和它无缝接上，就没有"环带和洞底之间还隔着一条线"的感觉。
     */
    public static final float RIM_LIT = 0.78F;

    // ------------------------------------------------------------ 洞底分档（0.86.0）

    /**
     * 洞底分几档 —— <b>3 档：上暗、中、下亮</b>。
     *
     * <p>这是"凹"的第三把钥匙，也是 0.83~0.85 一直缺的那一把。
     * 凹坑的坑壁会挡住从上方来的光，所以<b>坑底靠上缘更暗、靠下缘更亮</b>；
     * 凸台的顶面反过来（靠上缘更亮，因为它是"迎光的外沿"）。
     * 洞底恒定亮度时，这块内部区就只是一张贴纸 —— 这也是"看不出来凹"的直接原因。
     *
     * <p>为什么不做成连续渐变：洞底每一行的亮度都不同 → 行间合并全部失效 →
     * 一个面从 1 块洞底变成 48 块（0.83.0 试过，块数 9 → 64）。
     * 离散成 {@link #FLOOR_BANDS} 档，同一档内所有行完全一致，照样能合并成 1 块。
     */
    public static final int FLOOR_BANDS = 3;

    /** 洞底最上那一档（= 内沿）。 */
    public static final float FLOOR_DARK = RIM_LIT;

    /** 洞底最下那一档 —— 等于原表面亮度：坑底深处能直接看到天。 */
    public static final float FLOOR_LIT = 1.00F;

    private CarveShape() {
    }

    /** 遮罩宽度档位 → 面坐标长度。越界一律夹到合法档。 */
    public static float maskWidth(int idx) {
        return maskPx(idx) * PX;
    }

    /**
     * 凸的材质层内缩：最外 1px 之外再让出一个遮罩宽度，那一圈就是垫子投下影子的"地面"。
     * <p>凹用的是 {@link #OUT_INSET}（1px），凸用这个 —— 这是两者几何上唯一的差别。
     */
    public static float padInset(int maskIdx) {
        return OUT_INSET + maskWidth(maskIdx);
    }

    /**
     * 凸的圈上亮度 —— <b>运行时没有调用方</b>，和 {@link #maskShade} 一样只做
     * {@code gen_carve_link.py} 的公式对照。
     *
     * @param dPx  离垫子根的像素距离（0 = 贴着垫子，{@code wPx} = 圈的外沿）
     * @param dirw 方向强度，见 {@link #RISE_DIR_DOWN} 等
     */
    public static float riseShade(float dPx, float wPx, int trans, float dirw) {
        float t = wPx <= 0.0F ? 1.0F : Math.min(1.0F, dPx / wPx);
        if (trans == TRANS_BEVEL) {
            t = t * t * (3.0F - 2.0F * t);
        }
        return 1.0F - (1.0F - RISE_DARK) * (1.0F - t) * dirw;
    }

    /** 遮罩宽度档位 → 像素数（面板标签用）。 */
    public static int maskPx(int idx) {
        int i = idx < 0 ? 0 : (idx >= MASK_COUNT ? MASK_COUNT - 1 : idx);
        return MASK_PX[i];
    }

    /** 半径档位 → 面坐标长度。越界一律夹到合法档。 */
    public static float radius(int idx) {
        return radiusPx(idx) * PX;
    }

    /** 半径档位 → 像素数（面板标签用）。 */
    public static int radiusPx(int idx) {
        int i = idx < 0 ? 0 : (idx >= RADIUS_COUNT ? RADIUS_COUNT - 1 : idx);
        return RADIUS_PX[i];
    }

    /** 直角形状不看半径档。 */
    public static float cornerR(int shape, int radiusIdx) {
        return shape == ROUND ? radius(radiusIdx) : 0.0F;
    }

    /**
     * 内缩 {@code inset}、半径 {@code r} 的圆角矩形的有符号距离 —— <b>内部为负</b>。
     *
     * <p>这是整个图案唯一的形状定义。旧版按行算左右端的做法有两处天生不足：
     * 半径被行粒度（1px）量化，而且"环带外轮廓"必须另算一个半径，
     * 于是内外轮廓对不齐（0.79.0 那个"角上厚度归零"和 0.81.0 那个"半径膨胀成圆"
     * 都是同一个结构问题）。距离场把形状收成一个数，偏移就是换 inset，两边不可能不一致。
     */
    public static float sdf(float a, float b, float inset, float r) {
        float half = 0.5F - inset;
        float qx = Math.abs(a - 0.5F) - (half - r);
        float qy = Math.abs(b - 0.5F) - (half - r);
        float ax = Math.max(qx, 0.0F);
        float ay = Math.max(qy, 0.0F);
        float outside = (float) Math.sqrt(ax * ax + ay * ay);
        return outside + Math.min(Math.max(qx, qy), 0.0F) - r;
    }

    /**
     * 洞壁朝向系数 —— 按轮廓<b>法线</b>的 a / b 分量加权。
     *
     * <p>为什么不用"离四条边界哪个更近"那套反比权重：直边中段也会被"到相邻边界的距离"
     * 渗进来，于是同一条左壁在不同行亮度不同，相邻行永远合并不了 ——
     * 直角形状本该五十几块，那套权重给出 91 块，而且左壁出现横向条带。
     * 法线只由轮廓决定，直边中段整段是常数。
     */
    public static float dirAt(float a, float b, float inset, float r, int side) {
        // 顶面 / 底面：b 映射到 z，不是 y —— "世界上方"在那里不存在，
        // 天空光各向同性、遮蔽四周对称，所以不做方向区分。
        if (side == 0 || side == 1) {
            return 1.0F;
        }
        float e = 1.0E-4F;
        float gx = sdf(a + e, b, inset, r) - sdf(a - e, b, inset, r);
        float gy = sdf(a, b + e, inset, r) - sdf(a, b - e, inset, r);
        // sdf 内部为负 → 梯度朝外 → 取反得到"从洞底指向洞壁"的方向
        float nx = -gx;
        float ny = -gy;
        float n = (float) Math.sqrt(nx * nx + ny * ny);
        if (n < 1.0E-7F) {
            return 1.0F;
        }
        nx /= n;
        ny /= n;
        // setBounds 对南北东西四面是 b0→yMin、b1→yMax（renderFaceZNeg 的顶点 y
        // 直接取 renderMinY/renderMaxY），所以：
        //   b 大（靠上边界）→ 往 b 增大走 sdf 减小 → gy < 0 → ny > 0 → 世界里在上 = 最暗
        //   a 小（靠左边界）→ 往 a 增大走 sdf 减小 → gx < 0 → nx > 0 → 记作"左"
        // 0.88.0 修的符号：靠上边界（b 大 = 世界上方）时，往 b 增大走是"离开内部"，
        // sdf 增大 ⇒ gy > 0 ⇒ ny = -gy < 0。所以"上"要取 ny 的负半。
        // 0.86/0.87 写成 max(0, ny) 把上下对调了：上壁拿到 WALL_DOWN（最亮）。
        float wUp = Math.max(0.0F, -ny);
        float wDown = Math.max(0.0F, ny);
        float wLeft = Math.max(0.0F, nx);
        float wRight = Math.max(0.0F, -nx);
        float tot = wUp + wDown + wLeft + wRight;
        if (tot < 1.0E-7F) {
            return 1.0F;
        }
        return (wUp * WALL_UP + wDown * WALL_DOWN
                + wLeft * WALL_LEFT + wRight * WALL_RIGHT) / tot;
    }

    /**
     * 遮罩某一点的<b>亮度系数</b>：离洞口 {@code dPx} 像素、遮罩宽 {@code wPx} 像素。
     *
     * <pre>
     *   原表面 1.00
     *   洞口   0.50  ── 1px 接触影（线性冲到 0.72，硬起边）
     *           0.72 ──→ 内沿 0.78（软层，宽遮罩才有这一段）
     *   洞底   0.78 → 0.88 → 1.00（三档，上暗下亮）
     * </pre>
     *
     * <p><b>暗在洞口 = 凹</b>，这条没变，是凹槽的唯一根据。
     *
     * <p>两档过渡的差别<b>只在软层</b>：
     * <ul>
     *   <li>{@link #TRANS_VERT}：线性。软层末端斜率不为 0，能看到一条"折线"；</li>
     *   <li>{@link #TRANS_BEVEL}：S 曲线（{@code t²(3-2t)}）。两端斜率为 0，收得圆。</li>
     * </ul>
     * 接触影那 1px <b>两档都是线性</b> —— 环境光遮蔽本来就该有一条硬起边，
     * 而且它只有 1px，最窄档（{@code wPx = 1}）时几乎全是这一段，两档没有可调的余地。
     *
     * <p>入参用<b>绝对的像素数</b>而不是归一化的 {@code t}：接触影的宽度必须固定
     * 1px（"窄而深"是这个方案的全部依据），用归一化的话 4px 遮罩会把深影摊成 4px，
     * 又回到 0.83 那种"宽暗带"。
     */
    public static float maskShade(float dPx, float wPx, int trans) {
        float cw = Math.min(1.0F, wPx);
        if (dPx <= cw) {
            return CONTACT_DARK + (CONTACT_END - CONTACT_DARK) * (dPx / cw);
        }
        if (wPx <= cw) {
            return CONTACT_END;
        }
        float t = (dPx - cw) / (wPx - cw);
        if (trans == TRANS_BEVEL) {
            t = t * t * (3.0F - 2.0F * t);
        }
        return CONTACT_END + (RIM_LIT - CONTACT_END) * t;
    }

    /**
     * 遮罩带某一点的亮度 = 洞壁朝向 × 遮罩曲线。{@code d} / {@code w} 是面坐标长度。
     */
    public static float wallLum(float a, float b, float inset, float r, int trans,
                                float d, float w, int side) {
        return dirAt(a, b, inset, r, side) * maskShade(d * 16.0F, w * 16.0F, trans);
    }

    /**
     * 洞底某一行（行中心 {@code b}）的亮度档 —— <b>凹的第三把钥匙</b>。
     *
     * <p>坑壁挡住从上方来的光，坑底靠上缘更暗、靠下缘更亮。分成
     * {@link #FLOOR_BANDS} 档离散色带（连续渐变会让每一行都不同、洞底合并失效）。
     *
     * <p>返回值<b>已经是量化档</b>（0..{@link #QUANT}），调用方直接当亮度档用 ——
     * 和遮罩那一路的口径一致，{@code sameRow} 才能拿整数直接比。
     */
    public static int floorLum(float b, float out, float w) {
        float b0 = out + w;
        float b1 = 1.0F - out - w;
        float k = b1 <= b0 ? 0.0F : (b - b0) / (b1 - b0);
        if (k < 0.0F) {
            k = 0.0F;
        }
        if (k > 1.0F) {
            k = 1.0F;
        }
        int i = (int) (k * FLOOR_BANDS);
        if (i >= FLOOR_BANDS) {
            i = FLOOR_BANDS - 1;
        }
        float v = FLOOR_DARK + (FLOOR_LIT - FLOOR_DARK)
                * (i / (float) (FLOOR_BANDS - 1));
        return quant(v);
    }

    /** 亮度 → 整数档（切块合并的判据必须是整数）。 */
    public static int quant(float v) {
        int k = Math.round(v * QUANT);
        if (k < 0) {
            return 0;
        }
        return k > QUANT ? QUANT : k;
    }

    /**
     * 面字节的打包：低两位形状、bit2 过渡、bit4~7 圆角半径档。
     *
     * <p>半径和遮罩宽度都<b>不能</b>塞进 {@code CarveData.packed()} 的 4 位口径里
     * （那是 0.79 就定下的存档格式，改一位口径 = 老存档六面整体错位），
     * 所以各自单独打包，见 {@link CarveData#packedRadius()} 与 {@link CarveData#packedMask()}。
     *
     * <p>0.92.0 起半径是 8 档，占满 bit4~7。遮罩不再进这个字节，只走 {@code cw}。
     * 老存档的 bit6~7 曾是遮罩的低 2 位；读回来时 {@link CarveData#unpack(int)} 会清掉，
     * 真正的遮罩仍以 {@code cw} 为准，所以旧面不会变宽。
     *
     * <p><b>bit3 空着、恒写 0</b>。0.79~0.83 那里存的是"环带取表面还是内部材质"，
     * 0.84.0 起没有这一位了。留着不重新分配，是为了让 {@code packed()} 的 4 位口径继续成立。
     */
    public static int pack(int shape, int trans, int radius, int mask) {
        return (shape & 3)
                | ((trans & 1) << 2)
                | ((radius & 7) << 4);
    }
}
