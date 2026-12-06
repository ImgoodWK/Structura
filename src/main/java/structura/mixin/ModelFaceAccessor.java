package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import gcewing.architecture.client.render.model.ModelFace;
import gcewing.architecture.compat.Vector3;

/**
 * {@code ModelFace} 的字段全是包私有的，我们的 mixin 在另一个包里读不到。
 * 用访问器把这个缺口补上，而不是去反射（反射在这个热度上太慢）。
 */
@Mixin(ModelFace.class)
public interface ModelFaceAccessor {

    @Accessor("normal")
    Vector3 structura$normal();

    @Accessor("vertices")
    double[][] structura$vertices();

    @Accessor("triangles")
    int[][] structura$triangles();
}
