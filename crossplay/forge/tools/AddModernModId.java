import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/** Forge 1.12 FML reads modid; JavaFML reads value from the same annotation descriptor. */
public class AddModernModId {
    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]);
        ClassFile classes = ClassFile.of();
        boolean[] patched = {false};
        byte[] result = classes.transformClass(classes.parse(file), (builder, element) -> {
            if (element instanceof RuntimeVisibleAnnotationsAttribute runtimeAnnotations) {
                var annotations = new ArrayList<Annotation>();
                for (Annotation annotation : runtimeAnnotations.annotations()) {
                    if (annotation.className().stringValue().equals("Lnet/minecraftforge/fml/common/Mod;")) {
                        var values = new ArrayList<>(annotation.elements());
                        values.removeIf(value -> value.name().stringValue().equals("value"));
                        values.add(AnnotationElement.ofString("value", args.length > 1 ? args[1] : "forgemaster"));
                        annotation = Annotation.of(annotation.className(), values);
                        patched[0] = true;
                    }
                    annotations.add(annotation);
                }
                builder.with(RuntimeVisibleAnnotationsAttribute.of(annotations));
            } else {
                builder.with(element);
            }
        });
        if (!patched[0]) {
            throw new IllegalStateException("ForgeMaster entrypoint is missing its FML @Mod annotation");
        }
        Files.write(file, result);
    }
}
