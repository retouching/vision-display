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

package party.maigo.visiondisplay.core.schedule;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * Boundary through which the engine and plugin reach server threads (L5, P2).
 *
 * <p>Implemented by {@code BukkitTaskScheduler} on Spigot and {@code RegionTaskScheduler} on Paper, Leaf and Folia.
 */
public interface TaskScheduler {
    /**
     * Runs a one-shot task on the global server thread (main thread on Spigot/Paper, global region on Folia).
     *
     * @param task the task to execute
     */
    void runGlobal(Runnable task);

    /**
     * Schedules a repeating task on the global server thread.
     *
     * @param task the task to execute
     * @param periodTicks the period between runs, in server ticks (at least {@code 1})
     * @return a handle that cancels the repeating task
     */
    Cancellable runGlobalRepeating(Runnable task, long periodTicks);

    /**
     * Runs a one-shot task on the server thread that owns {@code playerId} (entity scheduler on Folia).
     *
     * @param playerId the player unique id
     * @param task the task to execute if the player is still online
     */
    void runForPlayer(UUID playerId, Runnable task);

    /**
     * Schedules a repeating position-sampling task on the server thread that owns {@code playerId}.
     *
     * @param playerId the player unique id
     * @param onSample receives an immutable {@link PlayerView} on each tick
     * @param onRetired invoked if the player entity retires before cancellation
     * @param periodTicks the sampling period, in server ticks (at least {@code 1})
     * @return a handle that cancels the repeating task
     */
    Cancellable runForPlayerRepeating(
            UUID playerId, Consumer<PlayerView> onSample, Runnable onRetired, long periodTicks);

    /**
     * Schedules a repeating position-sampling task on the server thread that owns {@code playerId}.
     *
     * @param playerId the player unique id
     * @param onSample receives an immutable {@link PlayerView} on each tick
     * @param periodTicks the sampling period, in server ticks (at least {@code 1})
     * @return a handle that cancels the repeating task
     */
    default Cancellable runForPlayerRepeating(UUID playerId, Consumer<PlayerView> onSample, long periodTicks) {
        return runForPlayerRepeating(playerId, onSample, () -> {}, periodTicks);
    }
}
