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
import java.util.Objects;
import party.maigo.visiondisplay.api.playback.PlaybackState;

/**
 * Immutable thread-safe snapshot of a screen's global playback state.
 *
 * @param state current playback state
 * @param position current playback position, never negative
 * @param duration total media duration, or {@link Duration#ZERO} for static sources
 * @param looping whether looping is enabled
 */
public record PlaybackSnapshot(PlaybackState state, Duration position, Duration duration, boolean looping) {
    /** Stopped snapshot returned for screens with no active animated or video source. */
    public static final PlaybackSnapshot STOPPED =
            new PlaybackSnapshot(PlaybackState.STOPPED, Duration.ZERO, Duration.ZERO, false);

    /** Validates non-null components. */
    public PlaybackSnapshot {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(duration, "duration");
    }
}
