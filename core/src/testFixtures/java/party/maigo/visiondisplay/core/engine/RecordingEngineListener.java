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

package party.maigo.visiondisplay.core.engine;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Thread-safe fake of {@link EngineListener} that records all callbacks for assertions.
 *
 * <p>Internal lists are guarded by {@link #lock}.
 */
public final class RecordingEngineListener implements EngineListener {
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final List<ViewerEvent> enters = new ArrayList<>();

    @GuardedBy("lock") private final List<ViewerEvent> leaves = new ArrayList<>();

    @GuardedBy("lock") private final List<SourceErrorEvent> errors = new ArrayList<>();

    @GuardedBy("lock") private final List<String> playbackEnds = new ArrayList<>();

    /** Creates an empty recording listener. */
    public RecordingEngineListener() {}

    @Override
    public void onViewerEnter(String screenId, UUID viewerId) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(viewerId, "viewerId");

        lock.lock();
        try {
            enters.add(new ViewerEvent(screenId, viewerId));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onViewerLeave(String screenId, UUID viewerId) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(viewerId, "viewerId");

        lock.lock();
        try {
            leaves.add(new ViewerEvent(screenId, viewerId));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onSourceError(String screenId, ContentSource source, RuntimeException failure) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(failure, "failure");

        lock.lock();
        try {
            errors.add(new SourceErrorEvent(screenId, source, failure));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onPlaybackEnd(String screenId) {
        Objects.requireNonNull(screenId, "screenId");

        lock.lock();
        try {
            playbackEnds.add(screenId);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all recorded viewer-enter events.
     *
     * @return an immutable snapshot
     */
    public List<ViewerEvent> enters() {
        lock.lock();
        try {
            return List.copyOf(enters);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all recorded viewer-leave events.
     *
     * @return an immutable snapshot
     */
    public List<ViewerEvent> leaves() {
        lock.lock();
        try {
            return List.copyOf(leaves);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all recorded source-error events.
     *
     * @return an immutable snapshot
     */
    public List<SourceErrorEvent> errors() {
        lock.lock();
        try {
            return List.copyOf(errors);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns all screen ids for which playback ended.
     *
     * @return an immutable snapshot
     */
    public List<String> playbackEnds() {
        lock.lock();
        try {
            return List.copyOf(playbackEnds);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Recorded viewer enter or leave callback.
     *
     * @param screenId the screen identifier
     * @param viewerId the viewer unique id
     */
    public record ViewerEvent(String screenId, UUID viewerId) {}

    /**
     * Recorded source error callback.
     *
     * @param screenId the screen identifier
     * @param source the failing source
     * @param failure the failure exception
     */
    public record SourceErrorEvent(String screenId, ContentSource source, RuntimeException failure) {}
}
