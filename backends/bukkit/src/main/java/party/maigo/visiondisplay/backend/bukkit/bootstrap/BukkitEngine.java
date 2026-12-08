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

package party.maigo.visiondisplay.backend.bukkit.bootstrap;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.backend.bukkit.service.BukkitScreenService;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTracker;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.MemoryBudget;
import party.maigo.visiondisplay.core.provider.ResolverRegistry;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Started Bukkit backend handle returned by {@link BukkitBootstrap#start}.
 *
 * <p>Holds the running {@link Engine}, {@link ScreenService}, {@link TaskScheduler}, virtual-thread I/O executor and
 * ordered reverse shutdown steps sharing a single {@link Engine#SHUTDOWN_WAIT} deadline (P8).
 */
public final class BukkitEngine {
    private final Engine engine;
    private final BukkitScreenService service;
    private final TaskScheduler scheduler;
    private final PlayerTracker tracker;
    private final ExecutorService ioExecutor;
    private final List<LongConsumer> engineStops;
    private final List<LongConsumer> ioAndEventStops;
    private final Ticker ticker;
    private final System.Logger logger;
    private final AtomicBoolean engineStopped = new AtomicBoolean();
    private final AtomicBoolean ioStopped = new AtomicBoolean();

    BukkitEngine(
            Engine engine,
            BukkitScreenService service,
            TaskScheduler scheduler,
            PlayerTracker tracker,
            ExecutorService ioExecutor,
            List<LongConsumer> engineStops,
            List<LongConsumer> ioAndEventStops,
            Ticker ticker,
            System.Logger logger) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.service = Objects.requireNonNull(service, "service");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.engineStops = List.copyOf(engineStops);
        this.ioAndEventStops = List.copyOf(ioAndEventStops);
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Returns the underlying core engine.
     *
     * @return the engine
     */
    public Engine engine() {
        return engine;
    }

    /**
     * Returns the unified S17 memory budget shared across canvases, caches and animations.
     *
     * @return the shared memory budget
     */
    public MemoryBudget memoryBudget() {
        return engine.memoryBudget();
    }

    /**
     * Returns the resolver registry of the engine.
     *
     * @return the resolver registry
     */
    public ResolverRegistry resolvers() {
        return engine.resolvers();
    }

    /**
     * Returns the public {@link ScreenService} implementation.
     *
     * @return the screen service
     */
    public ScreenService service() {
        return service;
    }

    /**
     * Returns the selected server {@link TaskScheduler}.
     *
     * @return the task scheduler
     */
    public TaskScheduler scheduler() {
        return scheduler;
    }

    /**
     * Returns the player tracker managing sampling tasks.
     *
     * @return the player tracker
     */
    public PlayerTracker tracker() {
        return tracker;
    }

    /**
     * Returns the named virtual-thread executor ({@code VisionDisplay-io-<n>}) managed by this backend (P7, P8).
     *
     * @return the virtual-thread executor
     */
    public ExecutorService ioExecutor() {
        return ioExecutor;
    }

    /**
     * Stops every started component in reverse startup order within a single shared {@link Engine#SHUTDOWN_WAIT}
     * deadline, isolating any single step failure so subsequent stops still execute (P8).
     */
    public void stop() {
        stop(ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos());
    }

    /**
     * Stops packet listeners, player tracking and the core {@link Engine} ({@code ClockThread}, broadcast pool and
     * active content groups) while keeping {@link #ioExecutor()} and event dispatch alive so resolvers can shut down
     * cleanly before I/O stops (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    public void stopEngine(long deadlineNanos) {
        if (engineStopped.compareAndSet(false, true)) {
            BukkitBootstrap.runStops(engineStops, deadlineNanos, logger);
        }
    }

    /**
     * Stops Bukkit event dispatch and the shared virtual-thread {@link #ioExecutor()} after resolvers have stopped
     * (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    public void stopIoAndEvents(long deadlineNanos) {
        if (ioStopped.compareAndSet(false, true)) {
            BukkitBootstrap.runStops(ioAndEventStops, deadlineNanos, logger);
        }
    }

    /**
     * Stops every started component in reverse startup order, waiting at most until {@code deadlineNanos}, isolating
     * any single step failure so subsequent stops still execute (P8).
     *
     * @param deadlineNanos monotonic deadline in nanoseconds from {@link Ticker}
     */
    public void stop(long deadlineNanos) {
        stopEngine(deadlineNanos);
        stopIoAndEvents(deadlineNanos);
    }
}
