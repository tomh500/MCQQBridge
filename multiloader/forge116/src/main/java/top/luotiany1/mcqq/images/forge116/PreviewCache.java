package top.luotiany1.mcqq.images.forge116;

import java.io.*;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.NativeImage;
import net.minecraft.util.ResourceLocation;

/** Worker owns download/Java decoding/PNG encoding; the render thread only registers textures. */
final class PreviewCache {
    private static final int LIMIT = 8;
    private final LinkedHashMap<URI, Preview> entries = new LinkedHashMap<>(16, .75f, true);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(LIMIT), task -> { Thread thread = new Thread(task, "MCQQ image download"); thread.setDaemon(true); return thread; });
    private final MediaSource media;
    PreviewCache(MediaSource media) { this.media = media; }
    Preview request(URI uri, Set<URI> visible) {
        Preview found = entries.get(uri); if (found != null) return found;
        if (entries.size() >= LIMIT) {
            Iterator<Map.Entry<URI, Preview>> iterator = entries.entrySet().iterator();
            while (iterator.hasNext()) { Map.Entry<URI, Preview> old = iterator.next(); if (!visible.contains(old.getKey())) { old.getValue().dispose(); iterator.remove(); break; } }
            if (entries.size() >= LIMIT) return null;
        }
        FutureTask<List<Frame>> pending = new FutureTask<>(() -> {
            List<Frame> result = new ArrayList<>();
            for (ImageFrames.Frame decoded : ImageFrames.decode(media.fetch(uri))) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                if (!ImageIO.write(decoded.image, "png", bytes)) throw new IOException("PNG encoder unavailable");
                result.add(new Frame(bytes.toByteArray(), decoded.image.getWidth(), decoded.image.getHeight(), decoded.milliseconds));
            }
            return result;
        });
        Preview preview = new Preview(pending); entries.put(uri, preview); worker.execute(pending); return preview;
    }
    Preview get(URI uri) { return entries.get(uri); }
    void clear() { for (Preview preview : entries.values()) preview.dispose(); entries.clear(); }
    private static final class Frame {
        final byte[] png; final int width, height, milliseconds;
        Frame(byte[] png, int width, int height, int milliseconds) { this.png = png; this.width = width; this.height = height; this.milliseconds = milliseconds; }
    }
    final class Preview {
        private final FutureTask<List<Frame>> pending;
        private List<Frame> frames;
        private final List<ResourceLocation> textures = new ArrayList<>();
        private boolean consumed, failed;
        private long start;
        private int duration;
        Preview(FutureTask<List<Frame>> pending) { this.pending = pending; }
        boolean ready() {
            if (!consumed && pending.isDone()) {
                consumed = true;
                try {
                    frames = pending.get();
                    for (Frame frame : frames) {
                        NativeImage image = NativeImage.read(new ByteArrayInputStream(frame.png));
                        DynamicTexture texture = null;
                        try {
                            texture = new DynamicTexture(image);
                            textures.add(Minecraft.getInstance().getTextureManager().register("mcqq_image", texture));
                        } catch (RuntimeException failure) { if (texture != null) texture.close(); else image.close(); throw failure; }
                        duration += frame.milliseconds;
                    }
                    start = System.nanoTime();
                } catch (Exception failure) { failed = true; release(); if (failure instanceof InterruptedException) Thread.currentThread().interrupt(); }
            }
            return !failed && !textures.isEmpty();
        }
        int width() { return frames.get(0).width; }
        int height() { return frames.get(0).height; }
        void bind() {
            int offset = (int)(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) % Math.max(1, duration)), index = 0;
            while (offset >= frames.get(index).milliseconds && index < frames.size() - 1) offset -= frames.get(index++).milliseconds;
            Minecraft.getInstance().getTextureManager().bind(textures.get(index));
        }
        private void release() { for (ResourceLocation texture : textures) Minecraft.getInstance().getTextureManager().release(texture); textures.clear(); }
        void dispose() { pending.cancel(true); worker.remove(pending); release(); }
    }
}
