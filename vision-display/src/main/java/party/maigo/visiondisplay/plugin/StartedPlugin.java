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

package party.maigo.visiondisplay.plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import party.maigo.visiondisplay.api.ScreenService;
import party.maigo.visiondisplay.backend.bukkit.bootstrap.BukkitBootstrap;
import party.maigo.visiondisplay.backend.bukkit.bootstrap.BukkitEngine;
import party.maigo.visiondisplay.core.engine.Engine;
import party.maigo.visiondisplay.core.provider.VideoResolver;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.media.custom.CustomSourceResolver;
import party.maigo.visiondisplay.media.file.ImageResolver;
import party.maigo.visiondisplay.media.url.UrlResolver;
import party.maigo.visiondisplay.plugin.command.VisionDisplayCommand;
import party.maigo.visiondisplay.plugin.message.Messages;
import party.maigo.visiondisplay.plugin.message.MessagesLoader;
import party.maigo.visiondisplay.plugin.message.Replies;
import party.maigo.visiondisplay.plugin.message.Reply;
import party.maigo.visiondisplay.plugin.settings.PluginSettings;
import party.maigo.visiondisplay.plugin.settings.SettingsLoader;
import party.maigo.visiondisplay.plugin.storage.MediaFileIndex;
import party.maigo.visiondisplay.plugin.storage.ScreenStorage;

/**
 * Composition root of {@code vision-display/} managing ordered startup, rollback on failure, atomic reload and
 * reverse-order shutdown within a single shared {@link Engine#SHUTDOWN_WAIT} deadline (L11, P8).
 */
final class StartedPlugin {
    private final List<LongConsumer> stops;
    private final Ticker ticker;
    private final System.Logger logger;
    private final AtomicBoolean stopped = new AtomicBoolean();

    StartedPlugin(List<LongConsumer> stops, Ticker ticker, System.Logger logger) {
        this.stops = List.copyOf(stops);
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    static StartedPlugin start(JavaPlugin plugin, Path dataFolder) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(dataFolder, "dataFolder");

        var logger = new PluginSystemLogger(plugin.getLogger());
        Ticker ticker = System::nanoTime;
        Deque<LongConsumer> stops = new ArrayDeque<>();

        return runWithRollback(stops, ticker, logger, () -> {
            ensureDefaultFiles(dataFolder);
            Path mediaRoot = dataFolder.resolve("media");
            ensureDirectory(mediaRoot);

            PluginSettings initialSettings = SettingsLoader.loadForStartup(dataFolder, logger);
            Messages initialMessages = MessagesLoader.loadForStartup(dataFolder, logger);
            var settingsRef = new AtomicReference<>(initialSettings);
            var messagesRef = new AtomicReference<>(initialMessages);

            BukkitEngine engine = BukkitBootstrap.start(plugin, initialSettings.engine(), logger);
            stops.addFirst(engine::stop);

            var imageResolver = new ImageResolver(
                    initialSettings.media(), engine.ioExecutor(), engine.memoryBudget(), ticker, logger);
            engine.resolvers().register(imageResolver);
            stops.addFirst(imageResolver::stop);

            var urlResolver = new UrlResolver(
                    () -> settingsRef.get().url(),
                    imageResolver.converter(),
                    initialSettings.media().maxCacheBytes(),
                    engine.memoryBudget(),
                    engine.ioExecutor(),
                    imageResolver.mediaExecutor(),
                    ticker,
                    logger);
            engine.resolvers().register(urlResolver);
            stops.addFirst(urlResolver::stop);

            var customResolver = new CustomSourceResolver(engine.ioExecutor(), imageResolver.mediaExecutor(), logger);
            engine.resolvers().register(customResolver);
            stops.addFirst(ignored -> customResolver.stop());

            var videoResolver = new VideoResolver(ticker, logger);
            engine.resolvers().register(videoResolver);
            stops.addFirst(videoResolver::stop);

            stops.addFirst(engine::stopEngine);

            var profiler = new ScreenProfiler(engine.engine(), ticker, engine.ioExecutor());
            stops.addFirst(ignored -> profiler.stop());

            ScreenService service = engine.service();
            plugin.getServer()
                    .getServicesManager()
                    .register(ScreenService.class, service, plugin, ServicePriority.Normal);
            stops.addFirst(ignored -> plugin.getServer().getServicesManager().unregister(ScreenService.class, service));

            var replies = new Replies(
                    engine.scheduler(),
                    uuid -> plugin.getServer().getPlayer(uuid),
                    () -> plugin.getServer().getConsoleSender());
            var storage = new ScreenStorage(dataFolder, settingsRef::get, engine.ioExecutor(), logger);
            stops.addFirst(deadline -> storage.drainWrites(deadline, ticker));
            var mediaIndex = new MediaFileIndex();

            var worldListener = new WorldLifecycleListener(plugin, service, storage, mediaRoot);
            plugin.getServer().getPluginManager().registerEvents(worldListener, plugin);
            stops.addFirst(ignored -> HandlerList.unregisterAll(worldListener));

            var command = new VisionDisplayCommand(
                    spec -> service.create(plugin, spec),
                    service,
                    storage,
                    mediaRoot,
                    mediaIndex,
                    settingsRef::get,
                    messagesRef::get,
                    replies::to,
                    engine.ioExecutor(),
                    reply -> reloadAsync(
                            dataFolder,
                            mediaRoot,
                            mediaIndex,
                            settingsRef,
                            messagesRef,
                            engine.ioExecutor(),
                            reply,
                            logger),
                    profiler::profile,
                    name -> resolvePlayer(plugin, name),
                    () -> onlinePlayerNames(plugin),
                    logger);

            PluginCommand pluginCommand = plugin.getCommand("visiondisplay");
            if (pluginCommand == null) {
                throw new IllegalStateException("command visiondisplay missing from plugin.yml");
            }

            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
            stops.addFirst(ignored -> {
                pluginCommand.setExecutor(null);
                pluginCommand.setTabCompleter(null);
            });

            storage.load();
            storage.restore(
                    spec -> service.create(plugin, spec),
                    worldName -> {
                        World world = plugin.getServer().getWorld(worldName);
                        return world != null ? world.getUID() : null;
                    },
                    mediaRoot);
            mediaIndex.refreshAsync(mediaRoot, engine.ioExecutor(), logger);

            logger.log(System.Logger.Level.INFO, "Vision Display enabled");

            return new StartedPlugin(List.copyOf(stops), ticker, logger);
        });
    }

    void stop() {
        if (stopped.compareAndSet(false, true)) {
            long deadlineNanos = ticker.nanos() + Engine.SHUTDOWN_WAIT.toNanos();
            runStops(stops, deadlineNanos, logger);
        }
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

    private static void runStops(Collection<LongConsumer> stops, long deadlineNanos, System.Logger logger) {
        for (LongConsumer step : stops) {
            try {
                step.accept(deadlineNanos);
            } catch (RuntimeException failure) {
                logger.log(System.Logger.Level.WARNING, "A step of the stop failed", failure);
            }
        }
    }

    static void reloadAsync(
            Path dataFolder,
            Path mediaRoot,
            MediaFileIndex mediaIndex,
            AtomicReference<PluginSettings> settingsRef,
            AtomicReference<Messages> messagesRef,
            Executor ioExecutor,
            Reply reply,
            System.Logger logger) {
        ioExecutor.execute(() -> {
            try {
                SettingsLoader.LoadResult settingsResult = SettingsLoader.load(dataFolder);
                MessagesLoader.LoadResult messagesResult = MessagesLoader.load(dataFolder);

                for (String warning : settingsResult.warnings()) {
                    logger.log(System.Logger.Level.WARNING, "{0}", warning);
                }
                for (String warning : messagesResult.warnings()) {
                    logger.log(System.Logger.Level.WARNING, "{0}", warning);
                }

                if (settingsResult.hasErrors() || !messagesResult.errors().isEmpty()) {
                    Messages current = messagesRef.get();
                    reply.send(current.reloadFailed());

                    for (String error : settingsResult.allErrors()) {
                        reply.send(current.reloadErrorEntry(error));
                    }
                    for (String error : messagesResult.errors()) {
                        reply.send(current.reloadErrorEntry(error));
                    }

                    return;
                }

                settingsRef.set(settingsResult.settings());
                messagesRef.set(messagesResult.messages());
                mediaIndex.refreshAsync(mediaRoot, ioExecutor, logger);
                reply.send(messagesResult.messages().reloadSuccess());
            } catch (RuntimeException failure) {
                logger.log(System.Logger.Level.WARNING, "Failed to reload configuration and messages", failure);
                reply.send(messagesRef.get().commandError("could not reload configuration"));
            }
        });
    }

    private static Optional<UUID> resolvePlayer(JavaPlugin plugin, String nameOrUuid) {
        try {
            return Optional.of(UUID.fromString(nameOrUuid));
        } catch (IllegalArgumentException ignored) {
            Player online = plugin.getServer().getPlayerExact(nameOrUuid);
            return online != null ? Optional.of(online.getUniqueId()) : Optional.empty();
        }
    }

    private static List<String> onlinePlayerNames(JavaPlugin plugin) {
        Collection<? extends Player> online = plugin.getServer().getOnlinePlayers();
        List<String> names = new ArrayList<>(online.size());

        for (Player player : online) {
            names.add(player.getName());
        }

        return List.copyOf(names);
    }

    private static void ensureDefaultFiles(Path dataFolder) {
        ensureDirectory(dataFolder);
        copyResourceIfMissing(dataFolder, "config.yml");
        copyResourceIfMissing(dataFolder, "messages.yml");
    }

    private static void ensureDirectory(Path dir) {
        try {
            Files.createDirectories(dir);
        } catch (IOException failure) {
            throw new IllegalStateException("could not create plugin directory", failure);
        }
    }

    private static void copyResourceIfMissing(Path dataFolder, String fileName) {
        Path target = dataFolder.resolve(fileName);
        if (Files.exists(target)) {
            return;
        }

        try (InputStream resource = StartedPlugin.class.getResourceAsStream("/" + fileName)) {
            if (resource == null) {
                throw new IllegalStateException("bundled resource missing: " + fileName);
            }
            Files.copy(resource, target);
        } catch (IOException failure) {
            throw new IllegalStateException("could not write default " + fileName, failure);
        }
    }
}
