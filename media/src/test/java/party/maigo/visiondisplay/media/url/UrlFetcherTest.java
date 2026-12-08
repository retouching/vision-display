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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.SourceRefusedException;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.schedule.Ticker;

final class UrlFetcherTest {
    private static final System.Logger NOOP_LOGGER = new NoopLogger();

    private HttpServer server;
    private ExecutorService ioExecutor;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        port = server.getAddress().getPort();
        ioExecutor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("test-io-", 1).factory());
        server.setExecutor(ioExecutor);
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        ioExecutor.shutdownNow();
    }

    @Test
    void fetchesBodyAndConditionalValidatorsAndHandles304NotModified() throws Exception {
        byte[] payload = "hello-png".getBytes(StandardCharsets.UTF_8);
        var seenAcceptEncoding = new AtomicReference<String>();
        var seenIfNoneMatch = new AtomicReference<String>();
        var seenIfModifiedSince = new AtomicReference<String>();

        server.createContext("/image.png", exchange -> {
            seenAcceptEncoding.set(exchange.getRequestHeaders().getFirst("Accept-Encoding"));
            seenIfNoneMatch.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
            seenIfModifiedSince.set(exchange.getRequestHeaders().getFirst("If-Modified-Since"));

            if ("\"v1\"".equals(seenIfNoneMatch.get())) {
                exchange.getResponseHeaders().add("ETag", "\"v1\"");
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }

            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            exchange.getResponseHeaders().add("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });

        UrlFetcher fetcher = createLoopbackFetcher(UrlSettings.defaults());
        try {
            URI uri = URI.create("http://127.0.0.1:" + port + "/image.png");
            FetchResult first = fetcher.fetch(uri, null, null);

            assertThat(first).isInstanceOf(FetchResult.Modified.class);
            FetchResult.Modified modified = (FetchResult.Modified) first;
            assertThat(modified.body()).containsExactly(payload);
            assertThat(modified.etag()).isEqualTo("\"v1\"");
            assertThat(modified.lastModified()).isEqualTo("Wed, 21 Oct 2026 07:28:00 GMT");
            assertThat(seenAcceptEncoding.get()).isEqualTo("identity");

            FetchResult second = fetcher.fetch(uri, modified.etag(), modified.lastModified());

            assertThat(second).isInstanceOf(FetchResult.NotModified.class);
            assertThat(seenIfNoneMatch.get()).isEqualTo("\"v1\"");
            assertThat(seenIfModifiedSince.get()).isEqualTo("Wed, 21 Oct 2026 07:28:00 GMT");
        } finally {
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void followsRedirectsUpToLimitAndRefusesExcessHops() throws Exception {
        byte[] payload = "ok".getBytes(StandardCharsets.UTF_8);
        server.createContext("/r1", exchange -> {
            exchange.getResponseHeaders().add("Location", "/r2");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/r2", exchange -> {
            exchange.getResponseHeaders().add("Location", "/final");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });
        server.createContext("/final", exchange -> {
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });

        UrlSettings oneRedirect = new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                1,
                8,
                2,
                Duration.ofSeconds(5),
                Set.of(),
                Set.of());
        UrlFetcher strictFetcher = createLoopbackFetcher(oneRedirect);
        UrlFetcher twoHopFetcher = createLoopbackFetcher(UrlSettings.defaults());

        try {
            URI start = URI.create("http://127.0.0.1:" + port + "/r1");

            assertThatThrownBy(() -> strictFetcher.fetch(start, null, null)).isInstanceOf(SourceRefusedException.class);

            FetchResult result = twoHopFetcher.fetch(start, null, null);
            assertThat(result).isInstanceOf(FetchResult.Modified.class);
            assertThat(((FetchResult.Modified) result).body()).containsExactly(payload);
        } finally {
            long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            strictFetcher.stop(deadline);
            twoHopFetcher.stop(deadline);
        }
    }

    @Test
    void refusesARedirectFromAnAllowedHostToAnotherHost() throws Exception {
        server.createContext("/hop", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://other.test:" + port + "/secret");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        UrlSettings settings = new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                3,
                8,
                2,
                Duration.ofSeconds(5),
                Set.of("127.0.0.1"),
                Set.of());
        UrlFetcher fetcher = createLoopbackFetcher(settings);

        try {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/hop"), null, null))
                    .isInstanceOf(SourceRefusedException.class);
        } finally {
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void refusesRedirectToPrivateAddressAndHttpsDowngrade() throws Exception {
        server.createContext("/to-metadata", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://metadata.test/latest");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        InetAddress loopback = InetAddress.getLoopbackAddress();
        InetAddress metadata = InetAddress.getByName("169.254.169.254");
        var filter = new AddressFilter(
                host -> host.equals("metadata.test") ? List.of(metadata) : List.of(loopback),
                address -> address.equals(loopback));
        var fetcher = new UrlFetcher(UrlSettings::defaults, filter, ioExecutor, System::nanoTime, NOOP_LOGGER);

        try {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/to-metadata"), null, null))
                    .isInstanceOf(SourceRefusedException.class);
            assertThatThrownBy(() ->
                            UrlFetcher.resolveRedirect(URI.create("https://example.com/a"), "http://example.com/b"))
                    .isInstanceOf(SourceRefusedException.class);
        } finally {
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void refusesBodyOverMaxDownloadWithAndWithoutContentLength() throws Exception {
        byte[] elevenBytes = new byte[11];
        server.createContext("/known", exchange -> {
            exchange.sendResponseHeaders(200, elevenBytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(elevenBytes);
            }
        });
        server.createContext("/chunked", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(elevenBytes);
            }
        });

        UrlSettings tinyLimit = new UrlSettings(
                10L, Duration.ofSeconds(2), Duration.ofSeconds(2), 3, 8, 2, Duration.ofSeconds(5), Set.of(), Set.of());
        UrlFetcher fetcher = createLoopbackFetcher(tinyLimit);

        try {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/known"), null, null))
                    .isInstanceOf(SourceRefusedException.class);
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/chunked"), null, null))
                    .isInstanceOf(SourceRefusedException.class);
        } finally {
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void refusesContentEncodedResponseAndNon200Status() throws Exception {
        byte[] body = "abc".getBytes(StandardCharsets.UTF_8);
        server.createContext("/gzip", exchange -> {
            exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        UrlFetcher fetcher = createLoopbackFetcher(UrlSettings.defaults());

        try {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/gzip"), null, null))
                    .isInstanceOf(SourceRefusedException.class);
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/missing"), null, null))
                    .isInstanceOf(SourceLoadException.class);
        } finally {
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void cancelsStalledResponseAtGlobalDeadline() throws Exception {
        var release = new CountDownLatch(1);
        server.createContext("/stall", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(new byte[] {1, 2, 3});
                out.flush();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });

        UrlSettings shortTimeout = new UrlSettings(
                UrlSettings.DEFAULT_MAX_DOWNLOAD_BYTES,
                Duration.ofMillis(200),
                Duration.ofMillis(200),
                3,
                8,
                2,
                Duration.ofSeconds(5),
                Set.of(),
                Set.of());
        UrlFetcher fetcher = createLoopbackFetcher(shortTimeout);

        try {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("http://127.0.0.1:" + port + "/stall"), null, null))
                    .isInstanceOf(SourceLoadException.class);
        } finally {
            release.countDown();
            fetcher.stop(System.nanoTime() + Duration.ofSeconds(2).toNanos());
        }
    }

    @Test
    void neverPrintsTheQueryStringOfAUrl() {
        String secret = "super-secret-token-42";
        var key = new UrlCache.Key(
                "https://cdn.example.com:8443/path/image.png?token=" + secret, RenderOptions.defaults(), 1, 1, 123L);

        assertThat(key.toString()).doesNotContain(secret);
        assertThat(key.toString()).contains("https://cdn.example.com:8443/path/image.png");
        assertThat(UrlRedactor.redact("https://cdn.example.com/a/b.png?auth=" + secret))
                .isEqualTo("https://cdn.example.com/a/b.png");
    }

    private UrlFetcher createLoopbackFetcher(UrlSettings settings) {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        var filter = new AddressFilter(host -> List.of(loopback), address -> true);
        Ticker ticker = System::nanoTime;

        return new UrlFetcher(() -> settings, filter, ioExecutor, ticker, NOOP_LOGGER);
    }

    private static final class NoopLogger implements System.Logger {
        @Override
        public String getName() {
            return "test";
        }

        @Override
        public boolean isLoggable(Level level) {
            return false;
        }

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String msg, Throwable thrown) {}

        @Override
        public void log(Level level, java.util.ResourceBundle bundle, String format, Object... params) {}
    }
}
