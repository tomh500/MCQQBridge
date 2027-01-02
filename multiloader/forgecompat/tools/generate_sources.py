"""Generate API-specific Forge adapters while retaining the maintained reflection core."""
import json
from pathlib import Path
import sys


def generate(game, sources, resources):
    root = Path(__file__).resolve().parents[2]
    adapter, entry = {"1.20.1": ("forge1201", "Forge1201Images"),
                      "1.21.11": ("forge12111", "Forge12111Images")}[game]
    package = "top.luotiany1.mcqq.images." + adapter
    output = sources / Path(*package.split("."))
    output.mkdir(parents=True, exist_ok=True)
    original = root / "forge1214/src/main/java/top/luotiany1/mcqq/images/forge1214"
    for name in ("Forge1214Images.java", "Bridge.java", "ImageViewer.java"):
        text = (original / name).read_text(encoding="utf-8")
        text = text.replace("top.luotiany1.mcqq.images.forge1214", package)
        text = text.replace("Forge1214Images", entry).replace("forge1214-reflection.properties", adapter + "-reflection.properties")
        text = text.replace('new Bridge("1.21.4")', 'new Bridge("' + game + '")')
        text = text.replace("Forge 1.21.4 adapter", "Forge " + game + " adapter")
        text = text.replace("Forge 1.21.4 production", "Forge " + game + " production")
        text = text.replace("1.21.4 message preparation", game + " message preparation").replace("1.21.4 render", game + " render")
        text = text.replace('String plain="net.minecraft.network.chat.contents.PlainTextContents";', 'String plain=bridge.literalContentsClass();')
        text = text.replace('var path=java.nio.file.Path.of(System.getProperty("user.home"), ".minecraft", "config", "mcqq-images.properties");',
                            'var path=net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get().resolve("mcqq-images.properties");\n        java.nio.file.Files.createDirectories(path.getParent());')
        if game == "1.20.1":
            text = text.replace('"refreshTrimmedMessages"', '"refreshTrimmedMessage"')
        (output / name.replace("Forge1214Images", entry)).write_text(text, encoding="utf-8")
    for name in ("ImageFrames.java", "ImageDownload.java"):
        text = (root / "src/main/java/top/luotiany1/mcqq/images" / name).read_text(encoding="utf-8")
        (output / name).write_text(text.replace("package top.luotiany1.mcqq.images;", "package " + package + ";"), encoding="utf-8")
    mixins = output / "mixin"
    mixins.mkdir(exist_ok=True)
    chat = (original / "mixin/ChatComponentMixin.java").read_text(encoding="utf-8")
    chat = chat.replace("top.luotiany1.mcqq.images.forge1214", package).replace("Forge1214Images", entry)
    chat = chat.replace('private void addMessage(Component message, MessageSignature signature, GuiMessageTag tag) {\n        throw new AssertionError();\n    }',
                        'public abstract void addMessage(Component message, MessageSignature signature, GuiMessageTag tag);')
    if game == "1.20.1":
        chat = chat.replace("GuiGraphics;IIIZ)V", "GuiGraphics;III)V").replace(", boolean focused, CallbackInfo ci", ", CallbackInfo ci")
    else:
        chat = chat.replace("GuiGraphics;IIIZ)V", "GuiGraphics;Lnet/minecraft/client/gui/Font;IIIZZ)V")
        chat = chat.replace("GuiGraphics graphics, int tick, int mouseX, int mouseY, boolean focused, CallbackInfo ci",
                            "GuiGraphics graphics, net.minecraft.client.gui.Font font, int tick, int mouseX, int mouseY, boolean focused, boolean noFade, CallbackInfo ci")
    (mixins / "ChatComponentMixin.java").write_text(chat, encoding="utf-8")
    screen = (original / "mixin/ChatScreenMixin.java").read_text(encoding="utf-8")
    screen = screen.replace("top.luotiany1.mcqq.images.forge1214", package).replace("Forge1214Images", entry)
    if game == "1.20.1":
        screen = screen.replace("mouseScrolled(DDDD)Z", "mouseScrolled(DDD)Z")
        screen = screen.replace("double x, double y, double horizontal, double vertical", "double x, double y, double vertical")
    else:
        screen = screen.replace("mouseClicked(DDI)Z", "mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z")
        screen = screen.replace("double x, double y, int button, CallbackInfoReturnable<Boolean> cir",
                                "net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir")
        screen = screen.replace(".click(x, y, button)", ".click(event.x(), event.y(), event.button())")
        screen = screen.replace("keyPressed(III)Z", "keyPressed(Lnet/minecraft/client/input/KeyEvent;)Z")
        screen = screen.replace("int key, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir", "net.minecraft.client.input.KeyEvent event, CallbackInfoReturnable<Boolean> cir")
        screen = screen.replace("if (key == 256", "if (event.key() == 256")
        screen = screen.replace("public boolean mouseReleased(double x, double y, int button)", "public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event)")
        screen = screen.replace("super.mouseReleased(x, y, button)", "super.mouseReleased(event)")
    (mixins / "ChatScreenMixin.java").write_text(screen, encoding="utf-8")
    resources.mkdir(parents=True, exist_ok=True)
    config = {"required": True, "minVersion": "0.8", "package": package + ".mixin",
              "compatibilityLevel": "JAVA_17" if game == "1.20.1" else "JAVA_21",
              "refmap": adapter + "-refmap.json", "client": ["ChatComponentMixin", "ChatScreenMixin"],
              "injectors": {"defaultRequire": 1}, "plugin": "top.luotiany1.mcqq.images.VersionMixinPlugin"}
    (resources / ("mcqq-images-" + adapter + ".mixins.json")).write_text(json.dumps(config, indent=2) + "\n", encoding="utf-8")
    probe = sources.parent / "pipeline-probe" / Path(*package.split("."))
    probe.mkdir(parents=True, exist_ok=True)
    text = (root / "tools/ImagePipelineProbe.java").read_text(encoding="utf-8")
    text = text.replace("package top.luotiany1.mcqq.images;", "package " + package + ";")
    text = text.replace("top/luotiany1/mcqq/images/forge1214/Forge1214Images.class", package.replace(".", "/") + "/" + entry + ".class")
    (probe / "ImagePipelineProbe.java").write_text(text, encoding="utf-8")


if __name__ == "__main__":
    generate(sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]))
