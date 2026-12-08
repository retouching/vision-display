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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class CanvasTest {
    private static final int WARM_UP_CALLS = 10_000;
    private static final int MEASURED_CALLS = 1_000;
    private static final long ALLOWED_BYTES = 1_000;

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13})
    void roundTripsScreenRowsThroughTileOrder(long seed) {
        var random = new SplittableRandom(seed);
        int columns = 3;
        int rows = 2;
        int totalBytes = columns * rows * Canvas.MAP_BYTES;
        byte[] screenRows = new byte[totalBytes];

        for (int i = 0; i < screenRows.length; i++) {
            screenRows[i] = (byte) random.nextInt(248);
        }

        byte[] tileOrder = new byte[totalBytes];
        byte[] reconstructed = new byte[totalBytes];

        Canvas.fromScreenRows(screenRows, columns, rows, tileOrder);
        Canvas.toScreenRows(tileOrder, columns, rows, reconstructed);

        assertThat(reconstructed).isEqualTo(screenRows);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8})
    void copiesSubRectanglePixelsMatchingScreenRows(long seed) {
        var random = new SplittableRandom(seed);
        int columns = 2;
        int rows = 2;
        var canvas = new Canvas(columns, rows);
        byte[] source = FrameFixtures.noise(columns * rows, random);

        System.arraycopy(source, 0, canvas.pixels(), 0, source.length);
        byte[] screenRows = new byte[source.length];
        Canvas.toScreenRows(canvas.pixels(), columns, rows, screenRows);

        int mapCol = random.nextInt(columns);
        int mapRow = random.nextInt(rows);
        int mapIndex = mapRow * columns + mapCol;
        int tx = random.nextInt(8);
        int ty = random.nextInt(8);
        int widthTiles = 1 + random.nextInt(8 - tx);
        int heightTiles = 1 + random.nextInt(8 - ty);

        int widthPx = widthTiles * Canvas.TILE_SIZE;
        int heightPx = heightTiles * Canvas.TILE_SIZE;
        byte[] rect = new byte[widthPx * heightPx];

        canvas.copyRect(mapIndex, tx, ty, widthTiles, heightTiles, rect, 0);

        int screenWidth = columns * Canvas.MAP_SIZE;
        int baseX = mapCol * Canvas.MAP_SIZE + tx * Canvas.TILE_SIZE;
        int baseY = mapRow * Canvas.MAP_SIZE + ty * Canvas.TILE_SIZE;
        for (int py = 0; py < heightPx; py++) {
            for (int px = 0; px < widthPx; px++) {
                byte expected = screenRows[(baseY + py) * screenWidth + baseX + px];
                assertThat(rect[py * widthPx + px]).isEqualTo(expected);
            }
        }
    }

    @Test
    void clearsCanvasAndAppliesIndividualTile() {
        var canvas = new Canvas(2, 1);
        canvas.clear((byte) 18);

        for (byte pixel : canvas.pixels()) {
            assertThat(pixel).isEqualTo((byte) 18);
        }

        byte[] tile = new byte[Canvas.TILE_BYTES];
        for (int i = 0; i < tile.length; i++) {
            tile[i] = (byte) (4 + (i % 200));
        }

        canvas.applyTile(1, 5, tile, 0);

        int offset = Canvas.MAP_BYTES + 5 * Canvas.TILE_BYTES;
        for (int i = 0; i < Canvas.TILE_BYTES; i++) {
            assertThat(canvas.pixels()[offset + i]).isEqualTo(tile[i]);
        }
    }

    @Test
    void refusesNonPositiveOrOverflowingDimensionsAndRectangleBounds() {
        assertThatThrownBy(() -> new Canvas(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Canvas(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Canvas(100_000, 100_000)).isInstanceOf(IllegalArgumentException.class);

        var canvas = new Canvas(1, 1);
        byte[] dest = new byte[Canvas.MAP_BYTES];

        assertThatThrownBy(() -> canvas.copyRect(0, Integer.MAX_VALUE, 0, 1, 1, dest, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> canvas.copyRect(0, 0, Integer.MAX_VALUE, 1, 1, dest, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void copiesRectanglesWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        var canvas = new Canvas(2, 2);
        byte[] noise = FrameFixtures.noise(4, random);

        System.arraycopy(noise, 0, canvas.pixels(), 0, noise.length);
        byte[] dest = new byte[Canvas.MAP_BYTES];

        for (int i = 0; i < WARM_UP_CALLS; i++) {
            canvas.copyRect(i & 3, 1, 2, 4, 3, dest, 0);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            canvas.copyRect(i & 3, 1, 2, 4, 3, dest, 0);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
    }
}
