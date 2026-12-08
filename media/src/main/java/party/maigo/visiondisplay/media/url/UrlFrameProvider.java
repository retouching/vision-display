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
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.schedule.Cancellable;

/**
 * {@link PushedFrameProvider} for a resolved URL source supporting viewer-gated periodic refresh (P11),
 * {@code url.min-refresh} clamping, conditional revalidation (no frame emitted on {@code 304} or identical bytes) and
 * exponential backoff on repeated failures.
 *
 * <p>{@link #toString()} prints the redacted URL without any query string (S11). Thread-safe: all mutable state
 * ({@code receiver}, {@code activeViewers}, {@code closed}, {@code refreshInFlight}, {@code consecutiveFailures},
 * {@code scheduledRefresh}) is guarded by {@code lock}.
 */
final class UrlFrameProvider implements PushedFrameProvider {
    private static final int MAX_BACKOFF_SHIFT = 6;
    private static final Duration MAX_BACKOFF_FLOOR = Duration.ofHours(1);

    private final UrlResolver resolver;
    private final UrlCache.Key key;
    private final URI uri;
    private final String redactedUrl;
    private final MapPalette palette;
    private final Duration requestedRefresh;
    private final IndexedFrame initialFrame;
    private final ReentrantLock lock = new ReentrantLock();
    private @Nullable FrameReceiver receiver;
    private boolean activeViewers;
    private boolean closed;
    private boolean refreshInFlight;
    private int consecutiveFailures;
    private @Nullable Cancellable scheduledRefresh;

    UrlFrameProvider(
            UrlResolver resolver,
            UrlCache.Key key,
            URI uri,
            MapPalette palette,
            Duration requestedRefresh,
            IndexedFrame initialFrame) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.key = Objects.requireNonNull(key, "key");
        this.uri = Objects.requireNonNull(uri, "uri");
        this.redactedUrl = UrlRedactor.redact(uri);
        this.palette = Objects.requireNonNull(palette, "palette");
        this.requestedRefresh = Objects.requireNonNull(requestedRefresh, "requestedRefresh");
        this.initialFrame = Objects.requireNonNull(initialFrame, "initialFrame");
    }

    @Override
    public void start(FrameReceiver receiver) {
        Objects.requireNonNull(receiver, "receiver");

        boolean shouldSubmit;
        lock.lock();
        try {
            if (closed) {
                return;
            }
            this.receiver = receiver;
            this.activeViewers = true;
            shouldSubmit = true;
            scheduleNextLocked(effectiveRefreshDelay());
        } finally {
            lock.unlock();
        }

        if (shouldSubmit) {
            receiver.submit(initialFrame);
        }
    }

    @Override
    public void onActiveViewers() {
        lock.lock();
        try {
            if (closed || activeViewers) {
                return;
            }

            activeViewers = true;
            if (!refreshInFlight) {
                scheduleNextLocked(backoffDelayLocked());
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onNoViewers() {
        lock.lock();
        try {
            activeViewers = false;
            cancelScheduledLocked();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void refresh() {
        triggerRefresh();
    }

    @Override
    public void close() {
        lock.lock();
        try {
            closed = true;
            activeViewers = false;
            receiver = null;
            cancelScheduledLocked();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public String toString() {
        return "UrlFrameProvider[url=" + redactedUrl + ", refresh=" + requestedRefresh + "]";
    }

    private void triggerRefresh() {
        lock.lock();
        try {
            if (closed || refreshInFlight || receiver == null) {
                return;
            }

            cancelScheduledLocked();
            refreshInFlight = true;
        } finally {
            lock.unlock();
        }

        java.util.concurrent.CompletableFuture<UrlResolver.RefreshOutcome> ignored =
                resolver.refreshAsync(key, uri, palette).whenComplete(this::onRefreshFinished);
    }

    private void onRefreshFinished(UrlResolver.@Nullable RefreshOutcome outcome, @Nullable Throwable failure) {
        FrameReceiver target;
        RuntimeException translatedFailure = null;
        IndexedFrame updatedFrame = null;

        lock.lock();
        try {
            refreshInFlight = false;
            if (closed || receiver == null) {
                return;
            }

            target = receiver;
            if (failure != null) {
                consecutiveFailures++;
                translatedFailure = UrlResolver.translateFailure(failure);
            } else {
                consecutiveFailures = 0;
                if (outcome != null && outcome.changed()) {
                    updatedFrame = outcome.frame();
                }
            }

            if (activeViewers) {
                scheduleNextLocked(backoffDelayLocked());
            }
        } finally {
            lock.unlock();
        }

        if (translatedFailure != null) {
            target.fail(translatedFailure);
        } else if (updatedFrame != null) {
            target.submit(updatedFrame);
        }
    }

    private void scheduleNextLocked(Duration delay) {
        if (closed || !activeViewers || requestedRefresh.isZero()) {
            return;
        }

        cancelScheduledLocked();
        scheduledRefresh = resolver.scheduleRefresh(this::triggerRefresh, delay);
    }

    private void cancelScheduledLocked() {
        if (scheduledRefresh != null) {
            scheduledRefresh.cancel();
            scheduledRefresh = null;
        }
    }

    private Duration backoffDelayLocked() {
        Duration base = effectiveRefreshDelay();
        if (consecutiveFailures <= 0) {
            return base;
        }

        int shift = Math.min(consecutiveFailures, MAX_BACKOFF_SHIFT);
        long multiplier = 1L << shift;
        Duration ceiling = base.compareTo(MAX_BACKOFF_FLOOR) > 0 ? base : MAX_BACKOFF_FLOOR;

        try {
            long scaledNanos = Math.multiplyExact(base.toNanos(), multiplier);
            Duration scaled = Duration.ofNanos(scaledNanos);

            return scaled.compareTo(ceiling) > 0 ? ceiling : scaled;
        } catch (ArithmeticException overflow) {
            return ceiling;
        }
    }

    private Duration effectiveRefreshDelay() {
        Duration minRefresh = resolver.settings().minRefresh();

        return requestedRefresh.compareTo(minRefresh) < 0 ? minRefresh : requestedRefresh;
    }
}
