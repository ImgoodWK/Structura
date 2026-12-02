package structura.decor;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;

/**
 * 装饰数据的同步诊断日志（0.37.0）。
 *
 * <p><b>为什么需要它。</b>"改了印记、重进存档就没了"这个问题在代码上找不到确定的错 ——
 * 写入路径（{@code setExtra} → {@code markDirty}）、保存路径（{@code writeToNBT}）、
 * 补发路径（{@code updateEntity} 自举 + {@code ChunkWatchEvent.Watch}）看着都是通的，
 * 但玩家看到的就是"没了"。说明断在链路的某一环，而这一环只有在运行时才看得见。
 *
 * <p>所以把四个关键点都打出来，按时间顺序排一遍就知道断在哪：
 * <pre>
 *   SRV set    服务端收到新数据（含 旧值 → 新值）
 *   SRV desc   服务端发出描述包（说明 markBlockForUpdate 真的走到了 getDescriptionPacket）
 *   CLT read   客户端 readFromNBT（说明 S35 到了、且被应用）
 *   CLT boot   客户端区块刚填充时造出来的空实体（Angelica 的 MixinChunk.fillChunk）
 * </pre>
 *
 * <p>写文件而不是写日志：GTNH 的 latest.log 有几十万行，翻起来太慢；这里只写我们自己的。
 * 文件名固定，每次启动覆盖。只有 {@code -Dstructura.diag=1} 时才写，正式游玩零开销。
 */
public final class DecorDiag {

    /**
     * 开关：启动参数 {@code -Dstructura.diag=1}。默认关，正式游玩不产生文件。
     *
     * <p>留着这条通道比删掉好：同步问题只在这种"单人 + 整合包地貌管线"的组合上出现，
     * 以后再有人说"装饰没了"，让他加这个参数跑一次，{@code structura_decor.log}
     * 里 SRV/CLT 两边的 setExtra / desc / readNBT / sync 一条条排下来就能定位。
     */
    public static final boolean ON = Boolean.getBoolean("structura.diag")
            || Boolean.getBoolean("structura.debug")
            // 启动参数在 PCL 生成的命令行上不一定能塞进去（0.38.0 实测过：
            // -Dstructura.diag=1 明明在命令行里，日志却一行都没写），
            // 所以再给一条"放个空文件"的路：游戏目录下建 structura_debug.flag 即可。
            || new File("structura_debug.flag").isFile();

    private static final int MAX_LINES = 4000;

    private static PrintWriter writer;
    private static int lines;
    private static long t0 = System.currentTimeMillis();

    private DecorDiag() {
    }

    public static synchronized void log(String s) {
        if (!ON) {
            return;
        }
        if (writer == null) {
            try {
                writer = new PrintWriter(new FileWriter(new File("structura_decor.log"), false), true);
                writer.println("# Structura decor diag  t0=" + t0);
            } catch (Throwable t) {
                writer = null;
                return;
            }
        }
        if (lines++ > MAX_LINES) {
            if (lines == MAX_LINES + 2) {
                writer.println("# ... truncated at " + MAX_LINES + " lines");
            }
            return;
        }
        writer.println("[" + (System.currentTimeMillis() - t0) + "] " + s);
    }

    /** 客户端/服务端前缀，省得每条都写。 */
    public static String side(boolean remote) {
        return remote ? "CLT " : "SRV ";
    }
}
