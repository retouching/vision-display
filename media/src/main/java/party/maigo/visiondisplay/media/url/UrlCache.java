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

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.provider.IndexedFrame;

/**
 * Byte-bounded LRU cache of decoded URL frames, HTTP validators ({@code ETag}, {@code Last-Modified}) and SHA-256
 * hashes of raw response bytes (P4, P9, S11).
 *
 * <p>Thread-safe: all mutable state ({@code entries}, {@code currentBytes}) is guarded by {@code lock}.
 */
final class UrlCache {
    /**
     * Cache key uniquely identifying a resolved URL image, target screen dimensions and palette.
     *
     * <p>{@link #toString()} prints the redacted URL without any query string (S11).
     *
     * @param url the full resolved URL string
     * @param options fit, dithering and alpha options
     * @param columns screen width in maps
     * @param rows screen height in maps
     * @param paletteHash palette hash
     */
    record Key(String url, RenderOptions options, int columns, int rows, long paletteHash) {
        /** Validates non-null components. */
        Key {
            Objects.requireNonNull(url, "url");
            Objects.requireNonNull(options, "options");
        }

        @Override
        public String toString() {
            return "Key[url="
                    + UrlRedactor.redact(url)
                    + ", options="
                    + options
                    + ", columns="
                    + columns
                    + ", rows="
                    + rows
                    + ", paletteHash="
                    + paletteHash
                    + "]";
        }
    }

    /**
     * Immutable cached frame paired with HTTP validators and raw-body SHA-256 digest.
     *
     * <p>The {@code contentHash} array is owned by this entry and never modified after construction.
     */
    static final class Entry {
        private final IndexedFrame frame;
        private final @Nullable String etag;
        private final @Nullable String lastModified;
        private final byte[] contentHash;

        Entry(IndexedFrame frame, @Nullable String etag, @Nullable String lastModified, byte[] contentHash) {
            this.frame = Objects.requireNonNull(frame, "frame");
            this.etag = etag;
            this.lastModified = lastModified;
            this.contentHash = Objects.requireNonNull(contentHash, "contentHash");
        }

        IndexedFrame frame() {
            return frame;
        }

        @Nullable String etag() {
            return etag;
        }

        @Nullable String lastModified() {
            return lastModified;
        }

        boolean matchesHash(byte[] candidate) {
            return Arrays.equals(contentHash, candidate);
        }

        Entry withValidators(@Nullable String newEtag, @Nullable String newLastModified) {
            return new Entry(
                    frame,
                    newEtag != null ? newEtag : etag,
                    newLastModified != null ? newLastModified : lastModified,
                    contentHash);
        }

        long sizeBytes() {
            return frame.pixels().length;
        }
    }

    private final long maxBytes;
    private final MemoryBudget totalBudget;
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final LinkedHashMap<Key, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    @GuardedBy("lock") private long currentBytes;

    /**
     * Creates a URL cache bounded to {@code maxBytes} of decoded frame pixels.
     *
     * @param maxBytes maximum byte budget ({@code >= 1})
     */
    UrlCache(long maxBytes) {
        this(maxBytes, new MemoryBudget(maxBytes));
    }

    /**
     * Creates a URL cache bounded to {@code maxBytes} and accounted against the unified S17 {@code totalBudget}.
     *
     * @param maxBytes maximum per-cache byte budget ({@code >= 1})
     * @param totalBudget unified S17 memory budget
     */
    UrlCache(long maxBytes, MemoryBudget totalBudget) {
        if (maxBytes < 1L) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }

        this.maxBytes = maxBytes;
        this.totalBudget = Objects.requireNonNull(totalBudget, "totalBudget");
    }

    @Nullable Entry lookup(Key key) {
        Objects.requireNonNull(key, "key");

        lock.lock();
        try {
            return entries.get(key);
        } finally {
            lock.unlock();
        }
    }

    void put(Key key, Entry entry) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(entry, "entry");

        long entrySize = entry.sizeBytes();
        if (entrySize > maxBytes) {
            return;
        }

        lock.lock();
        try {
            Entry previous = entries.remove(key);
            if (previous != null) {
                long prevBytes = previous.sizeBytes();
                currentBytes -= prevBytes;
                totalBudget.release(prevBytes);
            }

            while (currentBytes + entrySize > maxBytes && evictOneLocked()) {
                // Evict least-recently-used entries until within per-cache cap.
            }

            while (!totalBudget.tryAcquire(entrySize)) {
                if (!evictOneLocked()) {
                    return;
                }
            }

            entries.put(key, entry);
            currentBytes += entrySize;
        } finally {
            lock.unlock();
        }
    }

    /** Clears all cached entries and resets the byte counter to zero. */
    void clear() {
        lock.lock();
        try {
            entries.clear();
            long released = currentBytes;
            currentBytes = 0L;
            totalBudget.release(released);
        } finally {
            lock.unlock();
        }
    }

    @GuardedBy("lock") private boolean evictOneLocked() {
        Iterator<Map.Entry<Key, Entry>> iterator = entries.entrySet().iterator();
        if (!iterator.hasNext()) {
            return false;
        }

        Map.Entry<Key, Entry> eldest = iterator.next();
        long evictedBytes = eldest.getValue().sizeBytes();
        currentBytes -= evictedBytes;
        iterator.remove();
        totalBudget.release(evictedBytes);

        return true;
    }
}
