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

package party.maigo.visiondisplay.media.custom;

import java.awt.image.BufferedImage;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.FrameSink;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.media.dither.Ditherer;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;
import party.maigo.visiondisplay.media.scale.ImageScaler;

/**
 * Thread-safe {@link FrameSink} implementation copying colour {@link BufferedImage} pixels into a single pending slot
 * converted on the bounded media CPU pool (P1, P4, P7), and validating row-major palette index arrays before
 * submitting tile-ordered {@link IndexedFrame} instances to a {@link FrameReceiver}.
 *
 * <p>{@code pendingImage} and {@code conversionRunning} are guarded by {@code pendingLock}; at most one conversion task
 * per source runs on {@code mediaExecutor} at a time.
 */
final class CustomFrameSink implements FrameSink {
    private static final int[] EMPTY_SCRATCH = new int[0];
    private static final RenderOptions DEFAULT_OPTIONS = RenderOptions.defaults();

    private final int columns;
    private final int rows;
    private final int targetWidth;
    private final int targetHeight;
    private final int pixelCount;
    private final MapPalette palette;
    private final OklabPaletteTable paletteTable;
    private final Executor mediaExecutor;
    private final FrameReceiver receiver;
    private final AtomicBoolean closed;
    private final ReentrantLock pendingLock = new ReentrantLock();

    private @Nullable PendingImage pendingImage;
    private boolean conversionRunning;

    CustomFrameSink(
            ScreenLayout layout,
            MapPalette palette,
            OklabPaletteTable paletteTable,
            Executor mediaExecutor,
            FrameReceiver receiver,
            AtomicBoolean closed) {
        Objects.requireNonNull(layout, "layout");
        this.columns = layout.columns();
        this.rows = layout.rows();
        this.targetWidth = Math.multiplyExact(columns, Canvas.MAP_SIZE);
        this.targetHeight = Math.multiplyExact(rows, Canvas.MAP_SIZE);
        this.pixelCount = Math.multiplyExact(targetWidth, targetHeight);
        this.palette = Objects.requireNonNull(palette, "palette");
        this.paletteTable = Objects.requireNonNull(paletteTable, "paletteTable");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
        this.receiver = Objects.requireNonNull(receiver, "receiver");
        this.closed = Objects.requireNonNull(closed, "closed");
    }

    @Override
    public void submit(BufferedImage image) {
        Objects.requireNonNull(image, "image");

        if (closed.get()) {
            return;
        }

        int srcWidth = image.getWidth();
        int srcHeight = image.getHeight();
        int srcPixels = Math.multiplyExact(srcWidth, srcHeight);
        int[] argb = new int[srcPixels];
        image.getRGB(0, 0, srcWidth, srcHeight, argb, 0, srcWidth);

        boolean shouldSchedule;
        pendingLock.lock();
        try {
            if (closed.get()) {
                return;
            }
            pendingImage = new PendingImage(srcWidth, srcHeight, argb);
            if (conversionRunning) {
                shouldSchedule = false;
            } else {
                conversionRunning = true;
                shouldSchedule = true;
            }
        } finally {
            pendingLock.unlock();
        }

        if (shouldSchedule) {
            try {
                mediaExecutor.execute(this::drainConversions);
            } catch (RejectedExecutionException rejected) {
                pendingLock.lock();
                try {
                    conversionRunning = false;
                    pendingImage = null;
                } finally {
                    pendingLock.unlock();
                }
            }
        }
    }

    @Override
    public void submitIndexed(byte[] indices) {
        Objects.requireNonNull(indices, "indices");

        if (closed.get()) {
            return;
        }

        if (indices.length != pixelCount) {
            throw new IllegalArgumentException(
                    "indexed frame length mismatch: expected " + pixelCount + ", found " + indices.length);
        }

        int invalidAt = CoreMapPalette.validateIndices(indices, palette);
        if (invalidAt >= 0) {
            throw new IllegalArgumentException(
                    "palette index out of range at pixel " + invalidAt + ": " + Byte.toUnsignedInt(indices[invalidAt]));
        }

        byte[] tileOrder = new byte[pixelCount];
        Canvas.fromScreenRows(indices, columns, rows, tileOrder);

        if (!closed.get()) {
            receiver.submit(new IndexedFrame(columns, rows, tileOrder));
        }
    }

    @Override
    public int width() {
        return targetWidth;
    }

    @Override
    public int height() {
        return targetHeight;
    }

    void clearPending() {
        pendingLock.lock();
        try {
            pendingImage = null;
        } finally {
            pendingLock.unlock();
        }
    }

    private void drainConversions() {
        while (true) {
            PendingImage next;
            pendingLock.lock();
            try {
                if (closed.get() || pendingImage == null) {
                    pendingImage = null;
                    conversionRunning = false;
                    return;
                }
                next = pendingImage;
                pendingImage = null;
            } finally {
                pendingLock.unlock();
            }

            try {
                convertAndPublish(next);
            } catch (RuntimeException failure) {
                pendingLock.lock();
                try {
                    pendingImage = null;
                    conversionRunning = false;
                } finally {
                    pendingLock.unlock();
                }

                if (!closed.get()) {
                    receiver.fail(new SourceLoadException("custom frame conversion failed", failure));
                }
                return;
            }
        }
    }

    private void convertAndPublish(PendingImage image) {
        int[] scaled;
        if (image.width == targetWidth && image.height == targetHeight) {
            scaled = image.argb;
        } else {
            scaled = new int[pixelCount];
            ImageScaler.scale(
                    image.argb,
                    image.width,
                    image.height,
                    scaled,
                    targetWidth,
                    targetHeight,
                    DEFAULT_OPTIONS.fitMode());
        }

        if (closed.get()) {
            return;
        }

        byte[] screenRows = new byte[pixelCount];
        Ditherer.dither(
                scaled,
                targetWidth,
                targetHeight,
                DEFAULT_OPTIONS,
                paletteTable,
                screenRows,
                EMPTY_SCRATCH,
                EMPTY_SCRATCH);

        if (closed.get()) {
            return;
        }

        byte[] tileOrder = new byte[pixelCount];
        Canvas.fromScreenRows(screenRows, columns, rows, tileOrder);

        if (!closed.get()) {
            receiver.submit(new IndexedFrame(columns, rows, tileOrder));
        }
    }

    /** Carries an ARGB pixel snapshot copied from a {@link BufferedImage}; not a record because it holds an array. */
    private static final class PendingImage {
        private final int width;
        private final int height;
        private final int[] argb;

        private PendingImage(int width, int height, int[] argb) {
            this.width = width;
            this.height = height;
            this.argb = argb;
        }
    }
}
