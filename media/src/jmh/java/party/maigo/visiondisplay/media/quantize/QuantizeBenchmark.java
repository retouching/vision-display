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

package party.maigo.visiondisplay.media.quantize;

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
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

/** Measures Oklab lookup-table quantisation across screen sizes and content profiles (P14). */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class QuantizeBenchmark {
    private static final int ALPHA_THRESHOLD = 128;

    /** The number of maps of the screen. */
    @Param({"1", "12", "144"})
    public int maps;

    /** The synthetic content profile ({@code photograph}, {@code flat}, or {@code noise}). */
    @Param({"photograph", "flat", "noise"})
    public String content = "photograph";

    private OklabPaletteTable table = OklabPaletteTable.from(CoreMapPalette.minecraft1_21());
    private int width;
    private int height;
    private int[] argb = new int[0];
    private byte[] out = new byte[0];

    /** Builds the lookup table and synthetic ARGB frame for the selected parameters. */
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
        table = OklabPaletteTable.from(CoreMapPalette.minecraft1_21());

        fillContent(argb, width, height, content, random);
    }

    /**
     * Quantises one complete ARGB frame into palette indices without allocating.
     *
     * @return the first quantised palette index
     */
    @Benchmark
    public byte quantize() {
        table.quantizeFrame(argb, width, height, ALPHA_THRESHOLD, out);

        return out[0];
    }

    private static void fillContent(int[] buffer, int width, int height, String profile, SplittableRandom random) {
        if ("noise".equals(profile)) {
            for (int i = 0; i < buffer.length; i++) {
                buffer[i] = 0xFF000000 | random.nextInt(0x1000000);
            }
            return;
        }

        if ("flat".equals(profile)) {
            int[] bands = {0xFFE04030, 0xFF30A050, 0xFF3060D0, 0xFFF0D040, 0xFF202028, 0xFFF4F4F0};
            for (int y = 0; y < height; y++) {
                int bandY = (y / 32) * 3;
                for (int x = 0; x < width; x++) {
                    buffer[y * width + x] = bands[(bandY + x / 32) % bands.length];
                }
            }
            return;
        }

        for (int y = 0; y < height; y++) {
            int g = (y * 255) / Math.max(1, height - 1);
            for (int x = 0; x < width; x++) {
                int r = (x * 255) / Math.max(1, width - 1);
                int b = ((x + y) * 255) / Math.max(1, width + height - 2);
                int jitter = random.nextInt(-8, 9);
                int rr = Math.max(0, Math.min(255, r + jitter));
                int gg = Math.max(0, Math.min(255, g + jitter));
                int bb = Math.max(0, Math.min(255, b + jitter));
                buffer[y * width + x] = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
            }
        }
    }
}
