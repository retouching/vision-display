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

import java.util.UUID;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Internal listener through which {@code core} reports engine facts to the backend without depending on Bukkit events.
 *
 * <p>Implementations must be non-blocking and thread-safe: callbacks are invoked from broadcast threads and must
 * dispatch to the events thread rather than invoking third-party plugin code directly (P6).
 */
public interface EngineListener {
    /**
     * Reports that {@code viewerId} entered {@code screenId}.
     *
     * @param screenId the screen identifier
     * @param viewerId the viewer unique id
     */
    void onViewerEnter(String screenId, UUID viewerId);

    /**
     * Reports that {@code viewerId} left {@code screenId}.
     *
     * @param screenId the screen identifier
     * @param viewerId the viewer unique id
     */
    void onViewerLeave(String screenId, UUID viewerId);

    /**
     * Reports that loading or broadcasting {@code source} on {@code screenId} failed.
     *
     * @param screenId the screen identifier
     * @param source the failing content source
     * @param failure the failure exception
     */
    void onSourceError(String screenId, ContentSource source, RuntimeException failure);

    /**
     * Reports that non-looping playback ended on {@code screenId}.
     *
     * @param screenId the screen identifier
     */
    void onPlaybackEnd(String screenId);
}
