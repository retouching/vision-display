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

package party.maigo.visiondisplay.core.viewer;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;
import party.maigo.visiondisplay.core.tile.DirtySet;
import party.maigo.visiondisplay.core.transport.MapPatch;

/**
 * Per-viewer mutable delivery state inside one content group.
 *
 * <p>Confined to the broadcast thread of its owning content group; not thread-safe.
 */
public final class ViewerState {
    private final UUID id;
    private final ByteBudget budget;
    private final int mapCount;
    private ViewerStatus status;
    private boolean culledPaused;
    private boolean framesSpawned;
    private boolean handledThisTurn;
    private @Nullable DirtySet ownDirty;
    private int nextMapIndex;

    /**
     * Creates a newly entered viewer with every tile marked dirty.
     *
     * @param id the player unique id
     * @param initialStatus the initial status ({@link ViewerStatus#ACTIVE} or {@link ViewerStatus#PAUSED})
     * @param bandwidthPerViewerBytes the per-viewer byte budget rate in bytes per second
     * @param mapCount the number of maps in the screen
     * @param nowNanos the current monotonic timestamp in nanoseconds
     */
    public ViewerState(UUID id, ViewerStatus initialStatus, long bandwidthPerViewerBytes, int mapCount, long nowNanos) {
        this.id = Objects.requireNonNull(id, "id");
        this.status = Objects.requireNonNull(initialStatus, "initialStatus");
        this.culledPaused = initialStatus == ViewerStatus.PAUSED;
        this.budget = new ByteBudget(bandwidthPerViewerBytes, nowNanos);
        this.mapCount = mapCount;
        this.ownDirty = new DirtySet(mapCount);
        this.ownDirty.markAll();
    }

    /**
     * Returns the player unique id.
     *
     * @return the viewer id
     */
    public UUID id() {
        return id;
    }

    /**
     * Returns the current viewer status.
     *
     * @return the status
     */
    public ViewerStatus status() {
        return status;
    }

    /**
     * Returns whether culling (distance or behind plane) currently pauses this viewer.
     *
     * @return {@code true} if paused by culling
     */
    public boolean isCulledPaused() {
        return culledPaused;
    }

    /**
     * Updates the culling-driven pause state.
     *
     * @param paused {@code true} when paused by culling, {@code false} when active
     */
    public void setCulledPaused(boolean paused) {
        this.culledPaused = paused;
        this.status = paused ? ViewerStatus.PAUSED : ViewerStatus.ACTIVE;

        if (paused && ownDirty == null) {
            ownDirty = new DirtySet(mapCount);
        }
    }

    /**
     * Sets whether the viewer is currently paused by transport backpressure or budget exhaustion.
     *
     * @param throttled {@code true} if paused by backpressure/budget
     */
    public void setThrottled(boolean throttled) {
        if (culledPaused) {
            status = ViewerStatus.PAUSED;
            return;
        }

        status = throttled ? ViewerStatus.PAUSED : ViewerStatus.ACTIVE;
    }

    /**
     * Returns whether item frames have been spawned for this viewer.
     *
     * @return {@code true} if spawned
     */
    public boolean hasFramesSpawned() {
        return framesSpawned;
    }

    /** Marks item frames as spawned for this viewer. */
    public void markFramesSpawned() {
        this.framesSpawned = true;
    }

    /**
     * Returns the per-viewer byte budget.
     *
     * @return the byte budget
     */
    public ByteBudget budget() {
        return budget;
    }

    /**
     * Returns whether this viewer is active and caught up with the group's shared dirty set.
     *
     * @return {@code true} if eligible for the shared prepare/send path
     */
    public boolean isUpToDate() {
        return !culledPaused && ownDirty == null;
    }

    /**
     * Returns whether this viewer has its own pending dirty tiles.
     *
     * @return {@code true} if {@code ownDirty} is non-null and non-empty
     */
    public boolean hasOwnDirty() {
        return ownDirty != null && !ownDirty.isEmpty();
    }

    /**
     * Returns whether this viewer was already processed by the shared delivery path during the current turn.
     *
     * @return {@code true} if already processed in this turn
     */
    public boolean isHandledThisTurn() {
        return handledThisTurn;
    }

    /**
     * Marks whether this viewer was processed by the shared delivery path during the current turn.
     *
     * @param handled {@code true} when processed in this turn
     */
    public void setHandledThisTurn(boolean handled) {
        this.handledThisTurn = handled;
    }

    /**
     * Returns this viewer's personal dirty set when late or paused.
     *
     * @return the personal dirty set, or empty when sharing the group dirty set
     */
    public Optional<DirtySet> ownDirty() {
        return Optional.ofNullable(ownDirty);
    }

    /** Marks every tile of every map dirty for this viewer. */
    public void markAllDirty() {
        if (ownDirty == null) {
            ownDirty = new DirtySet(mapCount);
        }

        ownDirty.markAll();
    }

    /**
     * ORs changed tile masks into this viewer's personal dirty set if it is not currently sharing the group set.
     *
     * @param masks the per-map dirty masks
     */
    public void orOwnDirty(long[] masks) {
        if (ownDirty != null) {
            ownDirty.orWith(masks);
        }
    }

    /**
     * Marks the tiles covered by {@code patches[fromIndex..]} dirty in this viewer's personal set, leaving the shared
     * set (P5).
     *
     * @param patches the patch list built for the turn
     * @param fromIndex the first unsent patch index
     * @param layout the screen layout used to resolve map ids
     */
    public void keepDirty(List<MapPatch> patches, int fromIndex, ScreenLayout layout) {
        if (fromIndex >= patches.size()) {
            return;
        }

        if (ownDirty == null) {
            ownDirty = new DirtySet(mapCount);
        }

        for (int i = fromIndex; i < patches.size(); i++) {
            MapPatch patch = patches.get(i);
            int mapIndex = mapIndexOf(patch.mapId(), layout);

            if (mapIndex >= 0) {
                ownDirty.markRect(
                        mapIndex,
                        patch.x() / Canvas.TILE_SIZE,
                        patch.y() / Canvas.TILE_SIZE,
                        patch.width() / Canvas.TILE_SIZE,
                        patch.height() / Canvas.TILE_SIZE);
            }
        }
    }

    /**
     * Clears the tiles covered by {@code patches[0..sentCount)} from this viewer's personal dirty set and advances the
     * round-robin map cursor (P5).
     *
     * @param patches the patch list built from {@link #ownDirty()}
     * @param sentCount the number of leading patches that were sent
     * @param layout the screen layout used to resolve map ids
     */
    public void clearSentPatches(List<MapPatch> patches, int sentCount, ScreenLayout layout) {
        if (ownDirty == null || sentCount <= 0) {
            return;
        }

        int lastMapIndex = -1;

        for (int i = 0; i < sentCount; i++) {
            MapPatch patch = patches.get(i);
            int mapIndex = mapIndexOf(patch.mapId(), layout);

            if (mapIndex >= 0) {
                ownDirty.clearRect(
                        mapIndex,
                        patch.x() / Canvas.TILE_SIZE,
                        patch.y() / Canvas.TILE_SIZE,
                        patch.width() / Canvas.TILE_SIZE,
                        patch.height() / Canvas.TILE_SIZE);
                lastMapIndex = mapIndex;
            }
        }

        if (lastMapIndex >= 0) {
            nextMapIndex = (lastMapIndex + 1) % mapCount;
        }

        rejoinSharedIfClean();
    }

    /** Returns this viewer to the shared dirty set if it is active and has no remaining personal dirty tiles. */
    public void rejoinSharedIfClean() {
        if (!culledPaused && ownDirty != null && ownDirty.isEmpty()) {
            ownDirty = null;
            status = ViewerStatus.ACTIVE;
        }
    }

    /**
     * Returns the starting map index for round-robin fair delivery (P5).
     *
     * @return the next map index, in {@code [0, mapCount)}
     */
    public int nextMapIndex() {
        return nextMapIndex;
    }

    private static int mapIndexOf(int mapId, ScreenLayout layout) {
        int mapCount = layout.mapCount();
        int guess = mapId - layout.mapId(0);

        if (guess >= 0 && guess < mapCount && layout.mapId(guess) == mapId) {
            return guess;
        }

        for (int i = 0; i < mapCount; i++) {
            if (layout.mapId(i) == mapId) {
                return i;
            }
        }

        return -1;
    }
}
