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

package party.maigo.visiondisplay.backend.bukkit.event;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.event.PlaybackEndEvent;
import party.maigo.visiondisplay.api.event.ScreenCreateEvent;
import party.maigo.visiondisplay.api.event.ScreenRemoveEvent;
import party.maigo.visiondisplay.api.event.ScreenSourceChangeEvent;
import party.maigo.visiondisplay.api.event.ScreenSourceErrorEvent;
import party.maigo.visiondisplay.api.event.ScreenViewerEnterEvent;
import party.maigo.visiondisplay.api.event.ScreenViewerLeaveEvent;
import party.maigo.visiondisplay.api.exception.SourceLoadException;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.core.engine.EngineListener;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Fires Vision Display Bukkit events without running third-party listener code on engine threads (P6).
 *
 * <p>Cancellable events run synchronously on the calling thread; non-cancellable events are queued onto the dedicated
 * {@code VisionDisplay-events} thread with a bounded queue of {@link #EVENT_QUEUE} entries that drops the oldest event
 * when full.
 */
public final class BukkitEvents implements EngineListener {
    /** Maximum number of queued non-cancellable events waiting for {@code VisionDisplay-events} (P4). */
    public static final int EVENT_QUEUE = 1024;

    private static final String EVENTS_THREAD_NAME = "VisionDisplay-events";
    private static final long POLL_MILLIS = 100L;

    private final Consumer<Event> eventCaller;
    private final BooleanSupplier isPrimaryThread;
    private final Predicate<HandlerList> hasListeners;
    private final Ticker ticker;
    private final System.Logger logger;
    private final ArrayBlockingQueue<Event> queue;
    private final ReentrantLock offerLock = new ReentrantLock();
    private final AtomicBoolean dropping = new AtomicBoolean();
    private final AtomicLong droppedEvents = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean();

    @GuardedBy("offerLock") private @Nullable Thread worker;

    /**
     * Creates a production event dispatcher backed by Bukkit's plugin manager.
     *
     * @param plugin the owning plugin
     * @param ticker the monotonic time source used for shutdown deadlines
     * @param logger the injected logger
     */
    public BukkitEvents(Plugin plugin, Ticker ticker, System.Logger logger) {
        this(
                event -> plugin.getServer().getPluginManager().callEvent(event),
                Bukkit::isPrimaryThread,
                handlers -> handlers.getRegisteredListeners().length > 0,
                EVENT_QUEUE,
                ticker,
                logger);
    }

    /**
     * Creates an event dispatcher with explicit callbacks and queue capacity.
     *
     * @param eventCaller sink invoking Bukkit listeners for an event
     * @param isPrimaryThread supplier indicating whether the caller is on a server thread
     * @param hasListeners predicate indicating whether an event type has registered listeners
     * @param queueCapacity maximum number of queued non-cancellable events
     * @param ticker the monotonic time source used for shutdown deadlines
     * @param logger the injected logger
     */
    public BukkitEvents(
            Consumer<Event> eventCaller,
            BooleanSupplier isPrimaryThread,
            Predicate<HandlerList> hasListeners,
            int queueCapacity,
            Ticker ticker,
            System.Logger logger) {
        this.eventCaller = Objects.requireNonNull(eventCaller, "eventCaller");
        this.isPrimaryThread = Objects.requireNonNull(isPrimaryThread, "isPrimaryThread");
        this.hasListeners = Objects.requireNonNull(hasListeners, "hasListeners");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be at least 1: " + queueCapacity);
        }

        this.queue = new ArrayBlockingQueue<>(queueCapacity);
    }

    /** Starts the dedicated {@code VisionDisplay-events} thread. */
    public void start() {
        offerLock.lock();
        try {
            if (running.compareAndSet(false, true)) {
                Thread thread = Thread.ofPlatform()
                        .name(EVENTS_THREAD_NAME)
                        .daemon(true)
                        .uncaughtExceptionHandler((failed, error) ->
                                logger.log(System.Logger.Level.ERROR, "Uncaught error on " + failed.getName(), error))
                        .start(this::dispatchLoop);
                worker = thread;
            }
        } finally {
            offerLock.unlock();
        }
    }

    /**
     * Stops the {@code VisionDisplay-events} thread within the shared shutdown deadline (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link System#nanoTime()}
     */
    public void stop(long deadlineNanos) {
        Thread thread;

        offerLock.lock();
        try {
            running.set(false);
            thread = worker;
            worker = null;
            queue.clear();
        } finally {
            offerLock.unlock();
        }

        if (thread == null) {
            return;
        }

        thread.interrupt();
        long remainingNanos = deadlineNanos - ticker.nanos();

        if (remainingNanos > 0L) {
            long waitMillis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
            try {
                thread.join(waitMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        if (thread.isAlive()) {
            logger.log(System.Logger.Level.WARNING, "{0} did not stop within the shutdown wait", EVENTS_THREAD_NAME);
        }
    }

    /**
     * Fires a cancellable {@link ScreenCreateEvent} on the caller's thread.
     *
     * @param screenId the id of the screen being created
     * @param geometry the screen geometry
     * @return {@code true} if creation is allowed, {@code false} if a listener cancelled the event
     */
    public boolean fireCreate(String screenId, ScreenGeometry geometry) {
        if (!hasListeners.test(ScreenCreateEvent.getHandlerList())) {
            return true;
        }

        var event = new ScreenCreateEvent(!isPrimaryThread.getAsBoolean(), screenId, geometry);
        callSafely(event);

        return !event.isCancelled();
    }

    /**
     * Fires a cancellable {@link ScreenSourceChangeEvent} on the caller's thread.
     *
     * @param screenId the screen identifier
     * @param player the target player for a per-player override, or {@code null} for a global change
     * @param source the new content source, or {@code null} when clearing an override
     * @return {@code true} if the change is allowed, {@code false} if a listener cancelled the event
     */
    public boolean fireSourceChange(String screenId, @Nullable UUID player, @Nullable ContentSource source) {
        if (!hasListeners.test(ScreenSourceChangeEvent.getHandlerList())) {
            return true;
        }

        var event = new ScreenSourceChangeEvent(!isPrimaryThread.getAsBoolean(), screenId, player, source);
        callSafely(event);

        return !event.isCancelled();
    }

    /**
     * Enqueues a {@link ScreenRemoveEvent} on {@code VisionDisplay-events}.
     *
     * @param screenId the id of the removed screen
     */
    public void fireRemove(String screenId) {
        if (!hasListeners.test(ScreenRemoveEvent.getHandlerList())) {
            return;
        }

        offer(new ScreenRemoveEvent(true, screenId));
    }

    @Override
    public void onViewerEnter(String screenId, UUID viewerId) {
        if (!hasListeners.test(ScreenViewerEnterEvent.getHandlerList())) {
            return;
        }

        offer(new ScreenViewerEnterEvent(true, screenId, viewerId));
    }

    @Override
    public void onViewerLeave(String screenId, UUID viewerId) {
        if (!hasListeners.test(ScreenViewerLeaveEvent.getHandlerList())) {
            return;
        }

        offer(new ScreenViewerLeaveEvent(true, screenId, viewerId));
    }

    @Override
    public void onSourceError(String screenId, ContentSource source, RuntimeException failure) {
        if (!hasListeners.test(ScreenSourceErrorEvent.getHandlerList())) {
            return;
        }

        VisionDisplayException vdFailure = failure instanceof VisionDisplayException existing
                ? existing
                : new SourceLoadException("Source failed on screen " + screenId, failure);
        offer(new ScreenSourceErrorEvent(true, screenId, vdFailure));
    }

    @Override
    public void onPlaybackEnd(String screenId) {
        if (!hasListeners.test(PlaybackEndEvent.getHandlerList())) {
            return;
        }

        offer(new PlaybackEndEvent(true, screenId));
    }

    /**
     * Returns the total number of events dropped because {@link #EVENT_QUEUE} was full.
     *
     * @return the dropped event count
     */
    public long droppedEvents() {
        return droppedEvents.get();
    }

    private void offer(Event event) {
        boolean dropped = false;

        offerLock.lock();
        try {
            if (!running.get()) {
                return;
            }

            if (!queue.offer(event)) {
                queue.poll();
                queue.offer(event);
                dropped = true;
            }
        } finally {
            offerLock.unlock();
        }

        if (dropped) {
            droppedEvents.incrementAndGet();
            if (dropping.compareAndSet(false, true)) {
                logger.log(System.Logger.Level.WARNING, "Event queue full; dropping oldest events");
            }
        }
    }

    private void dispatchLoop() {
        while (running.get()) {
            Event next;
            try {
                next = queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                if (!running.get()) {
                    return;
                }
                continue;
            }

            if (next == null) {
                continue;
            }

            callSafely(next);

            if (queue.remainingCapacity() > 0 && dropping.compareAndSet(true, false)) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "Event queue recovered; dropped {0} events in total",
                        droppedEvents.get());
            }
        }
    }

    private void callSafely(Event event) {
        try {
            eventCaller.accept(event);
        } catch (Exception failure) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "A plugin listener failed while handling "
                            + event.getClass().getSimpleName(),
                    failure);
        }
    }
}
