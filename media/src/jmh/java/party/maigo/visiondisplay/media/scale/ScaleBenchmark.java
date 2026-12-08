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

package party.maigo.visiondisplay.media.scale;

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
import party.maigo.visiondisplay.api.source.FitMode;
import party.maigo.visiondisplay.core.canvas.Canvas;

/** Measures bilinear and box-filtered scaling kernels across screen sizes and fit modes (P14). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class ScaleBenchmark {
    /** The number of maps of the destination screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The fit mode under test. */
    @Param({"FIT", "FILL", "STRETCH"})
    public FitMode fitMode = FitMode.FIT;

    private static final int SRC_WIDTH = 1920;
    private static final int SRC_HEIGHT = 1080;

    private int dstWidth;
    private int dstHeight;
    private int[] src = new int[0];
    private int[] dst = new int[0];

    /** Builds the synthetic 1920x1080 source and destination buffers. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        int columns = maps == 144 ? 16 : (maps == 12 ? 4 : 1);
        int rows = maps / columns;

        dstWidth = columns * Canvas.MAP_SIZE;
        dstHeight = rows * Canvas.MAP_SIZE;
        src = new int[SRC_WIDTH * SRC_HEIGHT];
        dst = new int[dstWidth * dstHeight];

        for (int i = 0; i < src.length; i++) {
            src[i] = 0xFF000000 | random.nextInt(0x1000000);
        }
    }

    /**
     * Scales one 1920x1080 ARGB frame into the destination screen buffer without allocating.
     *
     * @return the first scaled ARGB pixel
     */
    @Benchmark
    public int scale() {
        ImageScaler.scale(src, SRC_WIDTH, SRC_HEIGHT, dst, dstWidth, dstHeight, fitMode);

        return dst[0];
    }
}
