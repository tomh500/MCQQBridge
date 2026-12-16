"""Exercise native screen dispatch against each maintained Minecraft screen ABI."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT.parent / "build"
BUILD.mkdir(exist_ok=True)
for game in ("26.2", "26.3", "26.4"):
    with tempfile.TemporaryDirectory(dir=BUILD) as directory:
        stage = Path(directory)
        signature = "GuiGraphicsExtractor g" if game == "26.4" else "GuiGraphicsExtractor g, int x, int y, float delta"
        files = {
            "net/minecraft/client/gui/GuiGraphicsExtractor.java": "package net.minecraft.client.gui; public class GuiGraphicsExtractor {}",
            "net/minecraft/network/chat/Component.java": "package net.minecraft.network.chat; public class Component {}",
            "net/minecraft/client/gui/screens/Screen.java": "package net.minecraft.client.gui.screens; import net.minecraft.client.gui.GuiGraphicsExtractor; import net.minecraft.network.chat.Component; public class Screen { public int calls; protected Screen(Component title) {} public void extractRenderState(" + signature + ") { calls++; } }",
            "net/minecraft/client/Minecraft.java": "package net.minecraft.client; public class Minecraft { public final Mouse mouseHandler = new Mouse(); public static Minecraft getInstance() { return new Minecraft(); } public Object getWindow() { return null; } public static class Mouse { public double getScaledXPos(Object window) { return 17; } public double getScaledYPos(Object window) { return 23; } } }",
            "Probe.java": """import top.luotiany1.mcqq.crossplay.GalScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
public class Probe extends GalScreen {
    int draws;
    Probe() { super(new Component()); }
    protected void drawContents(GuiGraphicsExtractor g, int x, int y, float delta) {
        super.drawContents(g, x, y, delta);
        if (x != 17 || y != 23) throw new AssertionError("Mouse position lost");
        draws++;
    }
    public static void main(String[] args) {
        Probe screen = new Probe();
        GuiGraphicsExtractor g = new GuiGraphicsExtractor();
        if (args[0].equals("26.4")) screen.extractRenderState(g);
        else screen.extractRenderState(g, 17, 23, 0.5F);
        if (screen.calls != 1 || screen.draws != 1) throw new AssertionError("Incorrect superclass dispatch");
        System.out.println("PASS native screen dispatch and pointer coordinates: " + args[0]);
    }
}""",
        }
        for name, content in files.items():
            path = stage / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding="utf-8")
        sources = [str(path) for path in stage.rglob("*.java")]
        sources.append(str(ROOT / "src/main/java/top/luotiany1/mcqq/crossplay/GalScreen.java"))
        subprocess.run(["javac", "--release", "8", "-Xlint:-options", "-d", str(stage), *sources], check=True)
        subprocess.run(["java", "-cp", str(stage), "Probe", game], check=True)
