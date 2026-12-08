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

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.source.FrameProducer;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

/**
 * {@link PushedFrameProvider} running a third-party {@link FrameProducer} on a virtual thread (P7) and offloading
 * {@code BufferedImage} conversion to the bounded media CPU pool (P1, P4, P7).
 *
 * <p>Thread-safe: {@code producerThread} and {@code activeSink} are guarded by {@code threadLock}.
 */
final class CustomFrameProvider implements PushedFrameProvider {
    private final FrameProducer producer;
    private final ScreenLayout layout;
    private final MapPalette palette;
    private final OklabPaletteTable paletteTable;
    private final Executor ioExecutor;
    private final Executor mediaExecutor;
    private final Consumer<CustomFrameProvider> onClose;
    private final System.Logger logger;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ReentrantLock threadLock = new ReentrantLock();

    private @Nullable Thread producerThread;
    private @Nullable CustomFrameSink activeSink;

    CustomFrameProvider(
            FrameProducer producer,
            ScreenLayout layout,
            MapPalette palette,
            OklabPaletteTable paletteTable,
            Executor ioExecutor,
            Executor mediaExecutor,
            Consumer<CustomFrameProvider> onClose,
            System.Logger logger) {
        this.producer = Objects.requireNonNull(producer, "producer");
        this.layout = Objects.requireNonNull(layout, "layout");
        this.palette = Objects.requireNonNull(palette, "palette");
        this.paletteTable = Objects.requireNonNull(paletteTable, "paletteTable");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.mediaExecutor = Objects.requireNonNull(mediaExecutor, "mediaExecutor");
        this.onClose = Objects.requireNonNull(onClose, "onClose");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public void start(FrameReceiver receiver) {
        Objects.requireNonNull(receiver, "receiver");

        if (closed.get() || !started.compareAndSet(false, true)) {
            return;
        }

        var sink = new CustomFrameSink(layout, palette, paletteTable, mediaExecutor, receiver, closed);
        threadLock.lock();
        try {
            if (closed.get()) {
                return;
            }
            activeSink = sink;
        } finally {
            threadLock.unlock();
        }

        try {
            ioExecutor.execute(() -> runProducer(sink, receiver));
        } catch (RejectedExecutionException rejected) {
            if (!closed.get()) {
                reportFailure(receiver, new SourceLoadException("custom frame producer rejected", rejected));
            }
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        onClose.accept(this);

        CustomFrameSink sink;
        threadLock.lock();
        try {
            sink = activeSink;
            activeSink = null;
            Thread running = producerThread;
            if (running != null) {
                running.interrupt();
            }
        } finally {
            threadLock.unlock();
        }

        if (sink != null) {
            sink.clearPending();
        }
    }

    private void runProducer(CustomFrameSink sink, FrameReceiver receiver) {
        threadLock.lock();
        try {
            if (closed.get()) {
                return;
            }
            producerThread = Thread.currentThread();
        } finally {
            threadLock.unlock();
        }

        try {
            producer.produce(sink);
        } catch (Exception failure) {
            if (!closed.get() && !Thread.currentThread().isInterrupted()) {
                reportFailure(receiver, failure);
            }
        } finally {
            threadLock.lock();
            try {
                producerThread = null;
            } finally {
                threadLock.unlock();
            }

            if (closed.get()) {
                Thread.interrupted();
            }
        }
    }

    private void reportFailure(FrameReceiver receiver, Exception failure) {
        VisionDisplayException wrapped = failure instanceof VisionDisplayException existing
                ? existing
                : new SourceLoadException("custom frame producer failed", failure);
        logger.log(System.Logger.Level.WARNING, "Custom frame producer failed", failure);
        receiver.fail(wrapped);
    }
}
