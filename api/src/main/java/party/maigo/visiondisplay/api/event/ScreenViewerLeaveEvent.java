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
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.ApiStatus;

/**
 * Fired when a player stops receiving a screen (out of range, world change, respawn or disconnect).
 *
 * <p>A listener may run on any thread. On Folia a synchronous call runs on the thread of some region, which may not own
 * the player or the screen: a listener reads a player through the scheduler of that player.
 *
 * @since 0.1.0
 */
public final class ScreenViewerLeaveEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String screenId;
    private final UUID viewer;

    /**
     * Creates the event. Vision Display alone calls this constructor.
     *
     * @param async whether the thread that fires the event is not a server thread
     * @param screenId the id of the screen
     * @param viewer the unique id of the player leaving view
     * @throws NullPointerException if {@code screenId} or {@code viewer} is null
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public ScreenViewerLeaveEvent(boolean async, String screenId, UUID viewer) {
        super(async);
        this.screenId = Objects.requireNonNull(screenId, "screenId");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
    }

    /**
     * Returns the id of the screen.
     *
     * @return the screen id
     * @since 0.1.0
     */
    public String screenId() {
        return screenId;
    }

    /**
     * Returns the unique id of the player who stopped viewing the screen.
     *
     * @return the viewer id
     * @since 0.1.0
     */
    public UUID viewer() {
        return viewer;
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
