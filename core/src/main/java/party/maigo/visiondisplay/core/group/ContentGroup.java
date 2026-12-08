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

package party.maigo.visiondisplay.core.group;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.exception.VisionDisplayException;
import party.maigo.visiondisplay.api.playback.PlaybackState;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.provider.FrameProvider;
import party.maigo.visiondisplay.core.provider.FrameReceiver;
import party.maigo.visiondisplay.core.provider.IndexedFrame;
import party.maigo.visiondisplay.core.provider.PulledFrameProvider;
import party.maigo.visiondisplay.core.provider.PushedFrameProvider;
import party.maigo.visiondisplay.core.schedule.Ticker;
import party.maigo.visiondisplay.core.tile.DirtySet;
import party.maigo.visiondisplay.core.tile.TileDiff;
import party.maigo.visiondisplay.core.transport.MapPatch;
import party.maigo.visiondisplay.core.transport.PatchBuilder;
import party.maigo.visiondisplay.core.transport.PreparedPatches;
import party.maigo.visiondisplay.core.transport.Transport;
import party.maigo.visiondisplay.core.viewer.ByteBudget;
import party.maigo.visiondisplay.core.viewer.GlobalByteBudget;
import party.maigo.visiondisplay.core.viewer.ViewerState;
import party.maigo.visiondisplay.core.viewer.ViewerStatus;

/**
 * Viewers of one screen sharing a {@link ResolvedSource}, together with their {@link Canvas}, dirty sets, byte budgets
 * and {@link FrameProvider}.
 *
 * <p>All mutable broadcast state ({@link #canvas}, {@link #sharedDirty}, {@link #viewers}, {@link #provider}) is
 * confined to the single thread running {@link #turn(long)} via {@link GroupTurn} (P6). External threads post commands
 * and never touch internal state directly.
 */
public final class ContentGroup {
    private final String screenId;
    private final ScreenLayout layout;
    private final ResolvedSource resolvedSource;
    private final GroupConfig config;
    private final Transport transport;
    private final GlobalByteBudget globalBudget;
    private final Ticker ticker;
    private final GroupCallbacks callbacks;
    private final System.Logger logger;
    private final GroupCounters counters;
    private final GroupTurn groupTurn;

    private final Canvas canvas;
    private final DirtySet sharedDirty;
    private final long[] frameDirtyScratch;
    private final PatchBuilder patchBuilder;
    private final Map<UUID, ViewerState> viewers = new HashMap<>();

    private final ConcurrentHashMap<UUID, ViewerCommand> pendingViewerCommands = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<GroupCommand> pendingGroupCommands = new ConcurrentLinkedQueue<>();
    private final AtomicReference<@Nullable PendingFrame> pendingFrame = new AtomicReference<>();
    private final AtomicLong generationCounter = new AtomicLong(1L);

    private @Nullable FrameProvider provider;
    private PlaybackState playbackState = PlaybackState.STOPPED;
    private long playbackStartNanos;
    private long playbackPositionNanos;
    private @Nullable Boolean pendingLoopingOverride;
    private boolean seekRedrawPending;
    private volatile PlaybackState publishedState = PlaybackState.STOPPED;
    private volatile long publishedDurationNanos;
    private volatile boolean publishedLooping;
    private volatile long publishedPositionNanos;
    private volatile long publishedAnchorNanos;
    private volatile long nextDueNanos = Long.MAX_VALUE;
    private volatile long emptySinceNanos;
    private volatile boolean closed;
    private volatile @Nullable TurnSampler activeSampler;

    /**
     * Creates a content group for {@code resolvedSource} on {@code screenId}.
     *
     * @param screenId the owning screen identifier
     * @param layout the immutable screen layout
     * @param resolvedSource the resolved source key
     * @param config the broadcast parameters
     * @param transport the packet transport
     * @param globalBudget the shared server-wide byte budget
     * @param ticker the monotonic time source
     * @param callbacks the engine event callbacks
     * @param logger the injected logger for unexpected turn failures
     * @param broadcastExecutor the executor running group turns
     */
    public ContentGroup(
            String screenId,
            ScreenLayout layout,
            ResolvedSource resolvedSource,
            GroupConfig config,
            Transport transport,
            GlobalByteBudget globalBudget,
            Ticker ticker,
            GroupCallbacks callbacks,
            System.Logger logger,
            Executor broadcastExecutor) {
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.layout = Objects.requireNonNull(layout, "layout");
        this.resolvedSource = Objects.requireNonNull(resolvedSource, "resolvedSource");
        this.config = Objects.requireNonNull(config, "config");
        this.transport = Objects.requireNonNull(transport, "transport");
        this.globalBudget = Objects.requireNonNull(globalBudget, "globalBudget");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.logger = Objects.requireNonNull(logger, "logger");
        Objects.requireNonNull(broadcastExecutor, "broadcastExecutor");

        long nowNanos = ticker.nanos();
        this.counters = new GroupCounters(nowNanos);
        this.emptySinceNanos = nowNanos;
        this.canvas = new Canvas(layout.columns(), layout.rows());
        this.sharedDirty = new DirtySet(layout.mapCount());
        this.frameDirtyScratch = new long[layout.mapCount()];
        this.patchBuilder = new PatchBuilder();
        this.groupTurn = new GroupTurn(broadcastExecutor, this, ticker);
    }

    /**
     * Returns the owning screen identifier.
     *
     * @return the screen id
     */
    public String screenId() {
        return screenId;
    }

    /**
     * Returns the resolved source key of this group.
     *
     * @return the resolved source
     */
    public ResolvedSource resolvedSource() {
        return resolvedSource;
    }

    /**
     * Returns the canvas byte footprint accounted against the global memory budget (P9).
     *
     * @return {@code layout.mapCount() * Canvas.MAP_BYTES}
     */
    public long canvasMemoryBytes() {
        return canvas.byteLength();
    }

    /**
     * Returns the current generation number used to drop stale async loads (P21).
     *
     * @return the current generation
     */
    public long generation() {
        return generationCounter.get();
    }

    /**
     * Increments and returns the next generation number (P21).
     *
     * @return the new generation
     */
    public long advanceGeneration() {
        return generationCounter.incrementAndGet();
    }

    /**
     * Returns the runtime counters of this group.
     *
     * @return the group counters
     */
    public GroupCounters counters() {
        return counters;
    }

    /**
     * Returns the next monotonic timestamp at which the clock thread should schedule a turn, or {@link Long#MAX_VALUE}
     * when idle.
     *
     * @return next due time in nanoseconds
     */
    public long nextDueNanos() {
        return nextDueNanos;
    }

    /**
     * Returns whether this group has been closed.
     *
     * @return {@code true} if closed
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Returns the monotonic timestamp at which this empty group's grace period expires, or {@link Long#MAX_VALUE} if
     * the group currently has viewers or is closed.
     *
     * @return grace expiry timestamp in nanoseconds
     */
    public long graceExpiryNanos() {
        long since = emptySinceNanos;

        if (closed || since == -1L) {
            return Long.MAX_VALUE;
        }

        return since + config.groupGrace().toNanos();
    }

    /**
     * Returns whether this group has had no viewers for at least {@code groupGrace} at {@code nowNanos} (P11).
     *
     * @param nowNanos the current monotonic timestamp in nanoseconds
     * @return {@code true} if the empty grace period has elapsed
     */
    public boolean isGraceExpired(long nowNanos) {
        long since = emptySinceNanos;

        return !closed
                && since != -1L
                && nowNanos - since >= config.groupGrace().toNanos();
    }

    /** Schedules a turn of this group on the broadcast pool (P6). */
    public void schedule() {
        if (!closed) {
            groupTurn.schedule();
        }
    }

    /**
     * Attaches or detaches a {@link TurnSampler} to record broadcast turn durations (P3).
     *
     * @param sampler the sampler to attach, or {@code null} to stop sampling
     */
    public void setTurnSampler(@Nullable TurnSampler sampler) {
        this.activeSampler = sampler;
    }

    /**
     * Posts a viewer entry into this group from {@link ViewerStatus#ABSENT}, spawning item frames and emitting an enter
     * callback.
     *
     * @param viewerId the player unique id
     * @param initialStatus {@link ViewerStatus#ACTIVE} or {@link ViewerStatus#PAUSED}
     */
    public void postViewerEnter(UUID viewerId, ViewerStatus initialStatus) {
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(initialStatus, "initialStatus");

        if (initialStatus == ViewerStatus.ABSENT) {
            throw new IllegalArgumentException("initialStatus must not be ABSENT");
        }

        pendingViewerCommands.put(viewerId, new EnterViewer(initialStatus, true));
        schedule();
    }

    /**
     * Posts a viewer transfer into this group from another group of the same screen: item frames are already spawned on
     * the client, so no spawn packet or enter event is emitted while all tiles are marked dirty.
     *
     * @param viewerId the player unique id
     * @param initialStatus {@link ViewerStatus#ACTIVE} or {@link ViewerStatus#PAUSED}
     */
    public void postViewerTransferIn(UUID viewerId, ViewerStatus initialStatus) {
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(initialStatus, "initialStatus");

        if (initialStatus == ViewerStatus.ABSENT) {
            throw new IllegalArgumentException("initialStatus must not be ABSENT");
        }

        pendingViewerCommands.put(viewerId, new EnterViewer(initialStatus, false));
        schedule();
    }

    /**
     * Posts a viewer culling status change ({@link ViewerStatus#ACTIVE} or {@link ViewerStatus#PAUSED}).
     *
     * @param viewerId the player unique id
     * @param status the new status
     */
    public void postViewerStatus(UUID viewerId, ViewerStatus status) {
        Objects.requireNonNull(viewerId, "viewerId");
        Objects.requireNonNull(status, "status");

        if (status == ViewerStatus.ABSENT) {
            throw new IllegalArgumentException("use postViewerLeave for ABSENT");
        }

        pendingViewerCommands.put(viewerId, new UpdateViewerStatus(status));
        schedule();
    }

    /**
     * Posts a viewer departure from this group, destroying its item frames on the client and emitting a leave callback.
     *
     * @param viewerId the player unique id
     */
    public void postViewerLeave(UUID viewerId) {
        Objects.requireNonNull(viewerId, "viewerId");
        pendingViewerCommands.put(viewerId, new LeaveViewer(true, true));
        schedule();
    }

    /**
     * Posts a viewer detachment from this group without sending destroy packets while still emitting a leave callback
     * (for respawn, world change or quit).
     *
     * @param viewerId the player unique id
     */
    public void postViewerDetach(UUID viewerId) {
        Objects.requireNonNull(viewerId, "viewerId");
        pendingViewerCommands.put(viewerId, new LeaveViewer(false, true));
        schedule();
    }

    /**
     * Posts a viewer transfer out of this group to another group of the same screen: neither destroy packets nor a
     * screen leave callback are emitted.
     *
     * @param viewerId the player unique id
     */
    public void postViewerTransferOut(UUID viewerId) {
        Objects.requireNonNull(viewerId, "viewerId");
        pendingViewerCommands.put(viewerId, new LeaveViewer(false, false));
        schedule();
    }

    /**
     * Posts a newly resolved {@link FrameProvider} for {@code generation}, closing it immediately if this group is
     * already closed (P8, P21).
     *
     * @param generation the generation for which the load was started
     * @param newProvider the resolved frame provider
     */
    public void postProviderLoaded(long generation, FrameProvider newProvider) {
        Objects.requireNonNull(newProvider, "newProvider");

        if (closed) {
            newProvider.close();
            return;
        }

        pendingGroupCommands.add(new ProviderLoaded(generation, newProvider));

        if (closed) {
            drainAndCloseQueuedProviders();
            return;
        }

        schedule();
    }

    /**
     * Posts a source loading failure for {@code generation} (P21).
     *
     * @param generation the generation for which the load was started
     * @param failure the failure exception
     */
    public void postProviderFailed(long generation, RuntimeException failure) {
        Objects.requireNonNull(failure, "failure");
        pendingGroupCommands.add(new ProviderFailed(generation, failure));
        schedule();
    }

    /**
     * Publishes a complete pushed frame for {@code generation}, replacing any unapplied pending frame (P4, P21).
     *
     * @param generation the generation of the provider pushing the frame
     * @param frame the tile-ordered indexed frame
     */
    public void postPushedFrame(long generation, IndexedFrame frame) {
        Objects.requireNonNull(frame, "frame");
        pendingFrame.set(new PendingFrame(generation, frame));
        schedule();
    }

    /**
     * Posts a playback state change for pulled providers.
     *
     * @param state the target playback state
     */
    public void postPlaybackState(PlaybackState state) {
        Objects.requireNonNull(state, "state");
        pendingGroupCommands.add(new SetPlaybackState(state));
        schedule();
    }

    /**
     * Posts a seek request for pulled providers.
     *
     * @param positionNanos the target playback position in nanoseconds
     */
    public void postSeek(long positionNanos) {
        if (positionNanos < 0L) {
            throw new IllegalArgumentException("positionNanos must not be negative: " + positionNanos);
        }

        pendingGroupCommands.add(new SeekPlayback(positionNanos));
        schedule();
    }

    /**
     * Posts a looping flag update for pulled providers.
     *
     * @param looping {@code true} to loop continuously, {@code false} to stop at the end
     */
    public void postSetLooping(boolean looping) {
        pendingGroupCommands.add(new SetLooping(looping));
        schedule();
    }

    /**
     * Returns the current published playback state (thread-safe).
     *
     * @return current playback state
     */
    public PlaybackState playbackState() {
        return publishedState;
    }

    /**
     * Returns the current published media duration in nanoseconds (thread-safe).
     *
     * @return duration in nanoseconds, or {@code 0} for static sources
     */
    public long playbackDurationNanos() {
        return publishedDurationNanos;
    }

    /**
     * Returns whether looping is currently enabled (thread-safe).
     *
     * @return {@code true} if looping
     */
    public boolean isPlaybackLooping() {
        return publishedLooping;
    }

    /**
     * Returns the current playback position in nanoseconds at {@code nowNanos} (thread-safe).
     *
     * @param nowNanos monotonic timestamp from the engine's {@link Ticker}
     * @return position in nanoseconds, clamped to duration when non-looping
     */
    public long playbackPositionNanos(long nowNanos) {
        PlaybackState state = publishedState;
        long basePos = publishedPositionNanos;
        long duration = publishedDurationNanos;

        if (state != PlaybackState.PLAYING || duration <= 0L) {
            return duration > 0L ? Math.min(basePos, duration) : 0L;
        }

        long elapsed = Math.max(0L, nowNanos - publishedAnchorNanos);
        long raw = basePos + elapsed;

        if (publishedLooping) {
            return raw % duration;
        }

        return Math.min(raw, duration);
    }

    /** Triggers a refresh on the current pushed provider, if any. */
    public void postRefresh() {
        pendingGroupCommands.add(new RefreshProvider());
        schedule();
    }

    /** Posts destruction of this group, destroying item frames for any remaining viewers. */
    public void postDestroy() {
        pendingGroupCommands.add(new DestroyGroup());
        schedule();
    }

    /**
     * Synchronously destroys this group after the broadcast pool has stopped, closing any open or queued providers and
     * destroying item frames for remaining viewers (P8).
     */
    public void destroyNow() {
        if (closed) {
            drainAndCloseQueuedProviders();
            return;
        }

        handleDestroy();
    }

    void turn(long nowNanos) {
        if (closed) {
            return;
        }

        TurnSampler sampler = activeSampler;

        try {
            drainViewerCommands(nowNanos);
            drainGroupCommands(nowNanos);

            if (closed) {
                return;
            }

            if (viewers.isEmpty()) {
                handleEmptyGroup(nowNanos);
                return;
            }

            applyIncomingFrame(nowNanos);
            deliverToViewers(nowNanos);
            publishViewerCounts();
        } finally {
            if (sampler != null) {
                sampler.record(Math.max(0L, ticker.nanos() - nowNanos));
            }
        }
    }

    void fail(RuntimeException failure) {
        playbackState = PlaybackState.STOPPED;
        publishedState = PlaybackState.STOPPED;
        nextDueNanos = Long.MAX_VALUE;
        closeCurrentProvider();
        logger.log(System.Logger.Level.WARNING, "Content group turn failed for screen " + screenId, failure);
        callbacks.onSourceError().accept(resolvedSource.source(), failure);
    }

    private void drainViewerCommands(long nowNanos) {
        if (pendingViewerCommands.isEmpty()) {
            return;
        }

        for (UUID viewerId : List.copyOf(pendingViewerCommands.keySet())) {
            ViewerCommand command = pendingViewerCommands.remove(viewerId);
            if (command != null) {
                applyViewerCommand(viewerId, command, nowNanos);
            }
        }
    }

    private void applyViewerCommand(UUID viewerId, ViewerCommand command, long nowNanos) {
        switch (command) {
            case EnterViewer enter -> handleViewerEnter(viewerId, enter, nowNanos);
            case UpdateViewerStatus update -> handleViewerStatus(viewerId, update.status());
            case LeaveViewer leave -> handleViewerLeave(viewerId, leave, nowNanos);
        }
    }

    private void handleViewerEnter(UUID viewerId, EnterViewer enter, long nowNanos) {
        boolean wasEmpty = viewers.isEmpty();
        ViewerState existing = viewers.get(viewerId);

        if (existing != null) {
            existing.setCulledPaused(enter.initialStatus() == ViewerStatus.PAUSED);
            if (!enter.spawnAndNotify()) {
                existing.markAllDirty();
            }
            return;
        }

        var viewer = new ViewerState(
                viewerId, enter.initialStatus(), config.bandwidthPerViewerBytes(), layout.mapCount(), nowNanos);

        if (enter.spawnAndNotify()) {
            transport.spawnItemFrames(viewerId, layout);
        }

        viewer.markFramesSpawned();
        viewers.put(viewerId, viewer);

        if (enter.spawnAndNotify()) {
            callbacks.onViewerEnter().accept(viewerId);
        }

        if (wasEmpty) {
            emptySinceNanos = -1L;
            notifyProviderActiveViewers(nowNanos);
        }
    }

    private void handleViewerStatus(UUID viewerId, ViewerStatus status) {
        ViewerState viewer = viewers.get(viewerId);
        if (viewer == null) {
            return;
        }

        viewer.setCulledPaused(status == ViewerStatus.PAUSED);
        viewer.rejoinSharedIfClean();
    }

    private void handleViewerLeave(UUID viewerId, LeaveViewer leave, long nowNanos) {
        ViewerState removed = viewers.remove(viewerId);
        if (removed == null) {
            return;
        }

        if (leave.destroyFrames() && removed.hasFramesSpawned()) {
            transport.destroyItemFrames(viewerId, layout);
        }

        if (leave.notifyLeave()) {
            callbacks.onViewerLeave().accept(viewerId);
        }

        if (viewers.isEmpty()) {
            emptySinceNanos = nowNanos;
            notifyProviderNoViewers();
            callbacks.onWakeClock().run();
        }
    }

    private void drainGroupCommands(long nowNanos) {
        GroupCommand command;

        while ((command = pendingGroupCommands.poll()) != null) {
            applyGroupCommand(command, nowNanos);

            if (closed) {
                drainAndCloseQueuedProviders();
                return;
            }
        }
    }

    private void applyGroupCommand(GroupCommand command, long nowNanos) {
        switch (command) {
            case ProviderLoaded loaded -> handleProviderLoaded(loaded.generation(), loaded.provider(), nowNanos);
            case ProviderFailed failed -> handleProviderFailed(failed.generation(), failed.failure());
            case SetPlaybackState setState -> handleSetPlaybackState(setState.state(), nowNanos);
            case SeekPlayback seek -> handleSeek(seek.positionNanos(), nowNanos);
            case SetLooping setLooping -> handleSetLooping(setLooping.looping());
            case RefreshProvider ignored -> handleRefresh();
            case DestroyGroup ignored -> handleDestroy();
        }
    }

    private void handleProviderLoaded(long generation, FrameProvider newProvider, long nowNanos) {
        if (generation != generationCounter.get()) {
            newProvider.close();
            return;
        }

        closeCurrentProvider();
        provider = newProvider;

        switch (newProvider) {
            case PushedFrameProvider pushed -> {
                playbackState = PlaybackState.STOPPED;
                playbackPositionNanos = 0L;
                playbackStartNanos = nowNanos;
                seekRedrawPending = false;
                publishedDurationNanos = 0L;
                publishedLooping = false;
                publishPlaybackSnapshot();
                pushed.start(new GroupFrameReceiver(generation));
                if (viewers.isEmpty()) {
                    pushed.onNoViewers();
                }
            }
            case PulledFrameProvider pulled -> {
                if (pendingLoopingOverride != null) {
                    pulled.setLooping(pendingLoopingOverride);
                    pendingLoopingOverride = null;
                }

                publishedDurationNanos = Math.max(0L, pulled.durationNanos());
                publishedLooping = pulled.isLooping();
                playbackState = PlaybackState.PLAYING;
                playbackStartNanos = nowNanos;
                playbackPositionNanos = 0L;
                seekRedrawPending = false;
                publishPlaybackSnapshot();

                if (viewers.isEmpty()) {
                    nextDueNanos = Long.MAX_VALUE;
                    pulled.onNoViewers();
                } else {
                    nextDueNanos = nowNanos;
                    callbacks.onWakeClock().run();
                }
            }
        }
    }

    private void handleProviderFailed(long generation, RuntimeException failure) {
        if (generation != generationCounter.get()) {
            return;
        }

        String reason = failure instanceof VisionDisplayException && failure.getMessage() != null
                ? failure.getMessage()
                : failure.getClass().getSimpleName();
        logger.log(
                System.Logger.Level.WARNING,
                "Source load failed for screen {0}: {1}",
                sanitizeForLog(screenId),
                sanitizeForLog(reason));
        callbacks.onSourceError().accept(resolvedSource.source(), failure);
    }

    private void handleSetPlaybackState(PlaybackState state, long nowNanos) {
        if (!(provider instanceof PulledFrameProvider pulled)) {
            playbackState = PlaybackState.STOPPED;
            publishPlaybackSnapshot();
            return;
        }

        if (state == playbackState) {
            return;
        }

        if (playbackState == PlaybackState.PLAYING) {
            playbackPositionNanos = currentPlaybackPosition(nowNanos);
        }

        if (state == PlaybackState.PLAYING && pulled.isEnded()) {
            playbackPositionNanos = 0L;
            pulled.seek(0L);
        }

        playbackState = state;

        if (state == PlaybackState.PLAYING) {
            playbackStartNanos = nowNanos;
            if (!viewers.isEmpty()) {
                nextDueNanos = nowNanos;
                callbacks.onWakeClock().run();
            }
        } else {
            nextDueNanos = Long.MAX_VALUE;
        }

        publishPlaybackSnapshot();
    }

    private void handleSeek(long positionNanos, long nowNanos) {
        long duration = publishedDurationNanos;
        long clamped = duration > 0L ? Math.min(positionNanos, duration) : 0L;
        playbackPositionNanos = clamped;
        playbackStartNanos = nowNanos;
        sharedDirty.markAll();

        for (ViewerState viewer : viewers.values()) {
            viewer.markAllDirty();
        }

        if (provider instanceof PulledFrameProvider pulled) {
            pulled.seek(clamped);
            seekRedrawPending = playbackState != PlaybackState.PLAYING;
            if (!viewers.isEmpty() && playbackState == PlaybackState.PLAYING) {
                nextDueNanos = nowNanos;
                callbacks.onWakeClock().run();
            }
        }

        publishPlaybackSnapshot();
    }

    private void handleSetLooping(boolean looping) {
        if (provider instanceof PulledFrameProvider pulled) {
            pulled.setLooping(looping);
            publishedLooping = pulled.isLooping();
        } else {
            pendingLoopingOverride = looping;
            publishedLooping = looping;
        }
    }

    private void publishPlaybackSnapshot() {
        publishedPositionNanos = playbackPositionNanos;
        publishedAnchorNanos = playbackStartNanos;
        publishedState = playbackState;
    }

    private void handleRefresh() {
        if (provider instanceof PushedFrameProvider pushed) {
            pushed.refresh();
        }
    }

    private void handleDestroy() {
        closed = true;
        nextDueNanos = Long.MAX_VALUE;
        closeCurrentProvider();
        drainAndCloseQueuedProviders();

        for (ViewerState viewer : viewers.values()) {
            if (viewer.hasFramesSpawned()) {
                transport.destroyItemFrames(viewer.id(), layout);
            }
        }

        viewers.clear();
        counters.recordViewerCounts(0, 0);
    }

    private void drainAndCloseQueuedProviders() {
        GroupCommand command;

        while ((command = pendingGroupCommands.poll()) != null) {
            if (command instanceof ProviderLoaded loaded) {
                loaded.provider().close();
            }
        }
    }

    private void handleEmptyGroup(long nowNanos) {
        if (emptySinceNanos == -1L) {
            emptySinceNanos = nowNanos;
        }

        nextDueNanos = Long.MAX_VALUE;
        counters.recordViewerCounts(0, 0);
    }

    private void applyIncomingFrame(long nowNanos) {
        PendingFrame pushed = pendingFrame.getAndSet(null);

        if (pushed != null) {
            applyPushedFrame(pushed);
            return;
        }

        if (provider instanceof PulledFrameProvider pulled) {
            if (playbackState == PlaybackState.PLAYING) {
                applyPulledFrame(pulled, nowNanos);
            } else if (seekRedrawPending) {
                applyPausedSeekFrame(pulled, nowNanos);
            }
        }
    }

    private void applyPausedSeekFrame(PulledFrameProvider pulled, long nowNanos) {
        Arrays.fill(frameDirtyScratch, 0L);
        boolean ready = pulled.advance(playbackPositionNanos, canvas.pixels(), frameDirtyScratch);

        if (!ready) {
            scheduleNextDue(nowNanos + config.minFrameIntervalNanos());
            return;
        }

        seekRedrawPending = false;
        nextDueNanos = Long.MAX_VALUE;

        if (hasAnyDirtyBit(frameDirtyScratch)) {
            markDirtyForAllViewers(frameDirtyScratch);
        }
    }

    private void applyPushedFrame(PendingFrame pending) {
        if (pending.generation() != generationCounter.get()) {
            return;
        }

        IndexedFrame frame = pending.frame();
        if (frame.columns() != layout.columns() || frame.rows() != layout.rows()) {
            return;
        }

        Arrays.fill(frameDirtyScratch, 0L);
        int changed = TileDiff.diffScreen(canvas.pixels(), frame.pixels(), frameDirtyScratch);

        if (changed > 0) {
            markDirtyForAllViewers(frameDirtyScratch);
        }
    }

    private void applyPulledFrame(PulledFrameProvider pulled, long nowNanos) {
        if (nowNanos < nextDueNanos) {
            return;
        }

        long positionNanos = currentPlaybackPosition(nowNanos);
        Arrays.fill(frameDirtyScratch, 0L);
        boolean ready = pulled.advance(positionNanos, canvas.pixels(), frameDirtyScratch);

        if (!ready) {
            counters.recordUnderrun();
            scheduleNextDue(nowNanos + config.minFrameIntervalNanos());
            return;
        }

        if (hasAnyDirtyBit(frameDirtyScratch)) {
            markDirtyForAllViewers(frameDirtyScratch);
        }

        if (pulled.isEnded()) {
            playbackPositionNanos = publishedDurationNanos;
            playbackStartNanos = nowNanos;
            playbackState = PlaybackState.STOPPED;
            publishPlaybackSnapshot();
            nextDueNanos = Long.MAX_VALUE;
            callbacks.onPlaybackEnd().run();
            return;
        }

        long providerDelay = pulled.nextFrameDelayNanos(positionNanos);
        if (providerDelay == Long.MAX_VALUE) {
            nextDueNanos = Long.MAX_VALUE;
        } else {
            long delay = Math.max(config.minFrameIntervalNanos(), Math.max(0L, providerDelay));
            scheduleNextDue(nowNanos + delay);
        }
    }

    private void deliverToViewers(long nowNanos) {
        boolean anySent = false;
        boolean anyRemainingDirty = false;

        if (!sharedDirty.isEmpty()) {
            anySent |= deliverSharedDirty(nowNanos);
            sharedDirty.clear();
        }

        for (ViewerState viewer : viewers.values()) {
            if (viewer.isHandledThisTurn()) {
                viewer.setHandledThisTurn(false);
                if (viewer.hasOwnDirty()) {
                    anyRemainingDirty = true;
                }
                continue;
            }

            if (viewer.isCulledPaused() || !viewer.hasOwnDirty()) {
                continue;
            }

            anySent |= deliverLateViewer(viewer, nowNanos);

            if (viewer.hasOwnDirty()) {
                anyRemainingDirty = true;
            }
        }

        if (anySent) {
            counters.recordFrameSent(nowNanos);
        }

        if (anyRemainingDirty) {
            long retryAt = nowNanos + config.minFrameIntervalNanos();
            if (retryAt < nextDueNanos) {
                scheduleNextDue(retryAt);
            }
        }
    }

    private boolean deliverSharedDirty(long nowNanos) {
        boolean hasUpToDate = false;

        for (ViewerState viewer : viewers.values()) {
            if (viewer.isUpToDate()) {
                hasUpToDate = true;
                break;
            }
        }

        if (!hasUpToDate) {
            return false;
        }

        List<MapPatch> patches = patchBuilder.build(canvas, layout, sharedDirty, 0);
        if (patches.isEmpty()) {
            return false;
        }

        PreparedPatches prepared = transport.prepare(patches);
        boolean sent = false;

        try {
            for (ViewerState viewer : viewers.values()) {
                if (viewer.isUpToDate()) {
                    viewer.setHandledThisTurn(true);
                    sent |= sendSharedToViewer(viewer, patches, prepared, nowNanos);
                }
            }
        } finally {
            prepared.close();
        }

        return sent;
    }

    private boolean sendSharedToViewer(
            ViewerState viewer, List<MapPatch> patches, PreparedPatches prepared, long nowNanos) {
        if (!transport.isWritable(viewer.id())) {
            viewer.keepDirty(patches, 0, layout);
            viewer.setThrottled(true);
            counters.recordDropped();
            return false;
        }

        int count = affordable(viewer.budget(), patches, nowNanos);
        boolean sent = false;

        if (count > 0) {
            int bytes = transport.send(viewer.id(), prepared, 0, count);
            counters.recordBytesSent(bytes);
            viewer.setThrottled(false);
            sent = true;
        } else {
            viewer.setThrottled(true);
            counters.recordDropped();
        }

        if (count < patches.size()) {
            viewer.keepDirty(patches, count, layout);
        }

        return sent;
    }

    private boolean deliverLateViewer(ViewerState viewer, long nowNanos) {
        DirtySet ownDirty = viewer.ownDirty().orElse(null);
        if (ownDirty == null || ownDirty.isEmpty()) {
            return false;
        }

        if (!transport.isWritable(viewer.id())) {
            viewer.setThrottled(true);
            counters.recordDropped();
            return false;
        }

        List<MapPatch> patches = patchBuilder.build(canvas, layout, ownDirty, viewer.nextMapIndex());
        if (patches.isEmpty()) {
            viewer.rejoinSharedIfClean();
            return false;
        }

        int count = affordable(viewer.budget(), patches, nowNanos);
        if (count == 0) {
            viewer.setThrottled(true);
            counters.recordDropped();
            return false;
        }

        List<MapPatch> toSend = count == patches.size() ? patches : patches.subList(0, count);
        PreparedPatches prepared = transport.prepare(toSend);

        try {
            int bytes = transport.send(viewer.id(), prepared, 0, count);
            counters.recordBytesSent(bytes);
        } finally {
            prepared.close();
        }

        viewer.clearSentPatches(patches, count, layout);
        viewer.setThrottled(false);

        return true;
    }

    private int affordable(ByteBudget viewerBudget, List<MapPatch> patches, long nowNanos) {
        int count = 0;

        while (count < patches.size()) {
            int cost = ByteBudget.costOf(patches.get(count));

            if (!viewerBudget.tryTake(cost, nowNanos)) {
                break;
            }

            if (!globalBudget.tryTake(cost, nowNanos)) {
                viewerBudget.refund(cost);
                break;
            }

            count++;
        }

        return count;
    }

    private void markDirtyForAllViewers(long[] masks) {
        sharedDirty.orWith(masks);

        for (ViewerState viewer : viewers.values()) {
            viewer.orOwnDirty(masks);
        }
    }

    private void notifyProviderActiveViewers(long nowNanos) {
        if (provider instanceof PushedFrameProvider pushed) {
            pushed.onActiveViewers();
        } else if (provider instanceof PulledFrameProvider pulled) {
            pulled.onActiveViewers(currentPlaybackPosition(nowNanos));
            if (playbackState == PlaybackState.PLAYING) {
                scheduleNextDue(nowNanos);
            }
        }
    }

    private void notifyProviderNoViewers() {
        if (provider instanceof PushedFrameProvider pushed) {
            pushed.onNoViewers();
        } else if (provider instanceof PulledFrameProvider pulled) {
            pulled.onNoViewers();
        }
    }

    private void closeCurrentProvider() {
        FrameProvider current = provider;
        provider = null;

        if (current != null) {
            current.close();
        }
    }

    private long currentPlaybackPosition(long nowNanos) {
        if (playbackState != PlaybackState.PLAYING) {
            return playbackPositionNanos;
        }

        return playbackPositionNanos + Math.max(0L, nowNanos - playbackStartNanos);
    }

    private void scheduleNextDue(long dueNanos) {
        nextDueNanos = dueNanos;
        callbacks.onWakeClock().run();
    }

    private void publishViewerCounts() {
        int active = 0;
        int paused = 0;

        for (ViewerState viewer : viewers.values()) {
            if (viewer.status() == ViewerStatus.ACTIVE) {
                active++;
            } else {
                paused++;
            }
        }

        counters.recordViewerCounts(active, paused);
    }

    private static boolean hasAnyDirtyBit(long[] masks) {
        for (long mask : masks) {
            if (mask != 0L) {
                return true;
            }
        }

        return false;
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

    private final class GroupFrameReceiver implements FrameReceiver {
        private final long generation;

        private GroupFrameReceiver(long generation) {
            this.generation = generation;
        }

        @Override
        public void submit(IndexedFrame frame) {
            postPushedFrame(generation, frame);
        }

        @Override
        public void fail(RuntimeException failure) {
            postProviderFailed(generation, failure);
        }
    }

    private record PendingFrame(long generation, IndexedFrame frame) {}

    private sealed interface ViewerCommand permits EnterViewer, UpdateViewerStatus, LeaveViewer {}

    private record EnterViewer(ViewerStatus initialStatus, boolean spawnAndNotify) implements ViewerCommand {}

    private record UpdateViewerStatus(ViewerStatus status) implements ViewerCommand {}

    private record LeaveViewer(boolean destroyFrames, boolean notifyLeave) implements ViewerCommand {}

    private sealed interface GroupCommand
            permits ProviderLoaded,
                    ProviderFailed,
                    SetPlaybackState,
                    SeekPlayback,
                    SetLooping,
                    RefreshProvider,
                    DestroyGroup {}

    private record ProviderLoaded(long generation, FrameProvider provider) implements GroupCommand {}

    private record ProviderFailed(long generation, RuntimeException failure) implements GroupCommand {}

    private record SetPlaybackState(PlaybackState state) implements GroupCommand {}

    private record SeekPlayback(long positionNanos) implements GroupCommand {}

    private record SetLooping(boolean looping) implements GroupCommand {}

    private record RefreshProvider() implements GroupCommand {}

    private record DestroyGroup() implements GroupCommand {}
}
