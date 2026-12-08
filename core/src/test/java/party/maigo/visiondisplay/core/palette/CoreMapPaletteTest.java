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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class CoreMapPaletteTest {
    private static final int WARM_UP_CALLS = 20_000;
    private static final int MEASURED_CALLS = 1_000;
    private static final long ALLOWED_BYTES = 1_000;

    @Test
    void loadsAll248EntriesOfMinecraft121Palette() {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        assertThat(palette.size()).isEqualTo(248);
        for (int i = 0; i < 4; i++) {
            assertThat(palette.isValidIndex(i)).isTrue();
            assertThat(palette.isTransparent(i)).isTrue();
            assertThat(palette.argb(i)).isEqualTo(0x00000000);
        }
        for (int i = 4; i < 248; i++) {
            assertThat(palette.isValidIndex(i)).isTrue();
            assertThat(palette.isTransparent(i)).isFalse();
            assertThat(palette.argb(i) >>> 24).isEqualTo(0xFF);
        }
        assertThat(palette.isValidIndex(-1)).isFalse();
        assertThat(palette.isValidIndex(248)).isFalse();
    }

    @Test
    void matchesKnownMinecraftMapColours() {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        assertThat(palette.argb(4)).isEqualTo(0xFF597D27);
        assertThat(palette.argb(6)).isEqualTo(0xFF7FB238);
        assertThat(palette.argb(18)).isEqualTo(0xFFFF0000);
        assertThat(palette.argb(34)).isEqualTo(0xFFFFFFFF);
        assertThat(palette.argb(247)).isEqualTo(0xFF43584F);
    }

    @Test
    void refusesOutOfRangeIndices() {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        assertThatThrownBy(() -> palette.argb(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> palette.argb(248)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> palette.isTransparent(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> palette.isTransparent(248)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mapsTransparentArgbToIndexZero() {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        assertThat(palette.nearest(0x00FF0000)).isEqualTo((byte) 0);
        assertThat(palette.nearest(0x7F123456)).isEqualTo((byte) 0);
        assertThat(palette.nearest(0x80FFFFFF) & 0xFF).isGreaterThanOrEqualTo(4);
    }

    @Test
    void mapsExactOpaquePaletteColoursBackToIdenticalRgb() {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();

        for (int i = 4; i < palette.size(); i++) {
            int argb = palette.argb(i);
            int matched = palette.nearest(argb) & 0xFF;

            assertThat(palette.argb(matched)).isEqualTo(argb);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5, 8, 13})
    void findsMinimumRgbDistanceForArbitraryOpaqueColours(long seed) {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        var random = new SplittableRandom(seed);

        for (int sample = 0; sample < 200; sample++) {
            int r = random.nextInt(256);
            int g = random.nextInt(256);
            int b = random.nextInt(256);
            int argb = 0xFF000000 | (r << 16) | (g << 8) | b;

            int matched = palette.nearest(argb) & 0xFF;
            int matchedDist = squaredDistance(argb, palette.argb(matched));

            int minDist = Integer.MAX_VALUE;
            for (int i = 4; i < palette.size(); i++) {
                int dist = squaredDistance(argb, palette.argb(i));
                if (dist < minDist) {
                    minDist = dist;
                }
            }

            assertThat(matchedDist).isEqualTo(minDist);
        }
    }

    @Test
    void computesDeterministicSha256TruncatedHashOverExpandedRgbTable() throws Exception {
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");

        for (int i = 0; i < palette.size(); i++) {
            int argb = palette.argb(i);
            sha256.update((byte) (argb >>> 16));
            sha256.update((byte) (argb >>> 8));
            sha256.update((byte) argb);
        }
        long expected = ByteBuffer.wrap(sha256.digest()).getLong();

        assertThat(palette.hash()).isEqualTo(expected);
        assertThat(palette.hash()).isNotEqualTo(0L);
    }

    @Test
    void refusesMalformedPaletteDefinition() {
        assertThatThrownBy(() -> CoreMapPalette.parse(List.of("01 7FB238")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CoreMapPalette.parse(List.of("shades 180 220", "00 000000")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CoreMapPalette.parse(List.of("shades 180 220 255 135", "00 ZZZZZZ")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CoreMapPalette.parse(List.of("shades 180 220 255 135", "00 000000")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void looksUpNearestColourWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        var random = new SplittableRandom(42);
        int[] samples = new int[256];

        for (int i = 0; i < samples.length; i++) {
            samples[i] = 0xFF000000 | random.nextInt(0x1000000);
        }

        int sink = 0;
        for (int i = 0; i < WARM_UP_CALLS; i++) {
            sink += palette.nearest(samples[i & 255]);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            sink += palette.nearest(samples[i & 255]);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
        assertThat(sink).isNotEqualTo(Integer.MIN_VALUE);
    }

    @Test
    void validatesPaletteIndicesWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        CoreMapPalette palette = CoreMapPalette.minecraft1_21();
        var random = new SplittableRandom(42);
        byte[] indices = new byte[16_384];

        for (int i = 0; i < indices.length; i++) {
            indices[i] = (byte) random.nextInt(palette.size());
        }

        assertThat(CoreMapPalette.validateIndices(indices, palette)).isEqualTo(-1);

        int sink = 0;
        for (int i = 0; i < 2_000; i++) {
            sink += CoreMapPalette.validateIndices(indices, palette);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 1_000; i++) {
            sink += CoreMapPalette.validateIndices(indices, palette);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
        assertThat(sink).isEqualTo(-3_000);

        indices[42] = (byte) palette.size();
        assertThat(CoreMapPalette.validateIndices(indices, palette)).isEqualTo(42);
    }

    private static int squaredDistance(int argbA, int argbB) {
        int dr = ((argbA >>> 16) & 0xFF) - ((argbB >>> 16) & 0xFF);
        int dg = ((argbA >>> 8) & 0xFF) - ((argbB >>> 8) & 0xFF);
        int db = (argbA & 0xFF) - (argbB & 0xFF);

        return dr * dr + dg * dg + db * db;
    }
}
