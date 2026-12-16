package probe;

import java.lang.reflect.Modifier;
import mezz.jei.api.ingredients.IIngredientRenderer;

/** Resolve every abstract JEI renderer entry point without initializing Minecraft. */
public final class JeiAbiProbe {
    public static void main(String[] args) throws Exception {
        Class<?> renderer = Class.forName(args[0], false, JeiAbiProbe.class.getClassLoader());
        int checked = 0;
        for (var method : IIngredientRenderer.class.getMethods()) {
            if (!Modifier.isAbstract(method.getModifiers())) continue;
            var implementation = renderer.getMethod(method.getName(), method.getParameterTypes());
            if (Modifier.isAbstract(implementation.getModifiers())) throw new AssertionError("Unimplemented JEI entry point: " + method);
            checked++;
        }
        if (checked == 0) throw new AssertionError("No renderer API inspected");
        System.out.println("PASS JEI renderer ABI: " + args[1] + ", abstract methods=" + checked);
    }
}
