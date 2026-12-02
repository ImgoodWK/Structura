package structura.debug;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 探针启用的唯一门禁 —— <b>光有 flag 文件不算启用</b>。
 *
 * <p>2026-11-30 玩家反馈：`structura_node_probe.flag` 是 11-29 拍的图留下的空文件，一直没人删，
 * 于是玩家每次手动启动都注册了探针，它每帧把暂停菜单关掉、日志刷满屏，手动测试完全没法做。
 *
 * <p>所以改成：flag 的<b>内容必须是写入时刻的 Unix 时间戳</b>（秒或毫秒），且距今不超过
 * {@link #TTL_MS}。空文件、旧格式、读失败一律当作"未启用"，并且<b>静默</b>不记日志。
 * 忘了删的 flag 到点自动失效，不会再有第二次。
 *
 * <p>我要拍图时：{@code ProbeGate.arm("structura_node_probe.flag")}，或直接
 * {@code date +%s > structura_node_probe.flag}。
 */
public final class ProbeGate {

    /** 一次自动化最多跑 90 分钟；超时视为残留。 */
    private static final long TTL_MS = 90L * 60L * 1000L;

    /** 小于这个数说明写的是"秒"，乘 1000；写"毫秒"则原样用。 */
    private static final long SECONDS_CUTOFF = 1_000_000_000_000L;

    private ProbeGate() {
    }

    /** flag 存在 + 时间戳新鲜，才算启用。任何异常都返回 false（绝不干扰玩家）。 */
    public static boolean active(String flagName) {
        File f = new File(flagName);
        if (!f.isFile()) {
            return false;
        }
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            long t = Long.parseLong(s);
            if (t < SECONDS_CUTOFF) {
                t *= 1000L;
            }
            long age = System.currentTimeMillis() - t;
            return age >= 0 && age <= TTL_MS;
        } catch (Throwable ignored) {
            // 空文件（历史遗留）、乱写的内容、没权限 —— 一律不启用。
            return false;
        }
    }

    /** 我要跑自动化时调它：写一个当下时间戳的 flag。 */
    public static void arm(String flagName) throws java.io.IOException {
        Files.write(new File(flagName).toPath(),
                String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8));
    }
}
