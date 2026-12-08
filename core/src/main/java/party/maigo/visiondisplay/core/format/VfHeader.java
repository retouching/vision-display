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

package party.maigo.visiondisplay.core.format;

import party.maigo.visiondisplay.api.exception.InvalidVfException;
import party.maigo.visiondisplay.core.canvas.Canvas;

/**
 * Validated 64-byte header of a Vision Display Format ({@code .vf}) file (L14, S9).
 *
 * @param version format version ({@link #VERSION_1})
 * @param loopRecommended whether looping playback is recommended by the file flags
 * @param paletteHash first 8 bytes of the palette SHA-256 digest in big-endian byte order
 * @param columns screen width in maps ({@code 1..255})
 * @param rows screen height in maps ({@code 1..255}, {@code columns * rows <= 256})
 * @param tileSize tile edge length in pixels ({@code 16} in version 1)
 * @param fpsNumerator frame rate numerator ({@code >= 1})
 * @param fpsDenominator frame rate denominator ({@code >= 1})
 * @param frameCount total number of frames ({@code >= 1})
 * @param blockCount total number of compressed blocks ({@code >= 1})
 * @param indexOffset byte offset of the block index from the start of the file ({@code >= 64})
 */
public record VfHeader(
        int version,
        boolean loopRecommended,
        long paletteHash,
        int columns,
        int rows,
        int tileSize,
        int fpsNumerator,
        int fpsDenominator,
        int frameCount,
        int blockCount,
        long indexOffset) {
    /** Fixed header byte size. */
    public static final int HEADER_BYTES = 64;

    /** Fixed block header byte size. */
    public static final int BLOCK_HEADER_BYTES = 16;

    /** Fixed index entry byte size. */
    public static final int INDEX_ENTRY_BYTES = 16;

    /** Supported format version. */
    public static final int VERSION_1 = 1;

    /** Flag bit 0: looping recommended. */
    public static final int FLAG_LOOP = 0x0001;

    /** Non-configurable format limit: maximum maps ({@code columns * rows}). */
    public static final int MAX_MAPS = 256;

    /** Non-configurable format limit: maximum decompressed block size (64 MiB). */
    public static final int MAX_BLOCK_DECOMPRESSED_BYTES = 64 * 1024 * 1024;

    /** Non-configurable format limit: maximum zstd frame window size (8 MiB). */
    public static final long MAX_ZSTD_WINDOW_BYTES = 8L * 1024L * 1024L;

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /** Validates every header invariant against the non-configurable format limits (S9). */
    public VfHeader {
        if (version != VERSION_1) {
            throw new InvalidVfException("vf header refused: unsupported version " + version);
        }
        if (columns < 1 || columns > 255 || rows < 1 || rows > 255) {
            throw new InvalidVfException("vf header refused: invalid dimensions " + columns + "x" + rows);
        }

        int maps = Math.multiplyExact(columns, rows);
        if (maps > MAX_MAPS) {
            throw new InvalidVfException("vf header refused: " + maps + " maps exceeds limit " + MAX_MAPS);
        }
        if (tileSize != Canvas.TILE_SIZE) {
            throw new InvalidVfException("vf header refused: unsupported tile size " + tileSize);
        }
        if (fpsNumerator < 1 || fpsDenominator < 1) {
            throw new InvalidVfException("vf header refused: invalid fps " + fpsNumerator + "/" + fpsDenominator);
        }
        if (frameCount < 1) {
            throw new InvalidVfException("vf header refused: frame count must be positive, found " + frameCount);
        }
        if (blockCount < 1 || blockCount > frameCount) {
            throw new InvalidVfException("vf header refused: invalid block count " + blockCount);
        }
        if (indexOffset < HEADER_BYTES) {
            throw new InvalidVfException("vf header refused: index offset " + indexOffset + " before end of header");
        }
    }

    /**
     * Returns the total map count ({@code columns * rows}).
     *
     * @return map count in {@code [1, 256]}
     */
    public int mapCount() {
        return columns * rows;
    }

    /**
     * Returns the total tile count ({@code columns * rows * 64}).
     *
     * @return tile count
     */
    public int tileCount() {
        return mapCount() * Canvas.TILES_PER_MAP;
    }

    /**
     * Returns the frame bitmask length in bytes ({@code mapCount * 8}).
     *
     * @return mask byte length
     */
    public int maskBytes() {
        return mapCount() * Long.BYTES;
    }

    /**
     * Returns the presentation timestamp of {@code frameIndex} in nanoseconds from the start of the video.
     *
     * @param frameIndex zero-based frame index
     * @return timestamp in nanoseconds
     */
    public long frameTimestampNanos(int frameIndex) {
        if (frameIndex < 0) {
            throw new IllegalArgumentException("frameIndex must not be negative: " + frameIndex);
        }

        return multiplyDivideFloor((long) frameIndex * fpsDenominator, NANOS_PER_SECOND, fpsNumerator);
    }

    /**
     * Returns the total video duration in nanoseconds.
     *
     * @return duration in nanoseconds
     */
    public long durationNanos() {
        return multiplyDivideFloor((long) frameCount * fpsDenominator, NANOS_PER_SECOND, fpsNumerator);
    }

    /**
     * Computes the zero-based frame index active at {@code positionNanos}.
     *
     * @param positionNanos non-negative playback position in nanoseconds
     * @return frame index (may be {@code >= frameCount} when past the end)
     */
    public long frameIndexAtNanos(long positionNanos) {
        if (positionNanos <= 0L) {
            return 0L;
        }

        return multiplyDivideFloor(positionNanos, fpsNumerator, (long) fpsDenominator * NANOS_PER_SECOND);
    }

    private static long multiplyDivideFloor(long a, long b, long divisor) {
        long q = a / divisor;
        long r = a % divisor;
        long high = q * b;
        long remProduct = Math.multiplyHigh(r, b) != 0L
                ? (long) (((double) r * (double) b) / (double) divisor)
                : (r * b) / divisor;

        return high + remProduct;
    }
}
