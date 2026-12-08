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

package party.maigo.visiondisplay.core.canvas;

import java.util.Arrays;
import java.util.Objects;
import java.util.random.RandomGenerator;

/** Deterministic builders of indexed frames in tile order for tests and JMH benchmarks. */
public final class FrameFixtures {
    private static final int MAP_BYTES = 16_384;
    private static final int TILE_BYTES = 256;
    private static final int TILES_PER_MAP = 64;
    private static final int PALETTE_SIZE = 248;

    private FrameFixtures() {}

    /**
     * Builds a frame filled with a single palette index.
     *
     * @param maps the number of maps
     * @param index the palette index
     * @return the frame in tile order
     */
    public static byte[] solid(int maps, byte index) {
        if (maps < 1) {
            throw new IllegalArgumentException("map count must be positive: " + maps);
        }

        byte[] frame = new byte[Math.multiplyExact(maps, MAP_BYTES)];
        Arrays.fill(frame, index);

        return frame;
    }

    /**
     * Builds a frame filled with deterministic random valid palette indices.
     *
     * @param maps the number of maps
     * @param random the random generator
     * @return the frame in tile order
     */
    public static byte[] noise(int maps, RandomGenerator random) {
        Objects.requireNonNull(random, "random");

        if (maps < 1) {
            throw new IllegalArgumentException("map count must be positive: " + maps);
        }

        byte[] frame = new byte[Math.multiplyExact(maps, MAP_BYTES)];
        for (int i = 0; i < frame.length; i++) {
            frame[i] = (byte) random.nextInt(PALETTE_SIZE);
        }

        return frame;
    }

    /**
     * Copies {@code base} and mutates approximately {@code changedPercent} percent of its tiles.
     *
     * @param base the source frame in tile order
     * @param changedPercent the percentage of tiles to mutate, in {@code [0, 100]}
     * @param random the random generator
     * @return a new frame with the mutated tiles
     */
    public static byte[] withChangedTiles(byte[] base, int changedPercent, RandomGenerator random) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(random, "random");

        if (changedPercent < 0 || changedPercent > 100) {
            throw new IllegalArgumentException("changedPercent out of range: " + changedPercent);
        }
        if (base.length == 0 || base.length % MAP_BYTES != 0) {
            throw new IllegalArgumentException("frame length must be a positive multiple of " + MAP_BYTES);
        }

        byte[] copy = Arrays.copyOf(base, base.length);
        if (changedPercent == 0) {
            return copy;
        }

        int totalTiles = (base.length / MAP_BYTES) * TILES_PER_MAP;
        for (int tile = 0; tile < totalTiles; tile++) {
            if (changedPercent == 100 || random.nextInt(100) < changedPercent) {
                int offset = tile * TILE_BYTES;
                int current = copy[offset] & 0xFF;
                copy[offset] = (byte) ((current + 1) % PALETTE_SIZE);
            }
        }

        return copy;
    }

    /**
     * Generates a dirty mask for one map with approximately {@code changedPercent} percent of bits set.
     *
     * @param changedPercent the percentage of tiles marked dirty, in {@code [0, 100]}
     * @param random the random generator
     * @return the 64-bit tile mask
     */
    public static long randomMask(int changedPercent, RandomGenerator random) {
        Objects.requireNonNull(random, "random");

        if (changedPercent < 0 || changedPercent > 100) {
            throw new IllegalArgumentException("changedPercent out of range: " + changedPercent);
        }
        if (changedPercent == 0) {
            return 0L;
        }
        if (changedPercent == 100) {
            return -1L;
        }

        long mask = 0L;
        for (int tile = 0; tile < TILES_PER_MAP; tile++) {
            if (random.nextInt(100) < changedPercent) {
                mask |= 1L << tile;
            }
        }

        return mask;
    }
}
