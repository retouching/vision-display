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

package party.maigo.visiondisplay.core.palette;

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
import party.maigo.visiondisplay.api.palette.MapPalette;
import party.maigo.visiondisplay.core.canvas.Canvas;

/** Measures palette index range validation over a full indexed frame (P14). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class IndexCheckBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    private MapPalette palette = CoreMapPalette.minecraft1_21();
    private byte[] indices = new byte[0];

    /** Builds a valid indexed frame for the selected screen size. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        palette = CoreMapPalette.minecraft1_21();
        indices = new byte[maps * Canvas.MAP_BYTES];

        for (int i = 0; i < indices.length; i++) {
            indices[i] = (byte) random.nextInt(palette.size());
        }
    }

    /**
     * Validates every byte of the indexed frame against the active palette without allocating.
     *
     * @return {@code -1} when every index is valid
     */
    @Benchmark
    public int validate() {
        return CoreMapPalette.validateIndices(indices, palette);
    }
}
