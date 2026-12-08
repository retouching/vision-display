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
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;
import party.maigo.visiondisplay.api.ScreenGeometry;

/**
 * Fired before a new screen is registered.
 *
 * <p>Cancelling this event prevents the screen from being created. A listener may run on any thread. On Folia a
 * synchronous call runs on the thread of some region, which may not own the player or the screen: a listener reads a
 * player through the scheduler of that player.
 *
 * @since 0.1.0
 */
public final class ScreenCreateEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String screenId;
    private final ScreenGeometry geometry;
    private volatile boolean cancelled;

    /**
     * Creates the event. Vision Display alone calls this constructor.
     *
     * @param async whether the thread that fires the event is not a server thread
     * @param screenId the id of the screen being created
     * @param geometry the geometry of the screen being created
     * @throws NullPointerException if {@code screenId} or {@code geometry} is null
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public ScreenCreateEvent(boolean async, String screenId, ScreenGeometry geometry) {
        super(async);
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
    }

    /**
     * Returns the id of the screen being created.
     *
     * @return the screen id
     * @since 0.1.0
     */
    public String screenId() {
        return screenId;
    }

    /**
     * Returns the geometry of the screen being created.
     *
     * @return the screen geometry
     * @since 0.1.0
     */
    public ScreenGeometry geometry() {
        return geometry;
    }

    /**
     * Returns whether screen creation has been cancelled.
     *
     * @return {@code true} if cancelled
     * @since 0.1.0
     */
    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * Sets whether screen creation is cancelled.
     *
     * @param cancel {@code true} to prevent the screen from being created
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
}
