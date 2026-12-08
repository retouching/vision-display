/*
 * Copyright 2026 retouching
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package party.maigo.visiondisplay.media.url;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Hardened HTTP downloader backed by a single shared {@link HttpClient} with {@code Redirect.NEVER}, {@code NO_PROXY},
 * manual redirect validation, global deadline, streaming byte cap and concurrency limits (S1–S4, S11, S16, P8).
 *
 * <p>Thread-safe. Stopped at plugin disable via {@link #stop(long)} using {@code shutdownNow()} and a bounded wait.
 */
final class UrlFetcher {
    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);

    private final Supplier<UrlSettings> settingsSupplier;
    private final AddressFilter filter;
    private final HttpClient client;
    private final DownloadLimiter limiter;
    private final Ticker ticker;
    private final System.Logger logger;

    /**
     * Creates a production {@code UrlFetcher} sharing the plugin virtual-thread I/O executor.
     *
     * @param settingsSupplier supplier of active validated URL settings
     * @param ioExecutor shared named virtual-thread executor
     * @param ticker monotonic time source
     * @param logger injected logger
     */
    UrlFetcher(Supplier<UrlSettings> settingsSupplier, Executor ioExecutor, Ticker ticker, System.Logger logger) {
        this(settingsSupplier, new AddressFilter(), ioExecutor, ticker, logger);
    }

    UrlFetcher(
            Supplier<UrlSettings> settingsSupplier,
            AddressFilter filter,
            Executor ioExecutor,
            Ticker ticker,
            System.Logger logger) {
        this.settingsSupplier = Objects.requireNonNull(settingsSupplier, "settingsSupplier");
        this.filter = Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.limiter = new DownloadLimiter(ticker);
        UrlSettings initial = Objects.requireNonNull(settingsSupplier.get(), "initial settings");
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY)
                .connectTimeout(initial.connectTimeout())
                .executor(ioExecutor)
                .build();
    }

    /**
     * Downloads {@code start} with optional conditional validators ({@code ETag}, {@code Last-Modified}), manually
     * validating every hop against S1, S2, S3, S4 and S16 within a single global deadline.
     *
     * @param start the initial URI
     * @param etag optional cached {@code ETag} value
     * @param lastModified optional cached {@code Last-Modified} value
     * @return either {@link FetchResult.Modified} or {@link FetchResult.NotModified}
     * @throws InterruptedException if the virtual thread is interrupted
     */
    FetchResult fetch(URI start, @Nullable String etag, @Nullable String lastModified) throws InterruptedException {
        Objects.requireNonNull(start, "start");
        UrlSettings settings = settingsSupplier.get();
        long deadline = ticker.nanos() + settings.timeout().toNanos();
        URI target = start;

        for (int hop = 0; hop <= settings.maxRedirects(); hop++) {
            String host = filter.check(target, settings);
            HttpResponse<byte[]> response = exchangeWithLimit(
                    target, host, hop == 0 ? etag : null, hop == 0 ? lastModified : null, settings, deadline);
            refuseContentCoding(response);

            int status = response.statusCode();
            if (status == 200) {
                return new FetchResult.Modified(
                        response.body(), firstHeader(response, "ETag"), firstHeader(response, "Last-Modified"));
            }
            if (status == 304) {
                return new FetchResult.NotModified(
                        firstHeader(response, "ETag"), firstHeader(response, "Last-Modified"));
            }
            if (!REDIRECT_STATUSES.contains(status)) {
                throw new SourceLoadException("url unreachable: status " + status);
            }
            if (hop == settings.maxRedirects()) {
                throw new SourceRefusedException("url refused: more than " + settings.maxRedirects() + " redirects");
            }

            target = redirectTarget(target, response);
        }

        throw new SourceRefusedException("url refused: more than " + settings.maxRedirects() + " redirects");
    }

    /**
     * Stops the shared {@link HttpClient} with {@code shutdownNow()} and waits at most until {@code deadlineNanos}
     * (S4, P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    void stop(long deadlineNanos) {
        client.shutdownNow();

        try {
            long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());
            if (!client.awaitTermination(Duration.ofNanos(waitNanos))) {
                logger.log(System.Logger.Level.WARNING, "VisionDisplay HTTP client was still running when stopped");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    static URI resolveRedirect(URI from, String rawLocation) {
        URI location;
        try {
            location = new URI(rawLocation);
        } catch (URISyntaxException ignored) {
            // S11: URISyntaxException.getMessage() quotes its input and may expose a query-string token.
            throw new SourceRefusedException("url refused: redirect Location is not a valid URI");
        }

        URI next = from.resolve(location);
        String fromScheme = from.getScheme();
        String nextScheme = next.getScheme();

        if (fromScheme != null
                && fromScheme.equalsIgnoreCase("https")
                && (nextScheme == null || !nextScheme.equalsIgnoreCase("https"))) {
            throw new SourceRefusedException("url refused: a redirect leaves https");
        }

        return next;
    }

    private HttpResponse<byte[]> exchangeWithLimit(
            URI target,
            String host,
            @Nullable String etag,
            @Nullable String lastModified,
            UrlSettings settings,
            long deadline)
            throws InterruptedException {
        boolean acquired = limiter.acquire(host, settings.maxConcurrent(), settings.maxConcurrentPerHost(), deadline);
        if (!acquired) {
            throw new SourceLoadException(
                    "url unreachable: download concurrency limit reached within " + settings.timeout());
        }

        try {
            return exchange(target, etag, lastModified, settings, deadline);
        } finally {
            limiter.release(host);
        }
    }

    private HttpResponse<byte[]> exchange(
            URI target, @Nullable String etag, @Nullable String lastModified, UrlSettings settings, long deadline)
            throws InterruptedException {
        long remainingNanos = deadline - ticker.nanos();
        if (remainingNanos <= 0L) {
            throw new SourceLoadException("url unreachable: no complete answer within " + settings.timeout());
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(target)
                .header("Accept-Encoding", "identity")
                .GET();

        if (etag != null && !etag.isBlank()) {
            builder.header("If-None-Match", etag);
        }
        if (lastModified != null && !lastModified.isBlank()) {
            builder.header("If-Modified-Since", lastModified);
        }

        CompletableFuture<HttpResponse<byte[]>> pending =
                client.sendAsync(builder.build(), info -> new BoundedBodySubscriber(info, settings.maxDownloadBytes()));

        try {
            return pending.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException late) {
            pending.cancel(true);
            throw new SourceLoadException("url unreachable: no complete answer within " + settings.timeout(), late);
        } catch (InterruptedException stopped) {
            pending.cancel(true);
            throw stopped;
        } catch (ExecutionException failed) {
            throw failureOf(failed.getCause());
        }
    }

    private static URI redirectTarget(URI from, HttpResponse<byte[]> response) {
        String rawLocation = firstHeader(response, "Location");
        if (rawLocation == null || rawLocation.isBlank()) {
            throw new SourceRefusedException("url refused: redirect missing Location header");
        }

        return resolveRedirect(from, rawLocation.trim());
    }

    private static void refuseContentCoding(HttpResponse<byte[]> response) {
        List<String> encodings = response.headers().allValues("Content-Encoding");
        for (String encoding : encodings) {
            String trimmed = encoding.trim();
            if (!trimmed.isEmpty() && !trimmed.equalsIgnoreCase("identity")) {
                throw new SourceRefusedException("url refused: compressed Content-Encoding is not allowed");
            }
        }
    }

    private static @Nullable String firstHeader(HttpResponse<byte[]> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    private static VisionDisplayException failureOf(@Nullable Throwable cause) {
        Throwable current = cause;

        while (current != null) {
            if (current instanceof VisionDisplayException vdException) {
                return vdException;
            }
            current = current.getCause();
        }

        return new SourceLoadException("url unreachable: download failed", cause);
    }
}
