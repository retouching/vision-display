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

package party.maigo.visiondisplay.api.playback;

import java.time.Duration;
import org.jetbrains.annotations.ApiStatus;

/**
 * Controls playback of a screen's global animated or video source.
 *
 * <p>All methods are thread-safe and may be called from any thread without blocking a server thread. On a static
 * source, playback stays {@link PlaybackState#STOPPED} with {@link Duration#ZERO} duration.
 *
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface Playback {
    /**
     * Returns the current playback state.
     *
     * @return the current playback state
     * @since 0.1.0
     */
    PlaybackState state();

    /**
     * Returns the current playback position from the start of the media.
     *
     * @return the current position, never negative
     * @since 0.1.0
     */
    Duration position();

    /**
     * Returns the total duration of the current animated or video source.
     *
     * @return the total duration, or {@link Duration#ZERO} if the source has no duration
     * @since 0.1.0
     */
    Duration duration();

    /**
     * Returns whether playback restarts automatically when it reaches the end.
     *
     * @return {@code true} if looping is enabled
     * @since 0.1.0
     */
    boolean isLooping();

    /**
     * Starts or resumes playback.
     *
     * @throws IllegalStateException if the owning screen was removed
     * @since 0.1.0
     */
    void play();

    /**
     * Pauses playback on the current frame.
     *
     * @throws IllegalStateException if the owning screen was removed
     * @since 0.1.0
     */
    void pause();

    /**
     * Seeks playback to the given position.
     *
     * <p>Positions beyond {@link #duration()} are clamped to the end of the media.
     *
     * @param position the target position from the start of the media
     * @throws NullPointerException if {@code position} is null
     * @throws IllegalArgumentException if {@code position} is negative
     * @throws IllegalStateException if the owning screen was removed
     * @since 0.1.0
     */
    void seek(Duration position);

    /**
     * Sets whether playback restarts automatically when it reaches the end.
     *
     * @param looping {@code true} to loop continuously, {@code false} to stop at the end
     * @throws IllegalStateException if the owning screen was removed
     * @since 0.1.0
     */
    void setLooping(boolean looping);
}
