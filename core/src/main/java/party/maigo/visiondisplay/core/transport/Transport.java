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

package party.maigo.visiondisplay.core.transport;

import java.util.List;
import java.util.UUID;
import party.maigo.visiondisplay.core.geometry.ScreenLayout;

/**
 * Boundary between {@code core} and the packet backend that sends virtual item frames and map updates to viewers.
 *
 * <p>Implementations must be thread-safe: broadcast threads call these methods concurrently for different groups.
 */
public interface Transport {
    /**
     * Spawns the packet-only item frames of {@code layout} for {@code viewer}.
     *
     * @param viewer the player unique id
     * @param layout the screen layout
     */
    void spawnItemFrames(UUID viewer, ScreenLayout layout);

    /**
     * Destroys the packet-only item frames of {@code layout} for {@code viewer}.
     *
     * @param viewer the player unique id
     * @param layout the screen layout
     */
    void destroyItemFrames(UUID viewer, ScreenLayout layout);

    /**
     * Returns whether {@code viewer}'s network channel can accept packets without growing outbound queues (P5).
     *
     * @param viewer the player unique id
     * @return {@code true} if the viewer is in the play state and its channel is writable
     */
    boolean isWritable(UUID viewer);

    /**
     * Prepares a list of {@link MapPatch} rectangles once for all up-to-date viewers of a content group.
     *
     * @param patches the patches to prepare
     * @return an opaque handle that must be closed at the end of the group turn
     */
    PreparedPatches prepare(List<MapPatch> patches);

    /**
     * Sends a contiguous slice of prepared patches to {@code viewer} in one or more bundles (P12).
     *
     * @param viewer the player unique id
     * @param prepared the prepared batch returned by {@link #prepare(List)}
     * @param from the starting patch index (inclusive)
     * @param count the number of patches to send
     * @return the number of bytes written before compression
     */
    int send(UUID viewer, PreparedPatches prepared, int from, int count);
}
