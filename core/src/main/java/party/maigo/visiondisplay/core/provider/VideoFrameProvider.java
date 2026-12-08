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

package party.maigo.visiondisplay.core.provider;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.format.VfFrame;
import party.maigo.visiondisplay.core.format.VfHeader;
import party.maigo.visiondisplay.core.format.VfReader;

/**
 * {@link PulledFrameProvider} backed by a {@link VfReader} with bounded off-thread read-ahead on the video pool
 * (P4, P11, P13, P15, P19).
 *
 * <p>Bounded memory per open video: the {@link VfReader} footprint (up to 8 MiB zstd window + 64 KiB read buffer) plus
 * {@link #READ_AHEAD_FRAMES} pre-allocated delta slots ({@code 4 * mapCount * 16384} bytes) and one seek-reconstruction
 * canvas ({@code mapCount * 16384} bytes).
 *
 * <p>Thread-safe: {@link #advance(long, byte[], long[])} runs on the broadcast thread without blocking or performing
 * file I/O; all reading and zstd decompression runs on the video pool with at most one task queued per provider (P15).
 * Mutable ring-buffer and playback fields ({@code slots}, {@code readHead}, {@code writeHead}, {@code bufferedCount},
 * {@code viewersActive}, {@code looping}, {@code ended}, {@code closed}, {@code taskScheduled},
 * {@code pendingSeekFrame}, {@code lastAppliedFrame}, {@code asyncFailure}) are guarded by {@link #lock};
 * {@code seekCanvasScratch} is confined to the single video pool task running {@code fillLoop()}.
 */
public final class VideoFrameProvider implements PulledFrameProvider {
    /** Number of pre-allocated decoded delta slots kept ahead of playback (P4, P15, P19). */
    public static final int READ_AHEAD_FRAMES = 4;

    private final VfReader reader;
    private final VfHeader header;
    private final Executor videoExecutor;
    private final System.Logger logger;
    private final int mapCount;
    private final int frameBytes;
    private final long durationNanos;

    private final ReentrantLock lock = new ReentrantLock();

    @GuardedBy("lock") private final Slot[] slots;

    @GuardedBy("lock") private int readHead;

    @GuardedBy("lock") private int writeHead;

    @GuardedBy("lock") private int bufferedCount;

    @GuardedBy("lock") private boolean viewersActive = true;

    @GuardedBy("lock") private boolean looping;

    @GuardedBy("lock") private boolean ended;

    @GuardedBy("lock") private boolean closed;

    @GuardedBy("lock") private boolean taskScheduled;

    @GuardedBy("lock") private int pendingSeekFrame = -1;

    @GuardedBy("lock") private int lastAppliedFrame = -1;

    @GuardedBy("lock") private @Nullable RuntimeException asyncFailure;

    private final byte[] seekCanvasScratch;

    private VideoFrameProvider(VfReader reader, Executor videoExecutor, System.Logger logger) {
        this.reader = reader;
        this.header = reader.header();
        this.videoExecutor = videoExecutor;
        this.logger = logger;
        this.mapCount = header.mapCount();
        this.frameBytes = Math.multiplyExact(mapCount, Canvas.MAP_BYTES);
        this.durationNanos = header.durationNanos();
        this.looping = header.loopRecommended();
        this.seekCanvasScratch = new byte[frameBytes];
        this.slots = new Slot[READ_AHEAD_FRAMES];

        for (int i = 0; i < READ_AHEAD_FRAMES; i++) {
            this.slots[i] = new Slot(mapCount, frameBytes);
        }

        scheduleRefillIfNeeded();
    }

    /**
     * Opens a {@code .vf} file and prepares read-ahead decoding on {@code videoExecutor}.
     *
     * @param file path to the {@code .vf} file
     * @param palette active map palette
     * @param videoExecutor bounded video pool executor
     * @param logger injected logger
     * @return the new video frame provider
     * @throws InvalidVfException if the file cannot be opened or violates the format
     */
    public static VideoFrameProvider open(Path file, MapPalette palette, Executor videoExecutor, System.Logger logger) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(palette, "palette");
        Objects.requireNonNull(videoExecutor, "videoExecutor");
        Objects.requireNonNull(logger, "logger");

        VfReader reader = VfReader.open(file, palette);

        return new VideoFrameProvider(reader, videoExecutor, logger);
    }

    /**
     * Wraps an already-opened {@link VfReader}.
     *
     * @param reader validated reader whose ownership transfers to this provider
     * @param videoExecutor bounded video pool executor
     * @param logger injected logger
     * @return the new video frame provider
     */
    public static VideoFrameProvider of(VfReader reader, Executor videoExecutor, System.Logger logger) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(videoExecutor, "videoExecutor");
        Objects.requireNonNull(logger, "logger");

        return new VideoFrameProvider(reader, videoExecutor, logger);
    }

    @Override
    public boolean advance(long positionNanos, byte[] canvas, long[] dirty) {
        Objects.checkFromIndexSize(0, frameBytes, canvas.length);
        Objects.checkFromIndexSize(0, mapCount, dirty.length);

        long rawTarget = header.frameIndexAtNanos(Math.max(0L, positionNanos));
        boolean needRefill = false;

        lock.lock();
        try {
            if (asyncFailure != null) {
                RuntimeException failure = asyncFailure;
                asyncFailure = null;
                throw failure;
            }
            if (closed) {
                return true;
            }

            int frameCount = header.frameCount();
            int targetFrame;
            boolean reachedEnd = false;

            if (rawTarget >= frameCount) {
                if (looping) {
                    targetFrame = (int) (rawTarget % frameCount);
                } else {
                    targetFrame = frameCount - 1;
                    reachedEnd = true;
                }
            } else {
                targetFrame = (int) rawTarget;
            }

            if (pendingSeekFrame >= 0) {
                needRefill = true;
                return false;
            }

            if (lastAppliedFrame == targetFrame && (!reachedEnd || ended)) {
                if (reachedEnd) {
                    ended = true;
                }
                return true;
            }

            if (bufferedCount > 0 && slots[readHead].frameIndex != targetFrame && lastAppliedFrame > targetFrame) {
                boolean foundInQueue = false;
                for (int i = 0; i < bufferedCount; i++) {
                    if (slots[(readHead + i) % READ_AHEAD_FRAMES].frameIndex == targetFrame) {
                        foundInQueue = true;
                        break;
                    }
                }
                if (!foundInQueue) {
                    clearBufferLocked();
                    pendingSeekFrame = targetFrame;
                    needRefill = true;
                    return false;
                }
            }

            boolean appliedAny = false;
            while (bufferedCount > 0) {
                Slot head = slots[readHead];
                int slotFrame = head.frameIndex;

                if (appliedAny && lastAppliedFrame == targetFrame) {
                    break;
                }
                if (!appliedAny && slotFrame > targetFrame && lastAppliedFrame <= targetFrame) {
                    clearBufferLocked();
                    pendingSeekFrame = targetFrame;
                    needRefill = true;
                    return false;
                }

                VfFrame.applyDelta(head.masks, head.tileData, canvas, dirty);
                lastAppliedFrame = slotFrame;
                readHead = (readHead + 1) % READ_AHEAD_FRAMES;
                bufferedCount--;
                appliedAny = true;

                if (slotFrame == targetFrame) {
                    break;
                }
            }

            needRefill = bufferedCount < READ_AHEAD_FRAMES;

            if (lastAppliedFrame == targetFrame) {
                if (reachedEnd) {
                    ended = true;
                }
                return true;
            }

            return false;
        } finally {
            lock.unlock();
            if (needRefill) {
                scheduleRefillIfNeeded();
            }
        }
    }

    @Override
    public long nextFrameDelayNanos(long positionNanos) {
        lock.lock();
        try {
            if (ended || closed) {
                return Long.MAX_VALUE;
            }
        } finally {
            lock.unlock();
        }

        long currentFrame = header.frameIndexAtNanos(Math.max(0L, positionNanos));
        long nextTimestamp = header.frameTimestampNanos((int) Math.min(Integer.MAX_VALUE - 1, currentFrame + 1L));
        long delay = nextTimestamp - Math.max(0L, positionNanos);

        return Math.max(0L, delay);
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
        return durationNanos;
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

        scheduleRefillIfNeeded();
    }

    @Override
    public void onNoViewers() {
        lock.lock();
        try {
            viewersActive = false;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void onActiveViewers(long positionNanos) {
        int targetFrame = targetFrameForSeek(positionNanos);

        lock.lock();
        try {
            viewersActive = true;
            clearBufferLocked();
            pendingSeekFrame = targetFrame;
            lastAppliedFrame = -1;
        } finally {
            lock.unlock();
        }

        scheduleRefillIfNeeded();
    }

    @Override
    public void seek(long positionNanos) {
        int targetFrame = targetFrameForSeek(positionNanos);

        lock.lock();
        try {
            clearBufferLocked();
            pendingSeekFrame = targetFrame;
            lastAppliedFrame = -1;
            ended = false;
        } finally {
            lock.unlock();
        }

        scheduleRefillIfNeeded();
    }

    @Override
    public void close() {
        boolean closeReaderNow = false;

        lock.lock();
        try {
            if (closed) {
                return;
            }
            closed = true;
            clearBufferLocked();
            if (!taskScheduled) {
                closeReaderNow = true;
            }
        } finally {
            lock.unlock();
        }

        if (closeReaderNow) {
            reader.close();
        }
    }

    private int targetFrameForSeek(long positionNanos) {
        long clampedNanos = Math.max(0L, Math.min(positionNanos, durationNanos));
        long frame = header.frameIndexAtNanos(clampedNanos);

        if (frame >= header.frameCount()) {
            return header.frameCount() - 1;
        }

        return (int) frame;
    }

    private void scheduleRefillIfNeeded() {
        boolean shouldSubmit = false;

        lock.lock();
        try {
            if (!closed
                    && viewersActive
                    && asyncFailure == null
                    && !taskScheduled
                    && (pendingSeekFrame >= 0 || bufferedCount < READ_AHEAD_FRAMES)) {
                taskScheduled = true;
                shouldSubmit = true;
            }
        } finally {
            lock.unlock();
        }

        if (shouldSubmit) {
            try {
                videoExecutor.execute(this::fillLoop);
            } catch (RejectedExecutionException rejected) {
                lock.lock();
                try {
                    taskScheduled = false;
                    if (closed) {
                        reader.close();
                    }
                } finally {
                    lock.unlock();
                }
            }
        }
    }

    private void fillLoop() {
        try {
            while (true) {
                int seekTarget;
                Slot targetSlot;
                boolean isLoop;

                lock.lock();
                try {
                    if (closed || !viewersActive || asyncFailure != null) {
                        return;
                    }
                    if (bufferedCount >= READ_AHEAD_FRAMES && pendingSeekFrame < 0) {
                        return;
                    }

                    seekTarget = pendingSeekFrame;
                    if (seekTarget >= 0) {
                        clearBufferLocked();
                        pendingSeekFrame = -1;
                    }

                    targetSlot = slots[writeHead];
                    isLoop = looping;
                } finally {
                    lock.unlock();
                }

                int decodedFrameIndex;

                if (seekTarget >= 0) {
                    reader.seekToFrame(seekTarget, seekCanvasScratch);
                    Arrays.fill(targetSlot.masks, -1L);
                    System.arraycopy(seekCanvasScratch, 0, targetSlot.tileData, 0, frameBytes);
                    decodedFrameIndex = seekTarget;
                } else {
                    if (reader.nextFrameIndex() >= header.frameCount()) {
                        if (!isLoop) {
                            return;
                        }
                        reader.rewind();
                    }

                    decodedFrameIndex = reader.nextFrameIndex();
                    int changed = reader.readNextFrameInto(targetSlot.masks, targetSlot.tileData);
                    if (changed < 0) {
                        return;
                    }
                }

                lock.lock();
                try {
                    if (closed) {
                        return;
                    }
                    if (pendingSeekFrame >= 0) {
                        continue;
                    }

                    targetSlot.frameIndex = decodedFrameIndex;
                    writeHead = (writeHead + 1) % READ_AHEAD_FRAMES;
                    bufferedCount++;
                } finally {
                    lock.unlock();
                }
            }
        } catch (InvalidVfException invalid) {
            Path fileName = reader.path().getFileName();
            String safeName = sanitizeForLog(fileName != null ? fileName.toString() : "video");
            String safeMessage = sanitizeForLog(invalid.getMessage() != null ? invalid.getMessage() : "invalid format");
            logger.log(System.Logger.Level.WARNING, "Video playback failed for {0}: {1}", safeName, safeMessage);
            recordFailure(invalid);
        } catch (RuntimeException failure) {
            logger.log(System.Logger.Level.WARNING, "Unexpected error while decoding video", failure);
            recordFailure(new InvalidVfException("video decoding failed", failure));
        } finally {
            boolean closeReaderNow = false;
            boolean reschedule = false;

            lock.lock();
            try {
                taskScheduled = false;
                if (closed) {
                    closeReaderNow = true;
                } else if (viewersActive
                        && asyncFailure == null
                        && (pendingSeekFrame >= 0 || bufferedCount < READ_AHEAD_FRAMES)
                        && (reader.nextFrameIndex() < header.frameCount() || looping || pendingSeekFrame >= 0)) {
                    reschedule = true;
                }
            } finally {
                lock.unlock();
            }

            if (closeReaderNow) {
                reader.close();
            } else if (reschedule) {
                scheduleRefillIfNeeded();
            }
        }
    }

    private void recordFailure(RuntimeException failure) {
        lock.lock();
        try {
            if (asyncFailure == null) {
                asyncFailure = failure;
            }
            clearBufferLocked();
        } finally {
            lock.unlock();
        }
    }

    @GuardedBy("lock") private void clearBufferLocked() {
        readHead = 0;
        writeHead = 0;
        bufferedCount = 0;
    }

    private static String sanitizeForLog(String value) {
        var out = new StringBuilder(value.length());

        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!Character.isISOControl(ch)) {
                out.append(ch);
            }
        }

        return out.toString();
    }

    private static final class Slot {
        private final long[] masks;
        private final byte[] tileData;
        private int frameIndex = -1;

        private Slot(int mapCount, int frameBytes) {
            this.masks = new long[mapCount];
            this.tileData = new byte[frameBytes];
        }
    }
}
