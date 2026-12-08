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

package party.maigo.visiondisplay.api.palette;

import org.jetbrains.annotations.ApiStatus;

/**
 * Immutable Minecraft map colour palette used by Vision Display.
 *
 * <p>Indices {@code 0} through {@code 3} represent transparent pixels; indices from {@code 4} up to
 * {@link #size()}{@code - 1} represent opaque map colours. All methods are thread-safe and may be called from any
 * thread.
 *
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface MapPalette {
    /**
     * Returns the total number of valid palette indices, including transparent indices.
     *
     * @return the number of palette entries
     * @since 0.1.0
     */
    int size();

    /**
     * Returns whether an unsigned palette index is valid in this palette.
     *
     * @param index the unsigned palette index to test
     * @return {@code true} if {@code index} is within {@code [0, size())}
     * @since 0.1.0
     */
    boolean isValidIndex(int index);

    /**
     * Returns whether a valid palette index represents a transparent pixel.
     *
     * @param index the unsigned palette index
     * @return {@code true} if the index is transparent
     * @throws IllegalArgumentException if {@code index} is outside {@code [0, size())}
     * @since 0.1.0
     */
    boolean isTransparent(int index);

    /**
     * Returns the 32-bit ARGB colour ({@code 0xAARRGGBB}) of a valid palette index.
     *
     * @param index the unsigned palette index
     * @return the ARGB colour for that index
     * @throws IllegalArgumentException if {@code index} is outside {@code [0, size())}
     * @since 0.1.0
     */
    int argb(int index);

    /**
     * Returns the nearest palette index for a 32-bit ARGB colour ({@code 0xAARRGGBB}).
     *
     * @param argb the ARGB colour to match
     * @return the nearest palette index as an unsigned byte
     * @since 0.1.0
     */
    byte nearest(int argb);

    /**
     * Returns the 64-bit truncated SHA-256 hash identifying this palette in {@code .vf} files.
     *
     * @return the 8-byte palette hash
     * @since 0.1.0
     */
    long hash();
}
