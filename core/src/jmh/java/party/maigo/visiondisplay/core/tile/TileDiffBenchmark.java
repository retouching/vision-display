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

/** Measures the comparison of a frame to the canvas, tile by tile. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class TileDiffBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of the tiles that differ between the two frames, in percent. */
    @Param({"0", "5", "40", "100"})
    public int changedPercent;

    private byte[] canvas = new byte[0];
    private byte[] first = new byte[0];
    private byte[] second = new byte[0];
    private boolean flip;

    /** Builds the two frames and the canvas. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);

        first = FrameFixtures.noise(maps, random);
        second = FrameFixtures.withChangedTiles(first, changedPercent, random);
        canvas = Arrays.copyOf(first, first.length);
    }

    /**
     * Compares one frame to the canvas, map by map.
     *
     * @return the number of tiles that changed
     */
    @Benchmark
    public int diff() {
        byte[] frame = flip ? first : second;
        flip = !flip;

        int changed = 0;
        for (int map = 0; map < maps; map++) {
            changed += Long.bitCount(TileDiff.changedTiles(canvas, frame, map * Canvas.MAP_BYTES));
        }

        return changed;
    }
}
