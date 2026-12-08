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

import java.util.Arrays;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.canvas.FrameFixtures;
import party.maigo.visiondisplay.core.tile.TileDiff;

/** Measures applying a packed 16x16 tile delta onto the tile-ordered canvas (P14). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class DeltaApplyBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of tiles carried by the delta, in percent. */
    @Param({"5", "40", "100"})
    public int changedPercent;

    private long[] masks = new long[0];
    private byte[] tileData = new byte[0];
    private byte[] canvas = new byte[0];
    private long[] dirty = new long[0];

    /** Builds a packed delta and destination canvas for the selected parameters. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        byte[] first = FrameFixtures.noise(maps, random);
        byte[] second = FrameFixtures.withChangedTiles(first, changedPercent, random);

        canvas = Arrays.copyOf(first, first.length);
        masks = new long[maps];
        dirty = new long[maps];

        int changedTiles = 0;
        for (int map = 0; map < maps; map++) {
            long mask = TileDiff.changedTiles(first, second, map * Canvas.MAP_BYTES);
            masks[map] = mask;
            changedTiles += Long.bitCount(mask);
        }

        tileData = new byte[changedTiles * Canvas.TILE_BYTES];
        int offset = 0;
        for (int map = 0; map < maps; map++) {
            long remaining = masks[map];
            int mapOffset = map * Canvas.MAP_BYTES;
            while (remaining != 0L) {
                int tile = Long.numberOfTrailingZeros(remaining);
                System.arraycopy(second, mapOffset + tile * Canvas.TILE_BYTES, tileData, offset, Canvas.TILE_BYTES);
                offset += Canvas.TILE_BYTES;
                remaining &= remaining - 1L;
            }
        }
    }

    /**
     * Applies one packed tile delta onto the canvas and marks dirty masks without allocating.
     *
     * @return the first map's dirty mask
     */
    @Benchmark
    public long applyDelta() {
        Arrays.fill(dirty, 0L);
        VfFrame.applyDelta(masks, tileData, canvas, dirty);

        return dirty[0];
    }
}
