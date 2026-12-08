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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.ScreenGeometry;
import party.maigo.visiondisplay.api.ScreenSpec;
import party.maigo.visiondisplay.api.ScreenStats;
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.api.source.ContentSource;
import party.maigo.visiondisplay.api.source.UrlSource;
import party.maigo.visiondisplay.api.source.UrlTemplate;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.group.ContentGroup;
import party.maigo.visiondisplay.core.group.GroupCallbacks;
import party.maigo.visiondisplay.core.group.GroupConfig;
import party.maigo.visiondisplay.core.group.GroupCounters;
import party.maigo.visiondisplay.core.group.ResolvedSource;
import party.maigo.visiondisplay.core.group.TurnSampler;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.ResolverRegistry;
import party.maigo.visiondisplay.core.provider.SourceContext;
import party.maigo.visiondisplay.core.schedule.ClockThread;
import party.maigo.visiondisplay.core.schedule.TaskScheduler;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.core.transport.Transport;
import party.maigo.visiondisplay.core.viewer.GlobalByteBudget;
import party.maigo.visiondisplay.core.viewer.PlayerSnapshot;
import party.maigo.visiondisplay.core.viewer.ViewerCuller;
import party.maigo.visiondisplay.core.viewer.ViewerStatus;

/**
 * Core broadcast engine owning screens, content groups, viewer tracking state, the clock thread and the broadcast pool.
 *
 * <p>Thread-safe: screen and player registries use concurrent maps, canvas memory is accounted atomically, and each
 * {@link ContentGroup} runs on at most one thread at a time (P6).
 */
public final class Engine {
    /** Total shutdown wait shared across managed threads and executors at plugin disable (P8). */
    public static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(2);

    private static final String BROADCAST_THREAD_PREFIX = "VisionDisplay-broadcast-";
    private static final int BROADCAST_QUEUE_CAPACITY = 1024;

    private final EngineSettings settings;
    private final MapPalette palette;
    private final Transport transport;
    private final TaskScheduler scheduler;
    private final Ticker ticker;
    private final EngineListener listener;
    private final System.Logger logger;
    private final ResolverRegistry resolvers = new ResolverRegistry();
    private final GlobalByteBudget globalBudget;
    private final GroupConfig groupConfig;

    private final @Nullable ExecutorService managedBroadcastPool;
    private final @Nullable ClockThread clockThread;
    private final Executor broadcastExecutor;

    private final AtomicInteger nextMapId;
    private final MemoryBudget memoryBudget;
    private final Map<String, EngineScreen> screens = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerSnapshot> playerSnapshots = new ConcurrentHashMap<>();
    private final Set<ContentGroup> pendingDestroys = ConcurrentHashMap.newKeySet();
    private volatile boolean stopped;

    /**
     * Creates a production engine with its dedicated {@code VisionDisplay-clock} thread and bounded
     * {@code VisionDisplay-broadcast-<n>} thread pool (P4, P8).
     *
     * @param settings the validated engine settings
     * @param palette the map palette of the running server
     * @param transport the packet transport
     * @param scheduler the server thread scheduler
     * @param ticker the monotonic time source
     * @param listener the internal lifecycle listener
     * @param logger the injected logger
     */
    public Engine(
            EngineSettings settings,
            MapPalette palette,
            Transport transport,
            TaskScheduler scheduler,
            Ticker ticker,
            EngineListener listener,
            System.Logger logger) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.palette = Objects.requireNonNull(palette, "palette");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.globalBudget = new GlobalByteBudget(settings.bandwidthTotalBytes(), ticker.nanos());
        this.groupConfig =
                new GroupConfig(settings.maxFps(), settings.bandwidthPerViewerBytes(), settings.groupGrace());
        this.nextMapId = new AtomicInteger(settings.mapIdStart());
        this.memoryBudget = new MemoryBudget(settings.maxTotalMemoryBytes());

        ThreadFactory factory = Thread.ofPlatform()
                .name(BROADCAST_THREAD_PREFIX, 1)
                .daemon(true)
                .uncaughtExceptionHandler((thread, error) ->
                        this.logger.log(System.Logger.Level.ERROR, "Uncaught error on " + thread.getName(), error))
                .factory();
        this.managedBroadcastPool = new ThreadPoolExecutor(
                settings.broadcastThreads(),
                settings.broadcastThreads(),
                0L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(BROADCAST_QUEUE_CAPACITY),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
        this.broadcastExecutor = this.managedBroadcastPool;
        this.clockThread = new ClockThread(ticker, this::tickOnce, logger);
    }

    private Engine(
            EngineSettings settings,
            MapPalette palette,
            Transport transport,
            TaskScheduler scheduler,
            Ticker ticker,
            EngineListener listener,
            System.Logger logger,
            Executor broadcastExecutor) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.palette = Objects.requireNonNull(palette, "palette");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.globalBudget = new GlobalByteBudget(settings.bandwidthTotalBytes(), ticker.nanos());
        this.groupConfig =
                new GroupConfig(settings.maxFps(), settings.bandwidthPerViewerBytes(), settings.groupGrace());
        this.nextMapId = new AtomicInteger(settings.mapIdStart());
        this.memoryBudget = new MemoryBudget(settings.maxTotalMemoryBytes());
        this.managedBroadcastPool = null;
        this.clockThread = null;
        this.broadcastExecutor = Objects.requireNonNull(broadcastExecutor, "broadcastExecutor");
    }

    static Engine createWithExecutor(
            EngineSettings settings,
            MapPalette palette,
            Transport transport,
            TaskScheduler scheduler,
            Ticker ticker,
            EngineListener listener,
            System.Logger logger,
            Executor broadcastExecutor) {
        return new Engine(settings, palette, transport, scheduler, ticker, listener, logger, broadcastExecutor);
    }

    /** Starts the clock thread if managed by this engine. */
    public void start() {
        if (clockThread != null) {
            clockThread.start();
        }
    }

    /**
     * Stops the clock thread, stops the broadcast pool within {@link #SHUTDOWN_WAIT}, and synchronously destroys all
     * active screens and content groups so no providers leak and viewer item frames are cleaned up (P8).
     */
    public void stop() {
        stop(ticker.nanos() + SHUTDOWN_WAIT.toNanos());
    }

    /**
     * Stops the clock thread, stops the broadcast pool within {@code deadlineNanos}, and synchronously destroys all
     * active screens and content groups (P8).
     *
     * @param deadlineNanos shared monotonic shutdown deadline from the engine's {@link Ticker}
     */
    public void stop(long deadlineNanos) {
        stopped = true;

        if (clockThread != null) {
            clockThread.stop(deadlineNanos);
        }

        if (managedBroadcastPool != null) {
            stopExecutor(managedBroadcastPool, "VisionDisplay-broadcast", deadlineNanos);
        }

        List<ContentGroup> remainingGroups = new ArrayList<>();

        for (String id : List.copyOf(screens.keySet())) {
            EngineScreen screen = screens.remove(id);
            if (screen == null) {
                continue;
            }

            screen.viewerAssignments.clear();
            screen.playerSources.clear();
            screen.activeSampler.set(null);

            for (ResolvedSource key : List.copyOf(screen.groups.keySet())) {
                ContentGroup group = screen.groups.remove(key);
                if (group != null) {
                    group.setTurnSampler(null);
                    releaseCanvasMemory(group);
                    remainingGroups.add(group);
                }
            }
        }

        playerSnapshots.clear();

        for (ContentGroup group : remainingGroups) {
            pendingDestroys.remove(group);
            group.destroyNow();
        }

        for (ContentGroup group : List.copyOf(pendingDestroys)) {
            if (pendingDestroys.remove(group)) {
                group.destroyNow();
            }
        }
    }

    /**
     * Returns the registry of {@link party.maigo.visiondisplay.core.provider.SourceResolver} instances.
     *
     * @return the resolver registry
     */
    public ResolverRegistry resolvers() {
        return resolvers;
    }

    /**
     * Returns the map palette used by this engine.
     *
     * @return the map palette
     */
    public MapPalette palette() {
        return palette;
    }

    /**
     * Returns the validated settings of this engine.
     *
     * @return the engine settings
     */
    public EngineSettings settings() {
        return settings;
    }

    /**
     * Returns the server thread scheduler of this engine.
     *
     * @return the task scheduler
     */
    public TaskScheduler scheduler() {
        return scheduler;
    }

    /**
     * Returns the unified S17 memory budget shared across engine canvases and media caches.
     *
     * @return the shared memory budget
     */
    public MemoryBudget memoryBudget() {
        return memoryBudget;
    }

    /**
     * Creates and registers a screen, validating size and screen count limits (S15).
     *
     * @param ownerKey opaque identifier of the owning plugin
     * @param spec the screen specification
     * @param firstEntityId the first virtual entity id allocated by the backend
     * @return the computed screen layout
     * @throws IllegalArgumentException if screen dimensions exceed configured limits or the id is already in use
     * @throws IllegalStateException if the maximum number of screens has been reached
     */
    public ScreenLayout createScreen(String ownerKey, ScreenSpec spec, int firstEntityId) {
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(spec, "spec");
        validateScreenCreation(spec);

        ScreenGeometry geometry = spec.geometry();
        String normalizedId = normalizeId(spec.id());
        int firstMapId = nextMapId.getAndAdd(geometry.mapCount());
        ScreenLayout layout = ScreenLayout.create(geometry, firstEntityId, firstMapId);

        return registerScreen(ownerKey, spec, normalizedId, layout);
    }

    /**
     * Creates and registers a screen with explicit virtual entity ids (one per map slot), validating size and screen
     * count limits (S15).
     *
     * @param ownerKey opaque identifier of the owning plugin
     * @param spec the screen specification
     * @param entityIds explicit virtual entity ids allocated by the backend, length {@code spec.geometry().mapCount()}
     * @return the computed screen layout
     * @throws IllegalArgumentException if screen dimensions exceed configured limits, {@code entityIds.length} does
     *     not match map count, or the id is already in use
     * @throws IllegalStateException if the maximum number of screens has been reached
     */
    public ScreenLayout createScreen(String ownerKey, ScreenSpec spec, int[] entityIds) {
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(entityIds, "entityIds");
        validateScreenCreation(spec);

        ScreenGeometry geometry = spec.geometry();
        int mapCount = geometry.mapCount();
        if (entityIds.length != mapCount) {
            throw new IllegalArgumentException(
                    "entityIds length mismatch: expected " + mapCount + ", found " + entityIds.length);
        }

        String normalizedId = normalizeId(spec.id());
        int firstMapId = nextMapId.getAndAdd(mapCount);
        int[] mapIds = new int[mapCount];

        for (int i = 0; i < mapCount; i++) {
            mapIds[i] = firstMapId + i;
        }

        ScreenLayout layout = ScreenLayout.create(geometry, entityIds, mapIds);

        return registerScreen(ownerKey, spec, normalizedId, layout);
    }

    private void validateScreenCreation(ScreenSpec spec) {
        ScreenGeometry geometry = spec.geometry();
        if (geometry.columns() > settings.maxScreenColumns() || geometry.rows() > settings.maxScreenRows()) {
            throw new IllegalArgumentException("screen size " + geometry.columns() + "x" + geometry.rows()
                    + " exceeds limit " + settings.maxScreenColumns() + "x" + settings.maxScreenRows());
        }

        if (screens.size() >= settings.maxScreens()) {
            throw new IllegalStateException("maximum screen count reached: " + settings.maxScreens());
        }
    }

    private ScreenLayout registerScreen(String ownerKey, ScreenSpec spec, String normalizedId, ScreenLayout layout) {
        var screen = new EngineScreen(spec.id(), ownerKey, layout, spec.viewDistance(), spec.updateDistance());

        if (screens.putIfAbsent(normalizedId, screen) != null) {
            throw new IllegalArgumentException("screen already exists: " + spec.id());
        }

        spec.initialSource().ifPresent(source -> {
            CompletableFuture<Void> ignored = setGlobalSource(spec.id(), source).exceptionally(failure -> null);
        });

        return layout;
    }

    /**
     * Removes a screen and destroys all of its content groups and viewer item frames.
     *
     * @param screenId the screen identifier (case-insensitive)
     * @return {@code true} if the screen existed and was removed
     */
    public boolean removeScreen(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = screens.remove(normalizeId(screenId));

        if (screen == null) {
            return false;
        }

        screen.viewerAssignments.clear();
        screen.playerSources.clear();
        screen.activeSampler.set(null);

        for (ResolvedSource key : List.copyOf(screen.groups.keySet())) {
            ContentGroup group = screen.groups.remove(key);
            if (group != null) {
                group.setTurnSampler(null);
                releaseCanvasMemory(group);
                pendingDestroys.add(group);
                group.postDestroy();
            }
        }

        return true;
    }

    /**
     * Removes every screen owned by {@code ownerKey} (for example when a third-party plugin is disabled).
     *
     * @param ownerKey the opaque owner identifier
     */
    public void removeScreensOfOwner(String ownerKey) {
        Objects.requireNonNull(ownerKey, "ownerKey");

        for (EngineScreen screen : List.copyOf(screens.values())) {
            if (screen.ownerKey.equals(ownerKey)) {
                removeScreen(screen.id);
            }
        }
    }

    /**
     * Returns the layout of {@code screenId} if present.
     *
     * @param screenId the screen identifier
     * @return the screen layout, or empty if no such screen exists
     */
    public Optional<ScreenLayout> screenLayout(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = screens.get(normalizeId(screenId));

        return screen == null ? Optional.empty() : Optional.of(screen.layout);
    }

    /**
     * Returns a snapshot of all registered screen identifiers in their original casing.
     *
     * @return immutable list of screen identifiers
     */
    public List<String> screenIds() {
        List<String> ids = new ArrayList<>();

        for (EngineScreen screen : screens.values()) {
            ids.add(screen.id);
        }

        return List.copyOf(ids);
    }

    /**
     * Sets the global content source of {@code screenId} and moves eligible viewers to its content group.
     *
     * <p>When {@code source} is a {@link UrlSource} whose {@link UrlTemplate} contains per-player variables
     * ({@code {uuid}} or {@code {name}}), resolution is deferred per viewer (P11) and expanded using each viewer's
     * sampled username.
     *
     * @param screenId the screen identifier
     * @param source the new global content source
     * @return a future completing when the source finishes resolving
     */
    public CompletableFuture<Void> setGlobalSource(String screenId, ContentSource source) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(source, "source");
        EngineScreen screen = requireScreen(screenId);
        ResolvedSource resolved = ResolvedSource.of(source);
        screen.globalSource = resolved;
        screen.loopingOverride = null;

        if (isTemplatedUrl(resolved)) {
            List<CompletableFuture<Void>> loads = reassignViewers(screen, null);
            return loads.isEmpty()
                    ? CompletableFuture.completedFuture(null)
                    : CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new));
        }

        CompletableFuture<Void> loadFuture =
                ensureGroupAndResolve(screen, resolved).future();
        reassignViewers(screen, null);

        return loadFuture;
    }

    /**
     * Sets a per-player content source override for {@code playerId} on {@code screenId}.
     *
     * @param screenId the screen identifier
     * @param playerId the player unique id
     * @param source the content source
     * @return a future completing when the source finishes resolving
     */
    public CompletableFuture<Void> setPlayerSource(String screenId, UUID playerId, ContentSource source) {
        return setPlayerSource(screenId, playerId, source, "");
    }

    /**
     * Sets a per-player content source override with an explicit resolved identity (such as an expanded URL template).
     *
     * @param screenId the screen identifier
     * @param playerId the player unique id
     * @param source the content source
     * @param resolvedIdentity the opaque identity distinguishing template expansions
     * @return a future completing when the source finishes resolving
     */
    public CompletableFuture<Void> setPlayerSource(
            String screenId, UUID playerId, ContentSource source, String resolvedIdentity) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(playerId, "playerId");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(resolvedIdentity, "resolvedIdentity");

        EngineScreen screen = requireScreen(screenId);
        ResolvedSource resolved = ResolvedSource.of(source, resolvedIdentity);
        screen.playerSources.put(playerId, resolved);

        if (screen.viewerAssignments.containsKey(playerId)) {
            PlayerSnapshot snapshot = playerSnapshots.get(playerId);
            String playerName = snapshot != null ? snapshot.playerName() : "";
            ResolvedSource target = expandForViewer(resolved, playerId, playerName);
            CompletableFuture<Void> loadFuture =
                    ensureGroupAndResolve(screen, target).future();
            reassignViewers(screen, playerId);
            return loadFuture;
        }

        return CompletableFuture.completedFuture(null);
    }

    /**
     * Clears the per-player content source override for {@code playerId} on {@code screenId}, returning the player to
     * the global source if currently viewing.
     *
     * @param screenId the screen identifier
     * @param playerId the player unique id
     */
    public void clearPlayerSource(String screenId, UUID playerId) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(playerId, "playerId");
        EngineScreen screen = requireScreen(screenId);
        screen.playerSources.remove(playerId);
        reassignViewers(screen, playerId);
    }

    /**
     * Triggers a reload on all active content groups of {@code screenId}.
     *
     * @param screenId the screen identifier
     * @return a future completing when all active group reloads finish, or failing with the resolution error
     */
    public CompletableFuture<Void> refresh(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = requireScreen(screenId);

        List<CompletableFuture<Void>> reloads = new ArrayList<>();

        for (Map.Entry<ResolvedSource, ContentGroup> entry : List.copyOf(screen.groups.entrySet())) {
            ContentGroup group = entry.getValue();
            if (group.isClosed()) {
                continue;
            }

            long generation = group.advanceGeneration();
            group.postRefresh();
            reloads.add(resolveIntoGroup(screen, group, entry.getKey(), generation));
        }

        if (reloads.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }

        return CompletableFuture.allOf(reloads.toArray(CompletableFuture[]::new));
    }

    /**
     * Sets the playback state on the global content group of {@code screenId}.
     *
     * @param screenId the screen identifier
     * @param state the target playback state
     */
    public void setPlaybackState(String screenId, PlaybackState state) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(state, "state");
        EngineScreen screen = requireScreen(screenId);

        ResolvedSource global = screen.globalSource;
        if (global != null) {
            ContentGroup group = screen.groups.get(global);
            if (group != null && !group.isClosed()) {
                group.postPlaybackState(state);
            }
        }
    }

    /**
     * Seeks the global content group of {@code screenId} to {@code positionNanos}.
     *
     * @param screenId the screen identifier
     * @param positionNanos the target playback position in nanoseconds
     */
    public void seek(String screenId, long positionNanos) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = requireScreen(screenId);

        ResolvedSource global = screen.globalSource;
        if (global != null) {
            ContentGroup group = screen.groups.get(global);
            if (group != null && !group.isClosed()) {
                group.postSeek(positionNanos);
            }
        }
    }

    /**
     * Sets looping playback on the global content group of {@code screenId}.
     *
     * @param screenId the screen identifier
     * @param looping {@code true} to loop continuously, {@code false} to stop at the end
     */
    public void setLooping(String screenId, boolean looping) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = requireScreen(screenId);
        screen.loopingOverride = looping;

        ResolvedSource global = screen.globalSource;
        if (global != null) {
            ContentGroup group = screen.groups.get(global);
            if (group != null && !group.isClosed()) {
                group.postSetLooping(looping);
            }
        }
    }

    /**
     * Returns an immutable playback snapshot for the global source of {@code screenId}.
     *
     * @param screenId the screen identifier
     * @return the current playback snapshot, or {@link PlaybackSnapshot#STOPPED} if no animated global source is active
     */
    public PlaybackSnapshot playbackSnapshot(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = screens.get(normalizeId(screenId));
        if (screen == null) {
            return PlaybackSnapshot.STOPPED;
        }

        ResolvedSource global = screen.globalSource;
        if (global == null) {
            return PlaybackSnapshot.STOPPED;
        }

        ContentGroup group = screen.groups.get(global);
        if (group == null || group.isClosed()) {
            return PlaybackSnapshot.STOPPED;
        }

        long nowNanos = ticker.nanos();
        return new PlaybackSnapshot(
                group.playbackState(),
                Duration.ofNanos(group.playbackPositionNanos(nowNanos)),
                Duration.ofNanos(group.playbackDurationNanos()),
                group.isPlaybackLooping());
    }

    /**
     * Processes an immutable player position snapshot and updates viewer states across all screens (P2, P11).
     *
     * @param snapshot the sampled player position
     */
    public void onPlayerSample(PlayerSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (stopped) {
            return;
        }

        UUID playerId = snapshot.playerId();
        playerSnapshots.put(playerId, snapshot);

        for (EngineScreen screen : screens.values()) {
            evaluateViewerOnScreen(screen, snapshot);
        }
    }

    /**
     * Handles a player respawn: the client dropped its entities and map data, so the viewer returns to {@code ABSENT}
     * without sending destroy packets and will re-enter with all tiles dirty on the next sample.
     *
     * @param playerId the player unique id
     */
    public void onPlayerRespawn(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        detachPlayerFromAllScreens(playerId, false);
    }

    /**
     * Handles a player world change: the client dropped its entities and map data, so the viewer returns to
     * {@code ABSENT} without sending destroy packets.
     *
     * @param playerId the player unique id
     */
    public void onPlayerWorldChange(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        detachPlayerFromAllScreens(playerId, false);
    }

    /**
     * Handles a player quit, removing all transient player state while preserving per-player source entries (P20).
     *
     * @param playerId the player unique id
     */
    public void onPlayerQuit(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        playerSnapshots.remove(playerId);
        detachPlayerFromAllScreens(playerId, false);
    }

    /**
     * Returns whether this engine currently holds a tracked position snapshot for {@code playerId}.
     *
     * @param playerId the player unique id
     * @return {@code true} if tracked
     */
    public boolean isPlayerTracked(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId");
        return playerSnapshots.containsKey(playerId);
    }

    /**
     * Returns an immutable statistics snapshot aggregated across all content groups of {@code screenId}.
     *
     * @param screenId the screen identifier
     * @return the aggregated screen statistics
     */
    public ScreenStats stats(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = requireScreen(screenId);

        int active = 0;
        int paused = 0;
        int groupCount = 0;
        long framesSent = 0L;
        long bytesSent = 0L;
        long framesDropped = 0L;
        double maxFps = 0.0;

        for (ContentGroup group : screen.groups.values()) {
            if (group.isClosed()) {
                continue;
            }

            GroupCounters counters = group.counters();
            groupCount++;
            active += counters.activeViewers();
            paused += counters.pausedViewers();
            framesSent += counters.framesSent();
            bytesSent += counters.bytesSent();
            framesDropped += counters.framesDropped();
            maxFps = Math.max(maxFps, counters.framesPerSecond());
        }

        return ScreenStats.builder()
                .activeViewers(active)
                .pausedViewers(paused)
                .contentGroups(groupCount)
                .framesSent(framesSent)
                .bytesSent(bytesSent)
                .framesDropped(framesDropped)
                .framesPerSecond(maxFps)
                .build();
    }

    /**
     * Returns the cumulative pulled-provider underruns aggregated across all active content groups of {@code screenId}.
     *
     * @param screenId the screen identifier (case-insensitive)
     * @return the accumulated underrun count, or {@code 0} if no such screen exists
     */
    public long underruns(String screenId) {
        Objects.requireNonNull(screenId, "screenId");
        EngineScreen screen = screens.get(normalizeId(screenId));
        if (screen == null) {
            return 0L;
        }

        long total = 0L;

        for (ContentGroup group : screen.groups.values()) {
            if (group.isClosed()) {
                continue;
            }

            total += group.counters().underruns();
        }

        return total;
    }

    /**
     * Attaches a {@link TurnSampler} to every current and future content group of {@code screenId}.
     *
     * <p>At most one sampler may be active per screen at a time.
     *
     * @param screenId the screen identifier (case-insensitive)
     * @param sampler the sampler to attach
     * @return {@code true} if the sampler was attached, or {@code false} if another sampler is already active
     * @throws IllegalArgumentException if no screen with {@code screenId} exists
     */
    public boolean attachTurnSampler(String screenId, TurnSampler sampler) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(sampler, "sampler");
        EngineScreen screen = requireScreen(screenId);

        if (!screen.activeSampler.compareAndSet(null, sampler)) {
            return false;
        }

        for (ContentGroup group : screen.groups.values()) {
            if (!group.isClosed()) {
                group.setTurnSampler(sampler);
            }
        }

        return true;
    }

    /**
     * Detaches {@code sampler} from {@code screenId} and all of its content groups if it is currently attached.
     *
     * <p>Calling this method after the screen has been removed or with a non-matching sampler is a no-op.
     *
     * @param screenId the screen identifier (case-insensitive)
     * @param sampler the sampler previously passed to {@link #attachTurnSampler(String, TurnSampler)}
     */
    public void detachTurnSampler(String screenId, TurnSampler sampler) {
        Objects.requireNonNull(screenId, "screenId");
        Objects.requireNonNull(sampler, "sampler");
        EngineScreen screen = screens.get(normalizeId(screenId));

        if (screen == null || !screen.activeSampler.compareAndSet(sampler, null)) {
            return;
        }

        for (ContentGroup group : screen.groups.values()) {
            group.setTurnSampler(null);
        }
    }

    long tickOnce() {
        pendingDestroys.removeIf(ContentGroup::isClosed);
        long nowNanos = ticker.nanos();
        long earliestDue = Long.MAX_VALUE;

        for (EngineScreen screen : screens.values()) {
            for (ResolvedSource key : List.copyOf(screen.groups.keySet())) {
                ContentGroup group = screen.groups.get(key);
                if (group == null || group.isClosed()) {
                    continue;
                }

                if (group.isGraceExpired(nowNanos)) {
                    if (screen.groups.remove(key, group)) {
                        releaseCanvasMemory(group);
                        pendingDestroys.add(group);
                        group.postDestroy();
                    }
                    continue;
                }

                long due = group.nextDueNanos();
                if (due <= nowNanos) {
                    group.schedule();
                } else if (due < earliestDue) {
                    earliestDue = due;
                }

                long graceExpiry = group.graceExpiryNanos();
                if (graceExpiry < earliestDue) {
                    earliestDue = graceExpiry;
                }
            }
        }

        return earliestDue;
    }

    private void evaluateViewerOnScreen(EngineScreen screen, PlayerSnapshot snapshot) {
        UUID playerId = snapshot.playerId();
        ViewerAssignment current = screen.viewerAssignments.get(playerId);
        ViewerStatus currentStatus = current == null ? ViewerStatus.ABSENT : current.status();
        ViewerStatus targetStatus = ViewerCuller.evaluate(
                screen.layout, screen.viewDistance, screen.updateDistance, currentStatus, snapshot);

        if (targetStatus == ViewerStatus.ABSENT) {
            removeViewerFromScreen(screen, playerId, true);
            return;
        }

        ResolvedSource rawSource = screen.effectiveSource(playerId);
        if (rawSource == null) {
            removeViewerFromScreen(screen, playerId, true);
            return;
        }

        ResolvedSource targetSource = expandForViewer(rawSource, playerId, snapshot.playerName());

        if (current == null) {
            enterViewerIntoGroup(screen, playerId, targetSource, targetStatus);
        } else if (!current.source().equals(targetSource)) {
            CompletableFuture<Void> ignored = moveViewerBetweenGroups(
                            screen, playerId, current.source(), targetSource, targetStatus)
                    .exceptionally(failure -> null);
        } else if (current.status() != targetStatus) {
            screen.viewerAssignments.put(playerId, new ViewerAssignment(targetSource, targetStatus));
            ContentGroup group = screen.groups.get(targetSource);
            if (group != null) {
                group.postViewerStatus(playerId, targetStatus);
            }
        }
    }

    private void enterViewerIntoGroup(
            EngineScreen screen, UUID playerId, ResolvedSource targetSource, ViewerStatus targetStatus) {
        ContentGroup group = findOrCreateGroup(screen, targetSource);
        screen.viewerAssignments.put(playerId, new ViewerAssignment(targetSource, targetStatus));
        group.postViewerEnter(playerId, targetStatus);
    }

    private CompletableFuture<Void> moveViewerBetweenGroups(
            EngineScreen screen,
            UUID playerId,
            ResolvedSource oldSource,
            ResolvedSource newSource,
            ViewerStatus targetStatus) {
        GroupResolution resolution = ensureGroupAndResolve(screen, newSource);
        ContentGroup newGroup = resolution.group();

        ContentGroup oldGroup = screen.groups.get(oldSource);
        if (oldGroup != null) {
            oldGroup.postViewerTransferOut(playerId);
        }

        screen.viewerAssignments.put(playerId, new ViewerAssignment(newSource, targetStatus));
        newGroup.postViewerTransferIn(playerId, targetStatus);

        return resolution.future();
    }

    private void removeViewerFromScreen(EngineScreen screen, UUID playerId, boolean destroyFrames) {
        ViewerAssignment removed = screen.viewerAssignments.remove(playerId);
        if (removed == null) {
            return;
        }

        ContentGroup group = screen.groups.get(removed.source());
        if (group != null) {
            if (destroyFrames) {
                group.postViewerLeave(playerId);
            } else {
                group.postViewerDetach(playerId);
            }
        }
    }

    private void detachPlayerFromAllScreens(UUID playerId, boolean destroyFrames) {
        for (EngineScreen screen : screens.values()) {
            removeViewerFromScreen(screen, playerId, destroyFrames);
        }
    }

    private List<CompletableFuture<Void>> reassignViewers(EngineScreen screen, @Nullable UUID onlyPlayerId) {
        List<CompletableFuture<Void>> loads = new ArrayList<>();

        for (UUID playerId : List.copyOf(screen.viewerAssignments.keySet())) {
            if (onlyPlayerId != null && !onlyPlayerId.equals(playerId)) {
                continue;
            }

            ViewerAssignment current = screen.viewerAssignments.get(playerId);
            if (current == null) {
                continue;
            }

            ResolvedSource rawSource = screen.effectiveSource(playerId);
            if (rawSource == null) {
                removeViewerFromScreen(screen, playerId, true);
                continue;
            }

            PlayerSnapshot snapshot = playerSnapshots.get(playerId);
            String playerName = snapshot != null ? snapshot.playerName() : "";
            ResolvedSource targetSource = expandForViewer(rawSource, playerId, playerName);

            if (!current.source().equals(targetSource)) {
                loads.add(moveViewerBetweenGroups(screen, playerId, current.source(), targetSource, current.status()));
            }
        }

        return loads;
    }

    private ContentGroup findOrCreateGroup(EngineScreen screen, ResolvedSource resolved) {
        GroupResolution resolution = ensureGroupAndResolve(screen, resolved);
        CompletableFuture<Void> ignored = resolution.future().exceptionally(failure -> null);

        return resolution.group();
    }

    private GroupResolution ensureGroupAndResolve(EngineScreen screen, ResolvedSource resolved) {
        long requiredBytes = Math.multiplyExact((long) screen.layout.mapCount(), Canvas.MAP_BYTES);

        while (true) {
            ContentGroup existing = screen.groups.get(resolved);
            if (existing != null && !existing.isClosed()) {
                return new GroupResolution(existing, CompletableFuture.completedFuture(null));
            }

            reserveCanvasMemory(requiredBytes);

            var callbacks = new GroupCallbacks(
                    viewerId -> listener.onViewerEnter(screen.id, viewerId),
                    viewerId -> listener.onViewerLeave(screen.id, viewerId),
                    (source, failure) -> listener.onSourceError(screen.id, source, failure),
                    () -> listener.onPlaybackEnd(screen.id),
                    this::wakeClock);

            var candidate = new ContentGroup(
                    screen.id,
                    screen.layout,
                    resolved,
                    groupConfig,
                    transport,
                    globalBudget,
                    ticker,
                    callbacks,
                    logger,
                    broadcastExecutor);

            long initialGeneration = candidate.generation();
            TurnSampler initialSampler = screen.activeSampler.get();
            if (initialSampler != null) {
                candidate.setTurnSampler(initialSampler);
            }

            boolean inserted;
            if (existing == null) {
                inserted = screen.groups.putIfAbsent(resolved, candidate) == null;
            } else {
                inserted = screen.groups.replace(resolved, existing, candidate);
            }

            if (inserted) {
                TurnSampler currentSampler = screen.activeSampler.get();
                if (currentSampler != initialSampler) {
                    candidate.setTurnSampler(currentSampler);
                }

                Boolean override = screen.loopingOverride;
                if (override != null && resolved.equals(screen.globalSource)) {
                    candidate.postSetLooping(override);
                }
                wakeClock();
                return new GroupResolution(candidate, resolveIntoGroup(screen, candidate, resolved, initialGeneration));
            }

            memoryBudget.release(requiredBytes);
        }
    }

    private CompletableFuture<Void> resolveIntoGroup(
            EngineScreen screen, ContentGroup group, ResolvedSource resolved, long generation) {
        var context = new SourceContext(screen.layout, palette);
        CompletableFuture<FrameProvider> future = resolvers.resolve(resolved.source(), context);

        return future.handle((provider, failure) -> {
            if (failure != null) {
                RuntimeException unwrapped = unwrapFailure(failure);
                group.postProviderFailed(generation, unwrapped);
                throw unwrapped;
            }

            group.postProviderLoaded(generation, provider);
            return null;
        });
    }

    private void reserveCanvasMemory(long bytes) {
        memoryBudget.acquireOrThrow(bytes, "canvas memory budget exceeded");
    }

    private void releaseCanvasMemory(ContentGroup group) {
        memoryBudget.release(group.canvasMemoryBytes());
    }

    private static boolean isTemplatedUrl(ResolvedSource resolved) {
        return resolved.source() instanceof UrlSource urlSource
                && urlSource.template().hasVariables();
    }

    private static ResolvedSource expandForViewer(ResolvedSource raw, UUID playerId, String playerName) {
        if (!(raw.source() instanceof UrlSource urlSource)
                || !urlSource.template().hasVariables()) {
            return raw;
        }

        String expandedUrl = urlSource.template().expand(playerId, playerName);
        UrlSource expandedSource =
                new UrlSource(UrlTemplate.parse(expandedUrl), urlSource.refresh(), urlSource.options());

        return ResolvedSource.of(expandedSource, expandedUrl);
    }

    private void wakeClock() {
        if (clockThread != null) {
            clockThread.wake();
        }
    }

    private void stopExecutor(ExecutorService executor, String name, long deadlineNanos) {
        executor.shutdownNow();

        try {
            long waitNanos = Math.max(0L, deadlineNanos - ticker.nanos());

            if (!executor.awaitTermination(waitNanos, TimeUnit.NANOSECONDS)) {
                logger.log(System.Logger.Level.WARNING, "{0} was still running when the plugin stopped", name);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private EngineScreen requireScreen(String screenId) {
        EngineScreen screen = screens.get(normalizeId(screenId));

        if (screen == null) {
            throw new IllegalArgumentException("unknown screen: " + screenId);
        }

        return screen;
    }

    private static String normalizeId(String screenId) {
        return screenId.toLowerCase(Locale.ROOT);
    }

    private static RuntimeException unwrapFailure(Throwable failure) {
        Throwable cause = failure instanceof java.util.concurrent.CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;

        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }

        return new IllegalStateException("source resolution failed", cause);
    }

    private record ViewerAssignment(ResolvedSource source, ViewerStatus status) {}

    private record GroupResolution(ContentGroup group, CompletableFuture<Void> future) {}

    private static final class EngineScreen {
        private final String id;
        private final String ownerKey;
        private final ScreenLayout layout;
        private final int viewDistance;
        private final int updateDistance;
        private final Map<UUID, ResolvedSource> playerSources = new ConcurrentHashMap<>();
        private final Map<ResolvedSource, ContentGroup> groups = new ConcurrentHashMap<>();
        private final Map<UUID, ViewerAssignment> viewerAssignments = new ConcurrentHashMap<>();
        private final AtomicReference<@Nullable TurnSampler> activeSampler = new AtomicReference<>();
        private volatile @Nullable ResolvedSource globalSource;
        private volatile @Nullable Boolean loopingOverride;

        private EngineScreen(String id, String ownerKey, ScreenLayout layout, int viewDistance, int updateDistance) {
            this.id = id;
            this.ownerKey = ownerKey;
            this.layout = layout;
            this.viewDistance = viewDistance;
            this.updateDistance = updateDistance;
        }

        private @Nullable ResolvedSource effectiveSource(UUID playerId) {
            ResolvedSource perPlayer = playerSources.get(playerId);

            return perPlayer != null ? perPlayer : globalSource;
        }
    }
}
