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

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import party.maigo.visiondisplay.api.source.DitherMode;
import party.maigo.visiondisplay.api.source.RenderOptions;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;
import party.maigo.visiondisplay.media.quantize.OklabPaletteTable;

final class DithererTest {
    private static final int WARM_UP_CALLS = 1_000;
    private static final int MEASURED_CALLS = 200;
    private static final long ALLOWED_BYTES = 1_000;

    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final OklabPaletteTable TABLE = OklabPaletteTable.from(PALETTE);

    @Test
    void matchesDirectQuantizationInNoneMode() {
        int width = 32;
        int height = 32;
        int[] argb = gradient(width, height);
        byte[] expected = new byte[width * height];
        byte[] actual = new byte[width * height];
        int[] scratchA = Ditherer.allocateErrorRow(width);
        int[] scratchB = Ditherer.allocateErrorRow(width);

        TABLE.quantizeFrame(argb, width, height, 128, expected);
        Ditherer.dither(
                argb,
                width,
                height,
                RenderOptions.builder().ditherMode(DitherMode.NONE).build(),
                TABLE,
                actual,
                scratchA,
                scratchB);

        assertThat(actual).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(DitherMode.class)
    void producesValidPaletteIndicesAndPreservesTransparency(DitherMode mode) {
        int width = 32;
        int height = 32;
        int[] argb = gradient(width, height);
        argb[0] = 0x00FF0000;
        argb[width * height - 1] = 0x40FFFFFF;
        byte[] out = new byte[width * height];
        int[] scratchA = Ditherer.allocateErrorRow(width);
        int[] scratchB = Ditherer.allocateErrorRow(width);
        RenderOptions options = RenderOptions.builder().ditherMode(mode).build();

        Ditherer.dither(argb, width, height, options, TABLE, out, scratchA, scratchB);

        assertThat(out[0]).isEqualTo((byte) 0);
        assertThat(out[width * height - 1]).isEqualTo((byte) 0);
        Set<Byte> distinct = new HashSet<>();
        for (int i = 1; i < out.length - 1; i++) {
            int unsigned = Byte.toUnsignedInt(out[i]);
            assertThat(PALETTE.isValidIndex(unsigned)).isTrue();
            assertThat(unsigned).isGreaterThanOrEqualTo(4);
            distinct.add(out[i]);
        }
        assertThat(distinct.size()).isGreaterThan(3);
    }

    @ParameterizedTest
    @EnumSource(DitherMode.class)
    void dithersWithoutAllocating(DitherMode mode) {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        int width = 64;
        int height = 64;
        int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | random.nextInt(0x1000000);
        }
        byte[] out = new byte[width * height];
        int[] scratchA = Ditherer.allocateErrorRow(width);
        int[] scratchB = Ditherer.allocateErrorRow(width);
        RenderOptions options = RenderOptions.builder().ditherMode(mode).build();

        for (int i = 0; i < WARM_UP_CALLS; i++) {
            Ditherer.dither(argb, width, height, options, TABLE, out, scratchA, scratchB);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            Ditherer.dither(argb, width, height, options, TABLE, out, scratchA, scratchB);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
    }

    private static int[] gradient(int width, int height) {
        int[] argb = new int[width * height];

        for (int y = 0; y < height; y++) {
            int g = (y * 255) / Math.max(1, height - 1);
            for (int x = 0; x < width; x++) {
                int r = (x * 255) / Math.max(1, width - 1);
                int b = ((x + y) * 255) / Math.max(1, width + height - 2);
                argb[y * width + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }

        return argb;
    }
}
