package structura.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 把「混合 / 深度 / 光照 / 面剔除」这些状态改动同时记进 <b>Angelica 的 GL 状态机</b>。
 *
 * <h2>为什么非走这一层</h2>
 * GTNH 2.8 的渲染后端是 Angelica 2.x。它把 TESR 的几何<b>收进保留网格</b>
 * （{@code ModelPartBatcher} / {@code RetainedTesrGroups} / {@code AngelicaTesrMeshCache}），
 * 之后按"材质"分组重放。重放用的 {@code DrawState} 不是从真实 GL 读的，而是从
 * Angelica 自己那套影子状态机 <b>GLSM</b> 读的（{@code DrawState.liveCull()}、
 * {@code liveLit()}、{@code blendFor(...)} 全部走 {@code GLSMBlend} /
 * {@code GLSMRasterizer} / {@code GLSMLighting}）。
 *
 * <p>只调 {@code GL11.glEnable(GL_BLEND)} 的话：真实 GL 是开了，<b>GLSM 不知道</b>，
 * 于是这批顶点被当成 <b>不透明</b>（{@code DrawState.OPAQUE}）重放 —— 加法层等于没加，
 * 半透明也变实心。0.72.6~0.72.8 三轮"怎么调强度都不亮"全是这一个原因。
 *
 * <p>更隐蔽的一条：Angelica 在 core profile 下用 {@code CompatShaderTransformer}
 * <b>模拟</b>固定管线光照（{@code FFPInputs}）。所以"core profile 没有 GL_LIGHTING"
 * 这个判断只对真实 GL 成立，对 Angelica 的兼容 shader 不成立 ——
 * 光照其实一直开着，顶点色被乘了一遍，图案会跟着环境明暗走（玩家反馈的"受环境光影响"）。
 *
 * <h2>怎么用</h2>
 * <pre>
 *   Glsm.enableBlend();                     // 有 Angelica 走 GLSM，没有就走 GL11
 *   Glsm.blendFunc(Glsm.SRC_ALPHA, Glsm.ONE);
 *   Glsm.depthMask(false);
 *   ...发顶点、draw...
 *   Glsm.depthMask(true);
 *   Glsm.disableBlend();
 * </pre>
 *
 * <p>Angelica 不在场（纯净 1.7.10 或别的整合包）时整类退化成 GL11 直调，
 * 行为与改造前完全一致，不影响发布包的通用性。
 */
public final class Glsm {

    // GL 常量写数值：这个类的编译 classpath 里有 lwjgl，但走 GLSM 时不该再引用它，
    // 免得将来换后端时这里先炸。
    public static final int BLEND = 0x0BE2;
    public static final int SRC_ALPHA = 0x0302;
    public static final int ONE = 1;
    public static final int ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int DEPTH_TEST = 0x0B71;
    public static final int CULL_FACE = 0x0B44;
    public static final int ALPHA_TEST = 0x0BC0;

    /** Angelica 的 GLSM 是否在场。false 时所有方法退化成 {@code GL11} 直调。 */
    private static boolean present;

    private static MethodHandle hEnableBlend;
    private static MethodHandle hDisableBlend;
    private static MethodHandle hIsBlendEnabled;
    private static MethodHandle hBlendFunc;
    private static MethodHandle hBlendFuncSeparate;
    private static MethodHandle hDepthMask;
    private static MethodHandle hDisableCull;
    private static MethodHandle hEnableCull;
    private static MethodHandle hDisableLighting;
    private static MethodHandle hEnableLighting;
    private static MethodHandle hGetLightingState;
    private static MethodHandle hLightingEnabled;
    private static MethodHandle hDisableAlphaTest;
    private static MethodHandle hEnableAlphaTest;
    private static MethodHandle hDisableFog;
    private static MethodHandle hEnableFog;
    /**
     * 「现在开没开」这一类**查询**句柄。必须能读，不能猜：渲染完还原状态时，
     * 猜"本来就是开的"就会把状态泄漏给后面的 GUI/实体渲染 —— 玩家反馈的
     * "UI 莫名其妙变色"就是 TESR 结束时无条件 {@code enableCull/enableAlphaTest}
     * 造成的（那一遍 GUI 的四边形是顺时针，被当背面剔掉/alpha 被剔一半）。
     */
    private static MethodHandle hGetCullState;
    private static MethodHandle hGetFogState;
    private static MethodHandle hStackEnabled;
    private static MethodHandle hAlphaTestOn;
    private static MethodHandle hDepthMaskOn;

    static {
        try {
            MethodHandles.Lookup lk = MethodHandles.lookup();
            Class<?> blend = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMBlend");
            Class<?> depth = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMDepthStencilAlpha");
            Class<?> rast = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMRasterizer");
            Class<?> light = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMLighting");

            MethodType noArg = MethodType.methodType(void.class);
            MethodType twoInt = MethodType.methodType(void.class, int.class, int.class);
            MethodType fourInt = MethodType.methodType(void.class, int.class, int.class,
                    int.class, int.class);
            MethodType oneBool = MethodType.methodType(void.class, boolean.class);

            hEnableBlend = lk.findStatic(blend, "enableBlend", noArg);
            hDisableBlend = lk.findStatic(blend, "disableBlend", noArg);
            hIsBlendEnabled = lk.findStatic(blend, "isEffectiveBlendEnabled",
                    MethodType.methodType(boolean.class));
            hBlendFunc = lk.findStatic(blend, "glBlendFunc", twoInt);
            hBlendFuncSeparate = lk.findStatic(blend, "tryBlendFuncSeparate", fourInt);
            hDepthMask = lk.findStatic(depth, "glDepthMask", oneBool);
            hDisableAlphaTest = lk.findStatic(depth, "disableAlphaTest", noArg);
            hEnableAlphaTest = lk.findStatic(depth, "enableAlphaTest", noArg);
            hDisableCull = lk.findStatic(rast, "disableCull", noArg);
            hEnableCull = lk.findStatic(rast, "enableCull", noArg);
            hDisableLighting = lk.findStatic(light, "disableLighting", noArg);
            hEnableLighting = lk.findStatic(light, "enableLighting", noArg);
            // 雾是可选的：early Angelica 没有 GLSMFog，缺了不能把整条链路判死
            hDisableFog = null;
            hEnableFog = null;
            try {
                Class<?> fog = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMFog");
                hDisableFog = lk.findStatic(fog, "disableFog", noArg);
                hEnableFog = lk.findStatic(fog, "enableFog", noArg);
            } catch (Throwable ignored) {
                hDisableFog = null;
                hEnableFog = null;
            }
            // 查询句柄：全部**可选**。缺任意一个不影响混合/光照链路，
            // 只让对应的 restore 退化成"先读真实 GL"或"不动"。
            hGetCullState = null;
            hGetFogState = null;
            hStackEnabled = null;
            hAlphaTestOn = null;
            hDepthMaskOn = null;
            try {
                Class<?> stack = Class.forName(
                        "com.gtnewhorizons.angelica.glsm.stacks.BooleanStateStack");
                hStackEnabled = lk.findVirtual(stack, "isEnabled",
                        MethodType.methodType(boolean.class));
                hGetCullState = lk.findStatic(rast, "getCullState", MethodType.methodType(stack));
            } catch (Throwable ignored) {
                hGetCullState = null;
            }
            try {
                Class<?> fog = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMFog");
                Class<?> stack = Class.forName(
                        "com.gtnewhorizons.angelica.glsm.stacks.BooleanStateStack");
                if (hStackEnabled == null) {
                    hStackEnabled = lk.findVirtual(stack, "isEnabled",
                            MethodType.methodType(boolean.class));
                }
                hGetFogState = lk.findStatic(fog, "getFogState", MethodType.methodType(stack));
            } catch (Throwable ignored) {
                hGetFogState = null;
            }
            try {
                hAlphaTestOn = lk.findStatic(depth, "isEffectiveAlphaTestEnabled",
                        MethodType.methodType(boolean.class));
            } catch (Throwable ignored) {
                hAlphaTestOn = null;
            }
            try {
                hDepthMaskOn = lk.findStatic(depth, "isEffectiveDepthMaskEnabled",
                        MethodType.methodType(boolean.class));
            } catch (Throwable ignored) {
                hDepthMaskOn = null;
            }
            present = true;
        } catch (Throwable t) {
            present = false;
            hEnableBlend = null;
            hDisableBlend = null;
            hIsBlendEnabled = null;
            hBlendFunc = null;
            hBlendFuncSeparate = null;
            hDepthMask = null;
            hDisableCull = null;
            hEnableCull = null;
            hDisableLighting = null;
            hEnableLighting = null;
            hDisableAlphaTest = null;
            hEnableAlphaTest = null;
            hDisableFog = null;
            hEnableFog = null;
            hGetCullState = null;
            hGetFogState = null;
            hStackEnabled = null;
            hAlphaTestOn = null;
            hDepthMaskOn = null;
        }

        // 「光照现在开没开」是可选的锦上添花：读不到就按"开着"处理
        // （那样 endNoLight 无条件还回去）。**绝不能**因为这一条失败就把
        // 上面的混合链路一起判死 —— 混合才是发光能不能出来的关键。
        try {
            Class<?> stack = Class.forName("com.gtnewhorizons.angelica.glsm.stacks.BooleanStateStack");
            Class<?> light = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMLighting");
            hGetLightingState = MethodHandles.lookup().findStatic(light, "getLightingState",
                    MethodType.methodType(stack));
            hLightingEnabled = MethodHandles.lookup().findVirtual(stack, "isEnabled",
                    MethodType.methodType(boolean.class));
        } catch (Throwable t) {
            hGetLightingState = null;
            hLightingEnabled = null;
        }
    }

    private Glsm() {
    }

    /** Angelica 的 GLSM 是否接管了状态。 */
    public static boolean present() {
        return present;
    }

    public static void enableBlend() {
        if (present) {
            try {
                hEnableBlend.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glEnable(BLEND);
    }

    public static void disableBlend() {
        if (present) {
            try {
                hDisableBlend.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glDisable(BLEND);
    }

    public static boolean blendEnabled() {
        if (present) {
            try {
                return (boolean) hIsBlendEnabled.invokeExact();
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        return org.lwjgl.opengl.GL11.glIsEnabled(BLEND);
    }

    public static void blendFunc(int src, int dst) {
        if (present) {
            try {
                hBlendFunc.invokeExact(src, dst);
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glBlendFunc(src, dst);
    }

    public static void blendFuncSeparate(int srcRgb, int dstRgb, int srcA, int dstA) {
        if (present) {
            try {
                hBlendFuncSeparate.invokeExact(srcRgb, dstRgb, srcA, dstA);
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glBlendFunc(srcRgb, dstRgb);
    }

    public static void depthMask(boolean on) {
        if (present) {
            try {
                hDepthMask.invokeExact(on);
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glDepthMask(on);
    }

    public static void disableCull() {
        if (present) {
            try {
                hDisableCull.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glDisable(CULL_FACE);
    }

    public static void enableCull() {
        if (present) {
            try {
                hEnableCull.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glEnable(CULL_FACE);
    }

    public static void disableLighting() {
        if (present) {
            try {
                hDisableLighting.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        // 纯净 1.7.10 才有固定管线光照；core profile 下这条会记一条 GL 错误，
        // 所以只在"没装 Angelica"的老环境里执行（那边一定是 compat profile）。
        org.lwjgl.opengl.GL11.glDisable(0x0B50 /* GL_LIGHTING */);
    }

    public static void enableLighting() {
        if (present) {
            try {
                hEnableLighting.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glEnable(0x0B50);
    }

    /**
     * 光照当前是不是开着。
     *
     * <p>Angelica 在场时读它的影子状态（真实 GL 里 GL_LIGHTING 这个枚举在 core profile
     * 是不存在的，{@code glIsEnabled} 只会返回 false 或记一条错误）。
     */
    public static boolean lightingEnabled() {
        if (present) {
            if (hGetLightingState == null || hLightingEnabled == null) {
                // 读不到就当"开着"：endNoLight 会无条件还原，比漏还原安全
                return true;
            }
            try {
                // 这里必须用 invoke（不是 invokeExact）：栈对象的静态类型在编译期是
                // Object，而 invokeExact 要求"调用点签名与方法句柄签名完全一致"。
                Object stack = hGetLightingState.invokeExact();
                return (boolean) hLightingEnabled.invoke(stack);
            } catch (Throwable ignored) {
                return true;
            }
        }
        return org.lwjgl.opengl.GL11.glIsEnabled(0x0B50);
    }

    public static void disableAlphaTest() {
        if (present) {
            try {
                hDisableAlphaTest.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glDisable(ALPHA_TEST);
    }

    public static void enableAlphaTest() {
        if (present) {
            try {
                hEnableAlphaTest.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glEnable(ALPHA_TEST);
    }

    /**
     * 关雾 —— <b>自发光几何的第三条亮度来源</b>。
     *
     * <p>MC 在渲染世界几何时开着线性雾，方块实体的 TESR 也在雾里。落到屏幕上就是
     * {@code mix(像素, 雾色, fogFactor)}：近处的线基本是原色，十几格外的线已经被雾
     * （夜景里是很暗的蓝）混掉一大半 —— 表现成"近处那条像发光，远处那些不像"，
     * 而且同一条线会因为远近出现明显亮度断层。
     *
     * <p>真实里的霓虹是"穿透雾"的（雾里反而更显眼），所以自发光几何一律关雾。
     * Angelica 下 core profile 没有 {@code GL_FOG} 这个枚举，必须走它的 {@code GLSMFog}。
     */
    public static void disableFog() {
        if (present && hDisableFog != null) {
            try {
                hDisableFog.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_FOG);
    }

    /** 配对 {@link #disableFog()}。 */
    public static void enableFog() {
        if (present && hEnableFog != null) {
            try {
                hEnableFog.invokeExact();
                return;
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_FOG);
    }

    /**
     * 面剔除现在开没开。
     *
     * <p>TESR 里画公告板必须关剔除（绕序跟着相机走），但<b>必须还原成进入前的值</b>。
     * 无条件 {@code enableCull()} 会泄漏给后面的 GUI：界面上的四边形是顺时针，
     * 在屏幕坐标系里正好是背面 —— 槽位、图标、文字整片消失或只画一半。
     */
    public static boolean cullEnabled() {
        if (present && hGetCullState != null && hStackEnabled != null) {
            try {
                Object st = hGetCullState.invoke();
                return (boolean) hStackEnabled.invoke(st);
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        try {
            return org.lwjgl.opengl.GL11.glIsEnabled(CULL_FACE);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** 雾现在开没开。缺 GLSMFog 时按"开着"处理（世界渲染期一直是开的）。 */
    public static boolean fogEnabled() {
        if (present && hGetFogState != null && hStackEnabled != null) {
            try {
                Object st = hGetFogState.invoke();
                return (boolean) hStackEnabled.invoke(st);
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        try {
            return org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_FOG);
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * alpha test 现在开没开。
     *
     * <p>光晕要关它（弱 alpha 会被 0.1 的阈值整层剔掉），但 GUI 也要关它
     * （界面靠混合做半透明，alpha test 会啃掉图标边缘）。
     */
    public static boolean alphaTestEnabled() {
        if (present && hAlphaTestOn != null) {
            try {
                return (boolean) hAlphaTestOn.invokeExact();
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        try {
            return org.lwjgl.opengl.GL11.glIsEnabled(ALPHA_TEST);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 深度写入现在开没开（TESR 画半透明时会临时关掉）。 */
    public static boolean depthMaskEnabled() {
        if (present && hDepthMaskOn != null) {
            try {
                return (boolean) hDepthMaskOn.invokeExact();
            } catch (Throwable ignored) {
                // 落到 GL11
            }
        }
        return true;
    }

    /**
     * 把活动纹理单元切回 TEXTURE0。
     *
     * <p>{@code OpenGlHelper.setLightmapTextureCoords} 在 Angelica 的兼容层里可能
     * 走 {@code glActiveTexture(TEXTURE1)} 之后再没有切回来。只要它还停在 TEXTURE1，
     * 后面每次 {@code bindTexture(图集)} 都绑到了<b>第二张纹理单元</b>，而采样用的
     * TEXTURE0 还是之前那张（字体图/光照图）—— 屏幕上就是方块图标、物品图标变成
     * 一片模糊的灰绿。这是"UI 莫名其妙变色"的第二个来源，恢复状态时一起复位。
     */
    public static void useTextureUnit0() {
        try {
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
        } catch (Throwable ignored) {
            // 渲染线程上不能抛
        }
    }
}
