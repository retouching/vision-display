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

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable physical placement and map dimensions of a screen in a world.
 *
 * <p>The origin block ({@code originX}, {@code originY}, {@code originZ}) is the top-left map block as seen by a
 * viewer looking directly at the front face of the screen. Instances are immutable and safe to share across threads.
 *
 * @param world the unique id of the world containing the screen
 * @param originX the X block coordinate of the top-left map
 * @param originY the Y block coordinate of the top-left map
 * @param originZ the Z block coordinate of the top-left map
 * @param facing the direction the screen faces toward viewers
 * @param columns the width of the screen, in maps (at least {@code 1})
 * @param rows the height of the screen, in maps (at least {@code 1})
 * @since 0.1.0
 */
public record ScreenGeometry(
        UUID world, int originX, int originY, int originZ, ScreenFacing facing, int columns, int rows) {
    private static final int MAP_PIXELS = 128;

    /**
     * Validates the screen geometry.
     *
     * @param world the unique id of the world containing the screen
     * @param originX the X block coordinate of the top-left map
     * @param originY the Y block coordinate of the top-left map
     * @param originZ the Z block coordinate of the top-left map
     * @param facing the direction the screen faces toward viewers
     * @param columns the width of the screen, in maps (at least {@code 1})
     * @param rows the height of the screen, in maps (at least {@code 1})
     * @throws NullPointerException if {@code world} or {@code facing} is null
     * @throws IllegalArgumentException if {@code columns} or {@code rows} is less than {@code 1}, or if map or pixel
     *     counts overflow {@code int}
     * @since 0.1.0
     */
    public ScreenGeometry {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(facing, "facing");

        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("screen dimensions must be at least 1x1, found " + columns + "x" + rows);
        }

        try {
            Math.multiplyExact(columns, rows);
            Math.multiplyExact(columns, MAP_PIXELS);
            Math.multiplyExact(rows, MAP_PIXELS);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException(
                    "screen dimensions overflow pixel limits: " + columns + "x" + rows, overflow);
        }
    }

    /**
     * Returns the total number of maps in this screen ({@code columns * rows}).
     *
     * @return the map count
     * @since 0.1.0
     */
    public int mapCount() {
        return columns * rows;
    }

    /**
     * Returns the width of this screen, in pixels ({@code columns * 128}).
     *
     * @return the pixel width
     * @since 0.1.0
     */
    public int pixelWidth() {
        return columns * MAP_PIXELS;
    }

    /**
     * Returns the height of this screen, in pixels ({@code rows * 128}).
     *
     * @return the pixel height
     * @since 0.1.0
     */
    public int pixelHeight() {
        return rows * MAP_PIXELS;
    }
}
