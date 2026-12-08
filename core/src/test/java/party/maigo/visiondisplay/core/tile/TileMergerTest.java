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

package party.maigo.visiondisplay.core.tile;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;

final class TileMergerTest {
    private static final int WARM_UP_CALLS = 20_000;
    private static final int MEASURED_CALLS = 1_000;
    private static final long ALLOWED_BYTES = 1_000;

    @Test
    void returnsZeroRectanglesForEmptyMask() {
        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

        int count = TileMerger.mergeMap(0L, out, 0);

        assertThat(count).isZero();
    }

    @Test
    void mergesFullMapIntoOneRectangle() {
        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

        int count = TileMerger.mergeMap(-1L, out, 0);

        assertThat(count).isEqualTo(1);
        assertThat(TileMerger.rectX(out[0])).isEqualTo(0);
        assertThat(TileMerger.rectY(out[0])).isEqualTo(0);
        assertThat(TileMerger.rectWidth(out[0])).isEqualTo(8);
        assertThat(TileMerger.rectHeight(out[0])).isEqualTo(8);
    }

    @Test
    void mergesLShapeIntoTwoExactRectangles() {
        long mask = 0L;
        mask |= (1L << 0) | (1L << 1) | (1L << 2);
        mask |= (1L << 8);
        mask |= (1L << 16);
        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

        int count = TileMerger.mergeMap(mask, out, 0);

        assertThat(count).isEqualTo(2);
        assertThat(coverageMask(out, count)).isEqualTo(mask);
    }

    @Test
    void fallsBackToBoundingRectangleWhenExceededMaxRectanglesPerMap() {
        long checkerboard = 0xAA55AA55AA55AA55L;
        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

        int count = TileMerger.mergeMap(checkerboard, out, 0);

        assertThat(count).isEqualTo(1);
        assertThat(TileMerger.rectX(out[0])).isEqualTo(0);
        assertThat(TileMerger.rectY(out[0])).isEqualTo(0);
        assertThat(TileMerger.rectWidth(out[0])).isEqualTo(8);
        assertThat(TileMerger.rectHeight(out[0])).isEqualTo(8);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34, 55, 89, 144, 233})
    void coversEveryDirtyTileWithBoundedNonOverlappingRectangles(long seed) {
        var random = new SplittableRandom(seed);
        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];
        int[] percents = {0, 5, 20, 40, 75, 100};

        for (int percent : percents) {
            for (int trial = 0; trial < 25; trial++) {
                long mask = FrameFixtures.randomMask(percent, random);
                int count = TileMerger.mergeMap(mask, out, 0);

                if (mask == 0L) {
                    assertThat(count).isZero();
                    continue;
                }

                assertThat(count).isBetween(1, TileMerger.MAX_RECTANGLES_PER_MAP);

                long covered = 0L;
                for (int i = 0; i < count; i++) {
                    int packed = out[i];
                    int tx = TileMerger.rectX(packed);
                    int ty = TileMerger.rectY(packed);
                    int w = TileMerger.rectWidth(packed);
                    int h = TileMerger.rectHeight(packed);

                    assertThat(tx).isBetween(0, 7);
                    assertThat(ty).isBetween(0, 7);
                    assertThat(w).isBetween(1, 8 - tx);
                    assertThat(h).isBetween(1, 8 - ty);

                    long rectMask = rectMask(tx, ty, w, h);
                    assertThat(covered & rectMask).isZero();
                    covered |= rectMask;
                }

                assertThat(covered & mask).isEqualTo(mask);

                if (covered != mask) {
                    assertThat(count).isEqualTo(1);
                    assertThat(covered).isEqualTo(boundingBoxMask(mask));
                }
            }
        }
    }

    @Test
    void mergesWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        long[] masks = new long[64];

        for (int i = 0; i < masks.length; i++) {
            masks[i] = FrameFixtures.randomMask(40, random);
        }

        int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];
        int sink = 0;
        for (int i = 0; i < WARM_UP_CALLS; i++) {
            sink += TileMerger.mergeMap(masks[i & 63], out, 0);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            sink += TileMerger.mergeMap(masks[i & 63], out, 0);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
        assertThat(sink).isGreaterThan(0);
    }

    private static long coverageMask(int[] packed, int count) {
        long covered = 0L;
        for (int i = 0; i < count; i++) {
            covered |= rectMask(
                    TileMerger.rectX(packed[i]),
                    TileMerger.rectY(packed[i]),
                    TileMerger.rectWidth(packed[i]),
                    TileMerger.rectHeight(packed[i]));
        }

        return covered;
    }

    private static long rectMask(int tx, int ty, int w, int h) {
        long rowBits = ((1L << w) - 1L) << tx;
        long mask = 0L;
        for (int y = ty; y < ty + h; y++) {
            mask |= rowBits << (y * 8);
        }

        return mask;
    }

    private static long boundingBoxMask(long mask) {
        int minX = 8;
        int minY = 8;
        int maxX = -1;
        int maxY = -1;

        for (int y = 0; y < 8; y++) {
            int row = (int) ((mask >>> (y * 8)) & 0xFFL);
            if (row != 0) {
                if (y < minY) {
                    minY = y;
                }
                if (y > maxY) {
                    maxY = y;
                }
                int firstX = Integer.numberOfTrailingZeros(row);
                int lastX = 31 - Integer.numberOfLeadingZeros(row);
                if (firstX < minX) {
                    minX = firstX;
                }
                if (lastX > maxX) {
                    maxX = lastX;
                }
            }
        }

        return rectMask(minX, minY, maxX - minX + 1, maxY - minY + 1);
    }
}
