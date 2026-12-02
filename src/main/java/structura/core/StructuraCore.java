package structura.core;

import java.util.Map;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;

/**
 * 预留的 coremod 入口。
 *
 * <h3>当前<b>不</b>启用（manifest 里已经去掉 FMLCorePlugin）</h3>
 * 这里踩过一个很贵的坑，记下来别再犯：
 * <ul>
 *   <li>{@code implements ILateMixinLoader} 这类"来自 mods 目录里的接口"，
 *       在 coremod 实例化时是<b>解析不到的</b>（那时 mods 还没被扫、不在 classpath 上）。
 *       类级别的接口解析失败会直接抛 {@code NoClassDefFoundError}，
 *       <b>try/catch 兜不住</b>，FML 随即把这个 jar 整个标记为出错 ——
 *       连里面的 {@code @Mod} 都不会加载（表现为 {@code Structura.ALL} 全空、
 *       方块一个都注册不上，但日志里一声不响）。</li>
 *   <li>而在构造函数里 {@code Mixins.addConfiguration} 又会让 mixin 在最早期
 *       {@code prepareConfigs}：那时 AC 的 jar 也不在 classpath 上，目标类被判"不存在"
 *       并以 {@code invalidClasses} 缓存，之后 AC preInit 一碰 {@code TileShape} 就崩。</li>
 * </ul>
 * 所以这个 mod 目前是<b>纯普通 mod</b>：靠 {@code @Mod} 注解 + mcmod.info 加载，
 * 不注册任何 mixin。建筑师工艺那套 CTM 注入需要改成 ASM transformer 才能回来，
 * 见 README 的已知限制。
 */
@IFMLLoadingPlugin.MCVersion("1.7.10")
@IFMLLoadingPlugin.TransformerExclusions({ "structura.core" })
public class StructuraCore implements IFMLLoadingPlugin {

    @Override
    public String[] getASMTransformerClass() {
        return new String[0];
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {}

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
