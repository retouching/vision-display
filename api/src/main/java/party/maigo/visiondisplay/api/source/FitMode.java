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
 * How an image or animated GIF is scaled to fit a screen's pixel dimensions.
 *
 * <p>This type may gain values in a minor version: a {@code switch} over it needs a {@code default} branch.
 *
 * @since 0.1.0
 */
public enum FitMode {
    /**
     * Scales the image uniformly so the entire image is visible, filling any remaining bands with transparent pixels.
     *
     * @since 0.1.0
     */
    FIT,

    /**
     * Scales the image uniformly so it fills the entire screen, cropping any excess pixels around the centre.
     *
     * @since 0.1.0
     */
    FILL,

    /**
     * Stretches the image non-uniformly to match the exact width and height of the screen.
     *
     * @since 0.1.0
     */
    STRETCH
}
