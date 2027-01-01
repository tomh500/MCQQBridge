package top.luotiany1.mcqq.images;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/** Bounds both total download time and buffered bytes, including redirect responses. */
public final class ImageDownload {
    private ImageDownload() { }

    public static byte[] fetch(HttpClient client, URI uri, Predicate<URI> allowed,
                               Duration timeout, int maxBytes) throws IOException, InterruptedException {
        if (timeout.isZero() || timeout.isNegative() || maxBytes <= 0) {
            throw new IllegalArgumentException("Download limits must be positive");
        }
        long started = System.nanoTime();
        long budget = timeout.toNanos();
        for (int redirects = 0; redirects < 4; redirects++) {
            if (!allowed.test(uri)) throw new IOException("Untrusted media URL");
            long remaining = budget - (System.nanoTime() - started);
            if (remaining <= 0) throw new HttpTimeoutException("Image download timed out");
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofNanos(remaining)).GET().build();
            CompletableFuture<HttpResponse<byte[]>> pending = client.sendAsync(request,
                    info -> new LimitedBody(info.statusCode() == 200 ? maxBytes : 0));
            HttpResponse<byte[]> response;
            try {
                remaining = budget - (System.nanoTime() - started);
                if (remaining <= 0) throw new TimeoutException();
                // This future completes after the entire body, unlike ofInputStream().
                response = pending.get(remaining, TimeUnit.NANOSECONDS);
            } catch (TimeoutException error) {
                throw new HttpTimeoutException("Image download timed out");
            } catch (ExecutionException error) {
                if (error.getCause() instanceof IOException) throw (IOException) error.getCause();
                throw new IOException("Image download failed", error.getCause());
            } finally {
                if (!pending.isDone()) pending.cancel(true);
            }
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("location")
                        .orElseThrow(() -> new IOException("Missing image redirect location"));
                try { uri = uri.resolve(location); }
                catch (IllegalArgumentException error) { throw new IOException("Invalid image redirect", error); }
            } else if (status != 200) {
                throw new IOException("Image unavailable: HTTP " + status);
            } else {
                return response.body();
            }
        }
        throw new IOException("Too many image redirects");
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private Flow.Subscription subscription;

        LimitedBody(int limit) { this.limit = limit; }
        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription next) {
            if (subscription != null) { next.cancel(); return; }
            subscription = next;
            if (limit == 0) {
                // Redirect/error bodies are unused and may themselves stall indefinitely.
                body.complete(new byte[0]);
                next.cancel();
            } else {
                next.request(1);
            }
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            if (body.isDone()) return;
            for (ByteBuffer buffer : buffers) {
                int count = buffer.remaining();
                if (count > limit - bytes.size()) {
                    body.completeExceptionally(new IOException("Image too large"));
                    subscription.cancel();
                    return;
                }
                byte[] chunk = new byte[count];
                buffer.get(chunk);
                bytes.write(chunk, 0, count);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { body.completeExceptionally(error); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}
