package top.luotiany1.mcqq.clientsdk;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

/** 26.4 changed getHoveredSlot to a widget. Resolve the raw inventory slot once. */
final class HoveredSlot {
    private static final MethodHandle SLOT = resolve();

    private static MethodHandle resolve() {
        for (String name : new String[]{"getRawHoveredSlot", "getHoveredSlot"}) {
            try {
                return MethodHandles.publicLookup().findVirtual(AbstractContainerScreen.class, name,
                        MethodType.methodType(Slot.class));
            } catch (ReflectiveOperationException ignored) {
                // Fall back to JEI's default slot handling on an unsupported screen API.
            }
        }
        return null;
    }

    static Slot get(AbstractContainerScreen<?> screen) {
        if (SLOT == null) return null;
        try {
            return (Slot) SLOT.invokeExact(screen);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
