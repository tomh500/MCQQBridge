package top.luotiany1.mcqq.launcher;

import java.lang.reflect.InvocationTargetException;

public final class PlatformBridge {
    private PlatformBridge() {}
    public static Object call(String owner, String method, Class<?>[] types, Object... args) {
        try {
            return Class.forName(owner).getMethod(method, types).invoke(null, args);
        } catch (ReflectiveOperationException error) { throw failure(error); }
    }
    public static void create(String owner, Class<?>[] types, Object... args) {
        try {
            Class.forName(owner).getConstructor(types).newInstance(args);
        } catch (ReflectiveOperationException error) { throw failure(error); }
    }
    private static RuntimeException failure(ReflectiveOperationException error) {
        Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
        if (cause instanceof Error) throw (Error) cause;
        if (cause instanceof RuntimeException) return (RuntimeException) cause;
        return new IllegalStateException("Cannot initialize CrossplayMaster platform", cause);
    }
}
