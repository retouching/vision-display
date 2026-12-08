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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.SplittableRandom;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.core.palette.CoreMapPalette;

final class OklabPaletteTableTest {
    private static final int WARM_UP_CALLS = 5_000;
    private static final int MEASURED_CALLS = 1_000;
    private static final long ALLOWED_BYTES = 1_000;

    private static final CoreMapPalette PALETTE = CoreMapPalette.minecraft1_21();
    private static final OklabPaletteTable TABLE = OklabPaletteTable.from(PALETTE);

    @BeforeAll
    static void init() {
        assertThat(TABLE.paletteHash()).isEqualTo(PALETTE.hash());
    }

    @Test
    void mapsTransparentPixelsBelowAlphaThresholdToZero() {
        assertThat(TABLE.lookupArgb(0x00FFFFFF, 128)).isEqualTo((byte) 0);
        assertThat(TABLE.lookupArgb(0x7FFFFFFF, 128)).isEqualTo((byte) 0);
        assertThat(TABLE.lookupArgb(0x80FFFFFF, 128)).isNotEqualTo((byte) 0);
    }

    @Test
    void refusesNonPositiveFrameDimensions() {
        int[] argb = new int[4];
        byte[] out = new byte[4];

        assertThatThrownBy(() -> TABLE.quantizeFrame(argb, -2, -2, 128, out))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TABLE.quantizeFrame(argb, 0, 4, 128, out))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TABLE.quantizeFrame(argb, 4, 0, 128, out))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mapsEveryOpaqueMinecraftPaletteColourToAnExactOrEquivalentEntry() {
        for (int index = 4; index < PALETTE.size(); index++) {
            int argb = PALETTE.argb(index);
            byte mapped = TABLE.lookupArgb(argb, 128);
            int mappedArgb = PALETTE.argb(Byte.toUnsignedInt(mapped));

            assertThat(Byte.toUnsignedInt(mapped)).isGreaterThanOrEqualTo(4);
            assertThat(colorDistanceSquared(argb, mappedArgb)).isLessThanOrEqualTo(12);
        }
    }

    @Test
    void quantizesFrameWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        var random = new SplittableRandom(42);
        int width = 128;
        int height = 128;
        int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | random.nextInt(0x1000000);
        }
        byte[] out = new byte[width * height];

        for (int i = 0; i < WARM_UP_CALLS; i++) {
            TABLE.quantizeFrame(argb, width, height, 128, out);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            TABLE.quantizeFrame(argb, width, height, 128, out);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
    }

    private static int colorDistanceSquared(int a, int b) {
        int dr = ((a >>> 16) & 0xFF) - ((b >>> 16) & 0xFF);
        int dg = ((a >>> 8) & 0xFF) - ((b >>> 8) & 0xFF);
        int db = (a & 0xFF) - (b & 0xFF);

        return dr * dr + dg * dg + db * db;
    }
}
