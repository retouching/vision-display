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

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import party.maigo.visiondisplay.api.source.FitMode;

final class ImageScalerTest {
    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;
    private static final int BLUE = 0xFF0000FF;
    private static final int WARM_UP_CALLS = 5_000;
    private static final int MEASURED_CALLS = 500;
    private static final long ALLOWED_BYTES = 1_000;

    @Test
    void stretchesImageToExactTargetDimensions() {
        int[] src = new int[4 * 2];
        Arrays.fill(src, RED);
        int[] dst = new int[8 * 8];

        ImageScaler.scale(src, 4, 2, dst, 8, 8, FitMode.STRETCH);

        for (int pixel : dst) {
            assertThat(pixel).isEqualTo(RED);
        }
    }

    @Test
    void fitsWiderImageWithTransparentTopAndBottomBands() {
        int[] src = new int[8 * 4];
        Arrays.fill(src, GREEN);
        int[] dst = new int[8 * 8];

        ImageScaler.scale(src, 8, 4, dst, 8, 8, FitMode.FIT);

        assertThat(dst[0]).isZero();
        assertThat(dst[7 * 8 + 7]).isZero();
        assertThat(dst[4 * 8 + 4]).isEqualTo(GREEN);
    }

    @Test
    void fillsTargetCroppingExcessAroundCenter() {
        int[] src = new int[8 * 4];
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 8; x++) {
                src[y * 8 + x] = (x >= 2 && x < 6) ? BLUE : RED;
            }
        }
        int[] dst = new int[4 * 4];

        ImageScaler.scale(src, 8, 4, dst, 4, 4, FitMode.FILL);

        for (int pixel : dst) {
            assertThat(pixel).isEqualTo(BLUE);
        }
    }

    @Test
    void downscalesWithAreaAverage() {
        int[] src = new int[] {
            0xFF000000, 0xFFFFFFFF,
            0xFF000000, 0xFFFFFFFF
        };
        int[] dst = new int[1];

        ImageScaler.scale(src, 2, 2, dst, 1, 1, FitMode.STRETCH);

        int r = (dst[0] >>> 16) & 0xFF;
        int g = (dst[0] >>> 8) & 0xFF;
        int b = dst[0] & 0xFF;
        assertThat(r).isBetween(126, 129);
        assertThat(g).isBetween(126, 129);
        assertThat(b).isBetween(126, 129);
    }

    @Test
    void upscalesWithBilinearInterpolation() {
        int[] src = new int[] {0xFF000000, 0xFFFFFFFF};
        int[] dst = new int[4];

        ImageScaler.scale(src, 2, 1, dst, 4, 1, FitMode.STRETCH);

        int left = dst[0] & 0xFF;
        int midLeft = dst[1] & 0xFF;
        int midRight = dst[2] & 0xFF;
        int right = dst[3] & 0xFF;
        assertThat(left).isLessThan(midLeft);
        assertThat(midLeft).isLessThan(midRight);
        assertThat(midRight).isLessThan(right);
    }

    @Test
    void scalesWithoutAllocating() {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        int[] src = new int[64 * 48];
        Arrays.fill(src, 0xFF804020);
        int[] dst = new int[32 * 32];

        for (int i = 0; i < WARM_UP_CALLS; i++) {
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.FIT);
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.FILL);
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.STRETCH);
        }

        long before = threads.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < MEASURED_CALLS; i++) {
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.FIT);
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.FILL);
            ImageScaler.scale(src, 64, 48, dst, 32, 32, FitMode.STRETCH);
        }
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertThat(allocated).isLessThan(ALLOWED_BYTES);
    }
}
