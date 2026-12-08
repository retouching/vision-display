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

package party.maigo.visiondisplay.media.file;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.nio.file.Path;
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
 * Byte-bounded LRU cache of decoded {@link IndexedFrame} instances shared across screens (P4, P9, S17).
 *
 * <p>Eviction order is least-recently-used. Evicting an entry removes only the cache's reference: any active
 * {@link StaticImageProvider} that already received the {@link IndexedFrame} continues to serve it safely.
 *
 * <p>Thread-safe: all mutable state ({@code entries} and {@code usedBytes}) is guarded by {@code lock}, and every
 * cached byte is accounted against the shared {@link MemoryBudget}.
 */
final class FrameCache {
    private final long maxBytes;
    private final MemoryBudget totalBudget;
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final LinkedHashMap<Key, IndexedFrame> entries = new LinkedHashMap<>(16, 0.75f, true);

    @GuardedBy("lock") private long usedBytes;

    FrameCache(long maxBytes) {
        this(maxBytes, new MemoryBudget(maxBytes));
    }

    FrameCache(long maxBytes, MemoryBudget totalBudget) {
        if (maxBytes < 1L) {
            throw new IllegalArgumentException("maxBytes must be positive: " + maxBytes);
        }

        this.maxBytes = maxBytes;
        this.totalBudget = Objects.requireNonNull(totalBudget, "totalBudget");
    }

    @Nullable IndexedFrame lookup(Key key) {
        Objects.requireNonNull(key, "key");

        lock.lock();
        try {
            return entries.get(key);
        } finally {
            lock.unlock();
        }
    }

    void put(Key key, IndexedFrame frame) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(frame, "frame");

        long frameBytes = frame.pixels().length;
        if (frameBytes > maxBytes) {
            return;
        }

        lock.lock();
        try {
            IndexedFrame previous = entries.remove(key);
            if (previous != null) {
                long prevBytes = previous.pixels().length;
                usedBytes -= prevBytes;
                totalBudget.release(prevBytes);
            }

            while (usedBytes + frameBytes > maxBytes && evictOneLocked()) {
                // Evict least-recently-used entries until within per-cache cap.
            }

            while (!totalBudget.tryAcquire(frameBytes)) {
                if (!evictOneLocked()) {
                    return;
                }
            }

            entries.put(key, frame);
            usedBytes += frameBytes;
        } finally {
            lock.unlock();
        }
    }

    long usedBytes() {
        lock.lock();
        try {
            return usedBytes;
        } finally {
            lock.unlock();
        }
    }

    void clear() {
        lock.lock();
        try {
            entries.clear();
            long released = usedBytes;
            usedBytes = 0L;
            totalBudget.release(released);
        } finally {
            lock.unlock();
        }
    }

    @GuardedBy("lock") private boolean evictOneLocked() {
        Iterator<Map.Entry<Key, IndexedFrame>> iterator = entries.entrySet().iterator();
        if (!iterator.hasNext()) {
            return false;
        }

        Map.Entry<Key, IndexedFrame> oldest = iterator.next();
        long evictedBytes = oldest.getValue().pixels().length;
        usedBytes -= evictedBytes;
        iterator.remove();
        totalBudget.release(evictedBytes);

        return true;
    }

    record Key(Path file, RenderOptions options, int columns, int rows, long paletteHash) {
        Key {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(options, "options");
        }
    }
}
