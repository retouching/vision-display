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

package party.maigo.visiondisplay.media.dither;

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
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.canvas.Canvas;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

/** Measures ordered and error-diffusion dithering kernels across screen sizes and modes (P14). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class DitherBenchmark {
    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The dithering algorithm under test. */
    @Param({"NONE", "BAYER", "BLUE_NOISE", "FLOYD_STEINBERG"})
    public DitherMode mode = DitherMode.BAYER;

    private OklabPaletteTable table = OklabPaletteTable.from(CoreMapPalette.minecraft1_21());
    private RenderOptions options = RenderOptions.defaults();
    private int width;
    private int height;
    private int[] argb = new int[0];
    private byte[] out = new byte[0];
    private int[] scratchA = new int[0];
    private int[] scratchB = new int[0];

    /** Builds the lookup table, scratch rows and synthetic frame for the selected parameters. */
    @Setup(Level.Trial)
    public void build() {
        var random = new SplittableRandom(42);
        int columns = maps == 144 ? 16 : (maps == 12 ? 4 : 1);
        int rows = maps / columns;

        width = columns * Canvas.MAP_SIZE;
        height = rows * Canvas.MAP_SIZE;
        int pixels = width * height;
        argb = new int[pixels];
        out = new byte[pixels];
        scratchA = Ditherer.allocateErrorRow(width);
        scratchB = Ditherer.allocateErrorRow(width);
        options = RenderOptions.builder().ditherMode(mode).build();
        table = OklabPaletteTable.from(CoreMapPalette.minecraft1_21());

        for (int y = 0; y < height; y++) {
            int g = (y * 255) / Math.max(1, height - 1);
            for (int x = 0; x < width; x++) {
                int r = (x * 255) / Math.max(1, width - 1);
                int b = ((x + y) * 255) / Math.max(1, width + height - 2);
                int jitter = random.nextInt(-8, 9);
                int rr = Math.max(0, Math.min(255, r + jitter));
                int gg = Math.max(0, Math.min(255, g + jitter));
                int bb = Math.max(0, Math.min(255, b + jitter));
                argb[y * width + x] = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
            }
        }
    }

    /**
     * Quantises and dithers one complete ARGB frame without allocating.
     *
     * @return the first dithered palette index
     */
    @Benchmark
    public byte dither() {
        Ditherer.dither(argb, width, height, options, table, out, scratchA, scratchB);

        return out[0];
    }
}
