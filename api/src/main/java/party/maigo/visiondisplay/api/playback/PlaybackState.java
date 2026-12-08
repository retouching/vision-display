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

/**
 * Playback state of a screen's animated or video source.
 *
 * <p>This type may gain values in a minor version: a {@code switch} over it needs a {@code default} branch.
 *
 * @since 0.1.0
 */
public enum PlaybackState {
    /**
     * Playback is stopped or the current source is not animated.
     *
     * @since 0.1.0
     */
    STOPPED,

    /**
     * Playback is advancing through frames.
     *
     * @since 0.1.0
     */
    PLAYING,

    /**
     * Playback is paused on the current frame.
     *
     * @since 0.1.0
     */
    PAUSED
}
