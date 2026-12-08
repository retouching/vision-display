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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;

final class TileDiffTest {
    private static final byte WHITE = 34;
    private static final byte BLACK = 119;
    private static final int WARM_UP_CALLS = 20_000;
    private static final int MEASURED_CALLS = 1_000;
    private static final long ALLOWED_BYTES = 1_000;

    @Test
    void marksOnlyTheTileAFrameChanges() {
        byte[] canvas = FrameFixtures.solid(1, WHITE);
        byte[] frame = FrameFixtures.solid(1, WHITE);
        frame[0] = BLACK;

        long changed = TileDiff.changedTiles(canvas, frame, 0);

        assertThat(changed).isEqualTo(1L);
        assertThat(canvas[0]).isEqualTo(BLACK);
    }

    @Test
    void marksNothingWhenFrameEqualsCanvas() {
        var random = new SplittableRandom(7);
        byte[] canvas = FrameFixtures.noise(2, random);
        byte[] frame = Arrays.copyOf(canvas, canvas.length);
        long[] dirty = new long[2];

        int changedCount = TileDiff.diffScreen(canvas, frame, dirty);

        assertThat(changedCount).isZero();
        assertThat(dirty).containsExactly(0L, 0L);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13, 21, 34})
    void leavesTheCanvasEqualToTheFrame(long seed) {
        var random = new SplittableRandom(seed);
        byte[] canvas = FrameFixtures.noise(1, random);
        byte[] original = Arrays.copyOf(canvas, canvas.length);
        byte[] frame = FrameFixtures.withChangedTiles(canvas, 40, random);

        long changed = TileDiff.changedTiles(canvas, frame, 0);

        assertThat(canvas).isEqualTo(frame);
        for (int tile = 0; tile < Canvas.TILES_PER_MAP; tile++) {
            int from = tile * Canvas.TILE_BYTES;
            int to = from + Canvas.TILE_BYTES;
            boolean differed = Arrays.mismatch(original, from, to, frame, from, to) >= 0;
            boolean marked = ((changed >>> tile) & 1L) != 0L;

            assertThat(marked).isEqualTo(differed);
        }
    }

    @Test
    void refusesOutOfBoundsMapOffset() {
        byte[] canvas = FrameFixtures.solid(1, WHITE);
        byte[] frame = FrameFixtures.solid(1, WHITE);

        assertThatThrownBy(() -> TileDiff.changedTiles(canvas, frame, 1)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> TileDiff.changedTiles(canvas, frame, -1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void comparesAndCopiesWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        byte[] first = FrameFixtures.noise(1, random);
        byte[] second = FrameFixtures.withChangedTiles(first, 40, random);
        byte[] canvas = Arrays.copyOf(first, first.length);

        for (int i = 0; i < WARM_UP_CALLS; i++) {
            TileDiff.changedTiles(canvas, (i & 1) == 0 ? second : first, 0);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            TileDiff.changedTiles(canvas, (i & 1) == 0 ? second : first, 0);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
    }
}
