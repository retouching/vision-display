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
import party.maigo.visiondisplay.core.canvas.FrameFixtures;

/** Measures merging per-map dirty bitsets into bounded rectangles. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class TileMergeBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The share of tiles marked dirty, in percent. */
    @Param({"0", "5", "40", "100"})
    public int changedPercent;

    private long[] masks = new long[0];
    private final int[] out = new int[TileMerger.MAX_RECTANGLES_PER_MAP];

    /** Builds deterministic dirty masks for every map. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        masks = new long[maps];

        for (int i = 0; i < maps; i++) {
            masks[i] = FrameFixtures.randomMask(changedPercent, random);
        }
    }

    /**
     * Merges all per-map dirty masks into rectangles without allocating.
     *
     * @return the total number of rectangles produced
     */
    @Benchmark
    public int merge() {
        int total = 0;

        for (int i = 0; i < maps; i++) {
            total += TileMerger.mergeMap(masks[i], out, 0);
        }

        return total;
    }
}
