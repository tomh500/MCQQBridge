"""Reuse the legacy image engine through fixed vanilla hooks, without Forge classes."""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3] / 'multiloader/forge112/src/main/java/top/luotiany1/mcqq/images/forge112'
output = Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)
for name in ('MediaSource', 'PreviewCache', 'ImageFrames', 'ChatPreviews'):
    text = (ROOT / (name + '.java')).read_text(encoding='utf-8').replace('top.luotiany1.mcqq.images.forge112', 'top.luotiany1.mcqq.crossplay.images')
    if name == 'ImageFrames':
        text = text.replace('static List<Frame> decode(byte[] data) throws IOException {', '''static List<Frame> decode(byte[] data) throws IOException {
        int[] nativePixels=top.luotiany1.mcqq.crossplay.VanillaImageCodec.png(data);
        if(nativePixels!=null) {
            int width=nativePixels[0], height=nativePixels[1];
            BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0,0,width,height,nativePixels,2,width);
            double scale=Math.min(1,2048.0/Math.max(width,height));
            return java.util.Collections.singletonList(new Frame(copy(image,Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale))),100));
        }''')
    if name == 'ChatPreviews':
        text = re.sub(r'^import net\.minecraftforge\..*\n', '', text, flags=re.M)
        text = re.sub(r'^    @SubscribeEvent[^\n]*\n', '', text, flags=re.M)
        text = text.replace('ReflectionHelper.findField(GuiNewChat.class, "drawnChatLines", "field_146253_i")', 'field("i")')
        text = text.replace('ReflectionHelper.findField(GuiNewChat.class, "scrollPos", "field_146250_j")', 'field("j")')
        start = text.index('    public void receiveChat(')
        end = text.index('    public void tick(', start)
        prepare = text[start:end].replace('public void receiveChat(ClientChatReceivedEvent event)', 'public ITextComponent prepare(ITextComponent incoming)')
        prepare = prepare.replace(' || event.getType() == ChatType.GAME_INFO', '').replace('event.getMessage()', 'incoming')
        prepare = prepare.replace('return;', 'return incoming;').replace('event.setMessage(message);', 'return message;')
        text = text[:start] + prepare + text[end:]
        text = text.replace('public void tick(TickEvent.ClientTickEvent event)', 'public void tick()')
        text = text.replace('        if (event.phase != TickEvent.Phase.END) return;\n', '')
        start = text.index('    public void captureChatOrigin(')
        end = text.index('        hits.clear();', start)
        text = text[:start] + '''    public void drawChat() throws IllegalAccessException {
        ScaledResolution resolution=new ScaledResolution(client);
        originX=2; originY=resolution.getScaledHeight()-40;
''' + text[end:]
        text = text.replace('        ScaledResolution resolution = event.getResolution();\n', '')
        start = text.index('    public void click(')
        end = text.index('    private static final class ImageBlock', start)
        viewer = text[text.index('    public void drawViewer(', start):end]
        viewer = viewer.replace('public void drawViewer(GuiScreenEvent.DrawScreenEvent.Post event)', 'public void drawViewer()').replace('event.getGui()', 'client.currentScreen')
        text = text[:start] + '''    public boolean click(int x,int y,int button) {
        if(!(client.currentScreen instanceof GuiChat) || !canPreview()) return false;
        if(enlarged!=null) { if(button==0) enlarged=null; return true; }
        if(button!=0) return false;
        for(Hit hit:hits) if(x>=hit.left && x<hit.right && y>=hit.top && y<hit.bottom) { enlarged=hit.uri; return true; }
        return false;
    }
    public boolean key(int key) {
        if(enlarged==null || !(client.currentScreen instanceof GuiChat)) return false;
        if(key==Keyboard.KEY_ESCAPE) enlarged=null;
        return true;
    }
    private static Field field(String name) {
        try { Field value=GuiNewChat.class.getDeclaredField(name); value.setAccessible(true); return value; }
        catch(ReflectiveOperationException failure) { throw new IllegalStateException("Unsupported vanilla chat fields",failure); }
    }
''' + viewer + text[end:]
        if re.search(r'\bevent\.(get|set|phase)', text) or 'net.minecraftforge' in text:
            raise ValueError('Unconverted Forge hook')
    (output / (name + '.java')).write_text(text, encoding='utf-8')
