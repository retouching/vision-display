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

package party.maigo.visiondisplay.core.provider;

/**
 * A time-indexed frame provider pulled by the broadcast thread (videos, animated GIFs).
 *
 * <p>Implementations must never block or perform file/decoding work inside {@link #advance(long, byte[], long[])} (P15).
 */
public non-sealed interface PulledFrameProvider extends FrameProvider {
    /**
     * Applies every frame due at {@code positionNanos} to {@code canvas} and ORs their masks into {@code dirty}. Never
     * blocks and never reads a file (P15).
     *
     * @param positionNanos the playback position in nanoseconds
     * @param canvas the tile-ordered canvas buffer to update in place
     * @param dirty the per-map dirty mask array to OR into
     * @return {@code false} when a due frame is not decoded yet; the canvas then holds the last frame applied
     */
    boolean advance(long positionNanos, byte[] canvas, long[] dirty);

    /**
     * Returns the delay in nanoseconds until the next frame is due after {@code positionNanos}, or
     * {@link Long#MAX_VALUE} if playback has ended.
     *
     * @param positionNanos the current playback position in nanoseconds
     * @return the non-negative delay in nanoseconds
     */
    long nextFrameDelayNanos(long positionNanos);

    /**
     * Returns whether playback has reached its end (non-looping animation or video).
     *
     * @return {@code true} if playback ended
     */
    default boolean isEnded() {
        return false;
    }

    /**
     * Notifies the provider that the group has at least one viewer and decoding may resume at {@code positionNanos}
     * (P11).
     *
     * @param positionNanos the current playback position in nanoseconds
     */
    default void onActiveViewers(long positionNanos) {}

    /** Notifies the provider that the group has no viewers and decoding should pause (P11). */
    default void onNoViewers() {}

    /**
     * Requests a seek to {@code positionNanos} (P15).
     *
     * @param positionNanos the target playback position in nanoseconds
     */
    default void seek(long positionNanos) {}

    /**
     * Returns the total duration of this media in nanoseconds, or {@code 0} if unknown.
     *
     * @return total duration in nanoseconds
     */
    default long durationNanos() {
        return 0L;
    }

    /**
     * Returns whether looping is currently enabled on this provider.
     *
     * @return {@code true} if looping
     */
    default boolean isLooping() {
        return false;
    }

    /**
     * Updates whether this provider loops when reaching the end of the media.
     *
     * @param looping {@code true} to loop, {@code false} to stop at the end
     */
    default void setLooping(boolean looping) {}
}
