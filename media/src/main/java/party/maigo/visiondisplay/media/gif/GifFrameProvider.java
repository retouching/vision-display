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

package party.maigo.visiondisplay.media.gif;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import party.maigo.visiondisplay.core.provider.PulledFrameProvider;

/**
 * {@link PulledFrameProvider} replaying a delta-stored {@link DecodedGif} without pixel comparisons, allocations or
 * blocking on the broadcast thread (P15, P17).
 *
 * <p>Thread-safe: mutable playback fields ({@code currentFrame}, {@code looping}, {@code ended}, {@code closed}) are
 * guarded by {@link #lock}.
 */
public final class GifFrameProvider implements PulledFrameProvider {
    private final DecodedGif gif;
    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private int currentFrame = -1;

    @GuardedBy("lock") private boolean looping = true;

    @GuardedBy("lock") private boolean ended;

    @GuardedBy("lock") private boolean closed;

    /**
     * Creates a provider for {@code gif}, defaulting to looping playback.
     *
     * @param gif the decoded delta-stored GIF whose memory budget ownership transfers to this provider
     */
    public GifFrameProvider(DecodedGif gif) {
        this.gif = Objects.requireNonNull(gif, "gif");
    }

    @Override
    public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
        lock.lock();
        try {
            if (closed) {
                return true;
            }

            long duration = gif.durationNanos();
            long clampedPos = Math.max(0L, positionNanos);
            int targetFrame;
            boolean reachedEnd = false;

            if (duration <= 0L) {
                targetFrame = 0;
            } else if (clampedPos >= duration) {
                if (looping) {
                    targetFrame = gif.frameIndexAt(clampedPos % duration);
                } else {
                    targetFrame = gif.frameCount() - 1;
                    reachedEnd = true;
                }
            } else {
                targetFrame = gif.frameIndexAt(clampedPos);
            }

            if (currentFrame == -1) {
                for (int i = 0; i <= targetFrame; i++) {
                    gif.applyFrame(i, canvas, dirty);
                }
                currentFrame = targetFrame;
            } else if (targetFrame > currentFrame) {
                for (int i = currentFrame + 1; i <= targetFrame; i++) {
                    gif.applyFrame(i, canvas, dirty);
                }
                currentFrame = targetFrame;
            } else if (targetFrame < currentFrame) {
                for (int i = currentFrame + 1; i < gif.frameCount(); i++) {
                    gif.applyFrame(i, canvas, dirty);
                }
                gif.applyWrapToZero(canvas, dirty);
                for (int i = 1; i <= targetFrame; i++) {
                    gif.applyFrame(i, canvas, dirty);
                }
                currentFrame = targetFrame;
            }

            if (reachedEnd) {
                ended = true;
            }

            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public long nextFrameDelayNanos(long positionNanos) {
        lock.lock();
        try {
            if (ended || closed || gif.durationNanos() <= 0L) {
                return Long.MAX_VALUE;
            }

            long pos = Math.max(0L, positionNanos);
            long duration = gif.durationNanos();
            long inLoop = looping ? (pos % duration) : Math.min(pos, duration);
            int frame = gif.frameIndexAt(inLoop);
            long delay = gif.frameEndNanos(frame) - inLoop;

            return Math.max(0L, delay);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public boolean isEnded() {
        lock.lock();
        try {
            return ended;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public long durationNanos() {
        return gif.durationNanos();
    }

    @Override
    public boolean isLooping() {
        lock.lock();
        try {
            return looping;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void setLooping(boolean looping) {
        lock.lock();
        try {
            this.looping = looping;
            if (looping) {
                this.ended = false;
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void seek(long positionNanos) {
        lock.lock();
        try {
            currentFrame = -1;
            ended = false;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
        } finally {
            lock.unlock();
        }

        gif.release();
    }
}
