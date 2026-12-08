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

import java.net.IDN;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable URL download limits, ceilings and exact host allow-lists (L15, S15, S16).
 *
 * @param maxDownloadBytes maximum response body size in bytes ({@code 1..33_554_432})
 * @param connectTimeout maximum TCP/TLS connect duration ({@code 1ms..30s})
 * @param timeout maximum total download duration across all hops, headers and body ({@code 1ms..60s})
 * @param maxRedirects maximum redirect hops followed manually ({@code 1..10})
 * @param maxConcurrent maximum simultaneous downloads across all hosts ({@code 1..32})
 * @param maxConcurrentPerHost maximum simultaneous downloads per host ({@code 1..8})
 * @param minRefresh minimum periodic refresh interval ({@code 1ms..3600s})
 * @param allowedHosts exact lower-case ASCII IDN public host allow-list (empty allows any public host)
 * @param allowedInternalHosts exact lower-case ASCII IDN internal host allow-list lifting S2 for those hosts alone
 */
public record UrlSettings(
        long maxDownloadBytes,
        Duration connectTimeout,
        Duration timeout,
        int maxRedirects,
        int maxConcurrent,
        int maxConcurrentPerHost,
        Duration minRefresh,
        Set<String> allowedHosts,
        Set<String> allowedInternalHosts) {
    /** Default maximum download size (8 MiB). */
    public static final long DEFAULT_MAX_DOWNLOAD_BYTES = 8L * 1024 * 1024;

    /** Hard ceiling for {@code url.max-download} (32 MiB). */
    public static final long MAX_DOWNLOAD_CEILING = 32L * 1024 * 1024;

    /** Default connect timeout (5 seconds). */
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /** Hard ceiling for {@code url.connect-timeout} (30 seconds). */
    public static final Duration CONNECT_TIMEOUT_CEILING = Duration.ofSeconds(30);

    /** Default total download timeout (10 seconds). */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    /** Hard ceiling for {@code url.timeout} (60 seconds). */
    public static final Duration TIMEOUT_CEILING = Duration.ofSeconds(60);

    /** Default maximum redirect hops. */
    public static final int DEFAULT_MAX_REDIRECTS = 3;

    /** Hard ceiling for {@code url.max-redirects}. */
    public static final int MAX_REDIRECTS_CEILING = 10;

    /** Default maximum simultaneous downloads in total. */
    public static final int DEFAULT_MAX_CONCURRENT = 8;

    /** Hard ceiling for {@code url.max-concurrent}. */
    public static final int MAX_CONCURRENT_CEILING = 32;

    /** Default maximum simultaneous downloads per host. */
    public static final int DEFAULT_MAX_CONCURRENT_PER_HOST = 2;

    /** Hard ceiling for {@code url.max-concurrent-per-host}. */
    public static final int MAX_CONCURRENT_PER_HOST_CEILING = 8;

    /** Default minimum refresh interval (5 seconds). */
    public static final Duration DEFAULT_MIN_REFRESH = Duration.ofSeconds(5);

    /** Hard ceiling for {@code url.min-refresh} (3600 seconds / 1 hour). */
    public static final Duration MIN_REFRESH_CEILING = Duration.ofHours(1);

    /** Validates every limit against its positive lower bound and hard ceiling, and normalises host lists. */
    public UrlSettings {
        Objects.requireNonNull(connectTimeout, "connectTimeout");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(minRefresh, "minRefresh");
        Objects.requireNonNull(allowedHosts, "allowedHosts");
        Objects.requireNonNull(allowedInternalHosts, "allowedInternalHosts");

        requireRange("maxDownloadBytes", maxDownloadBytes, 1L, MAX_DOWNLOAD_CEILING);
        requireDuration("connectTimeout", connectTimeout, CONNECT_TIMEOUT_CEILING);
        requireDuration("timeout", timeout, TIMEOUT_CEILING);
        requireRange("maxRedirects", maxRedirects, 1L, MAX_REDIRECTS_CEILING);
        requireRange("maxConcurrent", maxConcurrent, 1L, MAX_CONCURRENT_CEILING);
        requireRange("maxConcurrentPerHost", maxConcurrentPerHost, 1L, MAX_CONCURRENT_PER_HOST_CEILING);
        requireDuration("minRefresh", minRefresh, MIN_REFRESH_CEILING);

        allowedHosts = normalizeHostSet(allowedHosts);
        allowedInternalHosts = normalizeHostSet(allowedInternalHosts);
    }

    /**
     * Returns the default URL settings.
     *
     * @return default settings
     */
    public static UrlSettings defaults() {
        return new UrlSettings(
                DEFAULT_MAX_DOWNLOAD_BYTES,
                DEFAULT_CONNECT_TIMEOUT,
                DEFAULT_TIMEOUT,
                DEFAULT_MAX_REDIRECTS,
                DEFAULT_MAX_CONCURRENT,
                DEFAULT_MAX_CONCURRENT_PER_HOST,
                DEFAULT_MIN_REFRESH,
                Set.of(),
                Set.of());
    }

    /**
     * Normalises a host name for exact S16 comparison: strips a single trailing dot, converts IDN to ASCII and lowers
     * case using {@link Locale#ROOT}. Refuses empty values, wildcards, whitespace, ports and paths.
     *
     * @param host the raw host entry
     * @return the normalised lower-case ASCII host name
     * @throws IllegalArgumentException if {@code host} is not a valid exact host name
     */
    public static String normalizeHost(String host) {
        Objects.requireNonNull(host, "host");
        String trimmed = host.trim();

        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("host must not be empty");
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        if (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty() || containsDisallowedHostChar(trimmed)) {
            throw new IllegalArgumentException("invalid host entry: " + host);
        }

        String ascii = IDN.toASCII(trimmed).toLowerCase(Locale.ROOT);
        if (ascii.isEmpty() || containsDisallowedHostChar(ascii)) {
            throw new IllegalArgumentException("invalid host entry: " + host);
        }

        return ascii;
    }

    private static Set<String> normalizeHostSet(Set<String> hosts) {
        if (hosts.isEmpty()) {
            return Set.of();
        }

        Set<String> normalized = new LinkedHashSet<>(hosts.size());
        for (String host : hosts) {
            normalized.add(normalizeHost(host));
        }

        return Set.copyOf(normalized);
    }

    private static boolean containsDisallowedHostChar(String value) {
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current <= 0x20
                    || current == '*'
                    || current == '/'
                    || current == '\\'
                    || current == '?'
                    || current == '#'
                    || current == '@'
                    || current == ':') {
                return true;
            }
        }

        return false;
    }

    private static void requireRange(String name, long value, long min, long max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " must be in [" + min + ", " + max + "], found " + value);
        }
    }

    private static void requireDuration(String name, Duration value, Duration ceiling) {
        if (value.isZero() || value.isNegative() || value.compareTo(ceiling) > 0) {
            throw new IllegalArgumentException(name + " must be positive and at most " + ceiling + ", found " + value);
        }
    }
}
