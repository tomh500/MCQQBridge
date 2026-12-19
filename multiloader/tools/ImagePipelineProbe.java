package top.luotiany1.mcqq.images;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Local HTTP fixtures only; never starts a Minecraft client or server. */
public final class ImagePipelineProbe {
    private static void check(boolean result, String reason) {
        if (!result) throw new AssertionError(reason);
    }

    private static final class Fixture implements AutoCloseable {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger stalls = new AtomicInteger();
        final AtomicInteger deniedRequests = new AtomicInteger();
        final java.util.concurrent.ExecutorService handlers = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "Image HTTP fixture");
            thread.setDaemon(true);
            return thread;
        });
        final byte[] png;
        final URI base;

        Fixture() throws IOException {
            BufferedImage image = new BufferedImage(4, 3, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, 0xFFFF0022);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "PNG", output);
            png = output.toByteArray();
            base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            server.setExecutor(handlers);
            server.createContext("/", this::handle);
            server.start();
        }

        boolean allowed(URI uri) {
            return uri.getScheme().equals("http") && uri.getHost().equals("127.0.0.1")
                    && uri.getPort() == base.getPort() && !uri.getPath().equals("/denied");
        }

        void handle(HttpExchange exchange) throws IOException {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                if (path.equals("/good")) {
                    exchange.sendResponseHeaders(200, png.length);
                    exchange.getResponseBody().write(png);
                } else if (path.equals("/oversize")) {
                    exchange.sendResponseHeaders(200, 0);
                    exchange.getResponseBody().write(new byte[4096]);
                } else if (path.equals("/denied")) {
                    deniedRequests.incrementAndGet();
                    exchange.sendResponseHeaders(500, -1);
                } else if (path.equals("/drip")) {
                    exchange.sendResponseHeaders(200, 1024);
                    for (int i = 0; i < 100; i++) {
                        exchange.getResponseBody().write(1);
                        exchange.getResponseBody().flush();
                        if (release.await(50, TimeUnit.MILLISECONDS)) break;
                    }
                } else {
                    if (path.equals("/delayed-redirect")) {
                        if (release.await(500, TimeUnit.MILLISECONDS)) return;
                        exchange.getResponseHeaders().add("Location", "/drip");
                    } else if (path.equals("/redirect")) {
                        exchange.getResponseHeaders().add("Location", "/good");
                    } else if (path.equals("/loop")) {
                        exchange.getResponseHeaders().add("Location", "/loop");
                    } else if (path.equals("/unsafe")) {
                        exchange.getResponseHeaders().add("Location", "/denied");
                    }
                    int code = path.equals("/stall") ? 200 : path.equals("/error") ? 403 : 302;
                    exchange.sendResponseHeaders(code, 1024);
                    exchange.getResponseBody().write(1);
                    exchange.getResponseBody().flush();
                    if (path.equals("/stall")) stalls.incrementAndGet();
                    release.await(10, TimeUnit.SECONDS);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException cancelled) {
                // The download deliberately cancels stalled and oversized responses.
            }
        }

        @Override public void close() throws InterruptedException {
            release.countDown();
            server.stop(0);
            handlers.shutdownNow();
            check(handlers.awaitTermination(3, TimeUnit.SECONDS), "Fixture threads did not stop");
        }
    }

    private static byte[] fetch(Fixture fixture, HttpClient client, String path, long milliseconds) throws Exception {
        return ImageDownload.fetch(client, fixture.base.resolve(path), fixture::allowed,
                Duration.ofMillis(milliseconds), 1024);
    }

    private static void timeout(Fixture fixture, HttpClient client, String path, long milliseconds) throws Exception {
        long started = System.nanoTime();
        try {
            fetch(fixture, client, path, milliseconds);
            throw new AssertionError("Expected download timeout: " + path);
        } catch (HttpTimeoutException expected) {
            check(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < milliseconds + 1500,
                    "Download failed to honor total deadline");
        }
    }

    private static void rejected(Fixture fixture, HttpClient client, String path) throws Exception {
        try {
            fetch(fixture, client, path, 2000);
            throw new AssertionError("Expected rejected download: " + path);
        } catch (HttpTimeoutException wrongFailure) {
            throw new AssertionError("Rejection must not wait for a stalled body: " + path, wrongFailure);
        } catch (IOException expected) { }
    }

    private static void verifyUpload(String modJar) throws IOException {
        int checked = 0;
        try (ZipFile jar = new ZipFile(modJar)) {
            for (String name : new String[] {
                    "top/luotiany1/mcqq/images/ChatImageCore.class",
                    "top/luotiany1/mcqq/images/UniversalImages.class",
                    "top/luotiany1/mcqq/images/forge1214/Forge1214Images.class"}) {
                var entry = jar.getEntry(name);
                if (entry == null) continue;
                ClassNode type = new ClassNode();
                new ClassReader(jar.getInputStream(entry)).accept(type, 0);
                boolean preparedInLoad = false;
                for (var method : type.methods) {
                    for (var instruction : method.instructions) {
                        if (!(instruction instanceof MethodInsnNode call)) continue;
                        boolean preparation = call.owner.endsWith("/ImageFrames")
                                && (call.name.equals("decode") || call.name.equals("prepare"));
                        boolean encoding = call.owner.equals("javax/imageio/ImageIO") && call.name.equals("write");
                        check(!(method.name.startsWith("lambda$load") && (preparation || encoding)),
                                "Image processing in upload callback: " + name);
                        check(!encoding, "Inline PNG encoding must use the background preparation stage");
                        if (method.name.equals("load") && preparation && call.name.equals("prepare")) {
                            preparedInLoad = true;
                        }
                    }
                }
                check(preparedInLoad, "Missing background image preparation: " + name);
                checked++;
            }
        }
        check(checked > 0, "No production image loader found");
        System.out.println("PASS: production upload callbacks contain no decoding or PNG encoding");
    }

    public static void main(String[] args) throws Exception {
        try (Fixture fixture = new Fixture(); HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(2)).build()) {
            check(Arrays.equals(fixture.png, fetch(fixture, client, "/good", 2000)), "Image download changed bytes");
            check(Arrays.equals(fixture.png, fetch(fixture, client, "/redirect", 2000)), "Redirect body was not cancelled");
            for (String path : new String[] {"/oversize", "/unsafe", "/loop", "/error"}) rejected(fixture, client, path);
            check(fixture.deniedRequests.get() == 0, "Untrusted redirect was fetched");
            timeout(fixture, client, "/drip", 400);
            long started = System.nanoTime();
            timeout(fixture, client, "/delayed-redirect", 800);
            check(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 1150,
                    "Redirect reset the total download deadline");

            var workers = Executors.newFixedThreadPool(2);
            try {
                var first = workers.submit(() -> { timeout(fixture, client, "/stall", 700); return true; });
                var second = workers.submit(() -> { timeout(fixture, client, "/stall", 700); return true; });
                var next = workers.submit(() -> fetch(fixture, client, "/good", 2000));
                check(first.get(3, TimeUnit.SECONDS) && second.get(3, TimeUnit.SECONDS), "Stalled downloads did not finish");
                check(Arrays.equals(fixture.png, next.get(3, TimeUnit.SECONDS)), "Workers did not recover after timeout");
                check(fixture.stalls.get() >= 2, "Stall fixture never sent its body headers");
            } finally {
                workers.shutdownNow();
                check(workers.awaitTermination(3, TimeUnit.SECONDS), "Download worker remained blocked");
            }
            var single = Executors.newSingleThreadExecutor();
            try {
                int before = fixture.stalls.get();
                var interrupted = single.submit(() -> fetch(fixture, client, "/stall", 10000));
                long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (fixture.stalls.get() == before && System.nanoTime() < until) Thread.sleep(10);
                check(fixture.stalls.get() > before, "Interrupt fixture did not start");
                interrupted.cancel(true);
                check(Arrays.equals(fixture.png, single.submit(() -> fetch(fixture, client, "/good", 2000))
                        .get(3, TimeUnit.SECONDS)), "Interrupted download did not release its worker");
            } finally {
                single.shutdownNow();
                check(single.awaitTermination(3, TimeUnit.SECONDS), "Interrupted worker remained blocked");
            }
            var frames = ImageFrames.prepare(fixture.png);
            var frame = frames.get(0);
            var decoded = ImageIO.read(new ByteArrayInputStream(frame.png()));
            check(frames.size() == 1 && frame.width() == 4 && frame.height() == 3
                    && frame.originalWidth() == 4 && frame.originalHeight() == 3
                    && decoded.getRGB(0, 0) == 0xFFFF0022, "Prepared frame lost pixels or dimensions");
        }
        System.out.println("PASS: stalled/dripping bodies, total redirect deadline, size/URL limits, interruption and worker recovery");
        for (String arg : args) verifyUpload(arg);
    }
}
