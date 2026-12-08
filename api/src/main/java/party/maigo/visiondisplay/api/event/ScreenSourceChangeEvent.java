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

package party.maigo.visiondisplay.api.event;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Fired before the global source or a per-player source override of a screen changes.
 *
 * <p>Cancelling this event leaves the screen's existing source unchanged. A listener may run on any thread. On Folia a
 * synchronous call runs on the thread of some region, which may not own the player or the screen: a listener reads a
 * player through the scheduler of that player.
 *
 * @since 0.1.0
 */
public final class ScreenSourceChangeEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String screenId;
    private final @Nullable UUID player;
    private final @Nullable ContentSource source;
    private volatile boolean cancelled;

    /**
     * Creates the event. Vision Display alone calls this constructor.
     *
     * @param async whether the thread that fires the event is not a server thread
     * @param screenId the id of the screen
     * @param player the unique id of the player for a per-player change, or {@code null} for a global source change
     * @param source the new content source, or {@code null} when clearing a per-player override
     * @throws NullPointerException if {@code screenId} is null
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public ScreenSourceChangeEvent(
            boolean async, String screenId, @Nullable UUID player, @Nullable ContentSource source) {
        super(async);
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.player = player;
        this.source = source;
    }

    /**
     * Returns the id of the screen whose source is changing.
     *
     * @return the screen id
     * @since 0.1.0
     */
    public String screenId() {
        return screenId;
    }

    /**
     * Returns the player whose override is changing, or empty if the global source is changing.
     *
     * @return the player id, or empty for a global change
     * @since 0.1.0
     */
    public Optional<UUID> player() {
        return Optional.ofNullable(player);
    }

    /**
     * Returns the new content source, or empty when a per-player override is being cleared.
     *
     * @return the new source, or empty when clearing an override
     * @since 0.1.0
     */
    public Optional<ContentSource> source() {
        return Optional.ofNullable(source);
    }

    /**
     * Returns whether the source change has been cancelled.
     *
     * @return {@code true} if cancelled
     * @since 0.1.0
     */
    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Sets whether the source change is cancelled.
     *
     * @param cancel {@code true} to keep the existing source
     * @since 0.1.0
     */
    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    /**
     * Returns the handlers of this event, as Bukkit requires.
     *
     * @return the handler list
     * @since 0.1.0
     */
    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    /**
     * Returns the handlers of this event type, as Bukkit requires.
     *
     * @return the handler list
     * @since 0.1.0
     */
    public static HandlerList getHandlerList() {
        return HANDLERS;
    }

    @Override
    public String toString() {
        return "ScreenSourceChangeEvent[screenId="
                + screenId
                + ", player="
                + player
                + ", source="
                + source
                + ", cancelled="
                + cancelled
                + "]";
    }
}
