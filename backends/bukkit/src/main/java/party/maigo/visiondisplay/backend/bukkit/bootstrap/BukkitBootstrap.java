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

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.util.PEVersion;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.backend.bukkit.event.BukkitEvents;
import party.maigo.visiondisplay.backend.bukkit.schedule.BukkitTaskScheduler;
import party.maigo.visiondisplay.backend.bukkit.service.BukkitScreenService;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTracker;
import party.maigo.visiondisplay.backend.bukkit.tracking.PlayerTrackingListener;
import party.maigo.visiondisplay.backend.bukkit.tracking.RespawnPacketListener;
import party.maigo.visiondisplay.backend.bukkit.transport.PacketEventsTransport;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadata;
import party.maigo.visiondisplay.backend.bukkit.version.ItemFrameMetadataTable;
import party.maigo.visiondisplay.backend.bukkit.version.MinecraftVersion;
import party.maigo.visiondisplay.backend.bukkit.version.PaletteTable;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.engine.EngineSettings;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;
import party.maigo.visiondisplay.core.schedule.Ticker;

/**
 * Composition root of {@code backends/bukkit} that validates PacketEvents, picks the server {@link TaskScheduler},
 * wires {@link Engine} and rolls back already-started steps if startup fails (L5, L6, L11, P8).
 */
public final class BukkitBootstrap {
    /** Minimum PacketEvents version required by Vision Display. */
    public static final PEVersion MIN_PACKETEVENTS_VERSION = new PEVersion(2, 14, 0);

    private static final String GLOBAL_REGION_SCHEDULER_CLASS =
            "io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler";
    private static final String IO_THREAD_PREFIX = "VisionDisplay-io-";

    private BukkitBootstrap() {}

    /**
     * Builds and starts the Bukkit backend for the running server.
     *
     * <p>If any step fails, every step already started is stopped in reverse order within a single shared
     * {@link Engine#SHUTDOWN_WAIT} deadline before the exception propagates.
     *
     * @param plugin the plugin instance owning tasks and listeners
     * @param settings the validated engine settings
     * @param logger the injected plugin logger
     * @return the started backend handle
     */
    public static BukkitEngine start(Plugin plugin, EngineSettings settings, System.Logger logger) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(logger, "logger");

        PacketEventsAPI<?> packetEvents = Objects.requireNonNull(
                PacketEvents.getAPI(), "PacketEvents API is not available; ensure PacketEvents is installed");
        PEVersion installedPe = packetEvents.getVersion();
        requirePacketEventsVersion(installedPe);

        MinecraftVersion runningVersion = resolveRunningVersion(
                packetEvents.getServerManager().getVersion(), plugin.getServer().getVersion(), installedPe);
        MapPalette palette = PaletteTable.paletteOf(runningVersion);
        ItemFrameMetadata metadata = ItemFrameMetadataTable.at(runningVersion);
        Ticker ticker = System::nanoTime;

        Deque<LongConsumer> stops = new ArrayDeque<>();
        Deque<LongConsumer> engineStops = new ArrayDeque<>();
        Deque<LongConsumer> ioAndEventStops = new ArrayDeque<>();

        return runWithRollback(stops, ticker, logger, () -> {
            TaskScheduler scheduler = pickScheduler(plugin, logger);
            var transport = new PacketEventsTransport(packetEvents, metadata);

            ExecutorService ioExecutor = Executors.newThreadPerTaskExecutor(
                    Thread.ofVirtual().name(IO_THREAD_PREFIX, 1).factory());
            LongConsumer stopIo = deadline -> stopExecutor(ioExecutor, "VisionDisplay-io", deadline, ticker, logger);
            stops.addFirst(stopIo);
            ioAndEventStops.addFirst(stopIo);

            var events = new BukkitEvents(plugin, ticker, logger);
            events.start();
            stops.addFirst(events::stop);
            ioAndEventStops.addFirst(events::stop);

            var engine = new Engine(settings, palette, transport, scheduler, ticker, events, logger);
            engine.start();
            stops.addFirst(engine::stop);
            engineStops.addFirst(engine::stop);

            var tracker = new PlayerTracker(engine, scheduler);
            LongConsumer stopTracker = ignored -> tracker.stop();
            stops.addFirst(stopTracker);
            engineStops.addFirst(stopTracker);

            var service =
                    new BukkitScreenService(engine, events, tracker, ioExecutor, BukkitBootstrap::allocateEntityIds);

            var bukkitListener = new PlayerTrackingListener(tracker, service::removeScreensOfOwner);
            plugin.getServer().getPluginManager().registerEvents(bukkitListener, plugin);
            LongConsumer stopBukkitListener = ignored -> HandlerList.unregisterAll(bukkitListener);
            stops.addFirst(stopBukkitListener);
            engineStops.addFirst(stopBukkitListener);

            PacketListenerCommon packetListener = packetEvents
                    .getEventManager()
                    .registerListener(new RespawnPacketListener(tracker::noteRespawn), PacketListenerPriority.MONITOR);
            LongConsumer stopPacketListener =
                    ignored -> packetEvents.getEventManager().unregisterListener(packetListener);
            stops.addFirst(stopPacketListener);
            engineStops.addFirst(stopPacketListener);

            for (Player online : plugin.getServer().getOnlinePlayers()) {
                tracker.onPlayerJoin(online.getUniqueId(), online.getWorld().getUID());
            }

            return new BukkitEngine(
                    engine,
                    service,
                    scheduler,
                    tracker,
                    ioExecutor,
                    List.copyOf(engineStops),
                    List.copyOf(ioAndEventStops),
                    ticker,
                    logger);
        });
    }

    static void requirePacketEventsVersion(PEVersion installed) {
        Objects.requireNonNull(installed, "installed");

        if (installed.isOlderThan(MIN_PACKETEVENTS_VERSION)) {
            throw new IllegalStateException(
                    "PacketEvents " + MIN_PACKETEVENTS_VERSION + " or newer is required, found " + installed);
        }
    }

    static MinecraftVersion resolveRunningVersion(
            ServerVersion detected, String serverVersion, PEVersion packetEventsVersion) {
        try {
            return MinecraftVersion.fromServerVersion(detected);
        } catch (IllegalStateException unsupported) {
            throw new IllegalStateException(
                    "PacketEvents "
                            + packetEventsVersion
                            + " does not support server version "
                            + serverVersion
                            + " ("
                            + detected
                            + ")",
                    unsupported);
        }
    }

    static TaskScheduler pickScheduler(Plugin plugin, System.Logger logger) {
        ClassLoader loader = plugin.getClass().getClassLoader();

        return pickScheduler(
                plugin,
                logger,
                loader,
                BukkitBootstrap::hasRegionSchedulers,
                classLoader -> ServiceLoader.load(TaskSchedulerProvider.class, classLoader)
                        .findFirst());
    }

    static TaskScheduler pickScheduler(
            Plugin plugin,
            System.Logger logger,
            ClassLoader loader,
            Predicate<ClassLoader> regionSchedulerDetector,
            Function<ClassLoader, Optional<TaskSchedulerProvider>> providerLookup) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(loader, "loader");

        if (!regionSchedulerDetector.test(loader)) {
            return new BukkitTaskScheduler(plugin, logger);
        }

        return providerLookup
                .apply(loader)
                .orElseThrow(
                        () -> new IllegalStateException("region schedulers found, Paper backend missing from the jar"))
                .create(plugin, logger);
    }

    static <T> T runWithRollback(Deque<LongConsumer> stops, Ticker ticker, System.Logger logger, Supplier<T> startup) {
        try {
            return startup.get();
        } catch (RuntimeException failure) {
            long deadlineNanos = ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos();
            runStops(stops, deadlineNanos, logger);
            throw failure;
        }
    }

    static void runStops(Collection<LongConsumer> stops, long deadlineNanos, System.Logger logger) {
        for (LongConsumer step : stops) {
            try {
                step.accept(deadlineNanos);
            } catch (RuntimeException failure) {
                logger.log(System.Logger.Level.WARNING, "A step of the stop failed", failure);
            }
        }
    }

    private static boolean hasRegionSchedulers(ClassLoader loader) {
        try {
            Class.forName(GLOBAL_REGION_SCHEDULER_CLASS, false, loader);
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }

    private static int[] allocateEntityIds(int count) {
        int[] ids = new int[count];

        for (int i = 0; i < count; i++) {
            ids[i] = SpigotReflectionUtil.generateEntityId();
        }

        return ids;
    }

    private static void stopExecutor(
            ExecutorService executor, String name, long deadlineNanos, Ticker ticker, System.Logger logger) {
        executor.shutdownNow();

        try {
            long remainingNanos = Math.max(0L, deadlineNanos - ticker.nanos());

            if (!executor.awaitTermination(remainingNanos, TimeUnit.NANOSECONDS)) {
                logger.log(System.Logger.Level.WARNING, "{0} did not stop within the shutdown wait", name);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
