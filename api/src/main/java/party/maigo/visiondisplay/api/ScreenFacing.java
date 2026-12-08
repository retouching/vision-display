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

package party.maigo.visiondisplay.api;

/**
 * Cardinal or vertical direction a screen faces toward its viewers.
 *
 * <p>This enum is closed: the six axis-aligned directions of Minecraft are complete and no constant will be added.
 *
 * @since 0.1.0
 */
public enum ScreenFacing {
    /**
     * Faces north ({@code -Z}).
     *
     * @since 0.1.0
     */
    NORTH,

    /**
     * Faces south ({@code +Z}).
     *
     * @since 0.1.0
     */
    SOUTH,

    /**
     * Faces east ({@code +X}).
     *
     * @since 0.1.0
     */
    EAST,

    /**
     * Faces west ({@code -X}).
     *
     * @since 0.1.0
     */
    WEST,

    /**
     * Faces upward ({@code +Y}), placed flat on a floor.
     *
     * @since 0.1.0
     */
    UP,

    /**
     * Faces downward ({@code -Y}), placed flat on a ceiling.
     *
     * @since 0.1.0
     */
    DOWN
}
