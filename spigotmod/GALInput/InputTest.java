package top.luotiany1.galinput;

import java.util.UUID;

public final class InputTest {
    public static void main(String[] args) {
        UUID a = new UUID(0, 1);
        UUID b = new UUID(0, 2);
        String first = GalInput.cancelCommand(a);
        assert first.equals("/galtext " + a);
        assert !first.equals(GalInput.cancelCommand(b));
        assert GalInput.playerTarget(".Player_1").equals("@a[name=\".Player_1\",limit=1]");
        assert GalInput.playerTarget("a\"b").equals("@a[name=\"a\\\"b\",limit=1]");
        String payload = GalInput.dialog("title", "hint", first + " ");
        assert payload.contains("command:'" + first + "'");
        assert payload.contains("template:'" + first + " $(value)'");
        System.out.println("GALInput target and prompt binding passed");
    }
}
