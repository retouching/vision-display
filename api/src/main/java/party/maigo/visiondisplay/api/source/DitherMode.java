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

package party.maigo.visiondisplay.api.source;

/**
 * Dithering algorithm applied when quantising images into the Minecraft map palette.
 *
 * <p>This type may gain values in a minor version: a {@code switch} over it needs a {@code default} branch.
 *
 * @since 0.1.0
 */
public enum DitherMode {
    /**
     * Disables dithering; suited to flat colours and pixel art.
     *
     * @since 0.1.0
     */
    NONE,

    /**
     * Applies ordered Bayer matrix dithering; temporally stable across animated frames.
     *
     * @since 0.1.0
     */
    BAYER,

    /**
     * Applies ordered blue-noise dithering; temporally stable with softer grain than Bayer.
     *
     * @since 0.1.0
     */
    BLUE_NOISE,

    /**
     * Applies Floyd-Steinberg error-diffusion dithering; suited to still images rather than animations.
     *
     * @since 0.1.0
     */
    FLOYD_STEINBERG
}
