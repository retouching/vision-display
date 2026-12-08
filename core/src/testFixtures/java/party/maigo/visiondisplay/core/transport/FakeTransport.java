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

package party.maigo.visiondisplay.core.transport;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.viewer.ByteBudget;

/**
 * In-memory fake of {@link Transport} that records spawned frames, destroyed frames, prepared batches and sent patches.
 *
 * <p>Thread-safe: internal state is guarded by {@link #lock}.
 */
public final class FakeTransport implements Transport {
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final Set<UUID> unwritable = new HashSet<>();

    @GuardedBy("lock") private final Map<UUID, List<ScreenLayout>> spawned = new HashMap<>();

    @GuardedBy("lock") private final Map<UUID, List<ScreenLayout>> destroyed = new HashMap<>();

    @GuardedBy("lock") private final Map<UUID, List<List<MapPatch>>> sentBundles = new HashMap<>();

    private final AtomicInteger prepareCalls = new AtomicInteger();
    private final AtomicInteger openPrepared = new AtomicInteger();

    /** Creates a fake transport where every viewer is writable by default. */
    public FakeTransport() {}

    /**
     * Marks {@code viewer} as writable so {@link #isWritable(UUID)} returns {@code true}.
     *
     * @param viewer the viewer id
     */
    public void markWritable(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            unwritable.remove(viewer);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Marks {@code viewer} as unwritable so {@link #isWritable(UUID)} returns {@code false} (simulating backpressure).
     *
     * @param viewer the viewer id
     */
    public void markUnwritable(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            unwritable.add(viewer);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void spawnItemFrames(UUID viewer, ScreenLayout layout) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(layout, "layout");

        lock.lock();
        try {
            spawned.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(layout);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void destroyItemFrames(UUID viewer, ScreenLayout layout) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(layout, "layout");

        lock.lock();
        try {
            destroyed.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(layout);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean isWritable(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            return !unwritable.contains(viewer);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public PreparedPatches prepare(List<MapPatch> patches) {
        Objects.requireNonNull(patches, "patches");
        prepareCalls.incrementAndGet();
        openPrepared.incrementAndGet();

        return new FakePreparedPatches(List.copyOf(patches), openPrepared);
    }

    @Override
    public int send(UUID viewer, PreparedPatches prepared, int from, int count) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(prepared, "prepared");

        FakePreparedPatches fake = (FakePreparedPatches) prepared;
        if (fake.isClosed()) {
            throw new IllegalStateException("PreparedPatches already closed");
        }
        if (from < 0 || count < 0 || from + count > fake.patches().size()) {
            throw new IllegalArgumentException("invalid slice: from=" + from + ", count=" + count + ", size="
                    + fake.patches().size());
        }

        List<MapPatch> slice = List.copyOf(fake.patches().subList(from, from + count));
        int bytes = 0;

        for (MapPatch patch : slice) {
            bytes += ByteBudget.costOf(patch);
        }

        lock.lock();
        try {
            sentBundles.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(slice);
        } finally {
            lock.unlock();
        }

        return bytes;
    }

    /**
     * Returns all layouts spawned for {@code viewer}, in order.
     *
     * @param viewer the viewer id
     * @return an immutable snapshot of spawned layouts
     */
    public List<ScreenLayout> spawnedFor(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            List<ScreenLayout> list = spawned.get(viewer);
            return list == null ? List.of() : List.copyOf(list);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all layouts destroyed for {@code viewer}, in order.
     *
     * @param viewer the viewer id
     * @return an immutable snapshot of destroyed layouts
     */
    public List<ScreenLayout> destroyedFor(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            List<ScreenLayout> list = destroyed.get(viewer);
            return list == null ? List.of() : List.copyOf(list);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all patch bundles sent to {@code viewer}, in order.
     *
     * @param viewer the viewer id
     * @return an immutable snapshot of sent bundles
     */
    public List<List<MapPatch>> sentBundlesFor(UUID viewer) {
        Objects.requireNonNull(viewer, "viewer");

        lock.lock();
        try {
            List<List<MapPatch>> list = sentBundles.get(viewer);
            return list == null ? List.of() : List.copyOf(list);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all patches sent to {@code viewer} flattened in send order.
     *
     * @param viewer the viewer id
     * @return an immutable snapshot of sent patches
     */
    public List<MapPatch> sentPatchesFor(UUID viewer) {
        List<MapPatch> flat = new ArrayList<>();

        for (List<MapPatch> bundle : sentBundlesFor(viewer)) {
            flat.addAll(bundle);
        }

        return List.copyOf(flat);
    }

    /**
     * Returns the total number of {@link #prepare(List)} calls recorded.
     *
     * @return the prepare call count
     */
    public int prepareCount() {
        return prepareCalls.get();
    }

    /**
     * Returns the number of {@link PreparedPatches} instances that have not been closed yet.
     *
     * @return the unclosed prepared batch count
     */
    public int openPreparedCount() {
        return openPrepared.get();
    }

    /** Clears recorded bundles and prepare counters without changing writability. */
    public void clearSent() {
        lock.lock();
        try {
            sentBundles.clear();
            prepareCalls.set(0);
        } finally {
            lock.unlock();
        }
    }

    private static final class FakePreparedPatches implements PreparedPatches {
        private final List<MapPatch> patches;
        private final AtomicInteger openCounter;
        private volatile boolean closed;

        private FakePreparedPatches(List<MapPatch> patches, AtomicInteger openCounter) {
            this.patches = patches;
            this.openCounter = openCounter;
        }

        private List<MapPatch> patches() {
            return patches;
        }

        private boolean isClosed() {
            return closed;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                openCounter.decrementAndGet();
            }
        }
    }
}
