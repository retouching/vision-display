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

import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import party.maigo.visiondisplay.api.source.ContentSource;

/**
 * Non-blocking callbacks invoked by a {@link ContentGroup} to report lifecycle facts to the engine.
 *
 * @param onViewerEnter invoked when a viewer enters the group
 * @param onViewerLeave invoked when a viewer leaves the group
 * @param onSourceError invoked when a source fails during loading or broadcast
 * @param onPlaybackEnd invoked when a non-looping pulled provider reaches its end
 * @param onWakeClock invoked when the group schedules a new due time and needs the clock thread woken
 */
public record GroupCallbacks(
        Consumer<UUID> onViewerEnter,
        Consumer<UUID> onViewerLeave,
        BiConsumer<ContentSource, RuntimeException> onSourceError,
        Runnable onPlaybackEnd,
        Runnable onWakeClock) {
    /** Validates non-null callbacks. */
    public GroupCallbacks {
        Objects.requireNonNull(onViewerEnter, "onViewerEnter");
        Objects.requireNonNull(onViewerLeave, "onViewerLeave");
        Objects.requireNonNull(onSourceError, "onSourceError");
        Objects.requireNonNull(onPlaybackEnd, "onPlaybackEnd");
        Objects.requireNonNull(onWakeClock, "onWakeClock");
    }
}
